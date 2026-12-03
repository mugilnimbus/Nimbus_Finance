package com.nimbus.finance.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nimbus.finance.CalculationLine
import com.nimbus.finance.CalculationTone
import com.nimbus.finance.FinanceActivity
import com.nimbus.finance.data.FinanceState
import com.nimbus.finance.explainActivity
import com.nimbus.finance.ui.theme.ExpenseRed
import com.nimbus.finance.ui.theme.IncomeGreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityDetailSheet(
    activity: FinanceActivity,
    state: FinanceState,
    onDismiss: () -> Unit,
    onEdit: (() -> Unit)?,
    onDelete: () -> Unit
) {
    val explanation = explainActivity(activity, state)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(.92f).navigationBarsPadding().padding(horizontal = 18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(48.dp)) {
                    Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.Calculate, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(explanation.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(explanation.subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(explanation.headlineLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        if (explanation.headlineAmountMinor == 0L) explanation.headlineZeroText
                        else money(explanation.headlineAmountMinor, state.currencyCode, signed = explanation.headlineShowSign),
                        color = when (explanation.headlineTone) {
                            CalculationTone.POSITIVE -> IncomeGreen
                            CalculationTone.NEGATIVE -> ExpenseRed
                            CalculationTone.ACCENT -> MaterialTheme.colorScheme.primary
                            CalculationTone.NEUTRAL -> MaterialTheme.colorScheme.onSurface
                        },
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = .55f)) {
                Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.Top) {
                    Icon(Icons.Default.Info, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(9.dp))
                    Column {
                        Text("What this means", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        Spacer(Modifier.height(3.dp))
                        Text(explanation.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                explanation.sections.forEach { section ->
                    SectionTitle(section.title, description = section.description)
                    AppCard(Modifier.fillMaxWidth()) {
                        section.lines.forEachIndexed { index, line ->
                            CalculationLineRow(line, state.currencyCode)
                            if (index != section.lines.lastIndex) HorizontalDivider(Modifier.padding(vertical = 9.dp))
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDelete, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.DeleteOutline, null); Spacer(Modifier.width(6.dp)); Text("Delete")
                }
                Button(onClick = { onEdit?.invoke() }, enabled = onEdit != null, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Edit, null); Spacer(Modifier.width(6.dp)); Text("Edit")
                }
            }
        }
    }
}

@Composable
private fun CalculationLineRow(line: CalculationLine, currency: String) {
    val color = when (line.tone) {
        CalculationTone.POSITIVE -> IncomeGreen
        CalculationTone.NEGATIVE -> ExpenseRed
        CalculationTone.ACCENT -> MaterialTheme.colorScheme.primary
        CalculationTone.NEUTRAL -> MaterialTheme.colorScheme.onSurface
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(line.label, fontWeight = FontWeight.SemiBold)
            Text(line.explanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        line.amountMinor?.let {
            Spacer(Modifier.width(12.dp))
            Text(money(it, currency, signed = line.showSign && it != 0L), color = color, fontWeight = FontWeight.Bold)
        }
    }
}
