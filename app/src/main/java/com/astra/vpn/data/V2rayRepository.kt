package com.astra.vpn.data

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Downloads public free V2Ray lists (GitHub) and keeps only the servers whose
 * port actually answers a TCP connection from this device, with measured ping.
 */
class V2rayRepository {

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val sources = listOf(
        "https://raw.githubusercontent.com/Epodonios/v2ray-configs/main/All_Configs_Sub.txt",
        "https://raw.githubusercontent.com/barry-far/V2ray-Config/main/All_Configs_Sub.txt",
        "https://raw.githubusercontent.com/ebrasha/free-v2ray-public-list/refs/heads/main/V2Ray-Config-By-EbraSha-All-Type.txt"
    )

    suspend fun fetchCandidates(): Result<List<V2rayConfig>> = withContext(Dispatchers.IO) {
        val errors = mutableListOf<String>()
        val lists = coroutineScope {
            sources.map { url ->
                async {
                    try {
                        download(url)
                    } catch (e: Exception) {
                        synchronized(errors) { errors += "${url.substringAfter("com/").substringBefore('/')}: ${e.message ?: e.javaClass.simpleName}" }
                        emptyList()
                    }
                }
            }.awaitAll()
        }
        val all = lists.flatten().mapNotNull(::parseV2rayLink).distinctBy { it.key }
        if (all.isEmpty()) Result.failure(Exception("لیست دریافت نشد. ${errors.joinToString(" | ")}"))
        else Result.success(all)
    }

    private fun download(url: String): List<String> {
        client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            var text = resp.body?.string().orEmpty()
            if (!text.contains("://")) {
                text = String(Base64.getMimeDecoder().decode(text.trim()))
            }
            return text.lineSequence().map { it.trim() }.filter { it.contains("://") }.toList()
        }
    }

    /** TCP-connect every candidate; returns only the reachable ones, fastest first. */
    suspend fun probe(
        candidates: List<V2rayConfig>,
        onProgress: (done: Int, total: Int) -> Unit
    ): List<V2rayConfig> {
        val picked = candidates.shuffled().take(MAX_PROBES)
        val pool = Executors.newFixedThreadPool(PARALLEL)
        val dispatcher = pool.asCoroutineDispatcher()
        val done = AtomicInteger(0)
        val gate = Semaphore(PARALLEL)
        try {
            val results = coroutineScope {
                picked.map { cfg ->
                    async(dispatcher) {
                        gate.withPermit {
                            val ping = tcpPing(cfg.host, cfg.port)
                            onProgress(done.incrementAndGet(), picked.size)
                            if (ping >= 0) cfg.copy(pingMs = ping) else null
                        }
                    }
                }.awaitAll()
            }
            return results.filterNotNull().sortedBy { it.pingMs }.take(MAX_SHOWN)
        } finally {
            dispatcher.close()
            pool.shutdown()
        }
    }

    /** Same live-only filter for VPN Gate relays; ping is re-measured from this device. */
    suspend fun probeVpnGate(servers: List<VpnServer>): List<VpnServer> {
        val pool = Executors.newFixedThreadPool(PARALLEL)
        val dispatcher = pool.asCoroutineDispatcher()
        try {
            return coroutineScope {
                servers.take(MAX_VPNGATE_PROBES).map { sv ->
                    async(dispatcher) {
                        val port = sv.transport?.takeIf { it.first == "tcp" }?.second ?: 443
                        val ping = tcpPing(sv.ip, port)
                        if (ping >= 0) sv.copy(pingMs = ping) else null
                    }
                }.awaitAll()
            }.filterNotNull()
        } finally {
            dispatcher.close()
            pool.shutdown()
        }
    }

    private fun tcpPing(host: String, port: Int): Int {
        return try {
            Socket().use { s ->
                val start = System.nanoTime()
                s.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
                ((System.nanoTime() - start) / 1_000_000).toInt().coerceAtLeast(1)
            }
        } catch (e: Exception) {
            -1
        }
    }

    companion object {
        const val MAX_PROBES = 700
        const val MAX_VPNGATE_PROBES = 400
        const val MAX_SHOWN = 120
        const val PARALLEL = 48
        const val CONNECT_TIMEOUT_MS = 2500
    }
}
