package com.luolit.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// 版本号统一从 BuildConfig 读，避免和 build.gradle.kts 里的 versionName 不同步
private val APP_VERSION: String = "v" + com.luolit.app.BuildConfig.VERSION_NAME

private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

@Composable
fun SettingsScreen(
    state: UiState,
    vm: TaskViewModel,
    onLogin: () -> Unit,
    onScan: () -> Unit,
    widthModifier: Modifier,
) {
    val snapshot = state.snapshot
    val data = snapshot?.data
    val user = snapshot?.user
    var confirmLogout by remember { mutableStateOf(false) }
    var showSyncConfirm by remember { mutableStateOf(false) }
    val context = LocalContext.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(widthModifier.fillMaxWidth()) {
                Text("账户", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                SettingRow(
                    title = "登录状态",
                    description = if (state.phase == Phase.NeedLogin) "还没有登录教务系统" else "登录态保存在本机，过期后需要重新登录",
                ) {
                    Pill(
                        text = if (state.phase == Phase.NeedLogin) "未登录" else "已登录",
                        color = if (state.phase == Phase.NeedLogin) LocalExtraColors.current.muted else LocalExtraColors.current.success,
                    )
                }
                if (!user?.name.isNullOrBlank()) {
                    SettingRow(title = user.name, description = user.id.ifBlank { " " } ) {
                        Text("洛阳理工学院", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                SettingRow(title = "登录态存储", description = "应用私有存储，卸载即清除") {
                    Text("仅本机可读", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = onLogin) { Text(if (state.phase == Phase.NeedLogin) "登录" else "重新登录") }
                    if (state.phase != Phase.NeedLogin) {
                        OutlinedButton(
                            onClick = { confirmLogout = true },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) { Text("退出登录") }
                    }
                }
            }
        }

        item {
            Card(widthModifier.fillMaxWidth()) {
                Text("账号同步", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                SettingRow(
                    title = "同步到其他设备",
                    description = if (state.phase == Phase.NeedLogin) {
                        "登录后可生成二维码，供另一台设备扫码登录"
                    } else {
                        "生成二维码，另一台设备扫码即可直接登录，不会把当前设备顶下线"
                    },
                ) {
                    Button(
                        onClick = { showSyncConfirm = true },
                        enabled = state.phase != Phase.NeedLogin,
                    ) { Text("生成二维码") }
                }
                SettingRow(
                    title = "扫码导入",
                    description = "用摄像头扫描另一台设备上的洛lit同步码",
                ) {
                    OutlinedButton(onClick = onScan) { Text(if (state.scanning) "识别中…" else "去扫码") }
                }
                if (state.scanMessage != null) {
                    Text(
                        state.scanMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        item {
            Card(widthModifier.fillMaxWidth()) {
                Text("数据", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                SettingRow(
                    title = "上次更新",
                    description = state.lastSyncAt.takeIf { it > 0 }?.let { formatTime(it) } ?: "还没有取到数据",
                ) {
                    TextButton(onClick = { vm.refresh() }, enabled = !state.refreshing) {
                        Text(if (state.refreshing) "更新中…" else "立即刷新")
                    }
                }
                SettingRow(
                    title = "学期",
                    description = data?.term?.label?.ifBlank { "—" } ?: "—",
                ) {
                    Text(
                        if (data != null && data.currentWeek > 0) "第 ${data.currentWeek} 周" else "—",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SettingRow(
                    title = "覆盖范围",
                    description = data?.let { "${it.weeks.size} 周课表 · ${it.grades.stat.courses} 门成绩" } ?: "—",
                ) {
                    Text(
                        data?.let { "${mdSafe(it.span.start)} – ${mdSafe(it.span.end)}" } ?: "—",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SettingRow(
                    title = "自动刷新",
                    description = "打开或切回 App 时，数据超过 5 分钟会自动更新",
                ) {
                    Pill("已开启", LocalExtraColors.current.success)
                }
            }
        }

        item {
            Card(widthModifier.fillMaxWidth()) {
                Text("外观", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                SettingRow(title = "主题", description = "Dracula 深色 / Everforest 浅色，跟随系统则按系统深浅切换")

                Segmented(
                    options = ThemeId.entries.map { it.name to it.label },
                    selected = state.theme,
                    onSelect = vm::setTheme,
                )
                Spacer(Modifier.height(8.dp))
                SettingRow(title = "字号", description = "觉得字小就调大一档，整个 App 一起变")
                Segmented(
                    options = FontScale.entries.map { it.name to it.label },
                    selected = state.fontScale.name,
                    onSelect = { name -> vm.setFontScale(FontScale.of(name)) },
                )
            }
        }

        item {
            Card(widthModifier.fillMaxWidth()) {
                Text("关于", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                SettingRow(title = "Luo-lit · 洛lit", description = "洛阳理工学院教务查询 · 只读，不改动任何教务数据") {
                    Text(APP_VERSION, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                // ---- 检查更新 ----
                val update = state.updateState
                SettingRow(
                    title = "检查更新",
                    description = when (update) {
                        is UpdateState.Checking -> "正在连接 Gitee…"
                        is UpdateState.UpToDate -> "已经是最新版本"
                        is UpdateState.Available -> "发现新版本 ${update.info.version}"
                        is UpdateState.Failed -> update.message
                        else -> "从 Gitee Releases 获取最新版本"
                    },
                ) {
                    when (update) {
                        is UpdateState.Checking -> {
                            Text(
                                "检查中…",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        is UpdateState.Available -> {
                            Button(
                                onClick = { openUrl(context, update.info.apkUrl ?: update.info.pageUrl) },
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            ) { Text("下载", style = MaterialTheme.typography.labelSmall) }
                        }
                        else -> {
                            OutlinedButton(
                                onClick = { vm.checkUpdate(APP_VERSION) },
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            ) { Text("检查", style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                }

                SettingRow(title = "数据来源", description = "lljw.lit.edu.cn 官方接口")
                SettingRow(title = "技术栈", description = "Kotlin + Jetpack Compose · 无第三方 SDK")
            }
        }
    }

    if (showSyncConfirm) {
        SyncConfirmDialog(
            onConfirm = {
                showSyncConfirm = false
                vm.requestSyncQr()
            },
            onDismiss = { showSyncConfirm = false },
        )
    }

    if (state.syncPayload != null) {
        SyncQrDialog(payload = state.syncPayload!!, onDismiss = { vm.dismissSyncQr() })
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("退出登录？") },
            text = { Text("会删除应用内保存的登录态，下次使用需要重新登录。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLogout = false
                    vm.logout()
                }) { Text("退出登录", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun Segmented(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(LocalExtraColors.current.cardAlt)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEach { (value, label) ->
            val isSelected = selected == value
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isSelected) MaterialTheme.colorScheme.surface else androidx.compose.ui.graphics.Color.Transparent)
                    .then(
                        if (isSelected) {
                            Modifier.border(1.dp, LocalExtraColors.current.hairline, RoundedCornerShape(10.dp))
                        } else {
                            Modifier
                        },
                    )
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                TextButton(
                    onClick = { onSelect(value) },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun formatTime(millis: Long): String =
    TIME_FMT.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

/** 用系统浏览器/下载器打开链接。APK 由用户手动确认安装，不申请安装权限。 */
private fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
    }
}

private fun mdSafe(iso: String): String =
    runCatching { java.time.LocalDate.parse(iso).mdLabel() }.getOrDefault("—")

@Composable
private fun SpacerUnit() {
    Spacer(Modifier.size(0.dp))
}
