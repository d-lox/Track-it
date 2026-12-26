package com.trackit

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.trackit.ui.TrackItTheme
import com.trackit.ui.TrackItViewModel
import com.trackit.ui.screens.HomeScreen
import com.trackit.ui.screens.QuarantineScreen
import com.trackit.ui.screens.InsightsScreen
import com.trackit.ui.screens.SettingsScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val viewModel: TrackItViewModel = viewModel()
            TrackItAppRoot(viewModel)
        }
    }
}

@Composable
fun TrackItAppRoot(viewModel: TrackItViewModel) {
    val state = viewModel.state.collectAsState().value
    val navController = rememberNavController()
    val context = LocalContext.current
    var showAddManual by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    val imageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val bitmap = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it)
            }
            if (bitmap != null) viewModel.onScreenshot(bitmap)
        }
    }

    LaunchedEffect(Unit) {
        val perms = mutableListOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val toRequest = perms.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
        if (toRequest.isNotEmpty()) {
            permissionLauncher.launch(toRequest.toTypedArray())
        }
    }

    TrackItTheme(darkTheme = state.darkTheme) {
        OcrPreviewDialog(viewModel)
        NavHost(navController = navController, startDestination = "home") {
            composable("home") {
                HomeScreen(
                    state = state,
                    onQueryChange = viewModel::setQuery,
                    onSourceFilterChange = viewModel::setSourceFilter,
                    onScanScreenshot = { imageLauncher.launch("image/*") },
                    onAddManual = { showAddManual = true }
                )
            }
            composable("quarantine") {
                QuarantineScreen(
                    state = state,
                    onApprove = viewModel::approveQuarantine,
                    onDismiss = viewModel::dismissQuarantine
                )
            }
            composable("insights") {
                InsightsScreen(state)
            }
            composable("settings") {
                SettingsScreen(viewModel)
            }
        }
        if (showAddManual) {
            AddManualDialog(viewModel) { showAddManual = false }
        }
    }
}

@Composable
fun AddManualDialog(viewModel: TrackItViewModel, onDismiss: () -> Unit) {
    var amount by remember { mutableStateOf("") }
    var merchant by remember { mutableStateOf("") }
    var account by remember { mutableStateOf("XX1234") }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            val a = amount.toDoubleOrNull()
            if (a != null) {
                viewModel.addManualTransaction(a, com.trackit.Direction.CREDIT, merchant, System.currentTimeMillis(), account)
                onDismiss()
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("Add Manual Transaction") },
        text = {
            Column {
                OutlinedTextField(value = amount, onValueChange = { amount = it }, label = { Text("Amount") })
                OutlinedTextField(value = merchant, onValueChange = { merchant = it }, label = { Text("Merchant") })
                OutlinedTextField(value = account, onValueChange = { account = it }, label = { Text("Account hint") })
            }
        }
    )
}

@Composable
fun OcrPreviewDialog(viewModel: TrackItViewModel) {
    val state = viewModel.state.collectAsState().value
    if (state.ocrPreview.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { viewModel.cancelOcrPreview() },
            confirmButton = {
                Button(onClick = { viewModel.confirmOcrSelection() }) { Text("Save selected") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelOcrPreview() }) { Text("Cancel") }
            },
            title = { Text("OCR preview") },
            text = {
                Column {
                    state.ocrPreview.forEachIndexed { index, row ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = index in state.ocrSelected,
                                onCheckedChange = { checked -> viewModel.toggleOcrSelection(index) }
                            )
                            Text("${row.merchant} — ₹%.2f".format(row.amount))
                        }
                    }
                }
            }
        )
    }
}
