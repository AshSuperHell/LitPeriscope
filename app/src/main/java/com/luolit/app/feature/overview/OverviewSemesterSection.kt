package com.luolit.app.feature.overview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.component.emph
import com.luolit.app.core.designsystem.component.litCardPadding
import com.luolit.app.core.designsystem.theme.CoursePalette
import ui.feice.mochi.basic.MochiProgressBar
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme

/**
 * 学期进度卡：一排小竖条代表每周，高度是那一周的课量。
 *
 * 竖条高度用**相对刻度**（最满的一周 = 1、最闲的周 = 0.18），不是「课量 / 最满」的
 * 绝对刻度：一学期里每周往往只差几节，绝对刻度下高度只差几 dp，眼睛看不出起伏。
 *
 * 点击小条**跳转到那一周的课表**。重构前的旧界面用的是「长按拖动预览 + 上滑确认」，
 * 那套手势是为了回避「一格才十几 dp、一抖就翻页」的问题；但概览现在是独立一页
 * （不是 pager 的第一页），点错了滑回来只要一下，手势的复杂度就不再值得了。
 * 26 周 × 每格约 12dp 宽，点准的难度比拖动低得多。
 */
@Composable
internal fun SemesterCard(card: OverviewCardUi.Semester, onJumpToWeek: (Int) -> Unit) {
    val scheme = MochiTheme.colorScheme
    val progress = card.progress
    MochiListSection(header = "学期进度") {
        Column(Modifier.litCardPadding()) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = "第 ${progress.currentNo} 周",
                    style = emph(MochiTheme.textStyles.titleLarge, FontWeight.Bold),
                    color = scheme.primary,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "共 ${progress.total} 周",
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                // 右端只放学期代号：完整写法十几个字会把左边挤掉一行
                if (card.shortTerm.isNotBlank()) {
                    Text(
                        text = card.shortTerm,
                        style = MochiTheme.textStyles.footnote,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            MochiProgressBar(progress.percent / 100f)
            Spacer(Modifier.height(6.dp))
            Row {
                Text(
                    text = "已过 ${progress.percent}%",
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "还有 ${(progress.total - progress.elapsedWeeks).coerceAtLeast(0)} 周",
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(12.dp))
            // 每周课量的柱状图：高度承载信息，所以下方必须有周次刻度能对上号。
            //
            // 点击区是**整列**（顶到 BAR_AREA），不是那根竖条：最矮的一周只有约 8dp 高，
            // 让用户去点 8dp 的色块等于让他点不中。整列可点之后，瞄准的是「第几周」
            // 这个位置，与看到的信息一致。
            Row(
                modifier = Modifier.fillMaxWidth().height(BAR_AREA),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                card.loads.forEachIndexed { i, load ->
                    val isCurrent = i == progress.index
                    val isPast = i < progress.index
                    val color = when {
                        isCurrent -> scheme.primary
                        isPast -> scheme.primary.copy(alpha = 0.42f)
                        else -> scheme.outlineVariant
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .tapToActivate { onJumpToWeek(i) },
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(BAR_HEIGHT * load.ratio)
                                .clip(RoundedCornerShape(2.dp))
                                .background(color),
                        )
                    }
                }
            }
        }
    }
}

/** 柱状图区域高度：固定值，卡片不随数据抖动。 */
private val BAR_AREA = 46.dp

/** 单根竖条的最大高度。 */
private val BAR_HEIGHT = 42.dp

/**
 * 「这一周」缩略课表：7 列 × 4 大节的网格。
 *
 * 之前试过柱状图，也试过一天一格的色条：前者看不出具体节次，后者看不出一天里的
 * 时间分布。这里直接按「第几大节 × 周几」排格子，和课表页一一对应，一眼能看出
 * 空档在哪、哪天满。
 */
@Composable
internal fun ThisWeekCard(card: OverviewCardUi.ThisWeek, onOpenTarget: (OverviewTarget) -> Unit) {
    val scheme = MochiTheme.colorScheme
    MochiListSection(header = "这一周", footer = card.range) {
        Column(
            Modifier
                .litCardPadding()
                .tapToActivate { onOpenTarget(OverviewTarget.Schedule) },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // 表头：周几的单字
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                card.days.forEach { day ->
                    Text(
                        text = day.weekdayChar,
                        // Mochi 的 Text 没有 textAlign 参数，对齐方式写进 TextStyle；
                        // 今天那一列加粗 + 主题色，和下方主色柱、考试倒计时同一套强调
                        style = emph(
                            MochiTheme.textStyles.footnote.copy(textAlign = TextAlign.Center),
                            if (day.isToday) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (day.isToday) scheme.primary else scheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            // 4 行 × 7 列
            repeat(SLOT_ROWS) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    card.days.forEach { day ->
                        val slot = day.slots.getOrNull(row) ?: WeekSlotUi(0, 0, "")
                        val filled = slot.count > 0
                        val tint = CoursePalette.tint(slot.colorIndex, scheme.isDark)
                        // 浅色主题的课程色是粉彩（浅黄、浅绿），白字压上去几乎看不清；
                        // 按色块亮度选黑/白，深色主题里则始终是白字
                        val onTint = if (tint.luminance() > 0.5f) Color(0xFF1B1B1F) else Color.White
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(22.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    when {
                                        filled -> tint.copy(alpha = if (day.isToday) 0.95f else 0.55f)
                                        day.isToday -> scheme.primary.copy(alpha = 0.07f)
                                        else -> scheme.surfaceContainerHigh
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (slot.initial.isNotBlank()) {
                                Text(
                                    text = slot.initial,
                                    style = MochiTheme.textStyles.footnote,
                                    color = onTint,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 网格行数：4 大节。 */
private const val SLOT_ROWS = 4
