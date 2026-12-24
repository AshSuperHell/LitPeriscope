package com.luolit.app.feature.exams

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.luolit.app.core.data.chaoxing.ChaoxingHomework
import com.luolit.app.core.data.chaoxing.ChaoxingService
import com.luolit.app.core.designsystem.component.LitStatusPill
import com.luolit.app.core.designsystem.component.emph
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIntensitySlider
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
 * 作业轻量详情弹层：展示完整作业名、所属课程、状态与截止倒计时；
 * 右上角「打开学习通」直接拉起超星学习通 App（只读，不做代交）。
 */
@Composable
internal fun HomeworkDetailSheet(
    item: ChaoxingHomework,
    ignored: Boolean,
    onDismiss: () -> Unit,
    onIgnore: () -> Unit,
    onRestore: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Medium))
    LaunchedEffect(item.id) { sheetState.show() }

    MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetHeader(
            title = "作业详情",
            actions = {
                MochiButton(
                    onClick = {
                        if (!openChaoxingApp(context)) {
                            Toast.makeText(context, "未安装超星学习通", Toast.LENGTH_SHORT).show()
                        } else {
                            onDismiss()
                        }
                    },
                    style = MochiButtonStyle.Filled,
                    minHeight = 34.dp,
                    contentPadding = PaddingValues(horizontal = 14.dp),
                ) {
                    Text("打开学习通")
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
                        item.isExpired -> "已截止"
                        item.isPending -> "未设截止时间"
                        else -> "—"
                    },
                )
            }
            if (item.isPending && !item.isExpired) {
                var slideValue by remember(item.id) { mutableFloatStateOf(0f) }
                var triggered by remember(item.id) { mutableStateOf(false) }
                MochiListSection {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (ignored) "滑动恢复" else "滑动忽略",
                            style = emph(MochiTheme.textStyles.body, FontWeight.SemiBold),
                            color = MochiTheme.colorScheme.onSurface,
                        )
                        MochiIntensitySlider(
                            value = slideValue,
                            onValueChange = { next ->
                                if (!triggered) {
                                    slideValue = next
                                    if (next >= 0.985f) {
                                        triggered = true
                                        if (ignored) onRestore() else onIgnore()
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !triggered,
                            detent = null,
                        )
                        Text(
                            text = if (ignored) {
                                "拉到最右端恢复到待完成"
                            } else {
                                "拉到最右端忽略，可在「已忽略」中查看"
                            },
                            style = MochiTheme.textStyles.footnote.copy(textAlign = TextAlign.Center),
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private fun openChaoxingApp(context: Context): Boolean {
    val appIntent = context.packageManager.getLaunchIntentForPackage(ChaoxingService.APP_PACKAGE)
        ?: return false
    return runCatching {
        context.startActivity(appIntent)
        true
    }.getOrDefault(false)
}
