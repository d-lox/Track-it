package com.trackit

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.trackit.data.Direction
import com.trackit.ui.AddManualDialog
import com.trackit.ui.OcrDebugDialog
import com.trackit.ui.OcrPreviewDialog
import com.trackit.ui.TrackItTheme
import com.trackit.ui.TrackItViewModel
import com.trackit.ui.screens.HomeScreen
import com.trackit.ui.screens.InsightsScreen
import com.trackit.ui.screens.QuarantineScreen
import com.trackit.ui.screens.SettingsScreen

class MainActivity : ComponentActivity() {
    private val viewModel: TrackItViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        shareUriFrom(intent)?.let { uri -> viewModel.onScreenshot(uri) }
        setContent {
            TrackItAppRoot(viewModel)
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onAppResume()
    }

    @Suppress("DEPRECATION")
    private fun shareUriFrom(intent: Intent?): Uri? {
        if (intent?.action != Intent.ACTION_SEND) return null
        if (!(intent.type ?: return null).startsWith("image/")) return null
        return runCatching { intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) }.getOrNull()
    }
}

private enum class BottomTab(val route: String, val label: String, val symbol: String) {
    HOME("home", "Ledger", "₹"),
    REVIEW("review", "Review", "!"),
    INSIGHTS("insights", "Insights", "≡"),
    SETTINGS("settings", "Settings", "⚙")
}

private fun hasSmsPermissions(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackItAppRoot(viewModel: TrackItViewModel) {
    val state = viewModel.state.collectAsState().value
    val context = LocalContext.current
    val isSystemDark = isSystemInDarkTheme()
    val darkTheme = when (state.themeMode) {
        "dark" -> true
        "light" -> false
        else -> isSystemDark
    }

    var smsPermissionGranted by remember { mutableStateOf(hasSmsPermissions(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        smsPermissionGranted = hasSmsPermissions(context)
        if (smsPermissionGranted) {
            viewModel.rescanInbox()
        } else {
            viewModel.setStatusMessage("SMS permission denied. You can still add entries manually or scan screenshots.")
        }
    }
    val requestSmsPermissions: () -> Unit = {
        val perms = mutableListOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    val imageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) viewModel.onScreenshot(uri)
    }
    val pickScreenshot: () -> Unit = {
        imageLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    var lastToast by remember { mutableStateOf("") }
    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage
        if (msg.isNotBlank() && msg != lastToast) {
            lastToast = msg
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    var showAddManual by remember { mutableStateOf(false) }

    TrackItTheme(darkTheme = darkTheme) {
        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = backStackEntry?.destination?.route ?: "home"
        val reviewCount = state.quarantine.size

        Scaffold(
            bottomBar = {
                NavigationBar {
                    BottomTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                if (tab == BottomTab.REVIEW && reviewCount > 0) {
                                    BadgedBox(badge = { Badge { Text(reviewCount.toString()) } }) {
                                        Text(tab.symbol)
                                    }
                                } else {
                                    Text(tab.symbol)
                                }
                            },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        ) { padding ->
            Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                NavHost(navController = navController, startDestination = "home") {
                    composable("home") {
                        HomeScreen(
                            state = state,
                            smsPermissionGranted = smsPermissionGranted,
                            onRequestSmsPermissions = requestSmsPermissions,
                            onQueryChange = viewModel::setQuery,
                            onSourceFilterChange = viewModel::setSourceFilter,
                            onScanScreenshot = pickScreenshot,
                            onAddManual = { showAddManual = true }
                        )
                    }
                    composable("review") {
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
                        SettingsScreen(
                            state = state,
                            smsPermissionGranted = smsPermissionGranted,
                            onRequestSmsPermissions = requestSmsPermissions,
                            onThemeChange = viewModel::setTheme,
                            onSmsAutoSyncChange = viewModel::setSmsAutoSync,
                            onAddSender = viewModel::addAllowedSender,
                            onRemoveSender = viewModel::removeAllowedSender,
                            onRescanInbox = viewModel::rescanInbox,
                            onSyncNow = viewModel::syncNow,
                            onGoogleIdToken = viewModel::onGoogleIdToken,
                            onSignOut = viewModel::signOut,
                            onExportCsv = viewModel::exportCsv,
                            onStatus = viewModel::setStatusMessage
                        )
                    }
                }

                if (showAddManual) {
                    AddManualDialog(
                        onDismiss = { showAddManual = false },
                        onSave = { amount: Double, direction: Direction, merchant: String, accountHint: String ->
                            viewModel.addManualTransaction(amount, direction, merchant, accountHint)
                            showAddManual = false
                        }
                    )
                }

                if (state.ocrPreview.isNotEmpty()) {
                    OcrPreviewDialog(
                        items = state.ocrPreview,
                        selected = state.ocrSelected,
                        onToggle = viewModel::toggleOcrSelection,
                        onUpdate = viewModel::updateOcrItem,
                        onSelectAll = viewModel::selectAllOcrNonDuplicates,
                        onClearSelection = viewModel::clearOcrSelection,
                        onConfirm = viewModel::confirmOcrSelection,
                        onCancel = viewModel::cancelOcrPreview
                    )
                }

                state.ocrDebug?.let { debug ->
                    OcrDebugDialog(
                        debug = debug,
                        onRetry = viewModel::retryLastScreenshot,
                        onCopy = viewModel::copyOcrDebug,
                        onDismiss = viewModel::dismissOcrDebug
                    )
                }
            }
        }
    }
}
