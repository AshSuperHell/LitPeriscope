package com.luolit.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luolit.app.data.Exam
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * 考试安排页。
 *
 * 数据来自教务日历接口里 lx=ks 的事件（考试时间/考场/座位号/周次/课程）。
 * 按学期分组展示，支持学期筛选；没发布考试时给出明确提示。
 */
@Composable
fun ExamScreen(state: UiState, vm: TaskViewModel) {
    val exams = state.snapshot?.data?.exams.orEmpty()
    val termLabel = state.snapshot?.data?.term?.label.orEmpty()
    val selectedTerm = state.examTerm

    // 按选中的学期过滤；selectedTerm 为空 = 全部学期。
    // 学期代码有两种写法，统一用 termKey 归一后再比较。
    val shown = remember(exams, selectedTerm) {
        if (selectedTerm.isBlank()) exams
        else exams.filter { termKey(it.term) == selectedTerm }
    }
    val grouped = remember(shown) {
        shown.groupBy { termKey(it.term).ifBlank { "本学期" } }.toSortedMap()
    }

    PageScaffold(
        title = "考试",
        wide = false,
        actions = {
            RefreshAction(
                busy = state.refreshing,
                mark = state.refreshMark,
                onClick = { vm.refresh() },
            )
        },
    ) {
        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "暂无考试安排",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (selectedTerm.isNotBlank()) "所选学期尚未发布考试"
                        else if (termLabel.isNotBlank()) "$termLabel 尚未发布考试"
                        else "教务系统还没发布考试任务",
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalExtraColors.current.muted,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "长按「考试」切换学期",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                    )
                }
            }
            return@PageScaffold
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            grouped.forEach { (term, list) ->
                item {
                    Text(
                        termDisplay(term),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                items(list) { exam ->
                    ExamCard(exam)
                }
            }
        }
    }
}

@Composable
private fun ExamCard(exam: Exam) {
    val today = LocalDate.now()
    val date = runCatching { exam.dateLocal }.getOrNull()
    val daysLeft = date?.let { ChronoUnit.DAYS.between(today, it).toInt() }
    val status = when {
        daysLeft == null -> ""
        daysLeft < 0 -> "已结束"
        daysLeft == 0 -> "今天"
        daysLeft <= 7 -> "$daysLeft 天后"
        else -> ""
    }

    Card(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 左侧日期块
            Column(
                modifier = Modifier
                    .width(64.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                    .padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    date?.monthValue?.toString().orEmpty() + "月",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    date?.dayOfMonth?.toString().orEmpty(),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    date?.format(DateTimeFormatter.ofPattern("EEE", java.util.Locale.CHINA)).orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    exam.course,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "${exam.startTime}–${exam.endTime}  ·  ${exam.place}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val extra = listOf(exam.seat, exam.week).filter { it.isNotBlank() }.joinToString(" · ")
                if (extra.isNotBlank()) {
                    Text(
                        extra,
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalExtraColors.current.muted,
                        maxLines = 1,
                    )
                }
            }
            if (status.isNotBlank()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    status,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (daysLeft != null && daysLeft in 0..7) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        LocalExtraColors.current.muted
                    },
                )
            }
        }
    }
}

