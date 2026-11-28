package com.astra.vpn.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import com.astra.vpn.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray

sealed class XrayStatus {
    object Idle : XrayStatus()
    object Connecting : XrayStatus()
    object Connected : XrayStatus()
    data class Failed(val reason: String) : XrayStatus()
}

object XrayStatusHolder {
    private val _state = MutableStateFlow<XrayStatus>(XrayStatus.Idle)
    val state: StateFlow<XrayStatus> = _state
    internal fun set(v: XrayStatus) {
        _state.value = v
    }
}

/** In-app Xray engine: asks the service to run a config. */
class XrayEngine(private val context: Context) {
    val status get() = XrayStatusHolder.state

    fun permissionIntent(): Intent? = VpnService.prepare(context)

    fun start(configJson: String) {
        XrayVpnService.pendingConfig = configJson
        XrayStatusHolder.set(XrayStatus.Connecting)
        context.startForegroundService(Intent(context, XrayVpnService::class.java).setAction(XrayVpnService.ACTION_START))
    }

    fun stop() {
        try {
            context.startService(Intent(context, XrayVpnService::class.java).setAction(XrayVpnService.ACTION_STOP))
        } catch (_: Throwable) {
        }
    }
}

class XrayVpnService : VpnService() {

    private var controller: CoreController? = null
    private var tun: ParcelFileDescriptor? = null
    @Volatile private var generation = 0

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                showForeground()
                val config = pendingConfig
                val gen = ++generation
                Thread { start(config, gen) }.start()
            }
            else -> {
                generation++
                shutdown()
                if (XrayStatusHolder.state.value !is XrayStatus.Failed) XrayStatusHolder.set(XrayStatus.Idle)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun start(config: String?, gen: Int) {
        try {
            if (config.isNullOrBlank()) error("کانفیگ نامعتبر")
            shutdown()
            Libv2ray.initCoreEnv(filesDir.absolutePath, "")

            val builder = Builder()
                .setSession("Astra VPN")
                .setMtu(1500)
                .addAddress("10.10.14.1", 30)
                .addRoute("0.0.0.0", 0)
                .addDnsServer("8.8.8.8")
                .addDnsServer("1.1.1.1")
            val ipv6 = getSharedPreferences("astra_prefs", Context.MODE_PRIVATE).getBoolean("ipv6_enabled", false)
            if (ipv6) {
                builder.addAddress("fd00:14::1", 126)
                    .addRoute("::", 0)
                    .addDnsServer("2001:4860:4860::8888")
            }
            val split = SplitTunnel.activePackages(this)
            if (split.isNotEmpty()) {
                // Split tunneling: only the chosen apps use the VPN (this app stays outside).
                split.forEach { try { builder.addAllowedApplication(it) } catch (_: Exception) {} }
            } else {
                // The core's own sockets must not loop back into the tunnel.
                builder.addDisallowedApplication(packageName)
            }
            val iface = builder.establish() ?: error("مجوز VPN داده نشده")
            tun = iface

            val c = Libv2ray.newCoreController(object : CoreCallbackHandler {
                override fun startup(): Long = 0
                override fun shutdown(): Long = 0
                override fun onEmitStatus(code: Long, msg: String?): Long = 0
            })
            controller = c
            c.startLoop(config, iface.fd)
            if (gen != generation) return

            // A tunnel that is up is not proof of internet: test through the outbound.
            c.measureDelay("http://connectivitycheck.gstatic.com/generate_204")
            if (gen == generation) XrayStatusHolder.set(XrayStatus.Connected)
        } catch (e: Throwable) {
            if (gen == generation) {
                XrayStatusHolder.set(XrayStatus.Failed(e.message ?: e.javaClass.simpleName))
                shutdown()
            }
        }
    }

    private fun shutdown() {
        try {
            controller?.stopLoop()
        } catch (_: Throwable) {
        }
        controller = null
        try {
            tun?.close()
        } catch (_: Throwable) {
        }
        tun = null
    }

    override fun onRevoke() {
        generation++
        shutdown()
        XrayStatusHolder.set(XrayStatus.Idle)
        stopSelf()
    }

    override fun onDestroy() {
        generation++
        shutdown()
        if (XrayStatusHolder.state.value !is XrayStatus.Failed) XrayStatusHolder.set(XrayStatus.Idle)
        super.onDestroy()
    }

    private fun showForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Astra VPN", NotificationManager.IMPORTANCE_LOW)
        )
        val n = Notification.Builder(this, CHANNEL)
            .setContentTitle("Astra VPN")
            .setContentText("V2Ray فعال است")
            .setSmallIcon(R.drawable.ic_baseline_vpn_lock_24)
            .setOngoing(true)
            .build()
        startForeground(NOTIF_ID, n)
    }

    companion object {
        const val ACTION_START = "com.astra.vpn.xray.START"
        const val ACTION_STOP = "com.astra.vpn.xray.STOP"
        private const val CHANNEL = "astra_v2ray"
        private const val NOTIF_ID = 7
        @Volatile var pendingConfig: String? = null
    }
}
