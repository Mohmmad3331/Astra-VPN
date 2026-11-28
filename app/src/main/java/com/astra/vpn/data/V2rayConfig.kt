package com.astra.vpn.data

import org.json.JSONObject
import java.net.URLDecoder
import java.util.Base64

/** One free V2Ray-family config (vless / vmess / trojan / ss). */
data class V2rayConfig(
    val link: String,
    val protocol: String,
    val name: String,
    val host: String,
    val port: Int,
    val pingMs: Int = -1
) {
    /** Flag emoji found in the remark, if any. */
    val flagEmoji: String?
        get() = Regex("[\\uD83C][\\uDDE6-\\uDDFF][\\uD83C][\\uDDE6-\\uDDFF]").find(name)?.value

    val displayName: String
        get() = name.replace(Regex("[\\uD83C][\\uDDE6-\\uDDFF][\\uD83C][\\uDDE6-\\uDDFF]"), "").trim()
            .ifBlank { "$host:$port" }

    val key: String get() = "$host:$port"
}

private val PROTOCOLS = setOf("vless", "vmess", "trojan", "ss")

fun parseV2rayLink(line: String): V2rayConfig? {
    val l = line.trim()
    val proto = l.substringBefore("://", "")
    if (proto !in PROTOCOLS) return null
    return try {
        if (proto == "vmess") {
            val json = JSONObject(String(Base64.getMimeDecoder().decode(l.removePrefix("vmess://"))))
            val host = json.optString("add")
            val port = json.optString("port").toIntOrNull() ?: return null
            if (host.isBlank()) return null
            V2rayConfig(l, proto, json.optString("ps"), host, port)
        } else {
            val rest = l.substringAfter("://")
            val name = URLDecoder.decode(rest.substringAfter('#', ""), "UTF-8")
            var main = rest.substringBefore('#')
            if (proto == "ss" && !main.contains('@')) {
                main = String(Base64.getMimeDecoder().decode(main.substringBefore('?')))
            }
            val hostPort = main.substringAfter('@').substringBefore('?').substringBefore('/')
            val host = hostPort.substringBeforeLast(':').trim('[', ']')
            val port = hostPort.substringAfterLast(':').toIntOrNull() ?: return null
            if (host.isBlank()) return null
            V2rayConfig(l, proto, name, host, port)
        }
    } catch (e: Exception) {
        null
    }
}
