package com.luolit.app.ui

import com.luolit.app.ui.theme.Dim
import com.luolit.app.ui.theme.LocalExtraColors
import com.luolit.app.ui.theme.cardBackground
import com.luolit.app.ui.theme.courseColor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luolit.app.data.Lesson
import com.luolit.app.ui.theme.neoRaised
import com.luolit.app.data.Week
import java.time.LocalDate

/** 统一卡片：只有一个同色面 + 一组拟态影，没有描边、没有第二层底色。几何尺寸全部走 [Dim]。 */
@Composable
fun Card(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    // 拟态：没有描边、没有第二种底色，只有影子。形状由圆角和光影定。
    Column(
        // clip 放在 neoRaised **之后**：修饰符从外往里套，后面那个 clip 只裁它里面的内容，
        // 裁不到前面 neoRaised 画在外面的影子。反过来说，之前"方角楔子"的病根不是 clip，
        // 是影子被画成了「大矩形挖掉自身」的环——那个环本身就在四个圆角外留了楔子。
        modifier = modifier
            .neoRaised(Dim.cardShape)
            .clip(Dim.cardShape)
            .padding(Dim.cardPad),
        content = content,
    )
}

/** 课程卡片：左侧色条 + 课程名 + 教师/地点。 */
@Composable
fun LessonTile(
    lesson: Lesson,
    dark: Boolean,
    showTime: Boolean = true,
    highlightNow: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val color = courseColor(lesson.course)
    val isNow = highlightNow && isOngoing(lesson)
    Column(
        modifier = modifier
            .fillMaxWidth()
            // 卡片里的课 = 印在卡面上的一块色，不描边、不投影：
            // 卡面本身已经是凸面，里面再叠凸面会让层级打架。
            .clip(Dim.innerShape)
            .background(color.copy(alpha = if (dark) 0.16f else 0.10f)),
    ) {
        Row(modifier = Modifier.height(IntrinsicSize.Min)) {
            Box(
                Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(
                        color,
                        RoundedCornerShape(topStart = Dim.innerRadius, bottomStart = Dim.innerRadius),
                    ),
            )
            Column(modifier = Modifier.padding(horizontal = Dim.innerPad, vertical = Dim.md)) {
                if (showTime) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${lesson.startTime}–${lesson.endTime}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(Dim.sm))
                        Text(
                            lesson.sectionLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(Dim.hair))
                }
                Text(
                    lesson.course,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = color,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (lesson.meta.isNotBlank()) {
                    Text(
                        lesson.meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (isNow) {
                    Spacer(Modifier.height(Dim.xs))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(6.dp).background(color, CircleShape))
                        Spacer(Modifier.width(Dim.xs))
                        Text("正在上课", style = MaterialTheme.typography.labelSmall, color = color)
                    }
                }
            }
        }
    }
}

fun isOngoing(lesson: Lesson, now: Int = nowMinute()): Boolean {
    val today = LocalDate.now().toString()
    if (lesson.date != today) return false
    return now in lesson.startMinute..lesson.endMinute
}

/** 一行「标签 — 值」。设置页用，行高收紧到 8dp，避免整页被拉得太长。 */
@Composable
fun SettingRow(
    title: String,
    description: String? = null,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = Dim.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            if (!description.isNullOrBlank()) {
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(Dim.gap))
            trailing()
        }
    }
}

@Composable
fun Pill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = color.copy(alpha = 0.12f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Dim.md, vertical = Dim.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(6.dp).background(color, CircleShape))
            Spacer(Modifier.width(Dim.sm))
            // 不换行：窄处（设置页「固定」那一格）若允许折行，两个字会竖排成两行
            Text(text, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1, softWrap = false)
        }
    }
}

/** 周视图的时段定义：默认 4 大节，遇到额外节次自动追加。 */
data class Slot(val start: Int, val end: Int, val time: String, val label: String)

val defaultSlots = listOf(
    Triple(1, 2, "08:00–09:40"),
    Triple(3, 4, "10:00–11:40"),
    Triple(5, 6, "14:30–16:10"),
    Triple(7, 8, "16:30–18:10"),
)

fun slotsFor(weeks: List<Week>): List<Slot> {
    val seen = defaultSlots.map { it.first }.toMutableSet()
    val extra = ArrayList<Slot>()
    for (week in weeks) {
        for (lesson in week.lessons) {
            if (lesson.startSection in seen) continue
            if (defaultSlots.any { lesson.startSection in it.first..it.second }) continue
            if (extra.any { it.start == lesson.startSection }) continue
            seen.add(lesson.startSection)
            extra.add(Slot(lesson.startSection, lesson.endSection, "${lesson.startTime}–${lesson.endTime}", ""))
        }
    }
    val base = defaultSlots.map { Slot(it.first, it.second, it.third, "") }
    return (base + extra)
        .sortedBy { it.start }
        .mapIndexed { index, slot -> slot.copy(label = "第 ${index + 1} 大节") }
}
