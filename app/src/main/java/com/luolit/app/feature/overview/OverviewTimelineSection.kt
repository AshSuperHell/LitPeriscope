package com.luolit.app.feature.overview

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.component.LitStatusPill
import com.luolit.app.core.designsystem.component.emph
import com.luolit.app.core.designsystem.component.litCardPadding
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.core.designsystem.theme.CoursePalette
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme

/**
 * 课程状态卡：折叠态回答「我现在该干什么」，展开态是行程表。
 *
 * 默认**折叠**。首屏最要紧的是一眼看到结论（在上什么 / 还剩多久），
 * 展开是「我想看细节」时才做的动作；默认展开会把后面几张卡全推到屏幕外。
 *
 * 展开两支：
 *  - 有课 / 下一节：今天的时间轴，**正在上的那节课就是「现在」**；
 *  - 空闲（课上完 / 今天没课）：**下次上课**那天的课表 —— 此刻用户关心的是下一次，
 *    不是今天的流水账。
 *
 * 两支共用 [TimelineRow]，所以时间列宽、圆角、状态胶囊位置天然一致。
 */
@Composable
internal fun TimelineCard(card: OverviewCardUi.Timeline) {
    val scheme = MochiTheme.colorScheme
    // 折叠态为空（tone != 0）就是 FREE：此时没有「当前这门课」的颜色
    val free = card.headline.tone != 0
    val canExpand = !free || card.nodes.isNotEmpty() || card.panelMeta.isNotBlank()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val accent = when {
        card.colorIndex < 0 -> scheme.onSurfaceVariant
        else -> CoursePalette.tint(card.colorIndex, scheme.isDark)
    }

    // 正在上课时整张卡带一点该课的颜色：首屏第一眼就能分清「现在有课」和「现在空闲」，
    // 不用先读标题。空闲 / 下一节保持白卡，颜色留给真正发生的事。
    MochiListCard(
        colors = if (card.hasOngoing) {
            MochiListDefaults.colors(
                container = accent.copy(alpha = if (scheme.isDark) 0.18f else 0.10f),
            )
        } else {
            MochiListDefaults.colors()
        },
    ) {
        Column(Modifier.litCardPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .then(if (canExpand) Modifier.tapToToggle { expanded = !expanded } else Modifier)
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (free) {
                    FreeWordmark()
                    Spacer(Modifier.width(12.dp))
                } else {
                    // 进行中实心、下一节半透明：同一个点是「现在」，亮度和状态走
                    Box(
                        Modifier
                            .size(9.dp)
                            .background(accent.copy(alpha = if (card.hasOngoing) 1f else 0.55f), CircleShape),
                    )
                    Spacer(Modifier.width(10.dp))
                }

                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = card.headline.title,
                            style = emph(MochiTheme.textStyles.body, FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        // 徽标跟标题同一行：结论放在 detail 末尾会被省略号吃掉，
                        // 而那正是最要紧的那个数
                        if (card.headline.badge.isNotBlank()) {
                            Spacer(Modifier.width(10.dp))
                            LitStatusPill(card.headline.badge, accent)
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = card.hint,
                        style = MochiTheme.textStyles.footnote,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (canExpand) {
                    Spacer(Modifier.width(8.dp))
                    LitIcon(
                        name = if (expanded) "chevron-up" else "chevron-down",
                        size = 18.dp,
                        tint = scheme.onSurfaceVariant,
                        contentDescription = if (expanded) "收起" else "展开",
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded && canExpand,
                enter = expandVertically(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                ) + fadeIn(),
                exit = shrinkVertically(
                    animationSpec = spring(stiffness = Spring.StiffnessMedium),
                ) + fadeOut(),
            ) {
                Column {
                    Spacer(Modifier.height(14.dp))
                    PanelHeader(title = card.panelTitle, meta = card.panelMeta)
                    Spacer(Modifier.height(12.dp))
                    card.nodes.forEachIndexed { i, node ->
                        when (node) {
                            is TimelineNodeUi.Lesson -> TimelineRow(
                                node = node,
                                railTop = i > 0,
                                railBottom = i < card.nodes.lastIndex,
                                highlight = node.phase == LessonPhase.Ongoing ||
                                    (node.phase == LessonPhase.Upcoming && card.panelTitle == "下次上课" && i == 0),
                            )

                            is TimelineNodeUi.Now -> NowRow(
                                clock = node.clock,
                                free = node.free,
                                first = i == 0,
                            )
                        }
                    }
                    if (card.moreHint.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = card.moreHint,
                            style = MochiTheme.textStyles.footnote,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 彩色 FREE 字标。
 *
 * 用课程色的前四个给字母上色：不需要渐变 API，任何主题下都自动协调，
 * 也不会像纯色徽章那样在浅色主题里糊成一片。
 */
@Composable
private fun FreeWordmark() {
    val palette = CoursePalette.of(MochiTheme.colorScheme.isDark)
    Row(verticalAlignment = Alignment.CenterVertically) {
        "FREE".forEachIndexed { i, letter ->
            Text(
                text = letter.toString(),
                style = emph(MochiTheme.textStyles.titleLarge, FontWeight.Black),
                color = palette[i.mod(palette.size)],
            )
        }
    }
}

/** 展开区顶部：「今天」+「4 节」这类。 */
@Composable
private fun PanelHeader(title: String, meta: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            style = emph(MochiTheme.textStyles.footnote, FontWeight.SemiBold),
            color = MochiTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = meta,
            style = MochiTheme.textStyles.footnote,
            color = MochiTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 时间列宽度：两支分支共用，展开后左右对齐才一致。 */
private val TIME_COLUMN = 56.dp

/** 线路列宽度。 */
private val RAIL_COLUMN = 22.dp

/**
 * 行程表的一行：时间列 + 线路 + 课程块。
 *
 * 今天与下次上课两支共用这里，所以两处的行高、圆角、状态胶囊、meta 行位置天然一致
 * —— 以前它们是两套独立实现，改一处文案就漏一处。
 */
@Composable
private fun TimelineRow(
    node: TimelineNodeUi.Lesson,
    railTop: Boolean,
    railBottom: Boolean,
    highlight: Boolean,
) {
    val scheme = MochiTheme.colorScheme
    val color = CoursePalette.tint(node.colorIndex, scheme.isDark)
    val done = node.phase == LessonPhase.Done
    val muted = scheme.onSurfaceVariant

    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.width(TIME_COLUMN).padding(top = 4.dp)) {
            Text(
                text = node.startTime,
                style = emph(MochiTheme.textStyles.footnote, FontWeight.SemiBold),
                // 还没到的课时间压淡；被高亮那行（上课中 / 下次首节）照常提亮
                color = if (done) muted else scheme.onSurface,
                maxLines = 1,
            )
            Text(
                text = node.endTime,
                style = MochiTheme.textStyles.footnote,
                color = muted.copy(alpha = 0.7f),
                maxLines = 1,
            )
        }

        // 线路：圆点锚定在课程块标题的中线上（块内边距 9dp + 首行半高约 10dp）
        Canvas(Modifier.width(RAIL_COLUMN).fillMaxHeight()) {
            val cx = size.width / 2f
            val cy = 19.dp.toPx()
            val line = color.copy(alpha = if (done) 0.45f else 0.9f)
            if (railTop) drawLine(line, Offset(cx, 0f), Offset(cx, cy), 3.dp.toPx())
            if (railBottom) drawLine(line, Offset(cx, cy), Offset(cx, size.height), 3.dp.toPx())
            when (node.phase) {
                // 上课中：明显更大的圆环，标出「此刻就在这一节」
                LessonPhase.Ongoing -> {
                    drawCircle(color.copy(alpha = 0.18f), 9.dp.toPx(), Offset(cx, cy))
                    drawCircle(color, 5.dp.toPx(), Offset(cx, cy))
                    drawCircle(scheme.surface, 2.dp.toPx(), Offset(cx, cy))
                }

                LessonPhase.Done -> {
                    drawCircle(line, 4.dp.toPx(), Offset(cx, cy))
                    drawCircle(scheme.surface.copy(alpha = 0.85f), 1.6.dp.toPx(), Offset(cx, cy))
                }

                LessonPhase.Upcoming -> {
                    drawCircle(scheme.surface, 5.dp.toPx(), Offset(cx, cy))
                    drawCircle(color.copy(alpha = 0.55f), 5.dp.toPx(), Offset(cx, cy), style = Stroke(2.dp.toPx()))
                }
            }
        }

        Spacer(Modifier.width(10.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = 10.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(color.copy(alpha = if (highlight) 0.13f else 0.05f))
                .padding(horizontal = 12.dp, vertical = 9.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = node.course,
                    style = emph(MochiTheme.textStyles.footnote, FontWeight.SemiBold),
                    color = when {
                        node.phase == LessonPhase.Ongoing -> color
                        done -> muted
                        else -> scheme.onSurface
                    },
                    // 课程名只占一行：两行会把时间轴撑得参差不齐
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (node.pill.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    LitStatusPill(
                        text = node.pill,
                        color = when (node.phase) {
                            LessonPhase.Ongoing -> color
                            LessonPhase.Done -> muted
                            LessonPhase.Upcoming -> scheme.primary
                        },
                    )
                }
            }
            val meta = listOf(node.sectionLabel, node.place)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            if (meta.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = meta,
                    style = MochiTheme.textStyles.footnote,
                    color = muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            node.footer?.let { footer ->
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(5.dp).background(color, CircleShape))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = footer,
                        style = emph(MochiTheme.textStyles.footnote, FontWeight.SemiBold),
                        color = color,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * 「现在」分隔行：一条虚线 + 小圆环。
 *
 * 压成一条分隔线而不是一行大元素：以前它带 20sp 时间和 14dp 大圆环，课间时
 * 看着像又一节课。现在只负责标记位置 —— 状态已经由徽标和课程行说清楚了。
 */
@Composable
private fun NowRow(clock: String, free: Boolean, first: Boolean) {
    val primary = MochiTheme.colorScheme.primary
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = clock,
            style = emph(MochiTheme.textStyles.footnote, FontWeight.SemiBold),
            color = primary,
            maxLines = 1,
            modifier = Modifier.width(TIME_COLUMN),
        )
        Canvas(Modifier.width(RAIL_COLUMN).fillMaxHeight()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            drawLine(
                color = primary.copy(alpha = 0.45f),
                start = Offset(cx, if (first) cy else 0f),
                end = Offset(cx, size.height),
                strokeWidth = 1.6.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
            )
            drawCircle(primary.copy(alpha = 0.16f), 7.dp.toPx(), Offset(cx, cy))
            drawCircle(primary, 3.2.dp.toPx(), Offset(cx, cy), style = Stroke(2.dp.toPx()))
        }
        Spacer(Modifier.width(10.dp))
        Row(
            modifier = Modifier.weight(1f).padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "现在",
                style = emph(MochiTheme.textStyles.footnote, FontWeight.SemiBold),
                color = primary,
            )
            if (free) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "· FREE",
                    style = MochiTheme.textStyles.footnote,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
