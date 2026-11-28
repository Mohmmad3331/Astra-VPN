package com.astra.vpn

import android.content.ActivityNotFoundException
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.astra.vpn.ui.components.AstraBackdrop
import com.astra.vpn.ui.components.AstraBottomBar
import com.astra.vpn.ui.components.AstraTab
import com.astra.vpn.ui.screens.HomeScreen
import com.astra.vpn.ui.screens.ServersScreen
import com.astra.vpn.ui.screens.SettingsScreen
import com.astra.vpn.ui.theme.AstraTheme
import com.astra.vpn.vpn.ConnectionViewModel

class MainActivity : ComponentActivity() {

    private val enginePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { onEnginePermissionResult?.invoke() }

    private var onEnginePermissionResult: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AstraTheme {
                AstraNavHost(
                    onLaunchEnginePermission = { intent, onGranted ->
                        onEnginePermissionResult = onGranted
                        try {
                            enginePermissionLauncher.launch(intent)
                        } catch (e: ActivityNotFoundException) {
                            Toast.makeText(this, "درخواست مجوز VPN باز نشد", Toast.LENGTH_LONG).show()
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun AstraNavHost(
    onLaunchEnginePermission: (android.content.Intent, () -> Unit) -> Unit
) {
    val viewModel: ConnectionViewModel = viewModel()
    var currentTab by remember { mutableStateOf(AstraTab.HOME) }
    val connectionState by viewModel.connectionState.collectAsState()
    val servers by viewModel.servers.collectAsState()
    val loading by viewModel.loading.collectAsState()
    val serverLoadError by viewModel.serverLoadError.collectAsState()
    val selectedServer by viewModel.selectedServer.collectAsState()
    val autoSelect by viewModel.autoSelect.collectAsState()
    val source by viewModel.source.collectAsState()
    val ipv6Enabled by viewModel.ipv6Enabled.collectAsState()
    val selectedV2ray by viewModel.selectedV2ray.collectAsState()
    val v2rayServers by viewModel.v2rayServers.collectAsState()
    val v2rayLoading by viewModel.v2rayLoading.collectAsState()
    val v2rayProgress by viewModel.v2rayProgress.collectAsState()
    val v2rayError by viewModel.v2rayError.collectAsState()
    val attemptInfo by viewModel.attemptInfo.collectAsState()
    val savedMirror by viewModel.mirrorHost.collectAsState()
    var mirrorDraft by remember(savedMirror) { mutableStateOf(savedMirror) }
    val permissionRequest by viewModel.permissionRequest.collectAsState()

    val splitTunnelOnlySelected by viewModel.splitEnabled.collectAsState()
    val splitApps by viewModel.splitApps.collectAsState()
    val installedApps by viewModel.installedApps.collectAsState()
    val appsLoading by viewModel.appsLoading.collectAsState()
    var showAppPicker by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = showAppPicker) { showAppPicker = false }

    LaunchedEffect(permissionRequest) {
        permissionRequest?.let { intent ->
            onLaunchEnginePermission(intent) {
                viewModel.onVpnPermissionResult()
                viewModel.clearPermissionRequest()
            }
        }
    }

    AstraBackdrop {
    Scaffold(
        containerColor = androidx.compose.ui.graphics.Color.Transparent,
        bottomBar = { AstraBottomBar(currentTab, { currentTab = it }) }
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (currentTab) {
                AstraTab.HOME -> HomeScreen(
                    connectionState = connectionState,
                    selected = if (source == 1) selectedV2ray?.let {
                        com.astra.vpn.ui.screens.SelectedInfo(it.displayName, it.flagEmoji ?: "🌐", it.pingMs, "${it.protocol.uppercase()} · ${it.pingMs} ms")
                    } else selectedServer?.let {
                        com.astra.vpn.ui.screens.SelectedInfo(it.countryLong, it.flagEmoji, it.pingMs, "${it.pingMs} ms · ${"%.1f".format(it.speedMbps)} Mbps")
                    },
                    attemptInfo = attemptInfo,
                    autoSelect = autoSelect,
                    onToggle = { viewModel.toggleConnection() },
                    onPickServer = { currentTab = AstraTab.SERVERS }
                )
                AstraTab.SERVERS -> ServersScreen(
                    servers = servers,
                    selectedServer = if (source == 0) selectedServer else null,
                    selectedV2rayLink = selectedV2ray?.link,
                    onSelectV2ray = {
                        viewModel.setAutoSelect(false)
                        viewModel.selectV2ray(it)
                        currentTab = AstraTab.HOME
                    },
                    loading = loading,
                    loadError = serverLoadError,
                    autoSelect = autoSelect,
                    onAutoSelectChange = { viewModel.setAutoSelect(it) },
                    v2rayServers = v2rayServers,
                    v2rayLoading = v2rayLoading,
                    v2rayProgress = v2rayProgress,
                    v2rayError = v2rayError,
                    onRefreshV2ray = { viewModel.refreshV2ray() },
                    onRefresh = { viewModel.refreshServers() },
                    onSelect = {
                        viewModel.setAutoSelect(false)
                        viewModel.selectServer(it)
                        currentTab = AstraTab.HOME
                    }
                )
                AstraTab.SETTINGS -> if (showAppPicker) {
                    com.astra.vpn.ui.screens.AppPickerScreen(
                        apps = installedApps,
                        selected = splitApps,
                        loading = appsLoading,
                        onToggle = { viewModel.toggleSplitApp(it) },
                        onBack = { showAppPicker = false }
                    )
                } else SettingsScreen(
                    mirrorHost = mirrorDraft,
                    onMirrorHostChange = { mirrorDraft = it },
                    onApplyMirror = {
                        viewModel.setMirrorHost(mirrorDraft)
                        viewModel.refreshServers()
                        currentTab = AstraTab.SERVERS
                    },
                    splitTunnelOnlySelected = splitTunnelOnlySelected,
                    onSplitTunnelToggle = { viewModel.setSplitEnabled(it) },
                    splitAppCount = splitApps.size,
                    onManageApps = {
                        viewModel.loadInstalledApps()
                        showAppPicker = true
                    },
                    ipv6Enabled = ipv6Enabled,
                    onIpv6Change = { viewModel.setIpv6Enabled(it) },
                    onBack = { currentTab = AstraTab.HOME }
                )
            }
        }
        }
    }
}
