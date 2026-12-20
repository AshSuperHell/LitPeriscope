package com.luolit.app.feature.exams

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.luolit.app.core.data.chaoxing.ChaoxingHomework
import com.luolit.app.core.data.chaoxing.ChaoxingStatus
import com.luolit.app.core.designsystem.component.LitStatusPill
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme

internal fun homeworkSubtitleOf(state: HomeworkUiState): String = when {
    state.busy && !state.loaded -> "正在同步超星学习通…"
    !state.hasSso && state.items.isEmpty() -> "未登录统一身份认证"
    state.error != null && state.items.isEmpty() -> "读取失败"
    state.activePendingCount > 0 && state.urgentCount > 0 ->
        "${state.activePendingCount} 项进行中 · ${state.urgentCount} 项 24 小时内截止"
    state.activePendingCount > 0 -> "${state.activePendingCount} 项进行中"
    state.pastPendingCount > 0 -> "暂无进行中作业（${state.pastPendingCount} 项往期/已截止）"
    state.loaded -> "暂无待交作业"
    else -> "来自超星学习通"
}

@Composable
internal fun homeworkToneColor(item: ChaoxingHomework): Color {
    val scheme = MochiTheme.colorScheme
    return when {
        item.isUrgent -> scheme.error
        item.isPending && item.hasDeadline && item.remainMinutes <= 3 * 24 * 60 ->
            if (scheme.isDark) WarnDark else WarnLight
        item.isPending && item.hasDeadline -> scheme.primary
        item.status == ChaoxingStatus.Reviewing ->
            if (scheme.isDark) WarnDark else WarnLight
        item.status == ChaoxingStatus.Finished ->
            if (scheme.isDark) OkDark else OkLight
        else -> scheme.onSurfaceVariant
    }
}

internal fun LazyListScope.homeworkItems(
    state: HomeworkUiState,
    filter: HomeworkFilter,
    showPastPending: Boolean,
    onTogglePastPending: () -> Unit,
    onSelectFilter: (HomeworkFilter) -> Unit,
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

    item(key = "hw-filter") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            HomeworkFilter.entries.forEach { option ->
                val count = if (option == HomeworkFilter.Pending) {
                    state.activePendingCount.takeIf { it > 0 } ?: state.pendingCount
                } else {
                    state.items.count { option.matches(it) }
                }
                MochiChip(
                    label = "${option.label} $count",
                    selected = filter == option,
                    onClick = { onSelectFilter(option) },
                )
            }
        }
    }

    when (filter) {
        HomeworkFilter.Pending -> {
            val active = state.items.filter { it.isPending && it.hasDeadline }
            val past = state.items.filter { it.isPastOrNoDeadline }

            if (active.isEmpty() && past.isEmpty()) {
                item(key = "hw-empty") {
                    MochiEmptyState(
                        title = "没有待交作业",
                        message = "下拉可重新同步超星学习通数据",
                        icon = { LitIcon(LitIcons.Exams, size = 40.dp) },
                    )
                }
                return
            }

            if (active.isNotEmpty()) {
                item(key = "hw-active") {
                    MochiListSection(header = "进行中（按截止时间排序）") {
                        active.forEach { item ->
                            HomeworkRow(item = item, onClick = { onOpenDetail(item) })
                        }
                    }
                }
            } else {
                item(key = "hw-no-active") {
                    MochiListSection {
                        MochiListRow(
                            title = "当前没有带倒计时的待交作业",
                            subtitle = "以下往期或已截止作业已默认收起，可按需展开",
                        )
                    }
                }
            }

            if (past.isNotEmpty()) {
                item(key = "hw-past") {
                    MochiListSection(
                        header = "往期 / 已截止",
                        footer = "来源：超星学习通（只读）· 5 分钟内复用本地缓存",
                    ) {
                        MochiListRow(
                            title = if (showPastPending) "收起往期 / 已截止" else "展开往期 / 已截止（${past.size} 项）",
                            subtitle = "未显示倒计时的旧任务已归档至此",
                            leading = {
                                LitIcon(
                                    if (showPastPending) LitIcons.ChevronUp else LitIcons.ChevronDown,
                                    size = 18.dp,
                                )
                            },
                            onClick = onTogglePastPending,
                        )
                        if (showPastPending) {
                            past.forEach { item ->
                                HomeworkRow(item = item, onClick = { onOpenDetail(item) })
                            }
                        }
                    }
                }
            }
        }

        HomeworkFilter.All -> {
            val active = state.items.filter { it.isPending && it.hasDeadline }
            val reviewing = state.items.filter { it.status == ChaoxingStatus.Reviewing }
            val finished = state.items.filter { it.status == ChaoxingStatus.Finished }
            val past = state.items.filter { it.isPastOrNoDeadline }

            if (active.isNotEmpty()) {
                item(key = "hw-all-active") {
                    MochiListSection(header = "进行中（${active.size}）") {
                        active.forEach { item -> HomeworkRow(item) { onOpenDetail(item) } }
                    }
                }
            }
            if (past.isNotEmpty()) {
                item(key = "hw-all-past") {
                    MochiListSection(header = "往期 / 已截止（${past.size}）") {
                        MochiListRow(
                            title = if (showPastPending) "收起往期 / 已截止" else "展开往期 / 已截止（${past.size} 项）",
                            leading = {
                                LitIcon(
                                    if (showPastPending) LitIcons.ChevronUp else LitIcons.ChevronDown,
                                    size = 18.dp,
                                )
                            },
                            onClick = onTogglePastPending,
                        )
                        if (showPastPending) {
                            past.forEach { item -> HomeworkRow(item) { onOpenDetail(item) } }
                        }
                    }
                }
            }
            if (reviewing.isNotEmpty()) {
                item(key = "hw-all-review") {
                    MochiListSection(header = "待批阅（${reviewing.size}）") {
                        reviewing.forEach { item -> HomeworkRow(item) { onOpenDetail(item) } }
                    }
                }
            }
            if (finished.isNotEmpty()) {
                item(key = "hw-all-done") {
                    MochiListSection(
                        header = "已完成（${finished.size}）",
                        footer = "来源：超星学习通（只读）· 5 分钟内复用本地缓存",
                    ) {
                        finished.forEach { item -> HomeworkRow(item) { onOpenDetail(item) } }
                    }
                }
            }
        }

        else -> {
            val filtered = state.items.filter { filter.matches(it) }
            if (filtered.isEmpty()) {
                item(key = "hw-empty") {
                    MochiEmptyState(
                        title = if (filter == HomeworkFilter.Reviewing) "没有待批阅作业" else "没有已完成作业",
                        message = "下拉可重新同步超星学习通数据",
                        icon = { LitIcon(LitIcons.Exams, size = 40.dp) },
                    )
                }
                return
            }
            item(key = "hw-list") {
                MochiListSection(footer = "来源：超星学习通（只读）· 5 分钟内复用本地缓存") {
                    filtered.forEach { item -> HomeworkRow(item) { onOpenDetail(item) } }
                }
            }
        }
    }

    item(key = "hw-bottom-spacer") {
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun HomeworkRow(
    item: ChaoxingHomework,
    onClick: () -> Unit,
) {
    MochiListRow(
        title = item.name,
        subtitle = item.course.ifBlank { null },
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
