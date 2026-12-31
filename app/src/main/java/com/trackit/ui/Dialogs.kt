package com.trackit.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.trackit.data.Direction

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddManualDialog(
    onDismiss: () -> Unit,
    onSave: (amount: Double, direction: Direction, merchant: String, accountHint: String) -> Unit
) {
    var amount by remember { mutableStateOf("") }
    var merchant by remember { mutableStateOf("") }
    var account by remember { mutableStateOf("XX1234") }
    var direction by remember { mutableStateOf(Direction.DEBIT) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add transaction") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text("Amount (₹)") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = merchant,
                    onValueChange = { merchant = it },
                    label = { Text("Merchant / note") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = account,
                    onValueChange = { account = it },
                    label = { Text("Account hint") },
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = direction == Direction.DEBIT,
                        onClick = { direction = Direction.DEBIT },
                        label = { Text("Spent") }
                    )
                    FilterChip(
                        selected = direction == Direction.CREDIT,
                        onClick = { direction = Direction.CREDIT },
                        label = { Text("Received") }
                    )
                }
                error?.let { message ->
                    Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val parsed = amount.replace(",", "").trim().toDoubleOrNull()
                if (parsed == null || parsed <= 0.0) {
                    error = "Enter a valid amount"
                } else {
                    onSave(parsed, direction, merchant.trim(), account.trim())
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun OcrPreviewDialog(
    items: List<OcrPreviewItem>,
    selected: Set<Int>,
    onToggle: (Int) -> Unit,
    onUpdate: (index: Int, merchant: String, amount: Double, direction: Direction) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Screenshot import") },
        text = {
            Column {
                val dupCount = items.count { it.isDuplicate }
                val newCount = items.size - dupCount
                Text(
                    "Detected ${items.size} row(s) • ${selected.size} selected • $newCount new • $dupCount duplicate/uncertain",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onSelectAll) { Text("Select new") }
                    TextButton(onClick = onClearSelection) { Text("Clear") }
                }
                Spacer(Modifier.height(4.dp))
                LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                    itemsIndexed(items) { index, item ->
                        OcrPreviewRow(
                            index = index,
                            item = item,
                            checked = index in selected,
                            onToggle = { onToggle(index) },
                            onUpdate = onUpdate
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, enabled = selected.isNotEmpty()) { Text("Sync All") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } }
    )
}

@Composable
private fun OcrPreviewRow(
    index: Int,
    item: OcrPreviewItem,
    checked: Boolean,
    onToggle: () -> Unit,
    onUpdate: (index: Int, merchant: String, amount: Double, direction: Direction) -> Unit
) {
    var merchant by remember(item.fingerprint, item.merchant) { mutableStateOf(item.merchant) }
    var amountText by remember(item.fingerprint, item.amount) { mutableStateOf(formatAmountInput(item.amount)) }
    var direction by remember(item.fingerprint, item.direction) { mutableStateOf(item.direction) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = checked, onCheckedChange = { onToggle() })
            Column(Modifier.weight(1f)) {
                OutlinedTextField(
                    value = merchant,
                    onValueChange = {
                        merchant = it
                        val amt = amountText.replace(",", "").trim().toDoubleOrNull() ?: item.amount
                        onUpdate(index, it, amt, direction)
                    },
                    label = { Text("Merchant") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = {
                            amountText = it
                            val amt = it.replace(",", "").trim().toDoubleOrNull()
                            if (amt != null && amt > 0) onUpdate(index, merchant, amt, direction)
                        },
                        label = { Text("Amount") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    Column {
                        FilterChip(
                            selected = direction == Direction.DEBIT,
                            onClick = {
                                direction = Direction.DEBIT
                                val amt = amountText.replace(",", "").trim().toDoubleOrNull() ?: item.amount
                                onUpdate(index, merchant, amt, Direction.DEBIT)
                            },
                            label = { Text("Debit") }
                        )
                        FilterChip(
                            selected = direction == Direction.CREDIT,
                            onClick = {
                                direction = Direction.CREDIT
                                val amt = amountText.replace(",", "").trim().toDoubleOrNull() ?: item.amount
                                onUpdate(index, merchant, amt, Direction.CREDIT)
                            },
                            label = { Text("Credit") }
                        )
                    }
                }
                Text(
                    formatDate(item.occurredAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (item.isDuplicate) {
                    Text(
                        item.duplicateReason ?: "Possible duplicate",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
        }
    }
}

@Composable
fun OcrDebugDialog(
    debug: OcrDebugInfo,
    onRetry: () -> Unit,
    onCopy: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("No transactions detected") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(debug.reason, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "OCR lines: ${debug.totalLines} • Skipped failed/pending: ${debug.skippedFailed}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (debug.sampleLines.isNotEmpty()) {
                    Text("Sample OCR lines:", style = MaterialTheme.typography.labelLarge)
                    LazyColumn(modifier = Modifier.heightIn(max = 180.dp)) {
                        itemsIndexed(debug.sampleLines) { _, line ->
                            Text("• $line", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else {
                    Text("No OCR text sample available.", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { Button(onClick = onRetry) { Text("Retry") } },
        dismissButton = {
            Row {
                TextButton(onClick = onCopy) { Text("Copy debug") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}

private fun formatAmountInput(amount: Double): String {
    return if (amount % 1.0 == 0.0) amount.toLong().toString() else String.format("%.2f", amount)
}
