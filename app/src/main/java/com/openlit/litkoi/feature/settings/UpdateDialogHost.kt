package com.openlit.litkoi.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openlit.litkoi.model.UpdateUiState
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiConfirmationDialog
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDialogScrollContent
import ui.feice.mochi.basic.MochiDialogScrollContentDefaults
import ui.feice.mochi.basic.MochiProgressBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme

@Composable
fun UpdateDialogHost(update: UpdateUiState, actions: SettingsActions) {
    when (update) {
        is UpdateUiState.Confirm -> MochiDialog(
            visible = true,
            onDismissRequest = actions::dismissUpdate,
            title = "发现新版本 ${update.info.version}",
            dismissOnOutsideTap = true,
            actions = persistentListOf(),
        ) {
            val notes = remember(update.info.notes) { notesOf(update.info.notes) }
            val notesHeight = minOf(
                MochiDialogScrollContentDefaults.MaxHeight,
                LocalConfiguration.current.screenHeightDp.dp * .45f,
            )
            Column(modifier = Modifier.fillMaxWidth()) {
                MochiDialogScrollContent(maxHeight = notesHeight) {
                    Text(
                        text = notes,
                        style = MochiTheme.textStyles.bodyLarge.copy(
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            letterSpacing = 0.sp,
                        ),
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MochiButton(
                        onClick = actions::dismissUpdate,
                        style = MochiButtonStyle.Tonal,
                        minHeight = 44.dp,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = "不再提醒",
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    MochiButton(
                        onClick = actions::startUpdateDownload,
                        style = MochiButtonStyle.Filled,
                        minHeight = 44.dp,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("下载更新")
                    }
                }
            }
        }

        is UpdateUiState.Downloading -> MochiDialog(
            visible = update.showDialog,
            onDismissRequest = actions::backgroundUpdateDownload,
            //返回键转入后台下载，进度保留在通知栏与设置里的关于页。
            dismissOnBack = true,
            title = "正在下载 ${update.info.version}",
            actions = persistentListOf(
                MochiDialogAction(
                    label = "后台下载",
                    role = MochiDialogActionRole.Default,
                    onClick = actions::backgroundUpdateDownload,
                ),
                MochiDialogAction(
                    label = "取消下载",
                    role = MochiDialogActionRole.Cancel,
                    onClick = actions::cancelUpdateDownload,
                ),
            ),
        ) {
            DownloadProgress(update)
        }

        is UpdateUiState.Downloaded -> MochiConfirmationDialog(
            visible = update.showDialog,
            onDismissRequest = actions::dismissUpdate,
            title = "下载完成",
            message = "安装包已准备好。点「安装」后交给系统安装器，覆盖安装不会丢登录态。",
            actions = persistentListOf(
                MochiDialogAction(
                    label = "稍后",
                    role = MochiDialogActionRole.Cancel,
                    onClick = actions::dismissUpdate,
                ),
                MochiDialogAction(
                    label = "安装",
                    role = MochiDialogActionRole.Primary,
                    onClick = actions::installUpdate,
                ),
            ),
        )

        is UpdateUiState.Failed -> if (update.info != null) {
            MochiConfirmationDialog(
                visible = true,
                onDismissRequest = actions::dismissUpdate,
                title = "下载失败",
                message = update.message,
                actions = persistentListOf(
                    MochiDialogAction(
                        label = "取消",
                        role = MochiDialogActionRole.Cancel,
                        onClick = actions::dismissUpdate,
                    ),
                    MochiDialogAction(
                        label = "重试",
                        role = MochiDialogActionRole.Primary,
                        onClick = actions::retryUpdateDownload,
                    ),
                ),
            )
        }

        else -> Unit
    }
}

//百分比单独一个数字不够：网速慢时它半分钟不动，用户分不清「在下」和「卡死」，所以把「已下 / 总量」也摆出来，数字一直在涨就是活着。
@Composable
private fun DownloadProgress(update: UpdateUiState.Downloading) {
    val scheme = MochiTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val percent = update.percent
        if (percent == null || update.totalBytes <= 0L) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MochiActivityIndicator(size = 18.dp)
                Text(
                    text = if (update.downloadedBytes > 0L) {
                        "正在下载…已获取 ${formatBytes(update.downloadedBytes)}"
                    } else {
                        "正在连接服务器…"
                    },
                    style = MochiTheme.textStyles.body,
                    color = scheme.onSurfaceVariant,
                )
            }
        } else {
            MochiProgressBar(progress = percent / 100f)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${formatBytes(update.downloadedBytes)} / ${formatBytes(update.totalBytes)}",
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                )
                Text(
                    text = "$percent%",
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    return if (kb < 1024.0) {
        "${kb.toInt().coerceAtLeast(1)} KB"
    } else {
        val mb = kb / 1024.0
        String.format(java.util.Locale.US, "%.1f MB", mb)
    }
}

private fun notesOf(raw: String?): String {
    val blocks = parseReleaseNoteBlocks(raw)
    if (blocks.isEmpty()) return "是否在应用内下载并安装这个版本？"
    return blocks.joinToString("\n") { it.text }
}
