package com.astra.vpn.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import com.astra.vpn.ui.components.*
import com.astra.vpn.ui.theme.*

data class AppItem(val pkg: String, val label: String, val icon: ImageBitmap?)

@Composable
fun AppPickerScreen(
    apps: List<AppItem>,
    selected: Set<String>,
    loading: Boolean,
    onToggle: (String) -> Unit,
    onBack: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val shown = remember(apps, query) {
        if (query.isBlank()) apps else apps.filter { it.label.contains(query, ignoreCase = true) }
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("انتخاب برنامه‌ها", Icons.Filled.Apps) {
            IconButton(onClick = onBack) {
                GoldBadge(Icons.AutoMirrored.Filled.ArrowBack, size = 40.dp)
            }
        }
        Text(
            "فقط برنامه‌های تیک‌خورده از VPN رد می‌شوند (${selected.size} انتخاب شده). بقیه مستقیم و بدون VPN کار می‌کنند.",
            color = AstraTextSecondary,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            placeholder = { Text("جستجو") },
            shape = GlassShape,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = AstraGold,
                unfocusedBorderColor = AstraGold.copy(alpha = 0.45f),
                focusedTextColor = AstraTextPrimary,
                unfocusedTextColor = AstraTextPrimary,
                cursorColor = AstraGold,
                focusedPlaceholderColor = AstraTextSecondary,
                unfocusedPlaceholderColor = AstraTextSecondary
            )
        )
        Spacer(Modifier.height(8.dp))
        if (loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AstraGold)
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(shown, key = { it.pkg }) { app ->
                    val isOn = app.pkg in selected
                    GlassCard(
                        Modifier.fillMaxWidth(),
                        selected = isOn,
                        onClick = { onToggle(app.pkg) },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            if (app.icon != null) {
                                Image(app.icon, null, Modifier.size(40.dp))
                            } else {
                                Spacer(Modifier.size(40.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(
                                app.label,
                                color = AstraTextPrimary,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                            Checkbox(
                                checked = isOn,
                                onCheckedChange = { onToggle(app.pkg) },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = AstraGold,
                                    checkmarkColor = AstraBlack,
                                    uncheckedColor = AstraTextSecondary
                                )
                            )
                        }
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}
