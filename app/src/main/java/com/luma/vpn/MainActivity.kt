package com.luma.vpn

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.content.ContextCompat
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.luma.vpn.data.AppState
import com.luma.vpn.ui.AddSheet
import com.luma.vpn.ui.AppRoutingScreen
import com.luma.vpn.ui.LumaTheme
import com.luma.vpn.ui.MainScreen
import com.luma.vpn.ui.MainViewModel
import com.luma.vpn.ui.ProfilesScreen
import com.luma.vpn.util.readClipboardText
import com.luma.vpn.vpn.VpnController
import com.luma.vpn.vpn.VpnState

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            LumaTheme(state.theme) {
                LumaRoot(viewModel, state)
            }
        }
    }
}

@Composable
private fun LumaRoot(viewModel: MainViewModel, state: AppState) {
    val palette = LumaTheme.colors
    val context = LocalContext.current
    val vpnState by viewModel.vpnState.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showProfiles by rememberSaveable { mutableStateOf(false) }
    var showRouting by rememberSaveable { mutableStateOf(false) }
    var showAddSheet by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = message,
                withDismissAction = true,
                duration = SnackbarDuration.Short,
            )
        }
    }

    // Event: app returned to foreground.
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        viewModel.onAppForeground()
    }

    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result.contents
        if (!contents.isNullOrBlank()) {
            viewModel.importText(contents)
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            scanLauncher.launch(qrScanOptions())
        } else {
            viewModel.emitMessage("Нужно разрешение камеры для сканирования QR-кода")
        }
    }

    val launchScan: () -> Unit = {
        showAddSheet = false
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            scanLauncher.launch(qrScanOptions())
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val vpnConsentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            VpnController.start(context)
        } else {
            viewModel.emitMessage("Без разрешения Android VPN подключение невозможно")
        }
    }

    val onConnectClick: () -> Unit = {
        when (vpnState) {
            is VpnState.Connected -> VpnController.stop(context)
            is VpnState.Starting, is VpnState.Stopping -> Unit
            else -> {
                val profile = state.profile(state.selectedProfileId)
                if (profile == null) {
                    viewModel.emitMessage("Сначала добавьте профиль или подписку")
                } else {
                    val consent: Intent? = VpnService.prepare(context)
                    if (consent != null) vpnConsentLauncher.launch(consent)
                    else VpnController.start(context)
                }
            }
        }
    }

    BackHandler(enabled = showProfiles || showRouting) {
        if (showRouting) showRouting = false else showProfiles = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        if (showRouting) {
            AppRoutingScreen(
                state = state,
                onBack = { showRouting = false },
                onModeChange = { viewModel.setAppRouting(it, state.appRoutingPackages) },
                onPackagesChange = { viewModel.setAppRouting(state.appRoutingMode, it) },
            )
        } else if (showProfiles) {
            ProfilesScreen(
                state = state,
                refreshingSubs = refreshing,
                onBack = { showProfiles = false },
                onAddClick = {
                    showProfiles = false
                    showAddSheet = true
                },
                onSelectProfile = { id -> viewModel.selectProfile(id) { showProfiles = false } },
                onDeleteProfile = { id -> viewModel.deleteProfile(id) },
                onRefreshSubscription = { id -> viewModel.refreshSubscription(id) },
                onDeleteSubscription = { id -> viewModel.deleteSubscription(id) },
            )
        } else {
            MainScreen(
                state = state,
                vpnState = vpnState,
                busy = busy,
                refreshingSubs = refreshing,
                onConnectClick = onConnectClick,
                onThemeChange = { viewModel.setTheme(it) },
                onOpenProfiles = { showProfiles = true },
                onOpenRouting = { showRouting = true },
                onRefreshSelected = { viewModel.refreshSelected() },
                onQrClick = launchScan,
                onClipboardClick = {
                    val clip = readClipboardText(context)
                    if (clip.isNullOrBlank()) viewModel.emitMessage("Буфер обмена пуст")
                    else viewModel.importText(clip)
                },
                onManualAdd = { showAddSheet = true },
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
        )

        if (showAddSheet) {
            AddSheet(
                viewModel = viewModel,
                onDismiss = { showAddSheet = false },
                onScan = launchScan,
            )
        }
    }
}

private fun qrScanOptions(): ScanOptions = ScanOptions()
    .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
    .setPrompt("Наведите камеру на QR-код подписки или профиля")
    .setBeepEnabled(false)
    .setOrientationLocked(false)
    .setBarcodeImageEnabled(false)
