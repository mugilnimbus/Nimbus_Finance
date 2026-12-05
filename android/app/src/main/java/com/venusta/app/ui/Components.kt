package com.venusta.app.ui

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
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.LocalGroceryStore
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.automirrored.filled.TrendingUp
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
import com.venusta.app.data.Transaction
import com.venusta.app.data.TransactionType

import com.venusta.app.FinanceActivity
import com.venusta.app.FinanceActivityKind
import com.venusta.app.ui.theme.ExpenseRed
import com.venusta.app.ui.theme.IncomeGreen
import com.venusta.app.ui.theme.VenustaVisuals
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Currency

internal val FloatingNavigationContentPadding: PaddingValues
    @Composable get() = PaddingValues(
        start = 18.dp,
        top = 18.dp,
        end = 18.dp,
        // Content scrolls behind the floating dock; this space lets the last item rise above it and the gesture bar.
        bottom = DockClearance + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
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
    // The icon is no longer drawn: the dock already shows where you are.
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            if (subtitle.isNotBlank()) Text(subtitle, color = VenustaVisuals.accents.muted, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

@Composable
fun DetailHeader(title: String, subtitle: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        GlassIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", Modifier.size(20.dp)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = VenustaVisuals.accents.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

@Composable
fun SectionTitle(title: String, action: String? = null, onAction: (() -> Unit)? = null, icon: ImageVector? = null, description: String? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (description != null) Text(description, style = MaterialTheme.typography.bodySmall, color = VenustaVisuals.accents.muted)
        }
        if (action != null && onAction != null) TextButton(onClick = onAction) { Text(action) }
    }
}

/** A category icon in a small glass square: what the money was for, at a glance. */
@Composable
internal fun CategoryBadge(icon: ImageVector, tint: Color = VenustaVisuals.accents.muted) {
    Box(Modifier.size(40.dp).glass(RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(20.dp), tint = tint)
    }
}

internal fun categoryIcon(category: String): ImageVector {
    val c = category.lowercase()
    return when {
        listOf("food", "restaurant", "dining", "lunch", "dinner", "cafe", "coffee").any { it in c } -> Icons.Default.Restaurant
        listOf("grocer", "supermarket").any { it in c } -> Icons.Default.LocalGroceryStore
        listOf("transport", "taxi", "fuel", "car", "train", "bus").any { it in c } -> Icons.Default.DirectionsCar
        listOf("travel", "flight", "hotel", "trip").any { it in c } -> Icons.Default.Flight
        listOf("shop", "clothes", "fashion").any { it in c } -> Icons.Default.ShoppingBag
        listOf("rent", "home", "housing").any { it in c } -> Icons.Default.Home
        listOf("bill", "utilit", "electric", "water", "internet", "phone").any { it in c } -> Icons.Default.Bolt
        listOf("health", "medical", "pharma", "doctor").any { it in c } -> Icons.Default.LocalHospital
        listOf("entertain", "movie", "music", "game", "subscription").any { it in c } -> Icons.Default.Movie
        listOf("education", "course", "book").any { it in c } -> Icons.Default.School
        listOf("salary", "income", "wage", "bonus", "freelance").any { it in c } -> Icons.Default.Payments
        listOf("gift").any { it in c } -> Icons.Default.CardGiftcard
        else -> Icons.Default.Category
    }
}

@Composable
fun TransactionRow(item: Transaction, currency: String, accountLabel: String = item.account, onDelete: (() -> Unit)? = null, onClick: (() -> Unit)? = null) {
    val expense = item.type == TransactionType.EXPENSE
    Row(
        modifier = Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CategoryBadge(categoryIcon(item.category))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.note.ifBlank { item.category }, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${item.category} · $accountLabel · ${LocalDate.ofEpochDay(item.epochDay).format(DateTimeFormatter.ofPattern("d MMM"))}",
                style = MaterialTheme.typography.bodySmall,
                color = VenustaVisuals.accents.muted
            )
        }
        Text(
            money(if (expense) -item.amountMinor else item.amountMinor, currency, signed = true),
            color = if (expense) MaterialTheme.colorScheme.onSurface else IncomeGreen,
            fontWeight = FontWeight.SemiBold
        )
        if (onDelete != null) {
            IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.DeleteOutline, "Delete transaction", tint = VenustaVisuals.accents.muted)
            }
        }
        if (onClick != null) IconButton(onClick = onClick, modifier = Modifier.size(36.dp)) { Icon(Icons.Default.Edit, "Edit transaction", tint = VenustaVisuals.accents.muted) }
    }
}

@Composable
fun ActivityRow(item: FinanceActivity, currency: String, onDelete: (() -> Unit)? = null, onClick: (() -> Unit)? = null) {
    val group = item.kind in setOf(FinanceActivityKind.GROUP_EXPENSE, FinanceActivityKind.GROUP_INCOME, FinanceActivityKind.GROUP_SETTLEMENT)
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        CategoryBadge(
            when (item.kind) {
                FinanceActivityKind.TRANSFER -> Icons.Default.SwapHoriz
                FinanceActivityKind.LOAN_STARTED -> Icons.Default.AccountBalance
                FinanceActivityKind.LOAN_PAYMENT -> Icons.Default.Payments
                FinanceActivityKind.INVESTMENT -> Icons.AutoMirrored.Filled.TrendingUp
                else -> if (group) Icons.Default.Groups else categoryIcon(item.subtitle.substringBefore(" • "))
            }
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(item.subtitle.replace(" • ", " · "), style = MaterialTheme.typography.bodySmall, color = VenustaVisuals.accents.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            when { item.signedAmountMinor != 0L -> money(item.signedAmountMinor, currency, signed = true); item.movedAmountMinor > 0 -> money(item.movedAmountMinor, currency); else -> "—" },
            color = when { item.signedAmountMinor > 0 -> IncomeGreen; item.signedAmountMinor < 0 -> MaterialTheme.colorScheme.onSurface; else -> VenustaVisuals.accents.muted },
            fontWeight = FontWeight.SemiBold
        )
        if (onDelete != null) IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Default.DeleteOutline, "Delete transaction", tint = VenustaVisuals.accents.muted)
        }
        if (onClick != null) Icon(Icons.Default.ChevronRight, "Open calculation details", tint = VenustaVisuals.accents.muted.copy(alpha = .7f))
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
    val accents = VenustaVisuals.accents
    Surface(
        modifier = modifier.clip(RoundedCornerShape(24.dp)).clickable(onClick = onClick),
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = .18f) else accents.glass,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary.copy(alpha = .45f) else accents.glassEdge),
        shape = RoundedCornerShape(24.dp)
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            color = if (selected) MaterialTheme.colorScheme.onSurface else accents.muted,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

/** A frosted card on the aurora. */
@Composable
fun AppCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.glass(RoundedCornerShape(22.dp)).padding(16.dp), content = content)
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
        shape = RoundedCornerShape(20.dp), color = VenustaVisuals.accents.glass,
        border = androidx.compose.foundation.BorderStroke(1.dp, VenustaVisuals.accents.glassEdge)
    ) {
        Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
            CategoryBadge(icon, MaterialTheme.colorScheme.primary)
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
        CategoryBadge(icon, MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (trailing != null) trailing() else Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The Venusta planet, the same image as the launcher icon. Decorative unless a description is given. */
@Composable
fun VenustaLogo(size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier, contentDescription: String? = null) {
    androidx.compose.foundation.Image(
        painter = androidx.compose.ui.res.painterResource(com.venusta.app.R.drawable.venusta_logo),
        contentDescription = contentDescription,
        modifier = modifier.size(size)
    )
}
