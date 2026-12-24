package com.luolit.app.feature.exams

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.abs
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
    val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Large))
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
                val slide = remember(item.id) { mutableFloatStateOf(0f) }
                val dragged = remember(item.id) { mutableStateOf(false) }
                var releaseTick by remember(item.id) { mutableIntStateOf(0) }
                var triggered by remember(item.id) { mutableStateOf(false) }
                val currentIgnored by rememberUpdatedState(ignored)
                val currentOnIgnore by rememberUpdatedState(onIgnore)
                val currentOnRestore by rememberUpdatedState(onRestore)

                // 松手才判定：拖动过程中只更新滑块位置，手指抬起后再决定忽略/恢复或回到最左。
                // 父层用 Initial 旁听事件、不消费，滑块本身仍照常跟手。
                LaunchedEffect(item.id, releaseTick) {
                    if (releaseTick == 0) return@LaunchedEffect
                    // 等一帧让滑块处理完抬手事件（含点按定位），再判定拖拽结果。
                    withFrameNanos { }
                    if (triggered) return@LaunchedEffect
                    if (dragged.value && slide.floatValue >= SLIDE_IGNORE_THRESHOLD) {
                        triggered = true
                        if (currentIgnored) currentOnRestore() else currentOnIgnore()
                    } else {
                        slide.floatValue = 0f
                    }
                }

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
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pointerInput(item.id) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(
                                            requireUnconsumed = false,
                                            pass = PointerEventPass.Initial,
                                        )
                                        dragged.value = false
                                        while (true) {
                                            val event = awaitPointerEvent(PointerEventPass.Initial)
                                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                            if (!change.pressed) {
                                                releaseTick++
                                                break
                                            }
                                            val dx = change.position.x - down.position.x
                                            val dy = change.position.y - down.position.y
                                            if (abs(dx) > viewConfiguration.touchSlop && abs(dx) > abs(dy)) {
                                                dragged.value = true
                                            }
                                        }
                                    }
                                },
                        ) {
                            MochiIntensitySlider(
                                value = slide.floatValue,
                                // 拖到最右端时滑块自身会在高边界轻震一次，这里不再重复触发。
                                onValueChange = { next ->
                                    if (!triggered) slide.floatValue = next
                                },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !triggered,
                                detent = null,
                            )
                        }
                        Text(
                            text = if (ignored) {
                                "拉到最右端松手恢复到待完成"
                            } else {
                                "拉到最右端松手忽略，可在「已忽略」中查看"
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

private const val SLIDE_IGNORE_THRESHOLD = 0.98f

private fun openChaoxingApp(context: Context): Boolean {
    val appIntent = context.packageManager.getLaunchIntentForPackage(ChaoxingService.APP_PACKAGE)
        ?: return false
    return runCatching {
        context.startActivity(appIntent)
        true
    }.getOrDefault(false)
}
