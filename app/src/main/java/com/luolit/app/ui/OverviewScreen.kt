package com.luolit.app.ui

import com.luolit.app.ui.theme.Dim
import com.luolit.app.ui.theme.LocalExtraColors
import com.luolit.app.ui.theme.courseColor

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luolit.app.data.Exam
import com.luolit.app.data.ManualExam
import com.luolit.app.data.Week
import java.time.LocalDate

@Composable
fun OverviewScreen(
    state: UiState,
    vm: TaskViewModel,
    wide: Boolean,
    onLogin: () -> Unit = {},
    onRefresh: () -> Unit = {},
) {
    val data = state.snapshot?.data ?: return
    val weeks = data.weeks
    val today = LocalDate.now()
    val todayIso = today.toString()
    val week = weeks.firstOrNull { w -> w.days.any { it.date == todayIso } }
        ?: weeks.firstOrNull { it.no == data.currentWeek }
        ?: weeks.firstOrNull()
    val lessons = week?.lessonsOn(todayIso).orEmpty()
    // 首行大字：真实姓名还是昵称，由「设置 → 界面 → 概览称呼」决定。
    // 两者都缺时回落「同学」，绝不把空串或学号顶上去。
    val name = overviewName(state.nameMode, state.nickname, state.snapshot?.user?.name)
    val stats = data.grades.stat
    val now = rememberNowMinute()
    // 下次上课：扫全学期。免费状态下它是唯一要展示的内容，所以放在卡片外面算，
    // 只在「分钟变了 / 数据换了」时重算，翻页、切周都不会重复扫。
    val nextDay = remember(weeks, todayIso, now) { nextClassDay(weeks, today, now) }
    // 考试倒计时：教务考次与手动记录合并后取「还没考完」的最近几场。
    // 一场都没有时整个 item 不渲染，不留空壳卡片。
    val upcoming = remember(data.exams, state.manualExams, todayIso, now) {
        upcomingExams(
            exams = ManualExam.merge(data.exams, state.manualExams),
            today = today,
            now = now,
        )
    }

    // 首页卡片排布：顺序 + 显隐都在这里定下来，下面的渲染循环只管按序画
    val sections = state.overview.visible

    PageScaffold(
        title = "${greeting()}，$name",
        subtitle = today.fullLabel(),
        wide = wide,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            // 胶囊是浮层、不占位：底部留出它压住的高度，末尾内容才滚得上来
            contentPadding = PaddingValues(bottom = Dim.listBottom + LocalDockSpace.current),
            verticalArrangement = Arrangement.spacedBy(Dim.gap),
        ) {
            // 卡片顺序与显隐由「设置 → 概览」决定，这里只按排布逐张画。
            // key 用区块名：上移下移是「同一张卡换位置」，不是新内容，滚动位置与内部状态都跟着走。
            var i = 0
            while (i < sections.size) {
                val section = sections[i]
                // 宽屏下「这一周」与「学业」并排：两张半幅的卡各占一行太浪费横向空间。
                // 只在它们相邻且都可见时并排；用户把别的卡插到中间，就各占一行。
                val paired = wide &&
                    section == OverviewSection.ThisWeek &&
                    sections.getOrNull(i + 1) == OverviewSection.Grades

                if (paired) {
                    item(key = "ThisWeek+Grades") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(Dim.gap),
                        ) {
                            Column(Modifier.weight(1f)) {
                                WeekGlanceCard(week = week)
                            }
                            Column(Modifier.weight(1f)) {
                                GradesSummaryCard(
                                    excellent = stats.excellent,
                                    courses = stats.courses,
                                    gpa = stats.gpa,
                                )
                            }
                        }
                    }
                    i += 2
                    continue
                }

                when (section) {
                    // 顶部：课程状态时间轴（默认折叠；免费时折叠态是彩色 FREE）
                    OverviewSection.Timeline -> item(key = section.name) {
                        CourseTimelineCard(
                            lessons = lessons,
                            now = now,
                            nextDay = nextDay,
                            today = today,
                        )
                    }

                    // 考试倒计时：考前一两天最要紧，紧跟课程状态；没有待考科目时整块不出现
                    OverviewSection.Exams -> if (upcoming.isNotEmpty()) {
                        item(key = section.name) {
                            ExamCountdownCard(items = upcoming, today = today, now = now)
                        }
                    }

                    // 校园卡余额：**没数据就整块不出现**。
                    //
                    // 「有数据」= 绑过校园卡，或者曾经读到过余额。两者都没有时，这一格只是一张
                    // 「绑定后一眼看到饭卡余额」的空壳 —— 首页不摆占位，绑定入口在
                    // 设置 → 账户管理 里。曾经登录过、后来失效的仍然显示（压暗 + 上次读到时间），
                    // 那是「有数据但过期」，和「没有数据」是两件事。
                    OverviewSection.Card -> if (state.card.bound || state.card.hasBalance) {
                        item(key = section.name) {
                            CardBalanceCard(
                                card = state.card,
                                onBind = { vm.requestCardBind() },
                            )
                        }
                    }

                    // 其下：学期进度（没有周次数据时整块不出现）
                    OverviewSection.Semester -> if (weeks.isNotEmpty()) {
                        item(key = section.name) {
                            SemesterTimeline(
                                weeks = weeks,
                                termLabel = data.term.label,
                                currentNo = data.currentWeek,
                                today = today,
                                onJump = { index -> vm.onWeek(index); vm.onRoute(Route.Week) },
                            )
                        }
                    }

                    OverviewSection.ThisWeek -> item(key = section.name) {
                        WeekGlanceCard(week = week)
                    }

                    OverviewSection.Grades -> item(key = section.name) {
                        GradesSummaryCard(
                            excellent = stats.excellent,
                            courses = stats.courses,
                            gpa = stats.gpa,
                        )
                    }

                    OverviewSection.Bath -> Unit
                    OverviewSection.Checkin -> Unit
                }
                i++
            }
        }
    }
}

/**
 * 上滑确认的距离：按住后往上推过这个高度，才算「要进入这一周的课表」。
 *
 * 40dp 比 touch slop（8dp 上下）大得多，所以「横着拖到第 12 周 -> 松手」不会被当成
 * 上滑；又短到拇指不用离开卡片就能推到，不必把手指甩到屏幕另一头。
 */
private val ConfirmLift = 40.dp

/**
 * 上滑的「起手距离」：离开原点这么多之后，周次就锁死。
 *
 * 竖直上滑时手指几乎不可能走成一条直线，横向总要带几个像素；不锁的话，最后落点
 * 会被这几像素改到隔壁周，选的 12 周、进的是 11 周。
 */
private val ArmLift = 12.dp

/**
 * 学期进度卡。
 *
 * 一排小竖条代表每周，高度是那一周的课量：
 *  - 单击小条：不跳转（只作为视觉刻度，避免误触）
 *  - 长按后横向拖动：选中的那周伸长成胖矩形跟随手指，只预览、不跳转
 *  - 拖动中继续**上滑**：才进入目标周的课表，松手生效
 *
 * 为什么松手不再直接跳转：条子一格只有十几 dp 宽，长按拖动时手指一抖就会翻页；
 * 概览是 pager 的第一页，翻错了还得再滑回来，一来一回两次。上滑是个和「横向选周」
 * 完全不同的方向，既不会误触，又保留了「按住不放就已经在选周」的连贯手感。
 */
@Composable
internal fun SemesterTimeline(
    weeks: List<Week>,
    termLabel: String,
    currentNo: Int,
    today: LocalDate,
    onJump: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val progress = semesterProgress(weeks, currentNo, today) ?: return
    // 每周课量决定竖条高度：先把整学期的课量折算出比例，避免每帧重复算
    val loads = remember(weeks) { weekLoads(weeks) }
    var stripWidth by remember { mutableStateOf(0f) }
    var dragIndex by remember { mutableIntStateOf(-1) }
    // 手指离按下点往上走了多少像素；只在「按住拖动」期间有值，用来算上滑进度
    var liftPx by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val confirmPx = with(density) { ConfirmLift.toPx() }
    val armPx = with(density) { ArmLift.toPx() }
    // 按住与推够各震一下：手指正压着条子，眼睛看不见提示文字变没变
    val haptics = LocalHaptics.current

    val focusIndex = if (dragIndex in weeks.indices) dragIndex else progress.index

    Card(modifier = modifier.fillMaxWidth()) {
        // 巨大的百分比数字作为卡片背景：粗体、极淡的主题色，铺满整张卡片。
        //
        // 布局策略（防止数字把卡片撑大，也防止数字被裁剪）：
        //  1. 前景 Column 正常排布，决定卡片大小（与无数字时一致）
        //  2. Column 用 onSizeChanged 上报实际高度
        //  3. 背景数字按「卡片宽 × 高」双方向自适应字号，取较小者，
        //     保证数字完整画在卡片内；matchParentSize + clipToBounds 兜底
        var cardHeightDp by remember { mutableStateOf(0.dp) }
        BoxWithConstraints {
            // 宽度方向：字符宽约为字号的 0.58 倍
            val charCount = "${progress.percent}%".length
            val byWidth = ((maxWidth / charCount) / 0.58f).coerceAtMost(260.dp)
            // 高度方向：按前景实际高度算，行高约为字号的 1.0 倍
            val byHeight = cardHeightDp.coerceAtLeast(64.dp)
            val fittedDp = minOf(byWidth, byHeight)
            val fontSize = with(density) { fittedDp.toSp() }

            Column(
                modifier = Modifier.onSizeChanged {
                    cardHeightDp = with(density) { it.height.toDp() }
                },
            ) {
                // 标题 = 「第 X 周 N 节」：把原来的「学期进度」和下面那行周次合并成一行。
                // **只有这一份**——不搞两个重复的周次显示。拖动进度条时 X 实时跟随手指，
                // 上滑提示挂在这一行的右端（手指按住条子时，写在条子下方会被手掌挡住）；
                // 平时右端显示学期代号，按住时让位给提示。
                val focusWeek = weeks.getOrNull(focusIndex)
                val dragging = dragIndex >= 0
                val focusLoad = loads.getOrNull(focusIndex)?.lessons ?: 0
                Row(
                    modifier = Modifier.fillMaxWidth().height(30.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "第 ${focusWeek?.no ?: progress.currentNo} 周",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                    if (focusLoad > 0) {
                        Spacer(Modifier.width(Dim.md))
                        Text(
                            "$focusLoad 节",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (dragging) {
                        // 只在按住时出现：平时这行右端是学期代号，不占地方也不用教人「怎么用」
                        SemesterHint(
                            targetNo = focusWeek?.no ?: progress.currentNo,
                            lift = { liftPx },
                            confirmPx = confirmPx,
                        )
                    } else {
                        // 右端只放学期代号：「2026-2027 学年第一学期」有十几个字，
                        // 会把左边的「第 10 周」挤掉一行。缩写后是 2026-2027-S1，
                        // 一眼知道是哪个学年、第几学期，长度也只有原来的一半。
                        Text(
                            shortTermLabel(termLabel),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.height(Dim.sm))

                val barHeight = 44.dp
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(barHeight + 10.dp)
                        .testTag("semesterStrip")
                        .onSizeChanged { stripWidth = it.width.toFloat() }
                        // 点击、长按、拖动只能挂一个 pointerInput：多个并存时点击检测会先吃掉
                        // down 事件，长按永远等不到超时。这里用一个状态机把三种手势串成一条线。
                        // haptics 也是 key：它随开关换新对象，旧闭包里那个是「开」的，
                        // 不重启的话关掉震动后拖动进度条照样会震
                        .pointerInput(weeks.size, haptics) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val startIndex = indexAt(down.position.x, stripWidth, weeks.size)
                                    ?: return@awaitEachGesture

                                // 按满 longPressTimeout 仍未抬手 → 进入拖动；提前抬手 → 单击，什么都不做
                                val longPressed = awaitLongPressOrCancellation(down.id)
                                if (longPressed == null) {
                                    dragIndex = -1
                                    liftPx = 0f
                                    return@awaitEachGesture
                                }

                                dragIndex = startIndex
                                liftPx = 0f
                                // 进入拖动先震一下：从这一下起，横拖是选周、上滑是确认
                                haptics.longPress()
                                var armed = false
                                // 横着拖 = 换周，竖着往上推 = 确认，两个方向各管各的：
                                // 起手那 12dp 里还跟着 x 改周次，推起来之后周次就锁死，
                                // 免得手指带偏几像素，最后选的是 12 周、进的是 11 周。
                                val completed = drag(longPressed.id) { change ->
                                    val lift = longPressed.position.y - change.position.y
                                    if (lift <= armPx) {
                                        val next = indexAt(change.position.x, stripWidth, weeks.size)
                                        // 跨过一条刻度就震一下，像拨表针过齿：条子一格才十几 dp，
                                        // 手指盖住时看不出选中哪条，靠这一下一下数得清走了几周。
                                        // 只在「变了」时震 → 同格内的抖动不会连震成嗡嗡声。
                                        if (next != null && next != dragIndex) {
                                            dragIndex = next
                                            haptics.tick()
                                        }
                                    }
                                    liftPx = lift.coerceAtLeast(0f)
                                    // 越过阈值只震一次；退回去再推还会再震，节奏跟手
                                    val nowArmed = liftPx >= confirmPx
                                    if (nowArmed && !armed) haptics.longPress()
                                    armed = nowArmed
                                    change.consume()
                                }
                                // 只有「按住 → 上滑 → 松手」才进课表；拖到某周就松手 = 放弃
                                val target = dragIndex
                                val lifted = completed && liftPx >= confirmPx
                                dragIndex = -1
                                liftPx = 0f
                                if (lifted && target in weeks.indices) onJump(target)
                            }
                        },
                    horizontalArrangement = Arrangement.spacedBy(Dim.xs),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    loads.forEachIndexed { i, load ->
                        val selected = i == focusIndex
                        val isPast = i < progress.index
                        val isCurrent = i == progress.index
                        // 静止高度由该周课量决定：课多的一周条子更高，一眼看出哪几周最忙。
                        // 拖动时选中的那条再拉长一截（比任何一周都高），保证一定有反馈。
                        val restHeight = barHeight * load.ratio
                        val height by animateDpAsState(
                            targetValue = if (selected && dragging) barHeight + 8.dp else restHeight,
                            // 弹性弱化：不要回弹，接近线性跟进手指
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = 8000f,
                            ),
                            label = "barHeight",
                        )
                        val inset by animateDpAsState(
                            targetValue = if (selected && dragging) 0.dp else 1.4.dp,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessHigh,
                            ),
                            label = "barInset",
                        )
                        val color = when {
                            selected && dragging -> MaterialTheme.colorScheme.primary
                            isCurrent -> MaterialTheme.colorScheme.primary
                            isPast -> MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
                            else -> LocalExtraColors.current.hairline
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .padding(horizontal = inset)
                                .height(height)
                                // 圆角只留一点点，不要胶囊
                                .clip(RoundedCornerShape(3.dp))
                                .background(color),
                        )
                    }
                }

            }

            // 背景数字层：matchParentSize 跟随前景内容撑出的卡片大小，
            // 超出部分裁掉，不影响测量——卡片保持原大小。
            // 数字靠右下：整卡宽度装不下时，右侧截断的是「%」，数字主体仍完整
            Text(
                "${progress.percent}%",
                fontSize = fontSize,
                lineHeight = fontSize,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.End,
                modifier = Modifier
                    .matchParentSize()
                    .wrapContentHeight(Alignment.CenterVertically)
                    .clipToBounds(),
            )
        }
    }
}

/**
 * 按住进度条时才出现的上滑提示，挂在周次那一行的右端（条子上方）。
 *
 * 两句话对应两个阶段：
 *  - 按住但还没推够：「上滑进入第 12 周课表」，箭头跟着手指往上挪；
 *  - 推够了：「松手进入第 12 周课表」并转成主题色，此时抬手才真的跳转。
 *
 * 不再常驻「长按拖动选周，上滑进入课表」那句：卡片底部多一行字，每次看概览都要读它，
 * 而真正需要它的时刻只有「手已经按下去」的一瞬间。放到条子上方还有一个实际原因——
 * 手指按住条子时，下方半张卡都在手掌底下。
 *
 * [lift] 用 lambda 传而不是 Float：这个值每帧都在变，传值会让整张卡跟着重组，
 * 传 lambda 则只有这行字重组，条子的动画不受影响。
 */
@Composable
private fun SemesterHint(
    targetNo: Int,
    lift: () -> Float,
    confirmPx: Float,
) {
    val pull = (lift() / confirmPx).coerceIn(0f, 1f)
    val armed = pull >= 1f
    // 「上滑跳转」四个字：字多了臃肿，第几周在左侧周次行已经实时跟着手指显示，
    // 提示只需要说明「这个手势是干什么的」。
    val text = if (armed) "松手跳转" else "上滑跳转"
    val color = if (armed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant

    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Filled.KeyboardArrowUp,
            contentDescription = null,
            tint = color,
            modifier = Modifier
                .size(14.dp)
                .graphicsLayer {
                    // 箭头随上滑往上窜一点、同时放大：手指被挡住时这是唯一的进度反馈
                    translationY = -4.dp.toPx() * pull
                    val scale = 1f + 0.25f * pull
                    scaleX = scale
                    scaleY = scale
                },
        )
        Spacer(Modifier.width(Dim.hair))
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = if (armed) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            // 窄屏 + 大字号时宁可截断，也不把「第 N 周」挤成两行或撑出卡片
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 触点 x 坐标 → 周下标。
 *
 * 竖条按 weight 均分宽度、间距 3dp，这里按「格宽」折算；
 * 换算不精确到像素也没关系，落点始终夹在合法区间内。
 */
internal fun indexAt(x: Float, stripWidth: Float, count: Int): Int? {
    if (count <= 0 || stripWidth <= 0f) return null
    val cell = stripWidth / count
    return ((x / cell).toInt()).coerceIn(0, count - 1)
}

/**
 * 考试倒计时卡。
 *
 * 第一场唱主角：左侧课程与时间地点，右侧是倒计时。其后最多两场压成一行小字，
 * 够判断「紧接着还有没有别的」，详情在考试页。今天已开考的那场显示「进行中」，
 * 而不是一个 0。
 */
@Composable
private fun ExamCountdownCard(items: List<ExamCountdown>, today: LocalDate, now: Int) {
    val next = items.first()
    val rest = items.drop(1)

    Card(Modifier.fillMaxWidth()) {
        SectionHeader(
            title = "考试倒计时",
            subtitle = if (rest.isEmpty()) null else "接下来 ${items.size} 场",
        )
        Spacer(Modifier.height(Dim.gap))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        next.exam.course,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (next.exam.note.isNotBlank()) {
                        Spacer(Modifier.width(Dim.sm))
                        Pill(next.exam.note, MaterialTheme.colorScheme.primary)
                    }
                }
                Spacer(Modifier.height(Dim.xs))
                Text(
                    examScheduleOf(next.exam),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    examPlaceOf(next.exam),
                    style = MaterialTheme.typography.labelSmall,
                    color = LocalExtraColors.current.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(Dim.gap))
            // 倒计时数字是这张卡的视觉主角，用主题色粗体压在右侧
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val running = next.running(now)
                val big = when {
                    running -> "进行中"
                    next.daysAhead == 0 -> "今天"
                    else -> next.daysAhead.toString()
                }
                Text(
                    big,
                    style = if (running) MaterialTheme.typography.titleMedium
                    else MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false,
                )
                if (!running && next.daysAhead > 0) {
                    Text(
                        "天后",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (rest.isNotEmpty()) {
            Spacer(Modifier.height(Dim.md))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(LocalExtraColors.current.hairline.copy(alpha = 0.6f)),
            )
            rest.forEach { item ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = Dim.controlPadV),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        item.exam.course,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (item.exam.note.isNotBlank()) {
                        Spacer(Modifier.width(Dim.sm))
                        Pill(item.exam.note, MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.width(Dim.md))
                    Text(
                        examDayLabel(item, today),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/** 「11月17日 周二 · 09:00–11:00」：日期用周几而不是相对说法，考期跨周时才看得准。 */
private fun examScheduleOf(exam: Exam): String {
    val date = runCatching { exam.dateLocal }.getOrNull()
    val day = if (date == null) exam.date else "${date.mdLabel()} ${weekdayLabel(date.dayOfWeek.value - 1)}"
    return if (exam.endTime.isBlank()) "$day · ${exam.startTime}" else "$day · ${exam.startTime}–${exam.endTime}"
}

/** 考场行：有座位号就带上，没有就只说地点。 */
private fun examPlaceOf(exam: Exam): String = listOf(exam.place, exam.seat)
    .filter { it.isNotBlank() }
    .joinToString(" · ")
    .ifBlank { "考场待定" }

/** 后续那几场的右侧信息：「明天」/「6 天后」。 */
private fun examDayLabel(item: ExamCountdown, today: LocalDate): String = when {
    item.daysAhead == 0 -> "今天"
    item.daysAhead == 1 -> "明天"
    else -> "${item.daysAhead} 天后"
}

@Composable
private fun WeekGlanceCard(week: Week?) {
    Card(Modifier.fillMaxWidth()) {
        SectionHeader(
            title = "这一周",
            subtitle = week?.let { "${LocalDate.parse(it.monday).mdLabel()} – ${LocalDate.parse(it.sunday).mdLabel()}" },
        )
        Spacer(Modifier.height(Dim.md))
        if (week != null) {
            MiniWeekGrid(week = week)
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
    val slotRanges = listOf(1..2, 3..4, 5..6, 7..12)

    Column(verticalArrangement = Arrangement.spacedBy(Dim.xs)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Dim.xs)) {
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
                horizontalArrangement = Arrangement.spacedBy(Dim.xs),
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

/**
 * 学业卡：三个数与成绩页顶部那三格**完全同名同序**（优秀课程 / GPA / 课程数）。
 *
 * 这里原来第三格是「总学分」，成绩页是「课程数」——同一份数据在两页上摆出两种口径，
 * 用户要先想「这两个 108.5 和 53 分别是什么」才能对上。现在统一成门数：
 * 概览看趋势（多少门优秀、绩点多少、一共多少门），学分这种东西按学期看更合适
 * （成绩页每张学期卡上都写着，页顶说明行也带总计）。
 */
@Composable
private fun GradesSummaryCard(excellent: Int, courses: Int, gpa: Double?) {
    Card(Modifier.fillMaxWidth()) {
        SectionHeader(title = "学业")
        Spacer(Modifier.height(Dim.md))
        Row(Modifier.fillMaxWidth()) {
            StatValue("优秀课程", excellent.toString(), "门")
            Spacer(Modifier.weight(1f))
            StatValue("GPA", if (gpa != null) two(gpa) else "—")
            Spacer(Modifier.weight(1f))
            StatValue("课程数", courses.toString(), "门")
        }
    }
}
