package com.trackit.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.trackit.SettingsStore
import com.trackit.ui.TrackItViewModel

@Composable
fun SettingsScreen(viewModel: TrackItViewModel) {
    val context = LocalContext.current
    val app = context.applicationContext as com.trackit.TrackItApp
    val isAutoSync = SettingsStore.isSmsAutoSyncEnabled(app)
    val theme = SettingsStore.getTheme(app)
    val allowedSenders = SettingsStore.getAllowedSenders(app)
    val user = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser

    var newSender by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text("Theme: " + (if (theme == "dark") "Dark" else if (theme == "light") "Light" else "System"), style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("SMS Auto-Sync")
                    Switch(checked = isAutoSync, onCheckedChange = { enabled -> SettingsStore.setSmsAutoSyncEnabled(app, enabled) })
                }
            }
        }
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text("Sign-in: " + (user?.uid ?: "Not signed in"), style = MaterialTheme.typography.titleSmall)
                Button(onClick = { viewModel.syncNow() }) { Text("Sync Now") }
                Button(onClick = { viewModel.rescanInbox() }) { Text("Inbox Rescan") }
            }
        }
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text("Sender whitelist", style = MaterialTheme.typography.titleSmall)
                allowedSenders.forEach { s ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(s)
                        TextButton(onClick = { SettingsStore.removeAllowedSender(app, s) }) { Text("Remove") }
                    }
                }
                Row {
                    TextButton(onClick = {
                        val s = newSender.trim()
                        if (s.isNotEmpty()) {
                            SettingsStore.addAllowedSender(app, s)
                            newSender = ""
                        }
                    }) { Text("Add") }
                    TextButton(onClick = { newSender = "" }) { Text("Clear") }
                }
            }
        }
    }
}
