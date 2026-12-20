package com.luolit.app.feature.exams

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.luolit.app.core.data.chaoxing.ChaoxingHomework
import com.luolit.app.core.data.chaoxing.ChaoxingService
import com.luolit.app.core.designsystem.component.LitStatusPill
import com.luolit.app.core.designsystem.component.emph
import com.luolit.app.login.HomeworkWebActivity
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
import ui.feice.mochi.theme.MochiTheme

/**
 * 作业轻量详情弹层：展示完整作业名、所属课程、状态、截止倒计时，
 * 并提供「复制标题」和「打开学习通」（只读，不做代交）。
 */
@Composable
internal fun HomeworkDetailSheet(
    item: ChaoxingHomework,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Medium))
    LaunchedEffect(item.id) { sheetState.show() }

    MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetHeader(
            title = "作业详情",
            actions = {
                MochiButton(
                    onClick = onDismiss,
                    style = MochiButtonStyle.Text,
                    minHeight = 36.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text("完成")
                }
            },
        )
        MochiSheetContent(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MochiListSection {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = item.name,
                            style = emph(MochiTheme.textStyles.titleMedium, FontWeight.SemiBold),
                            color = MochiTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 10.dp),
                        )
                        LitStatusPill(
                            text = item.pillText,
                            color = homeworkToneColor(item),
                        )
                    }
                }
                if (item.course.isNotBlank()) {
                    MochiListRow(title = "所属课程", value = item.course)
                }
                MochiListRow(title = "当前状态", value = item.status.label)
                MochiListRow(
                    title = "截止倒计时",
                    value = when {
                        item.remainRaw.isNotBlank() -> item.remainRaw
                        item.isPending -> "已截止 / 未设期限"
                        else -> "—"
                    },
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MochiButton(
                    onClick = {
                        val target = item.url.ifBlank { ChaoxingService.WORK_LIST_URL }
                        HomeworkWebActivity.open(context, target, item.name)
                    },
                    style = MochiButtonStyle.Filled,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (item.url.isNotBlank()) "打开这条作业详情" else "打开学习通作业列表")
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MochiButton(
                        onClick = {
                            copyHomeworkTitle(context, item.name)
                            Toast.makeText(context, "已复制作业标题", Toast.LENGTH_SHORT).show()
                        },
                        style = MochiButtonStyle.Tonal,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("复制标题")
                    }
                    MochiButton(
                        onClick = {
                            if (!openChaoxingApp(context)) {
                                Toast.makeText(context, "未安装超星学习通", Toast.LENGTH_SHORT).show()
                            }
                        },
                        style = MochiButtonStyle.Tonal,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("打开学习通 App")
                    }
                }
            }
        }
    }
}

private fun copyHomeworkTitle(context: Context, title: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("作业标题", title))
}

private fun openChaoxingApp(context: Context): Boolean {
    val appIntent = context.packageManager.getLaunchIntentForPackage(ChaoxingService.APP_PACKAGE)
        ?: return false
    return runCatching {
        context.startActivity(appIntent)
        true
    }.getOrDefault(false)
}
