package com.trackit.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.trackit.data.Direction
import com.trackit.ui.UiQuarantine
import com.trackit.ui.UiState
import com.trackit.ui.formatRupees

@Composable
fun QuarantineScreen(
    state: UiState,
    onApprove: (String) -> Unit,
    onDismiss: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Needs Review", style = MaterialTheme.typography.titleLarge)
        Text(
            "Borderline SMS alerts are held here until you approve or dismiss them. Nothing is auto-deleted.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))

        if (state.quarantine.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nothing to review", style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(items = state.quarantine, key = { it.id }) { q ->
                    QuarantineCard(q, onApprove, onDismiss)
                }
            }
        }
    }
}

@Composable
private fun QuarantineCard(
    q: UiQuarantine,
    onApprove: (String) -> Unit,
    onDismiss: (String) -> Unit
) {
    val amount = q.parsedAmount
    val direction = q.parsedDirection
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(q.sender, style = MaterialTheme.typography.titleSmall)
                Text(q.reason, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(4.dp))
            Text(q.body, style = MaterialTheme.typography.bodySmall, maxLines = 4)
            Spacer(Modifier.height(4.dp))
            if (amount != null) {
                val label = when (direction) {
                    Direction.DEBIT.name -> "Spent"
                    Direction.CREDIT.name -> "Received"
                    else -> "Amount"
                }
                Text(
                    "Detected: $label ${formatRupees(amount)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            } else {
                Text(
                    "No amount detected",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = { onDismiss(q.id) }) { Text("Dismiss") }
                if (amount != null && direction != null) {
                    Button(onClick = { onApprove(q.id) }) { Text("Approve") }
                }
            }
        }
    }
}
