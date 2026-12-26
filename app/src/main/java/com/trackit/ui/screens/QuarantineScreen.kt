package com.trackit.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.trackit.ui.UiQuarantine
import com.trackit.ui.UiState

@Composable
fun QuarantineScreen(
    state: UiState,
    onApprove: (String) -> Unit,
    onDismiss: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        if (state.quarantine.isEmpty()) {
            Text("Needs Review is empty")
        } else {
            LazyColumn {
                items(state.quarantine) { q: UiQuarantine ->
                    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(q.sender, style = MaterialTheme.typography.titleSmall)
                            Text(q.body, style = MaterialTheme.typography.bodyMedium)
                            Text("Reason: ${q.reason}", style = MaterialTheme.typography.bodySmall)
                            Row {
                                TextButton(onClick = { onApprove(q.id) }) { Text("Approve") }
                                TextButton(onClick = { onDismiss(q.id) }) { Text("Dismiss") }
                            }
                        }
                    }
                }
            }
        }
    }
}
