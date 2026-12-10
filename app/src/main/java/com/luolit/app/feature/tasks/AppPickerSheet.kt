package com.luolit.app.feature.tasks

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.theme.MochiTheme
import androidx.compose.ui.platform.LocalContext

/**
 * 从已安装的应用里挑一个作为跳转目标。
 *
 * 手输包名是最容易输错的一步（`com.android.settings` 少个字母就点不开），
 * 所以这里直接列桌面图标级别的应用。
 *
 * **Android 11+ 需要 Manifest 里的 `<queries>`**：没有它 `queryIntentActivities`
 * 只看得见自己，列表会是空的。
 */
@Composable
internal fun AppPickerSheet(
    onDismiss: () -> Unit,
    onPick: (label: String, packageName: String) -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Large))
    LaunchedEffect(Unit) { sheetState.show() }
    var query by remember { mutableStateOf("") }

    val apps = remember {
        runCatching {
            @Suppress("DEPRECATION")
            val resolved = context.packageManager.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                0,
            )
            resolved.mapNotNull { it.activityInfo }
                .filter { it.packageName != context.packageName }
                .distinctBy { it.packageName }
                .map { info ->
                    AppEntry(
                        label = runCatching { info.loadLabel(context.packageManager).toString() }
                            .getOrDefault(info.packageName),
                        packageName = info.packageName,
                    )
                }
                .sortedBy { it.label.lowercase() }
        }.getOrDefault(emptyList())
    }
    val visible = remember(apps, query) {
        val keyword = query.trim()
        if (keyword.isEmpty()) apps else apps.filter {
            it.label.contains(keyword, ignoreCase = true) ||
                it.packageName.contains(keyword, ignoreCase = true)
        }
    }

    MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetHeader(
            title = "选择应用",
            actions = {
                MochiButton(
                    onClick = onDismiss,
                    style = MochiButtonStyle.Text,
                    minHeight = 36.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text("取消")
                }
            },
        )
        MochiSheetContent(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MochiListSection {
                MochiListTextFieldRow(
                    value = query,
                    onValueChange = { query = it },
                    label = "搜索",
                    placeholder = "应用名或包名",
                )
            }
            if (visible.isEmpty()) {
                Text(
                    text = if (apps.isEmpty()) "没有读取到可启动的应用。" else "没有匹配的应用。",
                    style = MochiTheme.textStyles.footnote,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                MochiListSection {
                    visible.forEach { app ->
                        MochiListRow(
                            title = app.label,
                            subtitle = app.packageName,
                            chevron = true,
                            onClick = {
                                onPick(app.label, app.packageName)
                                onDismiss()
                            },
                        )
                    }
                }
            }
        }
    }
}

private data class AppEntry(val label: String, val packageName: String)
