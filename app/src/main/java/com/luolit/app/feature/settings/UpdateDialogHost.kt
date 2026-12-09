package com.luolit.app.feature.settings

import com.luolit.app.model.UpdateUiState
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiConfirmationDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole

/**
 * 应用内更新流程：确认 → 下载进度 → 安装。
 *
 * 为什么不再跳浏览器：GitHub 的 APK 直链在手机浏览器里经常被下成 `.bin`，
 * 用户还得去文件管理器改名；有的浏览器干脆不给「打开」按钮。应用内下载到
 * `cacheDir/updates` 再交给系统安装器，路径唯一、也不需要用户找文件。
 *
 * 弹层挂在外壳层（与 `DavConflictHost` 同级）：自动检查更新可能在任何页面完成，
 * 但只有用户主动点「下载」才会走到这里，所以不会在别的页面上突然弹出来。
 */
@androidx.compose.runtime.Composable
fun UpdateDialogHost(update: UpdateUiState, actions: SettingsActions) {
    when (update) {
        is UpdateUiState.Confirm -> MochiConfirmationDialog(
            visible = true,
            onDismissRequest = actions::dismissUpdate,
            title = "发现新版本 ${update.info.version}",
            message = notesOf(update.info.notes),
            actions = persistentListOf(
                MochiDialogAction(
                    label = "取消",
                    role = MochiDialogActionRole.Cancel,
                    onClick = actions::dismissUpdate,
                ),
                MochiDialogAction(
                    label = "下载",
                    role = MochiDialogActionRole.Primary,
                    onClick = actions::startUpdateDownload,
                ),
            ),
        )

        // 下载中不提供取消：包只有十几 MB，中途取消还得处理半截文件；
        // 弹层本身也不能被点外面关掉，否则状态会留在「正在下载」而没有出口。
        is UpdateUiState.Downloading -> MochiConfirmationDialog(
            visible = true,
            onDismissRequest = {},
            title = "正在下载 ${update.info.version}",
            message = update.percent?.let { "已完成 $it%，请稍候" } ?: "正在下载安装包，请稍候",
            actions = persistentListOf(),
        )

        is UpdateUiState.Downloaded -> MochiConfirmationDialog(
            visible = true,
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

        else -> Unit
    }
}

/** 更新说明取前几段：弹层放不下整篇 Markdown，标题和条目已经够判断「更了什么」。 */
private fun notesOf(raw: String?): String {
    val blocks = parseReleaseNoteBlocks(raw)
    if (blocks.isEmpty()) return "是否在应用内下载并安装这个版本？"
    return blocks.take(14).joinToString("\n") { it.text }
}
