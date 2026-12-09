package com.luolit.app.feature.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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

/**
 * 开源许可：这个 App 站在谁的肩膀上。
 *
 * 列表是手写的（见 [OPEN_SOURCE_LIBRARIES]），不是构建期扫出来的 —— 用户点进来是想知道
 * 「你们用了谁的代码」，读到的应该是人话，而不是一份 dependency 报告。
 */
@Composable
internal fun LicensesSheet(onDismiss: () -> Unit) {
    val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Large))
    LaunchedEffect(Unit) { sheetState.show() }

    MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetHeader(
            title = "开源许可",
            actions = {
                MochiButton(
                    onClick = onDismiss,
                    style = MochiButtonStyle.Text,
                    minHeight = 36.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text("关闭")
                }
            },
        )
        MochiSheetContent {
            MochiListSection(
                footer = "感谢这些项目让这个 App 成为可能。完整的许可文本随各自的发布仓库提供。",
            ) {
                OPEN_SOURCE_LIBRARIES.forEach { library ->
                    MochiListRow(
                        title = library.name,
                        subtitle = "${library.role} · ${library.license}",
                    )
                }
            }
        }
    }
}
