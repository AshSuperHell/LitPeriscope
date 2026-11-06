package com.luolit.app.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luolit.app.data.Week
import java.time.LocalDate

@Composable
fun OverviewScreen(
    state: UiState,
    vm: TaskViewModel,
    wide: Boolean,
) {
    val data = state.snapshot?.data ?: return
    val weeks = data.weeks
    val today = LocalDate.now()
    val todayIso = today.toString()
    val week = weeks.firstOrNull { w -> w.days.any { it.date == todayIso } }
        ?: weeks.firstOrNull { it.no == data.currentWeek }
        ?: weeks.firstOrNull()
    val lessons = week?.lessonsOn(todayIso).orEmpty()
    val name = state.snapshot?.user?.name?.ifBlank { "同学" } ?: "同学"
    val stats = data.grades.stat
    val now = rememberNowMinute()

    PageScaffold(
        title = "${greeting()}，$name",
        subtitle = today.fullLabel(),
        wide = wide,
        actions = {
            RefreshAction(
                busy = state.refreshing,
                mark = state.refreshMark,
                onClick = { vm.refresh() },
            )
        },
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 顶部：课程状态时间轴（默认折叠）
            item {
                CourseTimelineCard(lessons = lessons, now = now)
            }

            // 其下：学期进度
            if (weeks.isNotEmpty()) {
                item {
                    SemesterTimeline(
                        weeks = weeks,
                        termLabel = data.term.label,
                        currentNo = data.currentWeek,
                        today = today,
                        onJump = { index -> vm.onWeek(index); vm.onRoute(Route.Week) },
                    )
                }
            }

            item {
                if (wide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            WeekGlanceCard(week = week, onOpenWeek = { vm.onRoute(Route.Week) })
                        }
                        Column(Modifier.weight(1f)) {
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
                        WeekGlanceCard(week = week, onOpenWeek = { vm.onRoute(Route.Week) })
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

/**
 * 学期进度卡。
 *
 * 一排小竖条代表每周：
 *  - 单击小条：不跳转（只作为视觉刻度，避免误触）
 *  - 长按后拖动：选中的那周伸长成胖矩形跟随手指，松手才跳到对应周课表
 */
@Composable
private fun SemesterTimeline(
    weeks: List<Week>,
    termLabel: String,
    currentNo: Int,
    today: LocalDate,
    onJump: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val progress = semesterProgress(weeks, currentNo, today) ?: return
    var stripWidth by remember { mutableStateOf(0f) }
    var dragIndex by remember { mutableIntStateOf(-1) }
    val density = LocalDensity.current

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
                SectionHeader(
                    title = "学期进度",
                    subtitle = shortTermLabel(termLabel),
                )
                Spacer(Modifier.height(14.dp))

                // 这行周次：平时显示当前周，拖动时实时跟随手指指向的那一周。
                // 手指按住进度条时下方会被手挡住，所以周次必须放在上面。
                val focusWeek = weeks.getOrNull(focusIndex)
                val dragging = dragIndex >= 0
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
                    Spacer(Modifier.weight(1f))
                }
                Spacer(Modifier.height(6.dp))

        val barHeight = 44.dp
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(barHeight + 10.dp)
                .onSizeChanged { stripWidth = it.width.toFloat() }
                // 点击与长按拖动只能挂一个 pointerInput：两个并存时点击检测会先吃掉 down 事件，
                // 长按永远等不到超时。这里用一个状态机，两种手势共用同一套事件。
                .pointerInput(weeks.size) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startIndex = indexAt(down.position.x, stripWidth, weeks.size)
                            ?: return@awaitEachGesture

                        // 按满 longPressTimeout 仍未抬手 → 进入拖动；提前抬手 → 单击，什么都不做
                        val longPressed = awaitLongPressOrCancellation(down.id)
                        if (longPressed == null) {
                            dragIndex = -1
                            return@awaitEachGesture
                        }

                        dragIndex = startIndex
                        drag(longPressed.id) { change ->
                            indexAt(change.position.x, stripWidth, weeks.size)?.let { dragIndex = it }
                            change.consume()
                        }
                        // 只有长按拖动松手时才跳转
                        val target = dragIndex
                        dragIndex = -1
                        if (target in weeks.indices) onJump(target)
                    }
                },
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            weeks.forEachIndexed { i, _ ->
                val selected = i == focusIndex
                val isPast = i < progress.index
                val isCurrent = i == progress.index
                // 默认全部统一大小；拖动时选中的那条明显拉长
                val restHeight = 7.dp
                val height by animateDpAsState(
                    targetValue = if (selected && dragging) barHeight else restHeight,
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
                TextButton(onClick = onOpenWeek, contentPadding = PaddingValues(0.dp)) {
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
    val slotRanges = listOf(1..2, 3..4, 5..6, 7..12)

    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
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
private fun GradesSummaryCard(gpa: Double?, avg: Double?, credit: Double, onOpen: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        SectionHeader(
            title = "学业",
            action = { TextButton(onClick = onOpen, contentPadding = PaddingValues(0.dp)) { Text("全部成绩 ›") } },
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
