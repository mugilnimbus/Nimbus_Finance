package com.nimbus.finance.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nimbus.finance.data.Transaction
import com.nimbus.finance.data.TransactionType

import com.nimbus.finance.FinanceActivity
import com.nimbus.finance.FinanceActivityKind
import com.nimbus.finance.ui.theme.ExpenseRed
import com.nimbus.finance.ui.theme.IncomeGreen
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Currency

internal val FloatingNavigationContentPadding = PaddingValues(
    start = 18.dp,
    top = 18.dp,
    end = 18.dp,
    // Clears the navigation bar and the two floating buttons, so the last item can scroll into view.
    bottom = 260.dp
)

fun money(minor: Long, currencyCode: String, signed: Boolean = false): String {
    val currency = runCatching { Currency.getInstance(currencyCode) }.getOrDefault(Currency.getInstance("EUR"))
    // The ledger stores hundredths. Show the currency's own decimals (none for yen)
    // unless the amount really has hundredths, so nothing is hidden.
    val decimals = if (minor % 100 == 0L) currency.defaultFractionDigits.coerceIn(0, 2) else 2
    val formatter = NumberFormat.getCurrencyInstance().apply {
        this.currency = currency
        minimumFractionDigits = decimals
        maximumFractionDigits = decimals
    }
    val formatted = formatter.format(java.math.BigDecimal.valueOf(minor, 2).abs())
    return when {
        signed && minor > 0 -> "+$formatted"
        minor < 0 -> "-$formatted"
        else -> formatted
    }
}

/** Parses an entered amount; more than 2 decimals is rejected, never rounded (Issue #9). */
fun parseMinor(raw: String): Long? = runCatching {
    raw.trim().replace(',', '.').toBigDecimal()
        .movePointRight(2).setScale(0, java.math.RoundingMode.UNNECESSARY).longValueExact()
}.getOrNull()

/** An exact amount for an edit field, such as "10000000.00", never "1.0E7". */
fun minorInput(hundredths: Long): String = java.math.BigDecimal.valueOf(hundredths, 2).toPlainString()

fun minorInput(hundredths: Int): String = minorInput(hundredths.toLong())

/** One line of text that shrinks, down to half size, instead of wrapping a number onto two lines. */
@Composable
fun FitText(
    text: String,
    modifier: Modifier = Modifier,
    style: androidx.compose.ui.text.TextStyle = androidx.compose.material3.LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null
) {
    var scale by remember(text) { mutableFloatStateOf(1f) }
    val base = androidx.compose.material3.LocalTextStyle.current.merge(style)
    Text(
        text,
        modifier = modifier,
        style = base.copy(fontSize = base.fontSize * scale),
        color = color,
        fontWeight = fontWeight,
        maxLines = 1,
        softWrap = false,
        onTextLayout = { layout -> if (layout.hasVisualOverflow && scale > 0.5f) scale *= 0.9f }
    )
}

@Composable
fun PageHeader(title: String, subtitle: String, icon: ImageVector? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(50.dp)) {
                Box(contentAlignment = Alignment.Center) { Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
            }
            Spacer(Modifier.width(13.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        actions()
    }
}

@Composable
fun DetailHeader(title: String, subtitle: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

@Composable
fun SectionTitle(title: String, action: String? = null, onAction: (() -> Unit)? = null, icon: ImageVector? = null, description: String? = null) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(21.dp))
                Spacer(Modifier.width(8.dp))
            }
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (description != null) Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (action != null && onAction != null) TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
fun TransactionRow(item: Transaction, currency: String, accountLabel: String = item.account, onDelete: (() -> Unit)? = null, onClick: (() -> Unit)? = null) {
    val expense = item.type == TransactionType.EXPENSE
    Row(
        modifier = Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(44.dp).clip(CircleShape)
                .background(if (expense) Color(0xFFFFEAEA) else Color(0xFFE2F6EB)),
            contentAlignment = Alignment.Center
        ) {
            Text(item.category.take(1), fontWeight = FontWeight.Bold, color = if (expense) ExpenseRed else IncomeGreen)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.note.ifBlank { item.category }, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${item.category} • $accountLabel • ${LocalDate.ofEpochDay(item.epochDay).format(DateTimeFormatter.ofPattern("d MMM"))}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            money(if (expense) -item.amountMinor else item.amountMinor, currency, signed = true),
            color = if (expense) ExpenseRed else IncomeGreen,
            fontWeight = FontWeight.Bold
        )
        if (onDelete != null) {
            IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.DeleteOutline, "Delete transaction", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (onClick != null) IconButton(onClick = onClick, modifier = Modifier.size(36.dp)) { Icon(Icons.Default.Edit, "Edit transaction", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
fun ActivityRow(item: FinanceActivity, currency: String, onDelete: (() -> Unit)? = null, onClick: (() -> Unit)? = null) {
    val income = item.signedAmountMinor > 0
    val group = item.kind in setOf(FinanceActivityKind.GROUP_EXPENSE, FinanceActivityKind.GROUP_INCOME, FinanceActivityKind.GROUP_SETTLEMENT)
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(
                when {
                    group -> MaterialTheme.colorScheme.primaryContainer
                    income -> Color(0xFFE2F6EB)
                    else -> Color(0xFFFFEAEA)
                }
            ),
            contentAlignment = Alignment.Center
        ) {
            when (item.kind) {
                FinanceActivityKind.TRANSFER -> Icon(Icons.Default.SwapHoriz, null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
                FinanceActivityKind.LOAN_STARTED -> Icon(Icons.Default.AccountBalance, null, modifier = Modifier.size(23.dp), tint = MaterialTheme.colorScheme.primary)
                FinanceActivityKind.LOAN_PAYMENT -> Icon(Icons.Default.Payments, null, modifier = Modifier.size(23.dp), tint = if (income) IncomeGreen else ExpenseRed)
                FinanceActivityKind.INVESTMENT -> Icon(Icons.Default.AccountBalance, null, modifier = Modifier.size(23.dp), tint = MaterialTheme.colorScheme.primary)
                else -> Text(if (group) "G" else item.title.take(1), fontWeight = FontWeight.Bold, color = if (group) MaterialTheme.colorScheme.onPrimaryContainer else if (income) IncomeGreen else ExpenseRed)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(item.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            if (item.signedAmountMinor == 0L) "—" else money(item.signedAmountMinor, currency, signed = true),
            color = when { item.signedAmountMinor > 0 -> IncomeGreen; item.signedAmountMinor < 0 -> ExpenseRed; else -> MaterialTheme.colorScheme.onSurfaceVariant },
            fontWeight = FontWeight.Bold
        )
        if (onDelete != null) IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Default.DeleteOutline, "Delete transaction", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onClick != null) Icon(Icons.Default.ChevronRight, "Open calculation details", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun EmptyState(title: String, message: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.AutoMirrored.Filled.ReceiptLong, null, modifier = Modifier.size(46.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (action != null && onAction != null) {
            Spacer(Modifier.height(12.dp))
            Button(onClick = onAction) { Text(action) }
        }
    }
}

@Composable
fun Pill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.clip(RoundedCornerShape(24.dp)).clickable(onClick = onClick),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(24.dp)
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1
        )
    }
}

@Composable
fun AppCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))
    ) { Column(Modifier.padding(18.dp), content = content) }
}

@Composable
fun ActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Surface(
        onClick = onClick, enabled = enabled, modifier = modifier,
        shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))
    ) {
        Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(42.dp)) {
                Box(contentAlignment = Alignment.Center) { Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(22.dp)) }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun SettingsActionRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(shape = RoundedCornerShape(13.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(40.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(21.dp)) }
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (trailing != null) trailing() else Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
