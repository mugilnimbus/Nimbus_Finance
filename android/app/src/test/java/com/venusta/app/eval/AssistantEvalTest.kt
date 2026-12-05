package com.venusta.app.eval

import com.venusta.app.*
import com.venusta.app.data.LoanDirection
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * Scores the assistant on a fixed set of phrases against a real model, through the app's own
 * turn runner, tools and prompt, on a made-up ledger. Skipped unless a model is named:
 *
 *   VENUSTA_EVAL_MODEL=google/gemma-4-e2b ./gradlew :app:testDebugUnitTest --tests '*AssistantEvalTest*' --rerun
 *
 * VENUSTA_EVAL_URL defaults to LM Studio at http://127.0.0.1:1234/v1. VENUSTA_EVAL_LABEL names the
 * report, written to var/eval/<model>-<label>.md. VENUSTA_EVAL_ONLY runs one case id.
 */
class AssistantEvalTest {
    private data class Score(val id: String, val pass: Boolean, val outcome: String, val detail: String, val calls: Int, val ms: Long, val repairs: Int)

    @Test
    fun scoreTheAssistant() = runBlocking {
        val model = System.getenv("VENUSTA_EVAL_MODEL")
        assumeTrue("Set VENUSTA_EVAL_MODEL to run the eval", !model.isNullOrBlank())
        val baseUrl = System.getenv("VENUSTA_EVAL_URL") ?: "http://127.0.0.1:1234/v1"
        val label = System.getenv("VENUSTA_EVAL_LABEL") ?: "run"
        val only = System.getenv("VENUSTA_EVAL_ONLY")
        val cases = JSONArray(javaClass.getResource("/assistant-eval/cases.json")!!.readText())
        val state = EvalLedger.state
        val today = EvalLedger.today
        val tools = FinanceAssistantTools({ state }, { today })
        val settings = FinanceAssistantSettings()
        val overview = FinanceAssistantTools.ledgerOverview(state, today)
        val systemPrompt = assistantSystemPrompt(settings, overview)
        val placeholders = placeholders(overview)

        val scores = mutableListOf<Score>()
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val id = case.getString("id")
            if (!only.isNullOrBlank() && only != id) continue
            val session = OpenAiChatSession(baseUrl, model!!, systemPrompt, settings.maxOutputTokens)
            val traces = mutableListOf<String>()
            val drafts = mutableListOf<AssistantEntryDraft>()
            val runner = AssistantTurnRunner(tools, settings.maxToolCalls,
                assistantToolResultLimit(settings.contextTokens, settings.maxOutputTokens, settings.systemPrompt.length))
            val say = case.getString("say")
            val request = assistantTurnRequest(state, "HOME", today, 0, null, say)
            val outcome = runCatching {
                runner.run(session, request, say, "eval-$id", object : AssistantTurnListener {
                    override fun onTrace(label: String, detail: String) { traces += "$label: $detail" }
                    override fun onToolResult(draft: AssistantEntryDraft?) { if (draft != null) drafts += draft }
                })
            }
            val score = score(id, case.getJSONObject("expect"), outcome, drafts, placeholders, session, traces)
            scores += score
            println("${if (score.pass) "PASS" else "FAIL"} ${score.id}: ${score.outcome} ${score.detail}")
            if (!score.pass || !only.isNullOrBlank()) traces.forEach { println("    · $it") }
        }
        writeReport(model!!, label, scores, systemPrompt)
    }

    private fun score(
        id: String, expect: JSONObject, outcome: Result<AssistantTurnOutcome>, drafts: List<AssistantEntryDraft>,
        placeholders: Map<String, String>, session: OpenAiChatSession, traces: List<String>
    ): Score {
        val repairs = traces.count { it.startsWith("Protocol") }
        fun result(pass: Boolean, kind: String, detail: String) = Score(id, pass, kind, detail, session.calls, session.milliseconds, repairs)
        val value = outcome.getOrElse { return result(false, "error", it.message.orEmpty().take(120).replace('|', '/')) }
        val tools = traces.filter { it.startsWith("Tool:") }.joinToString(", ") { it.removePrefix("Tool: ").substringBefore(' ') }.ifBlank { "no tool" }
        return when (expect.getString("outcome")) {
            "entries" -> {
                val wanted = expect.getJSONArray("entries")
                if (drafts.isEmpty()) {
                    val text = (value as? AssistantTurnOutcome.Answer)?.text ?: (value as? AssistantTurnOutcome.Clarification)?.text.orEmpty()
                    val falseClaim = Regex("\\b(saved|recorded|added|logged)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
                    return result(false, kindOf(value), "${if (falseClaim) "FALSE SAVE CLAIM; " else ""}no card ($tools): ${clip(text)}")
                }
                val remaining = drafts.map(::fields).toMutableList()
                val problems = mutableListOf<String>()
                for (i in 0 until wanted.length()) {
                    val expected = wanted.getJSONObject(i)
                    val match = remaining.indices.minByOrNull { mismatches(expected, remaining[it]).size }
                    if (match == null) { problems += "missing ${expected.optString("kind")}"; continue }
                    problems += mismatches(expected, remaining.removeAt(match))
                }
                if (remaining.isNotEmpty()) problems += "${remaining.size} extra card(s)"
                result(problems.isEmpty(), "entries(${drafts.size})", if (problems.isEmpty()) "($tools)" else problems.joinToString("; ") + " ($tools)")
            }
            "clarification" -> result(value is AssistantTurnOutcome.Clarification, kindOf(value), "($tools) ${clip(textOf(value))}")
            else -> {
                val text = textOf(value)
                val problems = mutableListOf<String>()
                if (value !is AssistantTurnOutcome.Answer) problems += "expected an answer"
                val plain = text.replace(Regex("(?<=\\d),(?=\\d{3})"), "")
                expect.optJSONArray("contains")?.let { groups ->
                    for (g in 0 until groups.length()) {
                        val options = groups.getJSONArray(g).let { a -> (0 until a.length()).map { a.getString(it) } }
                            .map { placeholders[it] ?: it }
                        if (options.none { plain.contains(it, ignoreCase = true) }) problems += "lacks ${options.first()}"
                    }
                }
                expect.optJSONArray("notContains")?.let { words ->
                    (0 until words.length()).map { words.getString(it) }.filter { text.contains(it, true) }.forEach { problems += "says '$it'" }
                }
                if (expect.optBoolean("noNumbers") && Regex("\\d").containsMatchIn(text)) problems += "has numbers"
                result(problems.isEmpty(), kindOf(value), (problems.joinToString("; ") + " ($tools) " + clip(text)).trim())
            }
        }
    }

    /** The fields the cases can check, from whatever kind of card the assistant prepared. */
    private fun fields(draft: AssistantEntryDraft): Map<String, String> {
        val loan = draft.loan
        val kind = when (draft.kind) {
            AssistantEntryKind.LOAN -> if (loan?.direction == LoanDirection.BORROWED) "loan_borrowed" else "loan_lent"
            AssistantEntryKind.LOAN_PAYMENT -> "loan_payment"
            AssistantEntryKind.INVESTMENT -> if (draft.investment?.investmentId == null) "investment_new" else "investment_contribution"
            AssistantEntryKind.TRANSFER -> "transfer"
            AssistantEntryKind.INCOME -> "income"
            AssistantEntryKind.EXPENSE -> "expense"
            AssistantEntryKind.CHANGE -> "change_" + draft.change!!.action.name.lowercase()
            AssistantEntryKind.SETTING -> "setting"
        }
        return mapOf(
            "kind" to kind,
            "amount" to (draft.amountMinor / 100.0).toString(),
            "account" to draft.accountName,
            "from" to draft.accountName,
            "to" to draft.toAccountName,
            "category" to draft.category,
            "date" to draft.date.toString(),
            "person" to (loan?.counterparty ?: draft.loanPayment?.counterparty).orEmpty(),
            "investment" to draft.investment?.name.orEmpty(),
            "what" to draft.change?.what.orEmpty(),
            "subject" to draft.change?.subject.orEmpty(),
            "split" to ((draft.change?.command as? com.venusta.app.LedgerCommand.SaveSharedEntry)?.item?.participants?.size ?: 0).toString(),
            "setting" to draft.setting?.key.orEmpty(),
            "value" to draft.setting?.after.orEmpty()
        )
    }

    private fun mismatches(expected: JSONObject, actual: Map<String, String>): List<String> = expected.keys().asSequence().mapNotNull { key ->
        val want = expected.get(key).toString()
        val got = actual[key]
        val ok = when (key) {
            "amount" -> got?.toDoubleOrNull()?.let { abs(it - want.toDouble()) < 0.001 } == true
            "person", "subject" -> got != null && got.contains(want, ignoreCase = true)
            else -> got.equals(want, ignoreCase = true)
        }
        if (ok) null else "$key ${got ?: "none"}≠$want"
    }.toList()

    /** Amounts from the overview, so answer checks follow the app's own calculation. */
    private fun placeholders(overview: String): Map<String, String> = buildMap {
        Regex("available EUR ([0-9.]+)").find(overview)?.let { put("{available}", it.groupValues[1]) }
        Regex("(\\w+) \\([^)]*\\) EUR (-?[0-9.]+)").findAll(overview).forEach { put("{account:${it.groupValues[1]}}", it.groupValues[2]) }
    }

    private fun kindOf(value: AssistantTurnOutcome) = when (value) {
        is AssistantTurnOutcome.Answer -> "answer"
        is AssistantTurnOutcome.Clarification -> "clarification"
        is AssistantTurnOutcome.Entries -> "entries(${value.drafts.size})"
    }

    private fun textOf(value: AssistantTurnOutcome) = when (value) {
        is AssistantTurnOutcome.Answer -> value.text
        is AssistantTurnOutcome.Clarification -> value.text
        is AssistantTurnOutcome.Entries -> value.question.orEmpty()
    }

    private fun clip(text: String) = "“" + text.replace('\n', ' ').replace('|', '/').take(110) + "”"

    private fun writeReport(model: String, label: String, scores: List<Score>, systemPrompt: String) {
        val root = File("").absoluteFile.let { if (it.name == "app") it.parentFile.parentFile else it }
        val file = File(root, "var/eval/${model.replace('/', '_')}-$label.md").also { it.parentFile.mkdirs() }
        val passed = scores.count { it.pass }
        file.writeText(buildString {
            appendLine("# Assistant eval: $model ($label)")
            appendLine()
            appendLine("Passed **$passed of ${scores.size}**. Model calls ${scores.sumOf { it.calls }}, JSON repairs ${scores.sumOf { it.repairs }}, " +
                "model time ${scores.sumOf { it.ms } / 1000} s. System prompt ${systemPrompt.length} characters.")
            appendLine()
            appendLine("| Case | Result | Outcome | Calls | ms | Detail |")
            appendLine("|---|---|---|---|---|---|")
            scores.forEach { appendLine("| ${it.id} | ${if (it.pass) "✅" else "❌"} | ${it.outcome} | ${it.calls} | ${it.ms} | ${it.detail} |") }
        })
        println("Eval report: $file ($passed/${scores.size})")
    }
}
