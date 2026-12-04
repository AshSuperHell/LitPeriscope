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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.composed
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.core.designsystem.icon.LitSettingsButton
import com.luolit.app.core.designsystem.theme.CoursePalette
import com.luolit.app.core.designsystem.theme.LitTheme
import com.luolit.app.model.RechargeTarget
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiProgressBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSectionHeader
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.theme.MochiTheme

/**
 * 概览页：首页，卡片按用户排布逐张画。
 *
 * 形态沿用重构前的首页（问候语大标题 + 一排状态卡 + 学期进度 + 这一周），
 * 组件全部换成 Mochi。数据与「哪张卡有内容」都在 [overviewUiStateOf] 里算完，
 * 这里只负责画与转发意图。
 *
 * 卡片的顺序与显隐来自 [OverviewLayout]，页面**不再自己决定顺序** —— 用户可以把
 * 「这一周」拖到第一张，也可以把澡堂关掉。所以这里只有一个 `cards.forEach`，
 * 没有硬编码的排版。
 */
@Composable
fun OverviewScreen(
    state: OverviewUiState,
    onRefresh: () -> Unit,
    onJumpToWeek: (Int) -> Unit,
    onOpenTarget: (OverviewTarget) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenRecharge: (RechargeTarget) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.isLoading) {
        MochiLargeTitleScaffold(title = "概览", modifier = modifier) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(top = 120.dp),
                contentAlignment = Alignment.Center,
            ) {
                MochiActivityIndicator(size = 32.dp)
            }
        }
        return
    }

    OverviewContent(
        state = state,
        onRefresh = onRefresh,
        onJumpToWeek = onJumpToWeek,
        onOpenTarget = onOpenTarget,
        onOpenSettings = onOpenSettings,
        onOpenRecharge = onOpenRecharge,
        modifier = modifier,
    )
}

@Composable
private fun OverviewContent(
    state: OverviewUiState,
    onRefresh: () -> Unit,
    onJumpToWeek: (Int) -> Unit,
    onOpenTarget: (OverviewTarget) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenRecharge: (RechargeTarget) -> Unit,
    modifier: Modifier,
) {
    val refreshing = rememberUpdatedState(state.isRefreshing)

    MochiLazyLargeTitleScaffold(
        title = state.greeting,
        subtitle = state.dateLabel,
        modifier = modifier,
        actions = {
            // 右上角放设置，不放刷新：下拉已经是刷新，两个入口是重复的，
            // 而设置是低频但必须够得着 —— 底部标签栏腾出来给了四个高频页。
            // 这也是 Mochi 示例里的用法（AboutButton：右上角一个圆按钮推入新页）。
            LitSettingsButton(onClick = onOpenSettings)
        },
        onRefresh = {
            onRefresh()
            // 让下拉指示器跟着真实请求结束，而不是调用后立刻收起
            val started = withTimeoutOrNull(1_500) {
                snapshotFlow { refreshing.value }.first { it }
            }
            if (started == true) {
                withTimeoutOrNull(30_000) {
                    snapshotFlow { refreshing.value }.first { !it }
                }
            }
        },
    ) {
        overviewItems(
            state = state,
            onJumpToWeek = onJumpToWeek,
            onOpenTarget = onOpenTarget,
            onOpenRecharge = onOpenRecharge,
        )
    }
}

private fun LazyListScope.overviewItems(
    state: OverviewUiState,
    onJumpToWeek: (Int) -> Unit,
    onOpenTarget: (OverviewTarget) -> Unit,
    onOpenRecharge: (RechargeTarget) -> Unit,
) {
    // 只读 / 出错先说清楚，但**不挡内容** —— 课表、余额这些离线也有用。
    //
    // 没有缓存时不说「正在浏览缓存」：缓存是空的，这句话会让人以为下面本该有东西。
    if (state.readOnly) {
        item(key = "read-only") {
            MochiListSection {
                MochiListRow(
                    title = when {
                        state.expired -> "登录已失效"
                        state.hasSnapshot -> "未登录，正在浏览缓存"
                        else -> "未登录"
                    },
                    subtitle = when {
                        state.expired && state.hasSnapshot -> "数据来自本地缓存，重新登录后才会更新"
                        state.expired -> "本机没有可显示的缓存，重新登录后才会拉取数据"
                        state.hasSnapshot -> "本机还没有登录过，数据可能不是最新的"
                        else -> "登录后才会拉到课表、余额和考试"
                    },
                    leading = { LitIcon(LitIcons.Cache) },
                )
            }
        }
    }

    // 刷新结果：只画 [OverviewUiState.refreshNotice]，**不拿 [OverviewUiState.error] 兜底**。
    //
    // error 是「上一次刷新时某个账户报了错」，它会一直挂在状态里，直到下一次刷新成功。
    // 拿它当常驻横幅有两个问题，都是真机上看到的：
    //  1. 说的是过去的事。教务早已刷成功、课表已经是新的，顶上还写着「刷新失败」；
    //  2. 说的是别处的事。校园卡过期这件事，余额卡里已经用红字「登录已失效」讲过了
    //     （就在数字底下，比横幅更靠近它描述的东西），顶上再说一遍只是噪音。
    //
    // notice 是瞬时的（2~4 秒后自己收起），只在用户刚下拉完那一刻出现 —— 那才是
    // 「这次刷新怎么了」需要被回答的时刻。之后长期的事实由 readOnly 提示与各卡片承载。
    //
    // 这里**不做任何文案判断**：标题、正文、图标全都由 mapper 决定。页面要是自己
    // 判「这次成功了几成」，就得知道 jw / card 各自的授权结果，那是业务知识。
    val notice = state.refreshNotice
    if (notice != null) {
        item(key = "refresh-notice") {
            MochiListSection {
                MochiListRow(
                    title = notice.title,
                    subtitle = notice.text,
                    leading = {
                        LitIcon(
                            when (notice.tone) {
                                RefreshNotice.Tone.Ok -> LitIcons.Success
                                RefreshNotice.Tone.Warn -> LitIcons.Warning
                                // 中性说明不用警告图标：用户没做错任何事
                                RefreshNotice.Tone.Notice -> LitIcons.Cache
                            },
                        )
                    },
                )
            }
        }
    }

    if (state.isEmpty && state.cards.isEmpty()) {
        // 一张卡都没有。三种原因，说法必须分开 —— 用户看到的第一句话决定了
        // 他是去登录、去下拉刷新，还是以为学校今天停课：
        //  - 有缓存但登录失效 / 从没登录：数据在，只是旧的；
        //  - 没缓存：本机压根没数据，得先登录；
        //  - 有缓存、也读到了：那就是确实没内容（比如学期还没开始）。
        val title: String
        val message: String
        when {
            state.readOnly && state.expired -> {
                title = "登录已失效"
                message = "缓存里没有可显示的内容。重新登录后会拉取课表、余额和考试。"
            }

            state.readOnly -> {
                title = "还没有登录"
                message = "登录后这里会显示课程状态、余额、考试倒计时和学期进度。"
            }

            state.hasSnapshot -> {
                title = "暂时没有内容"
                message = "教务还没有发布这学期的数据，过些天再来看看。"
            }

            else -> {
                title = "还没有数据"
                message = "下拉刷新试试。如果一直没反应，去「设置」里检查登录状态。"
            }
        }
        item(key = "empty") {
            MochiEmptyState(
                title = title,
                message = message,
                icon = { LitIcon(LitIcons.Overview, size = 44.dp) },
            )
        }
        return
    }

    // 逐张画：key 用区块名。上移下移是同一张卡换位置，key 让 Compose
    // 认得出是同一条内容，滚动位置与卡片内部状态（比如展开与否）跟着走
    state.cards.forEach { card ->
        item(key = card.section.name) {
            when (card) {
                is OverviewCardUi.Timeline -> TimelineCard(card)
                is OverviewCardUi.Balance -> BalanceCard(card, onOpenTarget, onOpenRecharge)
                is OverviewCardUi.Power -> PowerCard(card, onOpenRecharge)
                is OverviewCardUi.Bath -> BathCard(card, onOpenTarget)
                is OverviewCardUi.Checkin -> CheckinCard(card, onOpenTarget)
                is OverviewCardUi.Exams -> ExamsCard(card, onOpenTarget)
                is OverviewCardUi.Semester -> SemesterCard(card, onJumpToWeek)
                is OverviewCardUi.ThisWeek -> ThisWeekCard(card, onOpenTarget)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 课程状态卡
// ---------------------------------------------------------------------------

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
private fun TimelineCard(card: OverviewCardUi.Timeline) {
    val scheme = MochiTheme.colorScheme
    // 折叠态为空（tone != 0）就是 FREE：此时没有「当前这门课」的颜色
    val free = card.headline.tone != 0
    val canExpand = !free || card.nodes.isNotEmpty() || card.panelMeta.isNotBlank()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val accent = when {
        card.colorIndex < 0 -> scheme.onSurfaceVariant
        else -> CoursePalette.tint(card.colorIndex, scheme.isDark)
    }

    MochiListCard {
        Column(Modifier.mochiCardPadding()) {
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
                            StatusPill(card.headline.badge, accent)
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
                    StatusPill(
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

// ---------------------------------------------------------------------------
// 校园卡 / 电费 / 澡堂 / 查寝
// ---------------------------------------------------------------------------

/** 校园卡余额：中间一个大数字，下面一行卡号，右下角是读到时间。 */
@Composable
private fun BalanceCard(
    card: OverviewCardUi.Balance,
    onOpenTarget: (OverviewTarget) -> Unit,
    onOpenRecharge: (RechargeTarget) -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    MochiListSection(header = "校园卡余额") {
        // 这张卡**必须点得动**：红字「登录已失效」就写在这里，用户自然想点它。
        // 落点是设置 → 账户分组页（那里有「统一身份」一行可以重新绑定），
        // 而不是设置首页 —— 让用户再找一层就是又一次「点了没反应」。
        Column(
            Modifier
                .mochiCardPadding()
                .tapToActivate { onOpenTarget(OverviewTarget.Card) },
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = if (card.balance.isBlank()) "—" else card.balance,
                    style = emph(MochiTheme.textStyles.largeTitle, FontWeight.Bold),
                    // 过期但有用：数字压暗而不是抹掉，配合下面那行「上次读到…」
                    color = if (card.failed) scheme.onSurfaceVariant else scheme.onSurface,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "元",
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                Spacer(Modifier.weight(1f))
                if (card.busy) MochiActivityIndicator(size = 16.dp)
                // 充值按钮放在金额这一行的右端：它是「对这个数字做的事」，
                // 离数字越近越清楚。放卡底会被当成整卡动作的一部分。
                //
                // 只在**能充的时候**出现：未绑定 / 会话失效时不画，
                // 否则点下去必然弹「请重新登录」—— 那是在错误的地方放一个假按钮。
                if (card.canRecharge) {
                    MochiBarButton(
                        text = "充值",
                        onClick = { onOpenRecharge(RechargeTarget.Card) },
                        enabled = !card.recharging,
                    )
                }
            }
            if (card.holder.isNotBlank() || card.detail.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = listOf(card.holder, card.detail).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val note = when {
                card.failed -> "登录已失效，${card.staleLabel.ifBlank { "数字可能不准" }}"
                card.staleLabel.isNotBlank() -> card.staleLabel
                else -> ""
            }
            if (note.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = note,
                    style = MochiTheme.textStyles.footnote,
                    color = if (card.failed) scheme.error else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 寝室电费：剩余度数 + 折合金额，下面一条预测。 */
@Composable
private fun PowerCard(
    card: OverviewCardUi.Power,
    onOpenRecharge: (RechargeTarget) -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    MochiListSection(header = "寝室电费") {
        Column(Modifier.mochiCardPadding()) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = if (card.kwh.isBlank()) "—" else card.kwh,
                    style = emph(MochiTheme.textStyles.titleLarge, FontWeight.Bold),
                    color = scheme.onSurface,
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    text = "度",
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                Spacer(Modifier.weight(1f))
                if (card.busy) {
                    MochiActivityIndicator(size = 16.dp)
                } else {
                    if (card.money.isNotBlank()) {
                        Text(
                            text = "¥${card.money}",
                            style = emph(MochiTheme.textStyles.body, FontWeight.SemiBold),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    // 与余额卡同一个位置、同一个名字：两处充值在界面上是同一件事，
                    // 不该一处写成「充值」、另一处写成「去缴费」
                    if (card.canRecharge) {
                        Spacer(Modifier.width(8.dp))
                        MochiBarButton(
                            text = "充值",
                            onClick = { onOpenRecharge(RechargeTarget.Power) },
                            enabled = !card.recharging,
                        )
                    }
                }
            }
            val sub = listOf(card.room, card.forecast)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            if (sub.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = sub,
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (card.staleLabel.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = card.staleLabel,
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 澡堂用水码。
 *
 * 用水码本身是这个 App 里少数「要对着念出来」的数字，所以它单独占一行、
 * 用等宽感强的粗体大字，而不是塞进某一行的小字里。
 *
 * 整卡可点，落地是澡堂页 —— 要续约、退订、看别的时段空位都在那一页。
 */
@Composable
private fun BathCard(card: OverviewCardUi.Bath, onOpenTarget: (OverviewTarget) -> Unit) {
    val scheme = MochiTheme.colorScheme
    MochiListSection(header = "澡堂用水码") {
        Column(
            Modifier
                .mochiCardPadding()
                .tapToActivate { onOpenTarget(OverviewTarget.Bath) },
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = card.code.ifBlank { "—" },
                    style = emph(MochiTheme.textStyles.titleLarge, FontWeight.Bold),
                    color = scheme.primary,
                )
                Spacer(Modifier.weight(1f))
                if (card.remaining.isNotBlank()) {
                    StatusPill(card.remaining, scheme.primary)
                }
            }
            val sub = listOf(card.place, card.timeRange)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            if (sub.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = sub,
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            card.freeTerminals?.let { free ->
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (free > 0) "这个时段还有 $free 个空位" else "这个时段已经满了",
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 智能查寝：一行状态 + 距离。
 *
 * 整卡可点，落地是查寝页 —— 签到、重新定位、看为什么不能签都在那一页。
 * 卡上不给「签到」按钮：签到要核对位置，摆在首页上会让人盲点。
 */
@Composable
private fun CheckinCard(card: OverviewCardUi.Checkin, onOpenTarget: (OverviewTarget) -> Unit) {
    val scheme = MochiTheme.colorScheme
    MochiListSection(header = "智能查寝") {
        Row(
            modifier = Modifier
                .mochiCardPadding()
                .tapToActivate { onOpenTarget(OverviewTarget.Checkin) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 签到与否用图标表达，比一个「已签到」标签更快认
            LitIcon(
                name = if (card.signed) LitIcons.Success else LitIcons.Pending,
                size = 22.dp,
                tint = if (card.signed) scheme.primary else scheme.onSurfaceVariant,
                filled = card.signed,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = card.statusText,
                    style = emph(MochiTheme.textStyles.body, FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = listOf(card.signedAt, card.distance)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                if (sub.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = sub,
                        style = MochiTheme.textStyles.footnote,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 考试倒计时
// ---------------------------------------------------------------------------

/**
 * 考试倒计时卡。
 *
 * 第一场唱主角：左侧课程与时间地点，右侧是倒计时大字。其后最多两场压成一行小字，
 * 够判断「紧接着还有没有别的」，详情在考试页。
 */
@Composable
private fun ExamsCard(card: OverviewCardUi.Exams, onOpenTarget: (OverviewTarget) -> Unit) {
    val scheme = MochiTheme.colorScheme
    val subtitle = if (card.rest.isEmpty()) null else "接下来 ${card.rest.size + 1} 场"
    MochiListSection(header = "考试倒计时", footer = subtitle) {
        Column(
            Modifier
                .mochiCardPadding()
                .tapToActivate { onOpenTarget(OverviewTarget.Exams) },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = card.next.course,
                            style = emph(MochiTheme.textStyles.body, FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (card.next.note.isNotBlank()) {
                            Spacer(Modifier.width(6.dp))
                            StatusPill(card.next.note, scheme.primary)
                        }
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = card.next.schedule,
                        style = MochiTheme.textStyles.footnote,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = card.next.place,
                        style = MochiTheme.textStyles.footnote,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(12.dp))
                // 倒计时数字是这张卡的视觉主角，用主题色粗体压在右侧
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = card.next.big,
                        style = emph(
                            if (card.next.running) {
                                MochiTheme.textStyles.body
                            } else {
                                MochiTheme.textStyles.headlineMedium
                            },
                            FontWeight.Black,
                        ),
                        color = scheme.primary,
                        maxLines = 1,
                    )
                    if (card.next.unit.isNotBlank()) {
                        Text(
                            text = card.next.unit,
                            style = MochiTheme.textStyles.footnote,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (card.rest.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(scheme.outlineVariant))
                card.rest.forEach { item ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = item.course,
                            style = MochiTheme.textStyles.footnote,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (item.note.isNotBlank()) {
                            Spacer(Modifier.width(6.dp))
                            StatusPill(item.note, scheme.primary)
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = item.shortLabel,
                            style = MochiTheme.textStyles.footnote,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 学期进度
// ---------------------------------------------------------------------------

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
private fun SemesterCard(card: OverviewCardUi.Semester, onJumpToWeek: (Int) -> Unit) {
    val scheme = MochiTheme.colorScheme
    val progress = card.progress
    MochiListSection(header = "学期进度") {
        Column(Modifier.mochiCardPadding()) {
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

// ---------------------------------------------------------------------------
// 这一周
// ---------------------------------------------------------------------------

/**
 * 「这一周」缩略课表：7 列 × 4 大节的网格。
 *
 * 之前试过柱状图，也试过一天一格的色条：前者看不出具体节次，后者看不出一天里的
 * 时间分布。这里直接按「第几大节 × 周几」排格子，和课表页一一对应，一眼能看出
 * 空档在哪、哪天满。
 */
@Composable
private fun ThisWeekCard(card: OverviewCardUi.ThisWeek, onOpenTarget: (OverviewTarget) -> Unit) {
    val scheme = MochiTheme.colorScheme
    MochiListSection(header = "这一周", footer = card.range) {
        Column(
            Modifier
                .mochiCardPadding()
                .tapToActivate { onOpenTarget(OverviewTarget.Schedule) },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // 表头：周几的单字
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                card.days.forEach { day ->
                    Text(
                        text = day.weekdayChar,
                        // Mochi 的 Text 没有 textAlign 参数，对齐方式写进 TextStyle
                        style = MochiTheme.textStyles.footnote.copy(textAlign = TextAlign.Center),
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
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(22.dp)
                                .clip(RoundedCornerShape(4.dp))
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
                                    // 色块本身是饱和的，字必须用白/黑里对比度高的那个
                                    color = Color.White,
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

// ---------------------------------------------------------------------------
// 共用小件
// ---------------------------------------------------------------------------

/**
 * 状态胶囊：淡底 + 同色字，和课表页的「正在上课」同款。
 *
 * 底色透明度要按深浅分开给：浅色背景下 13% 已经能看出一个圆角块，
 * 深色背景下同样的 13% 几乎与背景同色，胶囊就只剩几个悬空的小字。
 */
@Composable
private fun StatusPill(text: String, color: Color) {
    val alpha = if (MochiTheme.colorScheme.isDark) 0.22f else 0.13f
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = alpha))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = emph(MochiTheme.textStyles.footnote, FontWeight.SemiBold),
            color = color,
            maxLines = 1,
        )
    }
}

/**
 * 卡片内容的内边距。
 *
 * 不能用 `Modifier.padding(16.dp)` 一把梭：`MochiListCard` 自己会给首末行留「首末白」
 * （依据文字与图标的测量锚点），再叠一层等量内边距就会比旁边的 `MochiListRow` 多缩进一截。
 * 这里只给左右和上下一个统一值，并把分隔线起点对齐到文字（[MochiListDefaults.RowPadding]）。
 */
@Composable
private fun Modifier.mochiCardPadding() = this.padding(
    horizontal = MochiListDefaults.RowPadding,
    vertical = 14.dp,
)

/** 给 Mochi 的字阶加粗：Mochi 的 `Text` 没有 `fontWeight` 参数，字重是字阶本身的一部分。 */
@Composable
private fun emph(style: androidx.compose.ui.text.TextStyle, weight: FontWeight) =
    style.copy(fontWeight = weight)

/**
 * 可点击（无涟漪）。
 *
 * 为什么不用 `Modifier.clickable`：它自带 Material 的 indication，会在这一页混进
 * 一层水波纹手感。这里的卡片内部是自定义内容，拿不到 `MochiListRow` 的按下高亮，
 * 所以只挂手势 + 无障碍语义，静默响应。
 *
 * `indication = null` + 空 `interactionSource` 是 Compose Foundation 支持的写法
 * （`clickable` 的 indication 参数可空），比手写 `pointerInput` 少一份手势识别代码，
 * 也自动处理了「按下后滑走取消」和读屏的 `onClick` 语义。
 */
private fun Modifier.tapNoRipple(onClick: () -> Unit): Modifier = this.composed {
    val source = remember { MutableInteractionSource() }
    clickable(
        interactionSource = source,
        indication = null,
        onClick = onClick,
    )
}

private fun Modifier.tapToActivate(onClick: () -> Unit): Modifier = this.tapNoRipple(onClick)

private fun Modifier.tapToToggle(onClick: () -> Unit): Modifier = this.tapNoRipple(onClick)

// ---------------------------------------------------------------------------
// 预览
// ---------------------------------------------------------------------------

@Preview(name = "概览 · 浅色", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun OverviewScreenPreview() {
    LitTheme(darkTheme = false, dynamicColor = false) {
        OverviewScreen(previewOverviewState, {}, {}, {}, {}, {})
    }
}

@Preview(name = "概览 · 深色", showBackground = true, widthDp = 411, heightDp = 891)
@Composable
private fun OverviewScreenDarkPreview() {
    LitTheme(darkTheme = true, dynamicColor = false) {
        OverviewScreen(previewOverviewState, {}, {}, {}, {}, {})
    }
}

private val previewOverviewState = OverviewUiState(
    greeting = "晚上好，同学",
    dateLabel = "9月7日 周一",
    cards = listOf(
        OverviewCardUi.Timeline(
            headline = StatusHeadline(
                title = "正在上课 · 编译原理",
                detail = "14:00–15:40 · 开元校区 XD415",
                badge = "还剩 65 分",
                tone = 0,
            ),
            hint = "14:00–15:40 · 开元校区 XD415",
            colorIndex = 1,
            hasOngoing = true,
            panelTitle = "今天",
            panelMeta = "4 节",
            nodes = emptyList(),
        ),
        OverviewCardUi.Balance(
            balance = "10.62",
            holder = "张三",
            detail = "20230001 · 计算机学院",
            staleLabel = "上次读到 21:23",
            busy = false,
            failed = false,
        ),
        OverviewCardUi.Exams(
            next = ExamCountdownUi(
                course = "高等数学",
                schedule = "11月17日 周二 · 09:00–11:00",
                place = "XD415 · 12 号",
                note = "期末",
                big = "5",
                unit = "天后",
                shortLabel = "5 天后",
                running = false,
            ),
            rest = emptyList(),
        ),
    ),
)