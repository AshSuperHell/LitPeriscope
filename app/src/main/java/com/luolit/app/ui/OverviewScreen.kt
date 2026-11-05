package com.luolit.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.luolit.app.data.Lesson
import com.luolit.app.data.Week
import java.time.LocalDate

@Composable
fun OverviewScreen(
    state: UiState,
    vm: TaskViewModel,
    wide: Boolean,
) {
    val dark = isSystemInDarkTheme()
    val data = state.snapshot?.data ?: return
    val weeks = data.weeks
    val today = LocalDate.now().toString()
    val week = weeks.firstOrNull { w -> w.days.any { it.date == today } }
        ?: weeks.firstOrNull { it.no == data.currentWeek }
        ?: weeks.firstOrNull()
    val lessons = week?.lessonsOn(today).orEmpty()
    val name = state.snapshot?.user?.name?.ifBlank { "同学" } ?: "同学"
    val stats = data.grades.stat
    val widthModifier = Modifier

    PageScaffold(
        title = "${greeting()}，$name",
        subtitle = "今天是 ${LocalDate.now().fullLabel()} · 本周 ${week?.lessons?.size ?: 0} 节课 · " +
            "${week?.lessons?.map { it.course }?.distinct()?.size ?: 0} 门课程",
        wide = wide,
        actions = { RefreshAction(busy = state.refreshing, onClick = { vm.refresh() }) },
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    "${data.term.label.ifBlank { "学期未知" }} · 第 ${week?.no ?: "-"} 周",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(8.dp))
                LivePill(week = week)
            }

            if (weeks.isNotEmpty()) {
                item {
                    SemesterTimeline(
                        weeks = weeks,
                        currentNo = data.currentWeek,
                        onJump = { index -> vm.onWeek(index); vm.onRoute(Route.Week) },
                        modifier = widthModifier,
                    )
                }
            }

            item {
                if (wide) {
                    Row(
                        modifier = widthModifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            TodayCard(lessons = lessons, dark = dark, onOpenWeek = { vm.onRoute(Route.Week) })
                            UpcomingCard(weeks = weeks, week = week, onOpenWeek = { vm.onRoute(Route.Week) })
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            WeekGlanceCard(week = week, onOpenWeek = { vm.onRoute(Route.Week) })
                            GradesSummaryCard(
                                gpa = stats.gpa,
                                avg = stats.avg,
                                credit = stats.credit,
                                onOpen = { vm.onRoute(Route.Grades) },
                            )
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        TodayCard(lessons = lessons, dark = dark, onOpenWeek = { vm.onRoute(Route.Week) })
                        WeekGlanceCard(week = week, onOpenWeek = { vm.onRoute(Route.Week) })
                        UpcomingCard(weeks = weeks, week = week, onOpenWeek = { vm.onRoute(Route.Week) })
                        GradesSummaryCard(
                            gpa = stats.gpa,
                            avg = stats.avg,
                            credit = stats.credit,
                            onOpen = { vm.onRoute(Route.Grades) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SemesterTimeline(
    weeks: List<Week>,
    currentNo: Int,
    onJump: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var index = weeks.indexOfFirst { it.no == currentNo }
    if (index < 0) {
        val today = LocalDate.now().toString()
        index = weeks.indexOfFirst { week -> week.days.any { it.date == today } }
    }
    if (index < 0) index = 0
    val current = weeks[index]
    val total = weeks.size
    val elapsed = ((index + 1) * 100 / total)

    Card(modifier = modifier.fillMaxWidth()) {
        SectionHeader(
            title = "学期进度",
            subtitle = "共 $total 周 · 已过 $elapsed%",
        )
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            weeks.forEachIndexed { i, w ->
                val state = when {
                    i < index -> "done"
                    i == index -> "now"
                    else -> "future"
                }
                Box(
                    Modifier
                        .weight(1f)
                        .height(7.dp)
                        .clip(CircleShape)
                        .background(
                            when (state) {
                                "now" -> MaterialTheme.colorScheme.primary
                                "done" -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                else -> LocalExtraColors.current.hairline
                            },
                        )
                        .clickable { onJump(i) },
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth()) {
            Text(
                "第 1 周 · ${LocalDate.parse(weeks.first().monday).mdLabel()}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            Text(
                "第 ${current.no} 周",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            Text(
                "第 ${weeks.last().no} 周 · ${LocalDate.parse(weeks.last().monday).plusDays(6).mdLabel()}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TodayCard(lessons: List<Lesson>, dark: Boolean, onOpenWeek: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        SectionHeader(
            title = "今天的课",
            action = { TextButton(onClick = onOpenWeek, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text("本周课表 ›") } },
        )
        Spacer(Modifier.height(8.dp))
        if (lessons.isEmpty()) {
            Text(
                "今天没有课",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        } else {
            val now = nowMinute()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                lessons.forEach { lesson ->
                    TodayRow(lesson = lesson, dark = dark, now = now)
                }
            }
        }
    }
}

@Composable
private fun TodayRow(lesson: Lesson, dark: Boolean, now: Int) {
    val color = courseColor(lesson.course)
    val isNow = now in lesson.startMinute..lesson.endMinute
    val passed = now > lesson.endMinute
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(56.dp)) {
            Text(lesson.startTime, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                lesson.endTime,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.width(3.dp).height(34.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(lesson.course, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1)
            Text(
                lesson.meta,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(8.dp))
        Pill(
            text = when {
                isNow -> "正在上课"
                passed -> "已结束"
                else -> humanDelta(lesson.startMinute)
            },
            color = when {
                isNow -> color
                passed -> LocalExtraColors.current.muted
                else -> MaterialTheme.colorScheme.primary
            },
        )
    }
}

@Composable
private fun WeekGlanceCard(week: Week?, onOpenWeek: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        SectionHeader(
            title = "这一周",
            subtitle = week?.let { "${LocalDate.parse(it.monday).mdLabel()} – ${LocalDate.parse(it.sunday).mdLabel()}" },
        )
        Spacer(Modifier.height(10.dp))
        if (week != null) {
            MiniWeekGrid(week = week)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${week.lessons.size} 节课 · ${week.lessons.map { it.course }.distinct().size} 门",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onOpenWeek, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                    Text("查看课表 ›")
                }
            }
        }
    }
}

/**
 * 「这一周」缩略课表：7 列 × 4 大节的真实网格。
 *
 * 之前做过柱状图，也做过一天一格的色条，前者看不出具体节次，后者看不出一天里的时间分布。
 * 这里直接按「第几大节 × 周几」排成小格子，和课表页一一对应，一眼能看出空档和满档。
 */
@Composable
private fun MiniWeekGrid(week: Week) {
    val today = LocalDate.now().toString()
    // 每天按大节归并：第 1-2 节、第 3-4 节、第 5-6 节、第 7 节以后
    val slotRanges = listOf(1..2, 3..4, 5..6, 7..12)

    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        // 表头：周几
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Spacer(Modifier.width(0.dp))
            week.days.forEachIndexed { i, day ->
                val isToday = day.date == today
                Text(
                    weekdayChar(i),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        slotRanges.forEachIndexed { slotIndex, range ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                week.days.forEach { day ->
                    val isToday = day.date == today
                    val items = week.lessonsOn(day.date).filter { it.startSection in range }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(22.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(
                                when {
                                    items.isNotEmpty() -> courseColor(items.first().course).copy(alpha = if (isToday) 0.95f else 0.55f)
                                    isToday -> MaterialTheme.colorScheme.primary.copy(alpha = 0.07f)
                                    else -> LocalExtraColors.current.cardAlt
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (items.size > 1) {
                            Text(
                                items.first().course.take(1),
                                style = MaterialTheme.typography.labelSmall,
                                color = LocalExtraColors.current.onAccent,
                            )
                        }
                    }
                }
            }
            // 第 2 大节之后画一条上午/下午分隔
            if (slotIndex == 1) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(LocalExtraColors.current.hairline),
                )
            }
        }
    }
}

@Composable
private fun UpcomingCard(weeks: List<Week>, week: Week?, onOpenWeek: () -> Unit) {
    val upcoming = remember(weeks, week) {
        val today = LocalDate.now().toString()
        val startIndex = if (week != null) weeks.indexOf(week).coerceAtLeast(0) else 0
        weeks.drop(startIndex)
            .flatMap { it.lessons }
            .filter { it.date > today }
            .sortedWith(compareBy({ it.date }, { it.startMinute }))
            .take(3)
    }
    Card(Modifier.fillMaxWidth()) {
        SectionHeader(title = "接下来", subtitle = if (upcoming.isEmpty()) null else "未来 ${upcoming.size} 节")
        Spacer(Modifier.height(8.dp))
        if (upcoming.isEmpty()) {
            Text(
                "本周没有更多课了",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 10.dp),
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                upcoming.forEach { lesson ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.width(62.dp)) {
                            Text(
                                LocalDate.parse(lesson.date).mdLabel(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(lesson.startTime, style = MaterialTheme.typography.titleSmall)
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(lesson.course, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                            Text(
                                lesson.place,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = onOpenWeek, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                            Text("›")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GradesSummaryCard(gpa: Double?, avg: Double?, credit: Double, onOpen: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        SectionHeader(
            title = "学业",
            action = { TextButton(onClick = onOpen, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text("全部成绩 ›") } },
        )
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth()) {
            StatValue("GPA", if (gpa != null) two(gpa) else "—")
            Spacer(Modifier.weight(1f))
            StatValue("加权均分", if (avg != null) two(avg) else "—")
            Spacer(Modifier.weight(1f))
            StatValue("总学分", trimNum(credit), "学分")
        }
    }
}
