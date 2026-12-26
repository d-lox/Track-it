package com.trackit.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.trackit.Direction
import com.trackit.TransactionSource
import com.trackit.ui.UiState
import com.trackit.ui.UiTransaction
import com.trackit.ui.SourceFilter

@Composable
fun HomeScreen(
    state: UiState,
    onQueryChange: (String) -> Unit,
    onSourceFilterChange: (SourceFilter) -> Unit,
    onScanScreenshot: () -> Unit,
    onAddManual: () -> Unit
) {
    val filtered = state.transactions.filter {
        (state.sourceFilter == SourceFilter.ALL || it.source.name == state.sourceFilter.name) &&
        (state.query.isEmpty() || it.merchant.contains(state.query, ignoreCase = true) || it.accountHint.contains(state.query, ignoreCase = true))
    }
    val totalSpent = filtered.filter { it.direction == Direction.DEBIT }.sumOf { it.amount }
    val totalReceived = filtered.filter { it.direction == Direction.CREDIT }.sumOf { it.amount }
    val net = totalReceived - totalSpent

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Total Spent: ₹%.2f".format(totalSpent), style = MaterialTheme.typography.titleMedium)
        Text("Total Received: ₹%.2f".format(totalReceived), style = MaterialTheme.typography.titleMedium)
        Text("Net: ₹%.2f".format(net), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = state.query,
            onValueChange = onQueryChange,
            label = { Text("Search") },
            modifier = Modifier.fillMaxWidth()
        )
        Row(Modifier.padding(vertical = 8.dp)) {
            SourceFilter.values().forEach { f ->
                FilterChip(
                    selected = state.sourceFilter == f,
                    onClick = { onSourceFilterChange(f) },
                    label = { Text(f.name) }
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        if (filtered.isEmpty()) {
            Text("No transactions yet")
        } else {
            LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
                items(filtered) { t: UiTransaction ->
                    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(t.merchant, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    when (t.direction) {
                                        Direction.DEBIT -> "− ₹%.2f".format(t.amount)
                                        Direction.CREDIT -> "+ ₹%.2f".format(t.amount)
                                    },
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    java.text.SimpleDateFormat("dd MMM yyyy HH:mm", java.util.Locale.getDefault())
                                        .format(java.util.Date(t.occurredAt)),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Text(
                                when (t.source) {
                                    TransactionSource.SMS -> "SMS"
                                    TransactionSource.OCR -> "OCR"
                                    TransactionSource.MANUAL -> "MANUAL"
                                },
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
        }
        Row {
            TextButton(onClick = onScanScreenshot) { Text("Scan Screenshot") }
            TextButton(onClick = onAddManual) { Text("Add Manual") }
        }
    }
}
