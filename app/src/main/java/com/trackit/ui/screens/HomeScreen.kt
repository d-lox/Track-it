package com.trackit.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.trackit.R
import com.trackit.data.Direction
import com.trackit.ui.SourceFilter
import com.trackit.ui.UiState
import com.trackit.ui.UiTransaction
import com.trackit.ui.formatDate
import com.trackit.ui.formatDay
import com.trackit.ui.formatRupees

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: UiState,
    smsPermissionGranted: Boolean,
    onRequestSmsPermissions: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSourceFilterChange: (SourceFilter) -> Unit,
    onScanScreenshot: () -> Unit,
    onAddManual: () -> Unit
) {
    val filtered = remember(state.transactions, state.query, state.sourceFilter) {
        state.transactions.filter { t ->
            (state.sourceFilter == SourceFilter.ALL || t.source.name == state.sourceFilter.name) &&
                (state.query.isBlank() || t.merchant.contains(state.query.trim(), ignoreCase = true) ||
                    t.accountHint.contains(state.query.trim(), ignoreCase = true))
        }
    }
    val grouped = remember(filtered) {
        filtered.sortedByDescending { it.occurredAt }.groupBy { formatDay(it.occurredAt) }
    }
    val totalSpent = remember(filtered) { filtered.filter { it.direction == Direction.DEBIT }.sumOf { it.amount } }
    val totalReceived = remember(filtered) { filtered.filter { it.direction == Direction.CREDIT }.sumOf { it.amount } }
    val net = totalReceived - totalSpent
    var menuOpen by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.no_logo),
                    contentDescription = "TrackIt logo",
                    modifier = Modifier.size(36.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column {
                    Text("TrackIt", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Offline-first money tracker",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (!smsPermissionGranted) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("SMS auto-tracking is off", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Allow SMS access to log bank alerts automatically. Everything stays on-device.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = onRequestSmsPermissions) { Text("Allow") }
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                SummaryCard(label = "Spent", value = formatRupees(totalSpent), modifier = Modifier.weight(1f))
                SummaryCard(label = "Received", value = formatRupees(totalReceived), modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            SummaryCard(
                label = "Net",
                value = formatRupees(net),
                modifier = Modifier.fillMaxWidth(),
                highlight = net >= 0
            )
            Spacer(Modifier.height(8.dp))

            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                label = { Text("Search merchant or account") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).horizontalScroll(rememberScrollState())
            ) {
                SourceFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = state.sourceFilter == filter,
                        onClick = { onSourceFilterChange(filter) },
                        label = {
                            Text(when (filter) {
                                SourceFilter.ALL -> "All"
                                SourceFilter.SMS -> "SMS"
                                SourceFilter.OCR -> "OCR"
                                SourceFilter.MANUAL -> "Manual"
                            })
                        }
                    )
                }
            }

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "No transactions yet.\nScan a screenshot or add one manually.",
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(bottom = 88.dp)
                ) {
                    grouped.forEach { (day, dayItems) ->
                        item(key = "day_$day") {
                            Text(
                                text = day,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                            )
                        }
                        items(items = dayItems, key = { it.id }) { transaction ->
                            TransactionCard(transaction)
                        }
                    }
                }
            }
        }

        Box(modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp)) {
            FloatingActionButton(onClick = { menuOpen = true }) {
                Text("+", style = MaterialTheme.typography.headlineMedium)
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Scan screenshot (OCR)") },
                    onClick = {
                        menuOpen = false
                        onScanScreenshot()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Add manually") },
                    onClick = {
                        menuOpen = false
                        onAddManual()
                    }
                )
            }
        }
    }
}

@Composable
private fun SummaryCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    highlight: Boolean? = null
) {
    Card(modifier = modifier) {
        Column(Modifier.padding(12.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = if (highlight == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun TransactionCard(t: UiTransaction) {
    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = t.merchant,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1
                )
                Text(
                    text = "${formatDate(t.occurredAt)} • ${t.accountHint}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = (if (t.direction == Direction.DEBIT) "− " else "+ ") + formatRupees(t.amount),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (t.direction == Direction.DEBIT) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
                Text(
                    text = t.source.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
