package com.venusta.app.ui

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Wallet
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.venusta.app.EntryDraft
import com.venusta.app.ui.theme.VenustaVisuals
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * The amount as the largest thing on the form, centred like a calculator display.
 * Only digits and one decimal point get in; a comma becomes a point.
 */
@Composable
internal fun AmountHero(
    value: String,
    onChange: (String) -> Unit,
    currencyCode: String,
    isError: Boolean,
    focusOnOpen: Boolean = false
) {
    val accents = VenustaVisuals.accents
    val focus = remember { FocusRequester() }
    if (focusOnOpen) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(currencyCode, style = MaterialTheme.typography.labelLarge, color = accents.muted)
        BasicTextField(
            value = value,
            onValueChange = { onChange(cleanAmountInput(it)) },
            singleLine = true,
            textStyle = style.copy(color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
            decorationBox = { inner ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (value.isEmpty()) Text("0.00", style = style, color = accents.muted.copy(alpha = .45f))
                    inner()
                }
            }
        )
        if (isError) Text("Enter an amount above zero", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

/** Digits and one decimal point, at most two decimals; a comma counts as the point. */
internal fun cleanAmountInput(raw: String): String {
    val text = raw.replace(',', '.').filter { it.isDigit() || it == '.' }
    val point = text.indexOf('.')
    val clean = if (point < 0) text else text.substring(0, point + 1) + text.substring(point + 1).replace(".", "").take(2)
    return clean.take(13)
}

/** "Today", "Yesterday", "5 Dec", or "5 Dec 2025" for another year. */
internal fun friendlyDate(date: LocalDate, today: LocalDate = LocalDate.now()): String = when (date) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    today.plusDays(1) -> "Tomorrow"
    else -> date.format(DateTimeFormatter.ofPattern(if (date.year == today.year) "d MMM" else "d MMM yyyy"))
}

/** A small chip for the date; tapping it opens the calendar. */
@Composable
internal fun DateChip(date: LocalDate, onDateChange: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    AssistChip(
        onClick = { open = true },
        label = { Text(friendlyDate(date)) },
        leadingIcon = { Icon(Icons.Default.CalendarToday, null, Modifier.size(16.dp)) },
        modifier = Modifier.heightIn(min = 48.dp)
    )
    if (open) DatePickerPopup(date, onDateChange) { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DatePickerPopup(date: LocalDate, onDateChange: (LocalDate) -> Unit, onClose: () -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onDateChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                onClose()
            }) { Text("Use date") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } }
    ) { DatePicker(state = state) }
}

/** A small section label, so each group of choices is named without a heavy heading. */
@Composable
internal fun EditorLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = VenustaVisuals.accents.muted, modifier = Modifier.padding(top = 4.dp))
}

/** A grouped card of one-line detail rows, like a phone's Settings list. */
@Composable
internal fun DetailsGroup(content: @Composable ColumnScope.() -> Unit) {
    val accents = VenustaVisuals.accents
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = accents.glass,
        border = BorderStroke(1.dp, accents.glassEdge),
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
    ) { Column(Modifier.fillMaxWidth(), content = content) }
}

/** One detail row: icon, label, and the value or control on the right. [divider] draws a hairline above. */
@Composable
internal fun DetailLine(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    divider: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit
) {
    val accents = VenustaVisuals.accents
    if (divider) HorizontalDivider(Modifier.padding(start = 48.dp), color = accents.glassEdge)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = accents.muted)
        Text(label, Modifier.padding(start = 14.dp, end = 12.dp), style = MaterialTheme.typography.bodyLarge)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically, content = trailing)
    }
}

/** A value shown on the right of a row, muted when it is only a prompt such as "Add". */
@Composable
internal fun LineValue(text: String, prompt: Boolean = false) {
    Text(
        text, style = MaterialTheme.typography.bodyLarge, maxLines = 1,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        color = if (prompt) VenustaVisuals.accents.muted else MaterialTheme.colorScheme.onSurface
    )
}

/** A borderless text box that fills the right side of a row. */
@Composable
internal fun LineField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    isError: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true
) {
    val style = MaterialTheme.typography.bodyLarge.copy(
        textAlign = TextAlign.End,
        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    )
    BasicTextField(
        value = value, onValueChange = onChange, singleLine = singleLine, maxLines = if (singleLine) 1 else 4,
        textStyle = style, keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
        decorationBox = { inner ->
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                if (value.isEmpty()) Text(placeholder, style = style.copy(color = VenustaVisuals.accents.muted))
                inner()
            }
        }
    )
}

/** One choice in a picker: a category or an account. */
internal data class PickerChoice(val id: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val detail: String = "")

/** Recent choices first (newest first, at most [limit]), then the rest in their own order; a search narrows both. */
internal fun pickerSections(choices: List<PickerChoice>, recentIds: List<String>, query: String, limit: Int = 4): Pair<List<PickerChoice>, List<PickerChoice>> {
    val q = query.trim()
    val matching = if (q.isEmpty()) choices else choices.filter { it.label.contains(q, true) || it.detail.contains(q, true) }
    if (q.isNotEmpty()) return emptyList<PickerChoice>() to matching
    val recent = recentIds.mapNotNull { id -> matching.firstOrNull { it.id == id } }.take(limit)
    return recent to matching.filterNot { it in recent }
}

/**
 * A full list to pick from, so 25 categories or 15 accounts stay easy: search on top, recent first,
 * one tap picks and closes. [allowNew] offers the typed text as a new choice when nothing matches it exactly.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChoicePickerSheet(
    title: String,
    choices: List<PickerChoice>,
    selectedId: String?,
    recentIds: List<String>,
    onDismiss: () -> Unit,
    allowNew: ((String) -> PickerChoice)? = null,
    onSelect: (PickerChoice) -> Unit
) {
    val accents = VenustaVisuals.accents
    var query by remember { mutableStateOf("") }
    val (recent, rest) = remember(choices, recentIds, query) { pickerSections(choices, recentIds, query) }
    val newChoice = allowNew?.takeIf { query.isNotBlank() && choices.none { it.label.equals(query.trim(), true) } }?.invoke(query.trim().take(40))
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = accents.background) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.85f).padding(horizontal = 20.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                query, { query = it }, placeholder = { Text("Search") }, singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, null) }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()
            )
            androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f).padding(top = 8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                fun section(name: String, items: List<PickerChoice>) {
                    if (items.isEmpty()) return
                    item(key = "h-$name") { EditorLabel(name) }
                    item(key = "c-$name") {
                        DetailsGroup {
                            items.forEachIndexed { index, choice ->
                                PickerRow(choice, choice.id == selectedId, divider = index > 0) { onSelect(choice); onDismiss() }
                            }
                        }
                    }
                }
                section("Recent", recent)
                section(if (recent.isEmpty()) "All" else "All others", rest)
                // A new name comes after the matches, so a typo never outranks an existing choice.
                newChoice?.let { choice ->
                    item(key = "h-new") { EditorLabel("New") }
                    item(key = "new") { DetailsGroup { PickerRow(choice.copy(label = "Add “${choice.label}”"), false, divider = false) { onSelect(choice); onDismiss() } } }
                }
                if (recent.isEmpty() && rest.isEmpty() && newChoice == null) item { Text("Nothing matches “$query”.", color = accents.muted, modifier = Modifier.padding(top = 16.dp)) }
            }
        }
    }
}

@Composable
private fun PickerRow(choice: PickerChoice, selected: Boolean, divider: Boolean, onClick: () -> Unit) {
    val accents = VenustaVisuals.accents
    if (divider) HorizontalDivider(Modifier.padding(start = 66.dp), color = accents.glassEdge)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CategoryBadge(choice.icon, if (selected) MaterialTheme.colorScheme.primary else accents.muted)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(choice.label, style = MaterialTheme.typography.bodyLarge, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            if (choice.detail.isNotBlank()) Text(choice.detail, style = MaterialTheme.typography.bodySmall, color = accents.muted)
        }
        if (selected) Icon(Icons.Default.Check, "Selected", tint = MaterialTheme.colorScheme.primary)
    }
}

/** A detail row that opens a picker: the choice's icon leads, its name sits on the right with a chevron. */
@Composable
internal fun PickerLine(label: String, choice: PickerChoice?, divider: Boolean = true, onClick: () -> Unit) {
    DetailLine(choice?.icon ?: Icons.Default.Category, label, divider = divider, onClick = onClick) {
        LineValue(choice?.label ?: "Choose", prompt = choice == null)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.padding(start = 4.dp).size(20.dp), tint = VenustaVisuals.accents.muted)
    }
}

internal fun accountIcon(type: com.venusta.app.data.FinancialAccountType) = when (type) {
    com.venusta.app.data.FinancialAccountType.BANK -> Icons.Default.AccountBalance
    com.venusta.app.data.FinancialAccountType.CASH -> Icons.Default.Payments
    com.venusta.app.data.FinancialAccountType.SAVINGS -> Icons.Default.Savings
    com.venusta.app.data.FinancialAccountType.CREDIT_CARD -> Icons.Default.CreditCard
    com.venusta.app.data.FinancialAccountType.DIGITAL_WALLET -> Icons.Default.AccountBalanceWallet
    com.venusta.app.data.FinancialAccountType.OTHER -> Icons.Default.Wallet
}

internal fun accountChoices(accounts: List<com.venusta.app.data.FinancialAccount>, selected: String?): List<PickerChoice> =
    accounts.filter { it.active || it.id == selected }.map { PickerChoice(it.id, it.name, accountIcon(it.type), it.type.label) }

internal fun categoryChoices(categories: List<String>): List<PickerChoice> =
    categories.map { PickerChoice(it, it, categoryIcon(it)) }

/** An account row that opens the searchable account picker. */
@Composable
internal fun AccountLine(label: String, accounts: List<com.venusta.app.data.FinancialAccount>, selected: String, recent: List<String> = emptyList(), divider: Boolean = true, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val options = remember(accounts, selected) { accountChoices(accounts, selected) }
    PickerLine(label, options.firstOrNull { it.id == selected }, divider) { open = true }
    if (open) ChoicePickerSheet(label, options, selected, recent, onDismiss = { open = false }) { onSelect(it.id) }
}

/** A category row that opens the searchable category picker; a new name can be typed in. */
@Composable
internal fun CategoryLine(categories: List<String>, selected: String, recent: List<String> = emptyList(), divider: Boolean = true, label: String = "Category", onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val options = remember(categories, selected) { categoryChoices((categories + selected).filter { it.isNotBlank() }.distinct()) }
    PickerLine(label, options.firstOrNull { it.id == selected }, divider) { open = true }
    if (open) ChoicePickerSheet(label, options, selected, recent, onDismiss = { open = false }, allowNew = { PickerChoice(it, it, categoryIcon(it)) }) { onSelect(it.id) }
}

@Composable
internal fun DateLine(date: LocalDate, label: String = "Date", divider: Boolean = true, onChange: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    DetailLine(Icons.Default.CalendarToday, label, divider = divider, onClick = { open = true }) { LineValue(friendlyDate(date)) }
    if (open) DatePickerPopup(date, onChange) { open = false }
}

@Composable
internal fun NoteLine(note: String, onChange: (String) -> Unit, divider: Boolean = true, label: String = "Note") {
    DetailLine(Icons.Default.EditNote, label, divider = divider) { LineField(note, { onChange(it.take(2_000)) }, "Add", singleLine = false) }
}

/** A row with a few fixed choices (such as Monthly or Yearly) in a small menu. */
@Composable
internal fun <T> OptionLine(
    icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, options: List<T>, selected: T,
    text: (T) -> String, divider: Boolean = true, onSelect: (T) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    DetailLine(icon, label, divider = divider, onClick = { open = true }) {
        Box {
            LineValue(text(selected))
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { option -> DropdownMenuItem(text = { Text(text(option)) }, onClick = { onSelect(option); open = false }) }
            }
        }
        Icon(Icons.Default.UnfoldMore, null, Modifier.padding(start = 4.dp).size(18.dp), tint = VenustaVisuals.accents.muted)
    }
}

/** A second amount on a row, such as the interest part of a payment. */
@Composable
internal fun MoneyLine(
    icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String, onChange: (String) -> Unit,
    currencyCode: String, isError: Boolean = false, divider: Boolean = true, placeholder: String = "0.00"
) {
    DetailLine(icon, label, divider = divider) {
        // The amount at the top already names the currency; a second label here only adds noise.
        Box(Modifier.widthIn(min = 64.dp, max = 160.dp).semantics { contentDescription = "$label in $currencyCode" }) {
            LineField(value, { onChange(cleanAmountInput(it)) }, placeholder, isError = isError, keyboardType = KeyboardType.Decimal)
        }
    }
}

/** A text value typed straight into a row, such as a name. */
@Composable
internal fun TextLine(
    icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String, onChange: (String) -> Unit,
    placeholder: String = "Add", divider: Boolean = true, keyboardType: KeyboardType = KeyboardType.Text, isError: Boolean = false
) {
    DetailLine(icon, label, divider = divider) { LineField(value, onChange, placeholder, isError = isError, keyboardType = keyboardType) }
}

@Composable
internal fun SwitchLine(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, checked: Boolean, onChange: (Boolean) -> Unit, divider: Boolean = true) {
    DetailLine(icon, label, divider = divider) { Switch(checked = checked, onCheckedChange = onChange) }
}

/** One short muted sentence under the amount, for what this entry does. */
@Composable
internal fun EditorHint(text: String, error: Boolean = false) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        color = if (error) MaterialTheme.colorScheme.error else VenustaVisuals.accents.muted
    )
}

/** A row that opens the searchable picker over any fixed list of choices. */
@Composable
internal fun ChoiceLine(label: String, choices: List<PickerChoice>, selectedId: String?, divider: Boolean = true, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    PickerLine(label, choices.firstOrNull { it.id == selectedId }, divider) { open = true }
    if (open) ChoicePickerSheet(label, choices, selectedId, emptyList(), onDismiss = { open = false }) { onSelect(it.id) }
}
