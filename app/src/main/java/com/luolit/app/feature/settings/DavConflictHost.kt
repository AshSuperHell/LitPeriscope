package com.luolit.app.feature.settings

import androidx.compose.runtime.Composable
import com.luolit.app.model.DavUiState
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiConfirmationDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole

/**
 * 设置冲突的二选一弹层。
 *
 * 为什么只剩这一层：考试是并集、课程表以云端为准，都不需要用户选；
 * 只有设置没法合并（逐字段拼会得到用户没设过的组合），只能二选一。
 *
 * **必须挂在外壳那一层**，不能只放在设置页：自动同步跟着考试页下拉与保存走，
 * 那时候用户多半不在设置页。挂在设置页里的话，弹层只有在他恰好打开设置时才看得见。
 */
@Composable
fun DavConflictHost(dav: DavUiState, actions: SettingsActions) {
    val pending = dav.pendingPrefs
    MochiConfirmationDialog(
        visible = pending != null,
        /*
         * 点外面 / 返回键 = **取消**，什么都不做。
         *
         * 以前这里接的是「用本机覆盖云端」：用户想先想想，一碰外面就立刻上传、
         * 把云端那份换掉了，且不可撤销。取消必须是真的取消。
         */
        onDismissRequest = { actions.davCancelPendingPrefs() },
        title = "设置存在差异",
        message = "考试与课程表已同步。请选择保留哪份设置。",
        actions = persistentListOf(
            MochiDialogAction(
                label = "保留本机",
                role = MochiDialogActionRole.Primary,
                onClick = { actions.davUseLocalPrefs() },
            ),
            MochiDialogAction(
                label = "使用云端",
                onClick = { actions.davUseRemotePrefs() },
            ),
        ),
    )
}
