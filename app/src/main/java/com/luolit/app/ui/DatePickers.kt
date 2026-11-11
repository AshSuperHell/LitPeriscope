package com.luolit.app.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.luolit.app.data.Week
import com.luolit.app.ui.theme.Dim
import java.time.LocalDate

/* ------------------------------------------------------------------ */
/* 课表：顶部周次入口                                                  */
/* ------------------------------------------------------------------ */

/**
 * 课表页顶部的周次选择。
 *
 * 曾经这里是「‹ 第 12 周 ›」两个箭头，一次挪一周：想从第 3 周翻到第 15 周要点 12 下，
 * 而且箭头本身只是个圆圈，看不出还能点开整学期列表。后来改成下拉框 + 一个独立弹窗，
 * 但那个弹窗和考试页的学期下拉又不长一样 —— 同一类操作在三个页面三副面孔。
 *
 * 现在整条就是通用下拉（[DropdownSelect]）：选项里带日期、节数、本周/含今天标记，
 * 点开就停在下拉框正下方，行为和学期选择完全一致。
 */
@Composable
fun WeekSelector(
    weeks: List<Week>,
    index: Int,
    currentWeek: Int,
    onPick: (Int) -> Unit,
    onNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val week = weeks.getOrNull(index) ?: return
    val isCurrent = week.no == currentWeek
    val todayIso = LocalDate.now().toString()

    val options = weeks.mapIndexed { i, w ->
        val range = "${LocalDate.parse(w.monday).mdLabel()} – ${LocalDate.parse(w.sunday).mdLabel()}"
        val courses = w.lessons.map { it.course }.distinct().size
        SelectOption(
            key = i.toString(),
            title = "第 ${w.no} 周",
            detail = "$range · ${w.lessons.size} 节 · $courses 门",
            badge = when {
                w.no == currentWeek -> "本周"
                w.days.any { it.date == todayIso } -> "含今天"
                else -> null
            },
        )
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DropdownSelect(
            options = options,
            selectedKey = index.toString(),
            onPick = { key -> key.toIntOrNull()?.let(onPick) },
            placeholder = "选择周次",
            summary = "共 ${weeks.size} 教学周",
            modifier = Modifier.weight(1f),
            // 一学期 18~20 周，菜单放到 420dp 大约能看见一半，其余滚动
            maxMenuHeight = 420.dp,
        )
        if (!isCurrent) {
            Spacer(Modifier.width(Dim.md))
            ActionButton(text = "回到本周", onClick = onNow)
        }
    }
}
