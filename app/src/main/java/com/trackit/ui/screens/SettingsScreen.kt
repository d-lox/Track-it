package com.trackit.ui.screens

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.trackit.FirebaseInit
import com.trackit.ui.UiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: UiState,
    smsPermissionGranted: Boolean,
    onRequestSmsPermissions: () -> Unit,
    onThemeChange: (String) -> Unit,
    onSmsAutoSyncChange: (Boolean) -> Unit,
    onAddSender: (String) -> Unit,
    onRemoveSender: (String) -> Unit,
    onRescanInbox: () -> Unit,
    onSyncNow: () -> Unit,
    onGoogleIdToken: (String) -> Unit,
    onSignOut: () -> Unit,
    onExportCsv: (Uri) -> Unit,
    onStatus: (String) -> Unit
) {
    val context = LocalContext.current
    var newSender by remember { mutableStateOf("") }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) onExportCsv(uri)
    }
    val signInLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val account = runCatching {
                GoogleSignIn.getSignedInAccountFromIntent(result.data).result
            }.getOrNull()
            val token = account?.idToken
            if (token != null) {
                onGoogleIdToken(token)
            } else {
                onStatus("Google sign-in failed: no ID token returned")
            }
        } else if (result.resultCode != Activity.RESULT_CANCELED) {
            onStatus("Google sign-in failed")
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Settings", style = MaterialTheme.typography.titleLarge)

        // ---- Cloud backup & sync ----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Cloud backup & sync", style = MaterialTheme.typography.titleSmall)
                when {
                    !state.firebaseConfigured -> {
                        Text(
                            "Offline mode. Your ledger works 100% locally. To enable optional Google backup on the Firebase Spark (free) plan, add app/google-services.json and rebuild.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    state.userEmail == null -> {
                        Text(
                            "Not signed in. Your ledger stays on this device until you sign in.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(onClick = {
                            val webClientId = FirebaseInit.webClientId(context)
                            if (webClientId == null) {
                                onStatus("Add a Web client ID in google-services.json to enable Google Sign-In")
                            } else {
                                val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                                    .requestIdToken(webClientId)
                                    .requestEmail()
                                    .build()
                                signInLauncher.launch(GoogleSignIn.getClient(context, options).signInIntent)
                            }
                        }) { Text("Sign in with Google") }
                    }
                    else -> {
                        Text("Signed in as ${state.userEmail}", style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onSyncNow, enabled = !state.syncing) {
                                Text(if (state.syncing) "Syncing…" else "Sync Now")
                            }
                            OutlinedButton(onClick = onSignOut) { Text("Sign out") }
                        }
                    }
                }
                if (state.firebaseConfigured) {
                    Text(
                        "Only structured ledger rows (amount, merchant, direction, time) are uploaded. Raw SMS and screenshots are never uploaded.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (state.statusMessage.isNotBlank()) {
                    Text(
                        state.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // ---- Bank SMS tracking ----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Bank SMS tracking", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("SMS auto-sync")
                        Text(
                            "Parse bank alerts automatically on-device",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = state.smsAutoSync, onCheckedChange = onSmsAutoSyncChange)
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(onClick = {
                        if (smsPermissionGranted) onRescanInbox() else onRequestSmsPermissions()
                    }) {
                        Text(if (smsPermissionGranted) "Inbox Rescan" else "Grant SMS access")
                    }
                    if (!smsPermissionGranted) {
                        Text(
                            "SMS permission needed",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                HorizontalDivider()
                Text("Bank sender whitelist", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Extra DLT sender IDs you trust (e.g. AD-MYBANK).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newSender,
                        onValueChange = { newSender = it },
                        label = { Text("Sender ID") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            val s = newSender.trim()
                            if (s.isNotEmpty()) {
                                onAddSender(s)
                                newSender = ""
                            }
                        },
                        enabled = newSender.isNotBlank()
                    ) { Text("Add") }
                }
                if (state.allowedSenders.isEmpty()) {
                    Text(
                        "No custom senders yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    state.allowedSenders.sorted().forEach { sender ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(sender, style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = { onRemoveSender(sender) }) { Text("Remove") }
                        }
                    }
                }
            }
        }

        // ---- Data ----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Data", style = MaterialTheme.typography.titleSmall)
                Text(
                    "${state.transactions.size} transaction(s) stored locally in Room.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(onClick = {
                    exportLauncher.launch("trackit-backup-${System.currentTimeMillis()}.csv")
                }) { Text("Export CSV backup") }
            }
        }

        // ---- Appearance ----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Appearance", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("system" to "System", "light" to "Light", "dark" to "Dark").forEach { (mode, label) ->
                        FilterChip(
                            selected = state.themeMode == mode,
                            onClick = { onThemeChange(mode) },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
