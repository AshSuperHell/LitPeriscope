package com.luolit.app.feature.settings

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
import com.luolit.app.model.UpdateUiState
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

/**
 * 应用内更新流程：确认 → 下载（连接 / 进度）→ 安装。
 *
 * 为什么不再跳浏览器：GitHub 的 APK 直链在手机浏览器里经常被下成 `.bin`，
 * 用户还得去文件管理器改名；有的浏览器干脆不给「打开」按钮。应用内下载到
 * `cacheDir/updates` 再交给系统安装器，路径唯一、也不需要用户找文件。
 *
 * 弹层挂在外壳层（与 `DavConflictHost` 同级），自动检查更新只发 toast，
 * 手动检查或点「关于」里那一行才走到这里。
 *
 * ## 下载中必须有看得见的东西
 *
 * 之前这一档只有一行「已完成 xx%，请稍候」，弱网时数字几秒不动，用户无法判断
 * 是卡住还是在跑；而且 Mochi 的对话框是「先 onClick、再 onDismissRequest」，
 * 点「下载」后紧跟着的 dismiss 会把状态冲回 Idle，弹层一闪就没 —— 那才是
 * 「点了下载连进度条都没有」的真正原因。现在 dismiss 按状态分开处理（见
 * `UpdateController.dismiss`），并且连接阶段与下载阶段各有明确文案。
 */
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
                // 两个按钮采用实心主色 vs 柔和浅底，拉开明确视觉与颜色区分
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

        // 用 visible 而不是把弹层从组合里摘掉：摘掉就没有收起动画，弹层会硬消失。
        // showDialog = false（点过「后台下载」）时让它自己播完收起动画。
        is UpdateUiState.Downloading -> MochiDialog(
            visible = update.showDialog,
            onDismissRequest = actions::backgroundUpdateDownload,
            // 返回键平滑转入后台下载（进度保留在通知栏与「设置 → 关于」），不再硬锁住用户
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

        // 只有下载失败才弹：检查更新的失败留在设置页那一行的副标题里，
        // 不该在任何页面突然弹一个框出来。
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

/**
 * 连接阶段转圈、拿到长度后换成进度条 + 字节数。
 *
 * 百分比单独一个数字不够：网速慢时它半分钟不动，用户分不清「在下」和「卡死」，
 * 所以把「已下 / 总量」也摆出来 —— 数字一直在涨就是活着。
 */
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

/** 13.6 MB 这种写法：安装包都是十几 MB，KB 只在开头几帧出现。 */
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
