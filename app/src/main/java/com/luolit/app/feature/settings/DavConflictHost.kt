package com.luolit.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.dp
import com.luolit.app.core.data.sync.SyncMerge
import com.luolit.app.model.DavUiState
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiConfirmationDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection

/**
 * 云端冲突的弹层与合并选择表。
 *
 * **必须挂在外壳那一层**，不能只放在设置页：自动上传是在用户改主题、改课表排布时触发的，
 * 那时候他多半在别的页面上。挂在设置页里的话，冲突弹层只有在他恰好打开设置时才看得见 ——
 * 而自动上传已经被暂停了，表现就是「改了半天设置，云端一直没更新」。
 */
@Composable
fun DavConflictHost(dav: DavUiState, actions: SettingsActions) {
    val conflict = dav.pendingConflict
    MochiConfirmationDialog(
        // 合并表打开时收起这个弹层，否则两层叠在一起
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

    val mergeFromRemote = dav.mergeFromRemote ?: return
    val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Large))
    LaunchedEffect(Unit) { sheetState.show() }
    MochiSheet(state = sheetState, onDismiss = { actions.davCloseMerge() }) {
        MochiSheetHeader(
            title = "每一项用哪一份",
            actions = {
                MochiButton(
                    onClick = { actions.davApplyMerge() },
                    style = MochiButtonStyle.Text,
                    minHeight = 36.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text("合并并同步")
                }
            },
        )
        MochiSheetContent(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MochiListSection(
                header = "勾选 = 用云端这一项",
                footer = "手动考试两边都保留（取并集）。课表、余额、电费这些官网能拉到，不需要选。",
            ) {
                SYNC_ITEMS.filter { (item, _) -> item in SyncMerge.MERGE_ITEMS }.forEach { (item, title) ->
                    MochiListRow(
                        title = title,
                        checked = item in mergeFromRemote,
                        onClick = { actions.davSetMergeItem(item, item !in mergeFromRemote) },
                    )
                }
            }
        }
    }
}
