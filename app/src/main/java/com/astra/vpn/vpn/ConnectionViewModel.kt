package com.astra.vpn.vpn

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.astra.vpn.data.VpnGateRepository
import com.astra.vpn.data.VpnServer
import kittoku.osc.AstraStatus
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class ConnectionViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = VpnGateRepository()
    private val prefs = application.getSharedPreferences("astra_prefs", android.content.Context.MODE_PRIVATE)

    // Mirror host used when www.vpngate.net is filtered. Defaults to a
    // node mirror that was reachable; rotates over time, so it's editable.
    private val _mirrorHost = MutableStateFlow(
        prefs.getString("mirror_host", DEFAULT_MIRROR) ?: DEFAULT_MIRROR
    )
    val mirrorHost: StateFlow<String> = _mirrorHost

    fun setMirrorHost(value: String) {
        _mirrorHost.value = value
        prefs.edit().putString("mirror_host", value).apply()
    }

    private val engine = SstpEngine(application.applicationContext)
    private val xray = XrayEngine(application.applicationContext)

    /** 0 = VPN Gate (SSTP), 1 = V2Ray (Xray). Set by whichever list the user last picked from. */
    private val _source = MutableStateFlow(0)
    val source: StateFlow<Int> = _source

    private val _selectedV2ray = MutableStateFlow<com.astra.vpn.data.V2rayConfig?>(null)
    val selectedV2ray: StateFlow<com.astra.vpn.data.V2rayConfig?> = _selectedV2ray

    fun selectV2ray(cfg: com.astra.vpn.data.V2rayConfig) {
        _selectedV2ray.value = cfg
        _source.value = 1
    }

    private val _permissionRequest = MutableStateFlow<Intent?>(null)
    val permissionRequest: StateFlow<Intent?> = _permissionRequest

    fun clearPermissionRequest() {
        _permissionRequest.value = null
    }

    /** Called after the system VPN consent dialog closes. */
    fun onVpnPermissionResult() {
        if (engine.permissionIntent() == null) {
            toggleConnection()
        } else {
            _connectionState.value = ConnectionState.Error("مجوز VPN داده نشد.")
        }
    }

    private val _servers = MutableStateFlow<List<VpnServer>>(emptyList())
    val servers: StateFlow<List<VpnServer>> = _servers

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connectionState: StateFlow<ConnectionState> = _connectionState

    private val v2rayRepo = com.astra.vpn.data.V2rayRepository()
    private val _v2rayServers = MutableStateFlow<List<com.astra.vpn.data.V2rayConfig>>(emptyList())
    val v2rayServers: StateFlow<List<com.astra.vpn.data.V2rayConfig>> = _v2rayServers
    private val _v2rayLoading = MutableStateFlow(false)
    val v2rayLoading: StateFlow<Boolean> = _v2rayLoading
    private val _v2rayProgress = MutableStateFlow<String?>(null)
    val v2rayProgress: StateFlow<String?> = _v2rayProgress
    private val _v2rayError = MutableStateFlow<String?>(null)
    val v2rayError: StateFlow<String?> = _v2rayError

    /** Download the public lists, ping every candidate, keep only the live ones. */
    fun refreshV2ray() {
        if (_v2rayLoading.value) return
        viewModelScope.launch {
            _v2rayLoading.value = true
            _v2rayError.value = null
            _v2rayProgress.value = "در حال دریافت لیست…"
            v2rayRepo.fetchCandidates().onSuccess { candidates ->
                var lastShown = 0
                val live = v2rayRepo.probe(candidates) { done, total ->
                    if (done - lastShown >= 10 || done == total) {
                        lastShown = done
                        _v2rayProgress.value = "بررسی پینگ: $done از $total"
                    }
                }
                _v2rayServers.value = live
                if (live.isEmpty()) _v2rayError.value = "هیچ سروری جواب پینگ نداد. دوباره امتحان کن."
            }.onFailure {
                _v2rayError.value = it.message ?: "خطا در دریافت لیست"
            }
            _v2rayProgress.value = null
            _v2rayLoading.value = false
        }
    }

    private val _ipv6Enabled = MutableStateFlow(prefs.getBoolean("ipv6_enabled", false))
    val ipv6Enabled: StateFlow<Boolean> = _ipv6Enabled

    /** Applies from the next connection. */
    fun setIpv6Enabled(value: Boolean) {
        _ipv6Enabled.value = value
        prefs.edit().putBoolean("ipv6_enabled", value).apply()
    }

    private val appCtx = application.applicationContext
    private val _splitEnabled = MutableStateFlow(SplitTunnel.isEnabled(appCtx))
    val splitEnabled: StateFlow<Boolean> = _splitEnabled
    private val _splitApps = MutableStateFlow(SplitTunnel.apps(appCtx))
    val splitApps: StateFlow<Set<String>> = _splitApps
    private val _installedApps = MutableStateFlow<List<com.astra.vpn.ui.screens.AppItem>>(emptyList())
    val installedApps: StateFlow<List<com.astra.vpn.ui.screens.AppItem>> = _installedApps
    private val _appsLoading = MutableStateFlow(false)
    val appsLoading: StateFlow<Boolean> = _appsLoading

    fun setSplitEnabled(v: Boolean) {
        _splitEnabled.value = v
        SplitTunnel.setEnabled(appCtx, v)
    }

    fun toggleSplitApp(pkg: String) {
        val next = _splitApps.value.let { if (pkg in it) it - pkg else it + pkg }
        _splitApps.value = next
        SplitTunnel.setApps(appCtx, next)
    }

    fun loadInstalledApps() {
        if (_installedApps.value.isNotEmpty() || _appsLoading.value) return
        viewModelScope.launch {
            _appsLoading.value = true
            _installedApps.value = withContext(Dispatchers.IO) {
                val pm = appCtx.packageManager
                val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                pm.queryIntentActivities(launcher, 0)
                    .filter { it.activityInfo.packageName != appCtx.packageName }
                    .distinctBy { it.activityInfo.packageName }
                    .map {
                        com.astra.vpn.ui.screens.AppItem(
                            it.activityInfo.packageName,
                            it.loadLabel(pm).toString(),
                            try {
                                it.loadIcon(pm).toBitmap(96, 96).asImageBitmap()
                            } catch (e: Throwable) {
                                null
                            }
                        )
                    }
                    .sortedBy { it.label.lowercase() }
            }
            _appsLoading.value = false
        }
    }

    private val _autoSelect = MutableStateFlow(prefs.getBoolean("auto_select", true))
    val autoSelect: StateFlow<Boolean> = _autoSelect

    fun setAutoSelect(value: Boolean) {
        _autoSelect.value = value
        prefs.edit().putBoolean("auto_select", value).apply()
    }

    private val _selectedServer = MutableStateFlow<VpnServer?>(null)
    val selectedServer: StateFlow<VpnServer?> = _selectedServer

    private val _serverLoadError = MutableStateFlow<String?>(null)
    val serverLoadError: StateFlow<String?> = _serverLoadError

    init {
        refreshServers()
    }

    fun refreshServers() {
        viewModelScope.launch {
            _loading.value = true
            _serverLoadError.value = null
            repo.fetchServers(_mirrorHost.value).onSuccess { fetched ->
                // Keep only relays whose port answers from this device.
                val list = v2rayRepo.probeVpnGate(fetched)
                    .sortedWith(compareBy({ it.filterResistanceRank }, { it.pingMs }))
                _servers.value = list
                if (_selectedServer.value == null) {
                    _selectedServer.value = list.firstOrNull()
                }
                if (list.isEmpty()) {
                    _serverLoadError.value = "هیچ سروری جواب پینگ نداد. دوباره تلاش کن یا آدرس آینه را عوض کن."
                }
            }.onFailure {
                _serverLoadError.value = "دریافت لیست سرورها ناموفق بود: ${it.message ?: it::class.simpleName}"
            }
            _loading.value = false
        }
    }

    fun selectServer(server: VpnServer) {
        _selectedServer.value = server
        _source.value = 0
    }

    private var connectJob: Job? = null

    private val _attemptInfo = MutableStateFlow<String?>(null)
    val attemptInfo: StateFlow<String?> = _attemptInfo

    fun toggleConnection() {
        val state = _connectionState.value
        if (state is ConnectionState.Connected || state is ConnectionState.Connecting || connectJob?.isActive == true) {
            connectJob?.cancel()
            connectJob = null
            _attemptInfo.value = null
            engine.stop()
            xray.stop()
            _connectionState.value = ConnectionState.Disconnected
            return
        }
        val v2 = _source.value == 1
        if (!v2 && _selectedServer.value == null) return
        if (v2 && _selectedV2ray.value == null && _v2rayServers.value.isEmpty()) return

        engine.permissionIntent()?.let {
            _permissionRequest.value = it
            return
        }

        connectJob = viewModelScope.launch {
            if (v2) connectV2ray() else connectVpnGate()
        }
    }

    private suspend fun connectVpnGate() {
        xray.stop()
            _connectionState.value = ConnectionState.Connecting
            val picked = _selectedServer.value!!
            val candidates = if (_autoSelect.value) {
                // Auto: current pick first, then the fastest TCP (SSTP-capable) relays, at most MAX_ATTEMPTS.
                val others = _servers.value
                    .filter { it.ip != picked.ip && it.pingMs < 500 && it.transport?.first == "tcp" }
                    .sortedWith(compareBy({ it.filterResistanceRank }, { -it.speedBps }))
                (listOf(picked) + others).take(MAX_ATTEMPTS)
            } else {
                // Manual: only the server the user picked.
                listOf(picked)
            }

            for ((i, server) in candidates.withIndex()) {
                _selectedServer.value = server
                val port = server.transport?.takeIf { it.first == "tcp" }?.second ?: 443
                _attemptInfo.value = if (candidates.size > 1) "تلاش ${i + 1} از ${candidates.size} · ${server.countryLong}" else server.countryLong
                val ok = try {
                    engine.start(server.ip, port)
                    awaitConnected()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    false
                }
                var working = ok
                if (ok && SplitTunnel.activePackages(appCtx).isEmpty()) {
                    // (With split tunneling this app is outside the tunnel, so the check would be meaningless.)
                    _attemptInfo.value = "بررسی اینترنت · ${server.countryLong}"
                    working = internetWorks()
                }
                if (working) {
                    _attemptInfo.value = null
                    _connectionState.value = ConnectionState.Connected(
                        server.countryLong.ifBlank { server.hostName }, server.flagEmoji, System.currentTimeMillis()
                    )
                    watchConnection(server)
                    return
                }
                engine.stop()
                delay(1500)
            }
            _attemptInfo.value = null
            _connectionState.value = ConnectionState.Error(
                if (candidates.size > 1) "هیچ‌کدام از ${candidates.size} سرور اینترنت نداشتند. دوباره امتحان کن یا لیست را بروزرسانی کن." else "این سرور وصل نشد یا اینترنت نداشت. سرور دیگری انتخاب کن."
            )
    }

    private suspend fun connectV2ray() {
        engine.stop()
        _connectionState.value = ConnectionState.Connecting
        val picked = _selectedV2ray.value
        val candidates = if (_autoSelect.value) {
            (listOfNotNull(picked) + _v2rayServers.value.filter { it.key != picked?.key }).take(MAX_ATTEMPTS)
        } else {
            listOfNotNull(picked)
        }
        if (candidates.isEmpty()) {
            _connectionState.value = ConnectionState.Error("اول یک سرور V2Ray انتخاب کن.")
            return
        }
        for ((i, cfg) in candidates.withIndex()) {
            _selectedV2ray.value = cfg
            _attemptInfo.value = if (candidates.size > 1) "تلاش ${i + 1} از ${candidates.size} · ${cfg.displayName}" else cfg.displayName
            val json = XrayConfigBuilder.build(cfg.link)
            var ok = false
            if (json != null) {
                ok = try {
                    xray.start(json)
                    awaitXray()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    false
                }
            }
            if (ok) {
                _attemptInfo.value = null
                _connectionState.value = ConnectionState.Connected(
                    cfg.displayName, cfg.flagEmoji ?: "🌐", System.currentTimeMillis()
                )
                viewModelScope.launch {
                    val st = xray.status.first { it is XrayStatus.Failed || it is XrayStatus.Idle }
                    if (_connectionState.value is ConnectionState.Connected) {
                        _connectionState.value = if (st is XrayStatus.Failed)
                            ConnectionState.Error("اتصال قطع شد (${st.reason})")
                        else ConnectionState.Disconnected
                    }
                }
                return
            }
            xray.stop()
            delay(1500)
        }
        _attemptInfo.value = null
        _connectionState.value = ConnectionState.Error(
            if (candidates.size > 1) "هیچ‌کدام از ${candidates.size} سرور V2Ray کار نکردند. لیست را بروزرسانی کن و دوباره امتحان کن."
            else "این سرور V2Ray وصل نشد. سرور دیگری انتخاب کن."
        )
    }

    private suspend fun awaitXray(): Boolean {
        var waitedMs = 0L
        while (waitedMs < 30_000L) {
            when (xray.status.value) {
                is XrayStatus.Connected -> return true
                is XrayStatus.Failed -> return false
                else -> {}
            }
            delay(300)
            waitedMs += 300
        }
        return false
    }

    /** A relay can accept the tunnel yet pass no traffic; confirm real internet through it. */
    private suspend fun internetWorks(): Boolean = withContext(Dispatchers.IO) {
        val client = OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()
        listOf(
            "http://connectivitycheck.gstatic.com/generate_204",
            "http://cp.cloudflare.com/generate_204"
        ).any { url ->
            try {
                client.newCall(Request.Builder().url(url).build()).execute().use { it.code == 204 }
            } catch (e: Exception) {
                false
            }
        }
    }

    private suspend fun awaitConnected(): Boolean {
        var waitedMs = 0L
        while (waitedMs < ATTEMPT_TIMEOUT_MS) {
            when (engine.status.value) {
                is AstraStatus.Connected -> return true
                is AstraStatus.Failed -> return false
                else -> {}
            }
            delay(300)
            waitedMs += 300
        }
        return false
    }

    /** After success, reflect later drops (server closed, network lost) in the UI. */
    private fun watchConnection(server: VpnServer) {
        viewModelScope.launch {
            val st = engine.status.first { it is AstraStatus.Failed || it is AstraStatus.Idle }
            if (_connectionState.value is ConnectionState.Connected) {
                _connectionState.value = if (st is AstraStatus.Failed)
                    ConnectionState.Error("اتصال قطع شد (${st.reason})")
                else ConnectionState.Disconnected
            }
        }
    }

    companion object {
        const val MAX_ATTEMPTS = 6
        const val ATTEMPT_TIMEOUT_MS = 25_000L
        const val DEFAULT_MIRROR = "http://v-dot-pn-ams2.opengw.net:34637"
    }
}
