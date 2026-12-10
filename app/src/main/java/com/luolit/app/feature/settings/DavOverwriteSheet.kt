package com.luolit.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiSlider
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme

/**
 * 「上传本机」的二次确认层。
 *
 * 为什么需要它：上传不只是「把我这份传上去」，还会打一条**一次性覆盖指令** ——
 * 别的设备下次刷新时，云端内容会整份覆盖到那台机器，那边没上传的新数据会丢。
 * 这个动作不可撤销，必须让用户明确表态，不能点一下就执行。
 *
 * 用滑块而不是「确定」按钮：滑动需要持续用力，不会误触；也让「这是危险操作」
 * 这件事在手指上先被感知一次。
 */
@Composable
internal fun DavOverwriteSheet(
    actions: SettingsActions,
) {
    val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Large))
    LaunchedEffect(Unit) { sheetState.show() }
    var progress by remember { mutableFloatStateOf(0f) }
    val scheme = MochiTheme.colorScheme

    MochiSheet(state = sheetState, onDismiss = actions::davCancelOverwrite) {
        MochiSheetHeader(
            title = "上传本机",
            actions = {
                MochiButton(
                    onClick = actions::davCancelOverwrite,
                    style = MochiButtonStyle.Text,
                    minHeight = 36.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text("取消")
                }
            },
        )
        MochiSheetContent(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            MochiListSection {
                MochiListRow(
                    title = "云端将变为本机当前内容",
                    subtitle = "考试、课程表、设置三份文件都会被本机覆盖。",
                )
                MochiListRow(
                    title = "附带一次性覆盖指令",
                    subtitle = "其他设备下次刷新时，云端内容会强制覆盖到那台设备。",
                )
                MochiListRow(
                    title = "本地数据可能丢失",
                    subtitle = "被覆盖的设备上，尚未上传的改动会消失，且无法恢复。",
                )
                MochiListRow(
                    title = "指令只执行一次",
                    subtitle = "任何一台设备执行后即失效，不会持续生效。",
                )
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = if (progress >= 0.98f) "已确认，松开后开始上传" else "向右拖动以确认",
                    style = MochiTheme.textStyles.body.copy(fontSize = 15.sp),
                    color = if (progress >= 0.98f) scheme.primary else scheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                MochiSlider(
                    value = progress,
                    onValueChange = { progress = it },
                    modifier = Modifier.fillMaxWidth(),
                    onValueChangeFinished = {
                        if (progress >= 0.98f) {
                            actions.davConfirmOverwrite()
                        } else {
                            // 没拖到底就松手：弹回去，逼用户完整走一次
                            progress = 0f
                        }
                    },
                )
            }

            Text(
                text = "确认后立即上传，无法撤销。",
                style = MochiTheme.textStyles.body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                color = scheme.onSurfaceVariant,
            )
        }
    }
}
