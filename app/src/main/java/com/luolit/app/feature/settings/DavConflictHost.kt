package com.luolit.app.feature.settings

import androidx.compose.runtime.Composable
import com.luolit.app.core.data.sync.SyncItem
import com.luolit.app.model.DavUiState
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiConfirmationDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole

/**
 * 云端冲突的弹层。
 *
 * **必须挂在外壳那一层**，不能只放在设置页：自动上传是在用户改主题、改课表排布时触发的，
 * 那时候他多半在别的页面上。挂在设置页里的话，冲突弹层只有在他恰好打开设置时才看得见 ——
 * 而自动上传已经被暂停了，表现就是「改了半天设置，云端一直没更新」。
 */
@Composable
fun DavConflictHost(dav: DavUiState, actions: SettingsActions) {
    val conflict = dav.pendingConflict
    MochiConfirmationDialog(
        // 设置选择框打开时收起这个弹层，否则两层叠在一起
        visible = conflict != null && dav.mergeFromRemote == null,
        onDismissRequest = { actions.davCancelConflict() },
        title = "云端那份变了",
        message = conflict?.message.orEmpty(),
        actions = persistentListOf(
            MochiDialogAction(
                label = "取消",
                role = MochiDialogActionRole.Cancel,
                onClick = { actions.davCancelConflict() },
            ),
            MochiDialogAction(label = "用云端覆盖本机", onClick = { actions.davUseRemote() }),
            MochiDialogAction(
                label = "用本机覆盖云端",
                role = MochiDialogActionRole.Destructive,
                onClick = { actions.davUseLocal() },
            ),
            MochiDialogAction(label = "合并", onClick = { actions.davOpenMerge() }),
        ),
    )

    /*
     * 合并只剩一个真正的选择题：设置用哪一份。
     *
     * 手动考试取并集（两边各敲的都要留），课表/余额/电费这些官网能拉到、刷新就回来，
     * 都不该让用户点。所以这里不是列一张表，而是一句「用哪边的设置」。
     */
    val mergeFromRemote = dav.mergeFromRemote ?: return
    val useRemotePrefs = SyncItem.PREFS in mergeFromRemote
    MochiConfirmationDialog(
        visible = true,
        onDismissRequest = { actions.davCloseMerge() },
        title = "合并",
        message = "手动考试会合并两边全部保留。外观与提醒设置选一份。",
        actions = persistentListOf(
            MochiDialogAction(
                label = "取消",
                role = MochiDialogActionRole.Cancel,
                onClick = { actions.davCloseMerge() },
            ),
            MochiDialogAction(
                label = "用本机设置",
                role = if (useRemotePrefs) MochiDialogActionRole.Default else MochiDialogActionRole.Primary,
                onClick = { actions.davMergeWithLocalPrefs() },
            ),
            MochiDialogAction(
                label = "用云端设置",
                role = if (useRemotePrefs) MochiDialogActionRole.Primary else MochiDialogActionRole.Default,
                onClick = { actions.davMergeWithRemotePrefs() },
            ),
        ),
    )
}
