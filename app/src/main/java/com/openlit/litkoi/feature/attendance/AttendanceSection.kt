package com.openlit.litkoi.feature.attendance

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openlit.litkoi.core.designsystem.icon.LitIcon
import com.openlit.litkoi.core.designsystem.icon.LitIcons
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme

internal fun LazyListScope.attendanceItems(
    state: AttendanceUiState,
    actions: AttendanceActions,
    onLocateClick: () -> Unit,
) {
    val message = state.message

    if (!state.bound) return

    if (!state.loaded) {
        item(key = "attendance-loading") {
            MochiListSection(header = "今日签到") {
                MochiListRow(
                    title = if (state.busy) "正在读取签到任务…" else "还没读取签到任务",
                    subtitle = if (state.busy) null else "下拉刷新读一次今日签到任务",
                    leading = { LitIcon(LitIcons.Clock) },
                )
            }
        }
        return
    }

    if (state.tasks.isEmpty()) {
        item(key = "attendance-empty") {
            MochiListSection(header = "今日签到") {
                if (message != null && state.messageErr) {
                    AttendanceMessageRow(message, actions)
                }
                state.error?.let { err ->
                    MochiListRow(
                        title = err,
                        subtitle = "下拉可以重试",
                        leading = { LitIcon(LitIcons.Warning) },
                    )
                }
                MochiListRow(
                    title = "今天没有签到任务",
                    subtitle = "今日无需签到",
                    leading = { LitIcon(LitIcons.Checkmark) },
                )
            }
        }
    } else {
        item(key = "attendance-tasks") {
            val footer = state.tasks.mapNotNull { it.footer?.takeIf(String::isNotBlank) }
                .distinct()
                .takeIf { it.isNotEmpty() }
                ?.joinToString("\n")
            MochiListSection(header = "今日签到", footer = footer) {
                if (message != null && state.messageErr) {
                    AttendanceMessageRow(message, actions)
                }
                state.error?.let { err ->
                    MochiListRow(
                        title = err,
                        subtitle = "下拉可以重试",
                        leading = { LitIcon(LitIcons.Warning) },
                    )
                }
                state.tasks.forEach { task ->
                    TaskStatusRow(task)
                    if (task.distanceMeters != null && task.nativeLocationOnly) {
                        MochiListRow(
                            title = task.nearestName.ifBlank { "最近签到点" },
                            subtitle = locationSubtitle(task),
                            leading = {
                                LitIcon(
                                    name = LitIcons.Pin,
                                    tint = when (task.inRange) {
                                        true -> MochiTheme.colorScheme.primary
                                        false -> MochiTheme.colorScheme.error
                                        null -> MochiTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            },
                            value = when (task.inRange) {
                                true -> "在范围内"
                                false -> "超出范围"
                                null -> null
                            },
                        )
                    }
                    if (task.nativeLocationOnly && task.canSign && !task.signed) {
                        MochiListButton(
                            text = when {
                                state.locating -> "正在定位…"
                                task.distanceMeters != null -> "重新获取当前位置"
                                else -> "获取当前位置"
                            },
                            onClick = onLocateClick,
                            centered = true,
                        )
                    }
                    if (shouldShowTaskAction(task)) {
                        TaskActionButton(task, state, actions)
                    }
                }
            }
        }
    }
}

private fun shouldShowTaskAction(task: AttendanceTaskUi): Boolean {
    if (task.signed) return false
    if (task.buttonOpensOfficial) return task.buttonEnabled
    return task.nativeLocationOnly && task.canSign && task.canSubmit
}

@Composable
private fun AttendanceMessageRow(
    message: String,
    actions: AttendanceActions,
) {
    MochiListRow(
        title = message,
        subtitle = "再试一次，或者下拉刷新看看现在的状态",
        leading = { LitIcon(LitIcons.Warning) },
        onClick = actions::dismissMessage,
    )
}

@Composable
private fun TaskStatusRow(task: AttendanceTaskUi) {
    val scheme = MochiTheme.colorScheme
    val tint = if (task.signed || task.canSign) scheme.primary else scheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MochiListDefaults.RowPadding, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LitIcon(
            name = if (task.signed) LitIcons.Checkmark else LitIcons.Pending,
            size = 26.dp,
            tint = tint,
            filled = task.signed,
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = task.title,
                style = MochiTheme.textStyles.body.copy(fontWeight = FontWeight.SemiBold),
                color = scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = listOf(task.timeRange, task.methodLabel).filter { it.isNotBlank() }.joinToString(" · "),
                style = MochiTheme.textStyles.footnote,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = task.statusDetail,
                style = MochiTheme.textStyles.footnote,
                color = if (task.signed) tint else scheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = task.statusText,
            style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.Medium),
            color = tint,
            maxLines = 1,
        )
    }
}

private fun locationSubtitle(task: AttendanceTaskUi): String? {
    val dist = task.distanceMeters ?: return null
    val allow = task.allowMeters
    val parts = buildList {
        add(
            when (task.inRange) {
                true -> if (allow != null) "距此 $dist 米，允许 $allow 米内" else "距此 $dist 米"
                false -> if (allow != null) "距此 $dist 米，超出 $allow 米" else "距此 $dist 米"
                null -> "距此 $dist 米"
            },
        )
        task.accuracyMeters?.let { add("定位精度 $it 米") }
    }
    return parts.joinToString(" · ")
}

@Composable
private fun TaskActionButton(
    task: AttendanceTaskUi,
    state: AttendanceUiState,
    actions: AttendanceActions,
) {
    MochiButton(
        onClick = {
            if (task.buttonOpensOfficial) actions.openOfficial(task.rwbh) else actions.sign(task.rwbh)
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MochiListDefaults.RowPadding, vertical = 12.dp),
        enabled = task.buttonEnabled,
        style = MochiButtonStyle.Filled,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LitIcon(
                name = when {
                    task.signed -> LitIcons.Checkmark
                    task.buttonOpensOfficial -> LitIcons.CheckinOfficial
                    else -> LitIcons.Pin
                },
                size = 18.dp,
                filled = task.signed,
            )
            Text(
                text = task.buttonLabel,
                style = MochiTheme.textStyles.body.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
