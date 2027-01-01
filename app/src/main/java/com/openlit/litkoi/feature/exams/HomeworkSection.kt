package com.openlit.litkoi.feature.exams

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.openlit.litkoi.core.data.chaoxing.ChaoxingHomework
import com.openlit.litkoi.core.data.chaoxing.ChaoxingStatus
import com.openlit.litkoi.core.designsystem.component.LitStatusPill
import com.openlit.litkoi.core.designsystem.icon.LitIcon
import com.openlit.litkoi.core.designsystem.icon.LitIcons
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme

internal fun homeworkSubtitleOf(
    state: HomeworkUiState,
    termCourses: List<String>,
    filter: HomeworkFilter,
): String = when {
    state.busy && !state.loaded -> "正在同步超星学习通…"
    !state.hasSso && state.items.isEmpty() -> "未登录统一身份认证"
    state.error != null && state.items.isEmpty() -> "读取失败"
    !state.loaded -> "来自超星学习通"
    else -> {
        val visible = visibleHomeworksOf(state.items, termCourses, filter, state.ignoredIds)
        val prefix = if (termCourses.isNotEmpty()) "本学期 " else ""
        when (filter) {
            HomeworkFilter.Pending -> {
                val urgent = visible.count { it.isUrgent }
                when {
                    visible.isEmpty() -> "暂无待完成作业"
                    urgent > 0 -> "$prefix${visible.size} 项待完成 · $urgent 项 24 小时内截止"
                    else -> "$prefix${visible.size} 项待完成"
                }
            }
            HomeworkFilter.Finished -> when {
                visible.isEmpty() -> "暂无已完成作业"
                else -> "$prefix${visible.size} 项已完成"
            }
            HomeworkFilter.Ignored -> when {
                visible.isEmpty() -> "暂无已忽略作业"
                else -> "$prefix${visible.size} 项已忽略"
            }
        }
    }
}

@Composable
internal fun homeworkToneColor(item: ChaoxingHomework): Color {
    val scheme = MochiTheme.colorScheme
    return when {
        item.isUrgent -> scheme.error
        item.isPending && item.hasDeadline && item.remainMinutes <= 3 * 24 * 60 ->
            if (scheme.isDark) WarnDark else WarnLight
        item.isPending -> scheme.primary
        item.status == ChaoxingStatus.Reviewing || item.status == ChaoxingStatus.PeerPending ->
            if (scheme.isDark) WarnDark else WarnLight
        item.status == ChaoxingStatus.Finished || item.status == ChaoxingStatus.PeerReviewed ->
            if (scheme.isDark) OkDark else OkLight
        else -> scheme.onSurfaceVariant
    }
}

internal fun LazyListScope.homeworkItems(
    state: HomeworkUiState,
    termCourses: List<String>,
    filter: HomeworkFilter,
    onOpenDetail: (ChaoxingHomework) -> Unit,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    if (!state.hasSso && state.items.isEmpty() && !state.busy) {
        item(key = "hw-no-sso") {
            MochiEmptyState(
                title = "登录后自动同步作业",
                message = "无需额外输入学习通密码，直接使用学校账号免登获取作业列表。",
                icon = { LitIcon(LitIcons.Lock, size = 44.dp) },
                action = {
                    MochiButton(
                        onClick = onOpenSettings,
                        style = MochiButtonStyle.Filled,
                    ) {
                        Text("前往设置登录")
                    }
                },
            )
        }
        return
    }

    if (state.busy && !state.loaded) {
        item(key = "hw-loading") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 64.dp),
                contentAlignment = Alignment.Center,
            ) {
                MochiActivityIndicator(size = 28.dp)
            }
        }
        return
    }

    state.error?.let { error ->
        item(key = "hw-error") {
            MochiListSection {
                MochiListRow(
                    title = if (state.items.isEmpty()) "读取学习通作业失败" else "刷新失败，当前展示缓存",
                    subtitle = error,
                    leading = { LitIcon(LitIcons.Warning) },
                )
                if (state.items.isEmpty()) {
                    MochiListRow(
                        title = "重试",
                        leading = { LitIcon(LitIcons.Refresh) },
                        chevron = true,
                        onClick = onRetry,
                    )
                }
            }
        }
    }

    if (!state.loaded && state.error != null) return

    val visible = visibleHomeworksOf(state.items, termCourses, filter, state.ignoredIds)
    if (visible.isEmpty()) {
        item(key = "hw-empty") {
            MochiEmptyState(
                title = when (filter) {
                    HomeworkFilter.Pending -> "暂无待完成作业"
                    HomeworkFilter.Finished -> "没有已完成作业"
                    HomeworkFilter.Ignored -> "暂无已忽略作业"
                },
                message = when (filter) {
                    HomeworkFilter.Pending -> "当前学期内没有未提交且可继续完成的作业。"
                    HomeworkFilter.Finished -> if (termCourses.isNotEmpty()) {
                        "已按本学期课表自动筛选，下拉可重新同步。"
                    } else {
                        "下拉可重新同步超星学习通数据。"
                    }
                    HomeworkFilter.Ignored -> "在待完成作业详情底部滑动即可忽略，忽略的作业会收在这里。"
                },
                icon = { LitIcon(LitIcons.Exams, size = 40.dp) },
            )
        }
        return
    }

    if (filter != HomeworkFilter.Finished) {
        item(key = "hw-list") {
            MochiListSection {
                visible.forEach { item ->
                    HomeworkRow(item = item, onClick = { onOpenDetail(item) })
                }
            }
        }
    } else {
        finishedHomeworkGroupsOf(state.items, termCourses).forEach { group ->
            item(key = "hw-course-${group.course}") {
                var expanded by rememberSaveable { mutableStateOf(false) }
                MochiListSection {
                    MochiListRow(
                        title = group.course,
                        subtitle = courseGroupSubtitle(group),
                        trailing = { HomeworkExpandIcon(expanded) },
                        onClick = { expanded = !expanded },
                    )
                    if (expanded) {
                        group.items.forEach { item ->
                            HomeworkRow(
                                item = item,
                                onClick = { onOpenDetail(item) },
                                showCourse = false,
                            )
                        }
                    }
                }
            }
        }
    }

    item(key = "hw-bottom-spacer") {
        Spacer(Modifier.height(24.dp))
    }
}

private fun courseGroupSubtitle(group: HomeworkCourseGroup): String {
    val reviewing = group.items.count { it.status == ChaoxingStatus.Reviewing }
    val peerPending = group.items.count { it.status == ChaoxingStatus.PeerPending }
    return buildList {
        add("${group.items.size} 项")
        if (reviewing > 0) add("$reviewing 项待批阅")
        if (peerPending > 0) add("$peerPending 项待互评")
    }.joinToString(" · ")
}

@Composable
private fun HomeworkExpandIcon(open: Boolean) {
    LitIcon(
        name = if (open) LitIcons.ChevronUp else LitIcons.ChevronDown,
        size = 16.dp,
        tint = MochiTheme.colorScheme.onSurfaceVariant,
        contentDescription = if (open) "收起" else "展开",
    )
}

@Composable
private fun HomeworkRow(
    item: ChaoxingHomework,
    onClick: () -> Unit,
    showCourse: Boolean = true,
) {
    MochiListRow(
        title = item.name,
        subtitle = if (showCourse) item.course.ifBlank { null } else null,
        trailing = {
            LitStatusPill(
                text = item.pillText,
                color = homeworkToneColor(item),
            )
        },
        onClick = onClick,
    )
}

private val WarnLight = Color(0xFFD97706)
private val WarnDark = Color(0xFFFF9F0A)
private val OkLight = Color(0xFF16A34A)
private val OkDark = Color(0xFF30D158)
