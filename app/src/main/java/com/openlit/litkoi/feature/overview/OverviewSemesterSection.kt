package com.openlit.litkoi.feature.overview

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
import com.openlit.litkoi.core.designsystem.component.LitCardTitle
import com.openlit.litkoi.core.designsystem.component.emph
import com.openlit.litkoi.core.designsystem.component.litCardPadding
import com.openlit.litkoi.core.designsystem.theme.CoursePalette
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun SemesterCard(card: OverviewCardUi.Semester, onJumpToWeek: (Int) -> Unit) {
    val scheme = MochiTheme.colorScheme
    val progress = card.progress
    MochiListSection {
        Column(Modifier.litCardPadding()) {
            LitCardTitle("学期进度")
            Spacer(Modifier.height(8.dp))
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
                if (card.shortTerm.isNotBlank()) {
                    Text(
                        text = card.shortTerm,
                        style = MochiTheme.textStyles.footnote,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            //每周课量的柱状图：高度承载信息，所以下方必须有周次刻度能对上号。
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

private val BAR_AREA = 46.dp

private val BAR_HEIGHT = 42.dp

@Composable
internal fun ThisWeekCard(card: OverviewCardUi.ThisWeek, onOpenTarget: (OverviewTarget) -> Unit) {
    val scheme = MochiTheme.colorScheme
    MochiListSection(footer = card.range) {
        Column(
            Modifier
                .litCardPadding()
                .tapToActivate { onOpenTarget(OverviewTarget.Schedule) },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            LitCardTitle("这一周")
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                card.days.forEach { day ->
                    Text(
                        text = day.weekdayChar,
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
            repeat(SLOT_ROWS) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    card.days.forEach { day ->
                        val slot = day.slots.getOrNull(row) ?: WeekSlotUi(0, 0, "")
                        val filled = slot.count > 0
                        val tint = CoursePalette.tint(slot.colorIndex, scheme.isDark)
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

private const val SLOT_ROWS = 4
