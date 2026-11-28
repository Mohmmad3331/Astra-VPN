package com.astra.vpn.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.astra.vpn.data.V2rayConfig
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.astra.vpn.data.VpnServer
import com.astra.vpn.ui.components.*
import com.astra.vpn.ui.theme.*

@Composable
fun ServersScreen(
    servers: List<VpnServer>,
    selectedServer: VpnServer?,
    loading: Boolean,
    loadError: String?,
    autoSelect: Boolean,
    onAutoSelectChange: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onSelect: (VpnServer) -> Unit,
    v2rayServers: List<V2rayConfig> = emptyList(),
    v2rayLoading: Boolean = false,
    v2rayProgress: String? = null,
    v2rayError: String? = null,
    onRefreshV2ray: () -> Unit = {},
    selectedV2rayLink: String? = null,
    onSelectV2ray: (V2rayConfig) -> Unit = {}
) {
    var section by rememberSaveable { mutableStateOf(0) } // 0 = VPN Gate, 1 = V2Ray
    LaunchedEffect(section) {
        if (section == 1 && v2rayServers.isEmpty() && !v2rayLoading) onRefreshV2ray()
    }
    val isV2 = section == 1

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("سرورها", Icons.Filled.Public)

        SectionSwitch(section) { section = it }
        Spacer(Modifier.height(8.dp))
        ModeSwitch(autoSelect, onAutoSelectChange)
        Spacer(Modifier.height(8.dp))
        RefreshButton(
            label = if (isV2) "بروزرسانی لیست V2Ray" else "بروزرسانی لیست VPN Gate",
            busy = if (isV2) v2rayLoading else loading,
            onClick = if (isV2) onRefreshV2ray else onRefresh
        )
        Spacer(Modifier.height(8.dp))

        if (isV2) {
            V2raySection(v2rayServers, v2rayLoading, v2rayProgress, v2rayError, onRefreshV2ray, if (autoSelect) null else selectedV2rayLink, onSelectV2ray)
        } else if (loading && servers.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AstraGold)
            }
        } else if (servers.isEmpty() && loadError != null) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(loadError, color = AstraRed, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                TextButton(onClick = onRefresh) { Text("تلاش دوباره", color = AstraGold) }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(servers, key = { it.ip }) { server ->
                    ServerRow(server, !autoSelect && server.ip == selectedServer?.ip) { onSelect(server) }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun ServerRow(server: VpnServer, isSelected: Boolean, onClick: () -> Unit) {
    GlassCard(
        Modifier.fillMaxWidth(),
        selected = isSelected,
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            FlagCircle(server.flagEmoji)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(server.countryLong, color = AstraTextPrimary, style = MaterialTheme.typography.titleMedium)
                Text(
                    "ID: ${server.hostName}",
                    color = AstraTextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1
                )
                Text(
                    "${server.pingMs} ms · ${"%.1f".format(server.speedMbps)} Mbps · ${server.numSessions} کاربر",
                    color = AstraTextSecondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            SignalBars(server.pingMs)
            Spacer(Modifier.width(10.dp))
            if (isSelected) {
                Icon(Icons.Filled.CheckCircle, null, tint = AstraGold)
            } else {
                Icon(Icons.Filled.ChevronLeft, null, tint = AstraGold.copy(alpha = 0.8f))
            }
        }
    }
}

@Composable
private fun ModeSwitch(auto: Boolean, onChange: (Boolean) -> Unit) {
    GlassCard(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(4.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ModeOption("خودکار (سریع‌ترین)", auto, Modifier.weight(1f)) { onChange(true) }
            ModeOption("دستی", !auto, Modifier.weight(1f)) { onChange(false) }
        }
    }
}

@Composable
private fun ModeOption(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
            .background(
                if (selected) androidx.compose.ui.graphics.Brush.verticalGradient(
                    listOf(AstraGold.copy(alpha = 0.35f), AstraGold.copy(alpha = 0.10f))
                ) else androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color.Transparent)
            )
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (selected) AstraGold else AstraTextSecondary,
            style = MaterialTheme.typography.labelLarge
        )
    }
}

@Composable
private fun SectionSwitch(section: Int, onChange: (Int) -> Unit) {
    GlassCard(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(4.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ModeOption("VPN Gate", section == 0, Modifier.weight(1f)) { onChange(0) }
            ModeOption("V2Ray", section == 1, Modifier.weight(1f)) { onChange(1) }
        }
    }
}

@Composable
private fun V2raySection(
    servers: List<V2rayConfig>,
    loading: Boolean,
    progress: String?,
    error: String?,
    onRefresh: () -> Unit,
    selectedLink: String?,
    onSelect: (V2rayConfig) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            GlassCard(Modifier.fillMaxWidth(), selected = true) {
                Column {
                    Text("فقط سرورهای زنده", color = AstraTextPrimary, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "هر سرور قبل از نمایش پینگ می‌شود؛ سرورهایی که جواب ندهند در لیست نمی‌آیند. روی یک سرور بزن تا با موتور V2Ray داخل خود اپ وصل شوی.",
                        color = AstraTextSecondary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
        if (loading) {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = AstraGold, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(progress ?: "…", color = AstraTextSecondary)
                }
            }
        }
        if (error != null && servers.isEmpty() && !loading) {
            item {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(error, color = AstraRed, textAlign = TextAlign.Center)
                    TextButton(onClick = onRefresh) { Text("تلاش دوباره", color = AstraGold) }
                }
            }
        }
        items(servers, key = { it.link }) { cfg -> V2rayRow(cfg, cfg.link == selectedLink) { onSelect(cfg) } }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun V2rayRow(cfg: V2rayConfig, isSelected: Boolean, onClick: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth(), selected = isSelected, onClick = onClick, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            FlagCircle(cfg.flagEmoji)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    cfg.displayName,
                    color = AstraTextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1
                )
                Text(
                    "${cfg.protocol.uppercase()} · ${cfg.host}:${cfg.port}",
                    color = AstraTextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1
                )
                Text("${cfg.pingMs} ms", color = AstraTextSecondary, style = MaterialTheme.typography.bodyMedium)
            }
            SignalBars(cfg.pingMs)
            Spacer(Modifier.width(10.dp))
            if (isSelected) Icon(Icons.Filled.CheckCircle, null, tint = AstraGold)
            else Icon(Icons.Filled.ChevronLeft, null, tint = AstraGold.copy(alpha = 0.8f))
        }
    }
}

@Composable
private fun RefreshButton(label: String, busy: Boolean, onClick: () -> Unit) {
    GlassCard(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        selected = true,
        onClick = if (busy) null else onClick,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
        contentPadding = PaddingValues(vertical = 12.dp, horizontal = 16.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(18.dp), color = AstraGold, strokeWidth = 2.dp)
            } else {
                Icon(Icons.Filled.Refresh, null, tint = AstraGold, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(
                if (busy) "در حال بروزرسانی…" else label,
                color = AstraGold,
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}
