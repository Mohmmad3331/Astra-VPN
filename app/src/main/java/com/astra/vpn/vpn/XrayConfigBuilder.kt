package com.astra.vpn.vpn

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.util.Base64

/** Turns a vless/vmess/trojan/ss share link into a full Xray config with a TUN inbound. */
object XrayConfigBuilder {

    fun build(link: String): String? {
        return try {
        val outbound = buildOutbound(link.trim()) ?: return null
        JSONObject().apply {
            put("log", JSONObject().put("loglevel", "warning"))
            put(
                "inbounds", JSONArray().put(
                    JSONObject()
                        .put("tag", "tun")
                        .put("protocol", "tun")
                        .put("settings", JSONObject().put("name", "xray0").put("MTU", 1500).put("userLevel", 0))
                        .put(
                            "sniffing", JSONObject()
                                .put("enabled", true)
                                .put("destOverride", JSONArray().put("http").put("tls"))
                        )
                )
            )
            put(
                "outbounds", JSONArray()
                    .put(outbound)
                    .put(JSONObject().put("tag", "direct").put("protocol", "freedom"))
                    .put(JSONObject().put("tag", "block").put("protocol", "blackhole"))
            )
        }.toString()
    } catch (e: Exception) {
        null
    }
    }

    private fun query(l: String): Map<String, String> {
        val q = l.substringAfter('?', "").substringBefore('#')
        if (q.isEmpty()) return emptyMap()
        return q.split('&').mapNotNull {
            val k = it.substringBefore('=', "")
            if (k.isEmpty()) null else k to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
        }.toMap()
    }

    private fun buildOutbound(l: String): JSONObject? {
        val proto = l.substringBefore("://")
        return when (proto) {
            "vmess" -> vmess(l)
            "vless", "trojan" -> vlessOrTrojan(l, proto)
            "ss" -> shadowsocks(l)
            else -> null
        }
    }

    private fun vlessOrTrojan(l: String, proto: String): JSONObject? {
        val rest = l.substringAfter("://").substringBefore('#')
        val user = URLDecoder.decode(rest.substringBefore('@'), "UTF-8")
        val hostPort = rest.substringAfter('@').substringBefore('?').substringBefore('/')
        val host = hostPort.substringBeforeLast(':').trim('[', ']')
        val port = hostPort.substringAfterLast(':').toIntOrNull() ?: return null
        val q = query(l)
        val out = JSONObject().put("tag", "proxy").put("protocol", proto)
        if (proto == "vless") {
            val u = JSONObject().put("id", user).put("encryption", q["encryption"] ?: "none")
            q["flow"]?.takeIf { it.isNotEmpty() }?.let { u.put("flow", it) }
            out.put(
                "settings", JSONObject().put(
                    "vnext", JSONArray().put(
                        JSONObject().put("address", host).put("port", port).put("users", JSONArray().put(u))
                    )
                )
            )
        } else {
            out.put(
                "settings", JSONObject().put(
                    "servers", JSONArray().put(
                        JSONObject().put("address", host).put("port", port).put("password", user)
                    )
                )
            )
        }
        out.put(
            "streamSettings",
            stream(
                net = q["type"] ?: "tcp",
                security = q["security"] ?: if (proto == "trojan") "tls" else "none",
                host = q["host"], path = q["path"], sni = q["sni"] ?: q["peer"],
                fp = q["fp"], alpn = q["alpn"], headerType = q["headerType"],
                serviceName = q["serviceName"] ?: q["path"], mode = q["mode"],
                pbk = q["pbk"], sid = q["sid"], spx = q["spx"], seed = q["seed"],
                insecure = q["allowInsecure"] == "1" || q["insecure"] == "1", fallbackHost = host
            )
        )
        return out
    }

    private fun vmess(l: String): JSONObject? {
        val j = JSONObject(String(Base64.getMimeDecoder().decode(l.removePrefix("vmess://"))))
        val host = j.optString("add")
        val port = j.optString("port").toIntOrNull() ?: return null
        val user = JSONObject()
            .put("id", j.optString("id"))
            .put("alterId", j.optString("aid", "0").toIntOrNull() ?: 0)
            .put("security", j.optString("scy").ifEmpty { "auto" })
        val out = JSONObject().put("tag", "proxy").put("protocol", "vmess").put(
            "settings", JSONObject().put(
                "vnext", JSONArray().put(
                    JSONObject().put("address", host).put("port", port).put("users", JSONArray().put(user))
                )
            )
        )
        val tls = j.optString("tls")
        out.put(
            "streamSettings",
            stream(
                net = j.optString("net").ifEmpty { "tcp" },
                security = if (tls == "tls") "tls" else "none",
                host = j.optString("host").ifEmpty { null }, path = j.optString("path").ifEmpty { null },
                sni = j.optString("sni").ifEmpty { null }, fp = j.optString("fp").ifEmpty { null },
                alpn = j.optString("alpn").ifEmpty { null }, headerType = j.optString("type").ifEmpty { null },
                serviceName = j.optString("path").ifEmpty { null }, mode = null,
                pbk = null, sid = null, spx = null, seed = j.optString("path").ifEmpty { null },
                insecure = false, fallbackHost = host
            )
        )
        return out
    }

    private fun shadowsocks(l: String): JSONObject? {
        val rest = l.substringAfter("://").substringBefore('#')
        var main = rest.substringBefore('?')
        if (!main.contains('@')) main = String(Base64.getMimeDecoder().decode(main))
        val cred = main.substringBefore('@').let {
            if (it.contains(':')) URLDecoder.decode(it, "UTF-8")
            else String(Base64.getMimeDecoder().decode(it))
        }
        val method = cred.substringBefore(':')
        val password = cred.substringAfter(':')
        val hostPort = main.substringAfter('@').substringBefore('/')
        val host = hostPort.substringBeforeLast(':').trim('[', ']')
        val port = hostPort.substringAfterLast(':').toIntOrNull() ?: return null
        return JSONObject().put("tag", "proxy").put("protocol", "shadowsocks").put(
            "settings", JSONObject().put(
                "servers", JSONArray().put(
                    JSONObject().put("address", host).put("port", port).put("method", method).put("password", password)
                )
            )
        )
    }

    private fun stream(
        net: String, security: String, host: String?, path: String?, sni: String?, fp: String?,
        alpn: String?, headerType: String?, serviceName: String?, mode: String?,
        pbk: String?, sid: String?, spx: String?, seed: String?, insecure: Boolean, fallbackHost: String
    ): JSONObject {
        val network = when (net) {
            "h2" -> "http"
            "splithttp" -> "xhttp"
            else -> net
        }
        val s = JSONObject().put("network", network).put("security", security)
        when (network) {
            "tcp" -> if (headerType == "http") {
                s.put(
                    "tcpSettings", JSONObject().put(
                        "header", JSONObject().put("type", "http").put(
                            "request", JSONObject()
                                .put("path", JSONArray().put(path ?: "/"))
                                .put("headers", JSONObject().put("Host", JSONArray().put(host ?: fallbackHost)))
                        )
                    )
                )
            }
            "ws" -> s.put(
                "wsSettings",
                JSONObject().put("path", path ?: "/").apply { host?.let { put("headers", JSONObject().put("Host", it)) } }
            )
            "grpc" -> s.put(
                "grpcSettings",
                JSONObject().put("serviceName", serviceName ?: "").put("multiMode", mode == "multi")
            )
            "httpupgrade" -> s.put(
                "httpupgradeSettings",
                JSONObject().put("path", path ?: "/").apply { host?.let { put("host", it) } }
            )
            "xhttp" -> s.put(
                "xhttpSettings",
                JSONObject().put("path", path ?: "/").apply {
                    host?.let { put("host", it) }
                    mode?.let { put("mode", it) }
                }
            )
            "http" -> s.put(
                "httpSettings",
                JSONObject().put("path", path ?: "/").apply { host?.let { put("host", JSONArray().put(it)) } }
            )
            "kcp" -> s.put(
                "kcpSettings",
                JSONObject().put("header", JSONObject().put("type", headerType ?: "none")).apply {
                    seed?.let { put("seed", it) }
                }
            )
        }
        when (security) {
            "tls" -> s.put(
                "tlsSettings",
                JSONObject().put("serverName", sni ?: host ?: fallbackHost).put("allowInsecure", insecure).apply {
                    fp?.let { put("fingerprint", it) }
                    alpn?.let { a -> put("alpn", JSONArray(a.split(',').filter { it.isNotBlank() })) }
                }
            )
            "reality" -> s.put(
                "realitySettings",
                JSONObject()
                    .put("serverName", sni ?: "")
                    .put("fingerprint", fp ?: "chrome")
                    .put("publicKey", pbk ?: "")
                    .put("shortId", sid ?: "")
                    .put("spiderX", spx ?: "")
            )
        }
        return s
    }
}
