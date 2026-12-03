package com.nimbus.finance

import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nimbus.finance.data.InvoiceScanMode
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class InvoicePipelineDeviceTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun sampleReceiptIsReadByBundledOcrAndBalancesExactly() = runBlocking {
        val image = copyFixture("invoices/nimbus-test-market-receipt.png", File(context.cacheDir, "ocr-fixture.png"))
        val scanner = OnDeviceInvoiceScanner(context, OfflineInvoiceAi)

        val analysis = withTimeout(90_000) {
            scanner.scan(
                Uri.fromFile(image),
                listOf("Food", "Transport", "Shopping", "Other"),
                emptyList(),
                InvoiceScanMode.ENHANCED_OCR
            ).getOrThrow()
        }

        assertTrue(analysis.merchant.contains("NIMBUS", ignoreCase = true))
        assertEquals(LocalDate.of(2026, 8, 25), analysis.date)
        assertEquals(1_760L, analysis.totalMinor)
        assertEquals(1_760L, analysis.allocatedMinor)
        assertTrue("Image analysis did not balance: $analysis", analysis.balancesExactly)
        assertTrue(analysis.lines.any { it.description.contains("Milk", ignoreCase = true) && it.amountMinor == 240L })
        assertTrue(analysis.lines.any { it.description.contains("Bus", ignoreCase = true) && it.amountMinor == 350L })
    }

    @Test
    fun samplePdfIsRenderedLocallyAndBalancesExactly() = runBlocking {
        val pdf = copyFixture("invoices/nimbus-test-market-receipt.pdf", File(context.cacheDir, "ocr-fixture.pdf"))
        val scanner = OnDeviceInvoiceScanner(context, OfflineInvoiceAi)

        val analysis = withTimeout(90_000) {
            scanner.scan(Uri.fromFile(pdf), listOf("Food", "Transport", "Shopping", "Other"), emptyList(), InvoiceScanMode.ENHANCED_OCR).getOrThrow()
        }

        assertEquals(1_760L, analysis.totalMinor)
        assertTrue("PDF analysis did not balance: $analysis", analysis.balancesExactly)
        assertEquals(14 * 60 + 32, analysis.transactionMinuteOfDay)
    }

    @Test
    fun financeAndRuntimeExchangeAnInvoiceImageWithSessionProtocolThree() = runBlocking {
        val client = AiRuntimeClient(context)
        assumeTrue("AI Runtime must be installed for the device bridge test", client.isInstalled())
        val image = copyFixture("invoices/nimbus-test-market-receipt.png", File(context.cacheDir, "invoice_ai/bridge-fixture.png"))
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", image)

        val transcription = withTimeout(240_000) {
            client.generate(
                systemPrompt = "Read only the supplied receipt image and return visible text only.",
                prompt = "Transcribe the visible receipt exactly, one printed line per line.",
                imageUri = uri,
                maxOutputTokens = 1024
            )
        }

        assertTrue(transcription.isNotBlank())
        assertTrue(transcription.contains("17.60"))
        assertTrue(transcription.contains("NIMBUS", ignoreCase = true) || transcription.contains("Whole Milk", ignoreCase = true))
        val parsed = InvoiceIntelligence.parse(transcription, listOf("Food", "Transport", "Shopping", "Other"), today = LocalDate.of(2026, 8, 25))
        assertEquals(1_760L, parsed.totalMinor)
    }

    private fun copyFixture(assetName: String, destination: File): File {
        destination.parentFile?.mkdirs()
        InstrumentationRegistry.getInstrumentation().context.assets.open(assetName).use { input ->
            destination.outputStream().use(input::copyTo)
        }
        return destination
    }
}

private object OfflineInvoiceAi : InvoiceAiGateway {
    override fun isInstalled() = false

    override suspend fun generate(
        systemPrompt: String,
        prompt: String,
        imageUri: Uri?,
        maxOutputTokens: Int
    ): String = error("Offline OCR test must not call Runtime")
}
