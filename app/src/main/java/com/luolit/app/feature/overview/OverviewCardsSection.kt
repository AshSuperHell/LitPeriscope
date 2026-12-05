package com.luolit.app.feature.overview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.model.RechargeTarget
import kotlinx.coroutines.flow.first
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme

/** 校园卡余额：中间一个大数字，下面一行卡号，右下角是读到时间。 */
@Composable
internal fun BalanceCard(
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
internal fun PowerCard(
    card: OverviewCardUi.Power,
    onOpenRecharge: (RechargeTarget) -> Unit,
    onOpenUsage: () -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    MochiListSection(header = "寝室电费") {
        Column(
            Modifier
                .mochiCardPadding()
                .clickable(onClick = onOpenUsage),
        ) {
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
 * 用电趋势弹层：点寝室电费卡打开。
 *
 * 数据是 [OverviewCardUi.Power.usage]（控制器已经按天聚好），这里只画。
 * 横轴是日期、纵轴是当天度数；只画最近 30 天，再多横轴标签会挤成一团。
 */
@Composable
internal fun PowerUsageSheet(
    usage: List<OverviewCardUi.PowerUsagePointUi>,
    forecast: String,
    onDismiss: () -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Large))
    LaunchedEffect(Unit) { sheetState.show() }
    MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetHeader(
            title = "用电趋势",
            actions = {
                MochiButton(
                    onClick = onDismiss,
                    style = MochiButtonStyle.Text,
                    minHeight = 36.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text("完成")
                }
            },
        )
        MochiSheetContent {
            MochiListSection {
                if (usage.isEmpty()) {
                    MochiListRow(
                        title = "暂无每日用电记录",
                        subtitle = "刷新后才会拉取每日用量",
                        leading = { LitIcon(LitIcons.Power) },
                    )
                } else {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        PowerUsageChart(usage.takeLast(30))
                        if (forecast.isNotBlank()) {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = forecast,
                                style = MochiTheme.textStyles.footnote,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PowerUsageChart(points: List<OverviewCardUi.PowerUsagePointUi>) {
    if (points.isEmpty()) return
    val scheme = MochiTheme.colorScheme
    val max = points.maxOf { it.kwh }.coerceAtLeast(0.1)
    val avg = points.sumOf { it.kwh } / points.size
    var selected by remember(points) { mutableIntStateOf(points.lastIndex) }
    val scroll = rememberScrollState()

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val viewport = maxWidth
        // 一屏正好 7 天：列宽必须能被视口整除。否则滑到最右时，最左边那天的
        // 日期会被视口切成「-29」——上一版就栽在这个余数上。
        val colW = viewport / 7
        val chartW = maxOf(viewport, colW * points.size)
        val colPx = with(LocalDensity.current) { colW.toPx() }

        // 打开时滚到最新一天
        LaunchedEffect(points.size, chartW) {
            snapshotFlow { scroll.maxValue }.first { it > 0 }
            scroll.scrollTo(scroll.maxValue)
        }

        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${points[selected].date.drop(5)} · %.2f 度".format(points[selected].kwh),
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.primary,
                )
                Text(
                    text = if (points.size > 7) "左右滑动 · 点击查看" else "点击查看用量",
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().horizontalScroll(scroll)) {
                Canvas(
                    Modifier
                        .width(chartW)
                        .height(200.dp)
                        .pointerInput(points.size, colPx) {
                            detectTapGestures { offset ->
                                selected = (offset.x / colPx).toInt()
                                    .coerceIn(points.indices)
                            }
                        },
                ) {
                    val w = size.width
                    val h = size.height
                    val labelY = h - 6.dp.toPx()
                    val baseY = h - 24.dp.toPx()
                    val topPad = 18.dp.toPx()
                    val span = baseY - topPad
                    val gridColor = scheme.onSurfaceVariant.copy(alpha = 0.12f)

                    for (i in 0..4) {
                        val y = baseY - span * i / 4f
                        drawLine(gridColor, Offset(0f, y), Offset(w, y), 1.dp.toPx())
                    }

                    fun xAt(index: Int) = colPx * index + colPx / 2f
                    fun yAt(kwh: Double) = baseY - (kwh / max).toFloat() * span

                    val linePath = Path()
                    val areaPath = Path()
                    points.indices.forEach { i ->
                        val x = xAt(i)
                        val y = yAt(points[i].kwh)
                        if (i == 0) {
                            linePath.moveTo(x, y)
                            areaPath.moveTo(x, baseY)
                            areaPath.lineTo(x, y)
                        } else {
                            linePath.lineTo(x, y)
                            areaPath.lineTo(x, y)
                        }
                    }
                    areaPath.lineTo(xAt(points.lastIndex), baseY)
                    areaPath.close()

                    drawPath(areaPath, scheme.primary.copy(alpha = 0.12f))
                    drawPath(
                        path = linePath,
                        color = scheme.primary,
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                    )

                    // 选中的那一天：竖线 + 大圆点，读数在上方那行文字里
                    val sx = xAt(selected)
                    drawLine(
                        color = scheme.primary.copy(alpha = 0.35f),
                        start = Offset(sx, topPad - 4.dp.toPx()),
                        end = Offset(sx, baseY),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(
                            floatArrayOf(4.dp.toPx(), 4.dp.toPx()),
                        ),
                    )

                    points.indices.forEach { i ->
                        val isSelected = i == selected
                        drawCircle(
                            color = if (isSelected) scheme.primary else scheme.surface,
                            radius = if (isSelected) 4.5.dp.toPx() else 3.dp.toPx(),
                            center = Offset(xAt(i), yAt(points[i].kwh)),
                        )
                        if (!isSelected) {
                            drawCircle(
                                color = scheme.primary,
                                radius = 3.dp.toPx(),
                                center = Offset(xAt(i), yAt(points[i].kwh)),
                                style = Stroke(1.5.dp.toPx()),
                            )
                        }
                    }

                    // 日期刻度直接画在 Canvas 上，省一层 Row；选中的那天用主色。
                    // 首尾的刻度会顶到画布外（「11-28」被裁成「-28」），按文字宽度夹回来。
                    val labelPaint = android.graphics.Paint().apply {
                        isAntiAlias = true
                        textAlign = android.graphics.Paint.Align.CENTER
                        textSize = 9.5.sp.toPx()
                    }
                    points.forEachIndexed { i, point ->
                        labelPaint.color = if (i == selected) {
                            scheme.primary.toArgb()
                        } else {
                            scheme.onSurfaceVariant.toArgb()
                        }
                        val label = point.date.drop(5)
                        val half = labelPaint.measureText(label) / 2f
                        drawContext.canvas.nativeCanvas.drawText(
                            label,
                            xAt(i).coerceIn(half + 2.dp.toPx(), w - half - 2.dp.toPx()),
                            labelY,
                            labelPaint,
                        )
                    }
                    // 选中数值只在顶部读数里出现：贴在圆点上方会压住折线，
                    // 尤其相邻两天数值接近时完全看不清。
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "日均 %.1f 度 · 峰值 %.1f 度".format(avg, max),
                style = MochiTheme.textStyles.footnote,
                color = scheme.onSurfaceVariant,
            )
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
internal fun BathCard(card: OverviewCardUi.Bath, onOpenTarget: (OverviewTarget) -> Unit) {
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
internal fun CheckinCard(card: OverviewCardUi.Checkin, onOpenTarget: (OverviewTarget) -> Unit) {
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

/**
 * 考试倒计时卡。
 *
 * 第一场唱主角：左侧课程与时间地点，右侧是倒计时大字。其后最多两场压成一行小字，
 * 够判断「紧接着还有没有别的」，详情在考试页。
 */
@Composable
internal fun ExamsCard(card: OverviewCardUi.Exams, onOpenTarget: (OverviewTarget) -> Unit) {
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
