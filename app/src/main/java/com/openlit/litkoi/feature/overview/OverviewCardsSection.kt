package com.openlit.litkoi.feature.overview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.graphics.Color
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
import com.openlit.litkoi.core.designsystem.component.LitCardTitle
import com.openlit.litkoi.core.designsystem.component.LitStatusPill
import com.openlit.litkoi.core.designsystem.component.emph
import com.openlit.litkoi.core.designsystem.component.litCardPadding
import com.openlit.litkoi.core.designsystem.icon.LitIcon
import com.openlit.litkoi.core.designsystem.icon.LitIcons
import kotlinx.coroutines.flow.first
import ui.feice.mochi.basic.MochiActivityIndicator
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

@Composable
internal fun BalanceCard(
    card: OverviewCardUi.Balance,
    onOpenCard: () -> Unit,
    compact: Boolean = false,
) {
    if (compact) {
        BalanceCardCompact(card, onOpenCard)
        return
    }
    val scheme = MochiTheme.colorScheme
    MochiListSection {
        //这张卡必须点得动：详情弹层里有余额、持卡人与卡号
        Column(
            Modifier
                .litCardPadding()
                .tapToActivate(onOpenCard),
        ) {
            LitCardTitle("校园卡余额")
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = if (card.balance.isBlank()) "—" else card.balance,
                    style = emph(MochiTheme.textStyles.largeTitle, FontWeight.Bold),
                    color = if (card.failed) scheme.onSurfaceVariant else scheme.primary,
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

@Composable
internal fun PowerCard(
    card: OverviewCardUi.Power,
    onOpenUsage: () -> Unit,
    compact: Boolean = false,
) {
    if (compact) {
        PowerCardCompact(card, onOpenUsage)
        return
    }
    val scheme = MochiTheme.colorScheme
    MochiListSection {
        Column(
            Modifier
                .litCardPadding()
                .clickable(onClick = onOpenUsage),
        ) {
            LitCardTitle("寝室电费")
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = if (card.kwh.isBlank()) "—" else card.kwh,
                    style = emph(MochiTheme.textStyles.largeTitle, FontWeight.Bold),
                    color = scheme.primary,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "度",
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                Spacer(Modifier.weight(1f))
                if (card.busy) {
                    MochiActivityIndicator(size = 16.dp)
                } else if (card.money.isNotBlank()) {
                    Text(
                        text = "¥${card.money}",
                        style = emph(MochiTheme.textStyles.body, FontWeight.SemiBold),
                        color = scheme.onSurfaceVariant,
                    )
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

//只有在概览顺序里相邻时才并排（默认布局就是相邻）：用户把其中一张拖走，说明他不希望它们绑在一起，此时退回各自占满一行。
//正文放不下的一律省略号，宁可少说也不要折行把卡片撑歪。
@Composable
internal fun MoneyCardsRow(
    first: OverviewCardUi,
    second: OverviewCardUi,
    onOpenBalance: () -> Unit,
    onOpenPowerUsage: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.weight(1f)) {
            MoneyCell(first, onOpenBalance, onOpenPowerUsage)
        }
        Box(Modifier.weight(1f)) {
            MoneyCell(second, onOpenBalance, onOpenPowerUsage)
        }
    }
}

@Composable
private fun MoneyCell(
    card: OverviewCardUi,
    onOpenBalance: () -> Unit,
    onOpenPowerUsage: () -> Unit,
) {
    when (card) {
        is OverviewCardUi.Balance -> BalanceCard(card, onOpenBalance, compact = true)
        is OverviewCardUi.Power -> PowerCard(card, onOpenPowerUsage, compact = true)
        else -> Unit
    }
}

private fun compactStale(label: String): String? =
    label.removePrefix("上次读到 ").ifBlank { null }

@Composable
private fun BalanceCardCompact(
    card: OverviewCardUi.Balance,
    onOpenCard: () -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    MochiListSection(
        footer = if (card.failed) null else compactStale(card.staleLabel),
    ) {
        Column(
            Modifier
                .litCardPadding()
                .tapToActivate(onOpenCard),
        ) {
            LitCardTitle("校园卡余额")
            Spacer(Modifier.height(8.dp))
            MoneyHero(card.balance, "元", dimmed = card.failed, busy = card.busy)
            Spacer(Modifier.height(4.dp))
            Text(
                text = card.holder.ifBlank { "未绑定" },
                style = MochiTheme.textStyles.footnote,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (card.failed) "登录已失效，数字可能不准" else card.detail,
                style = MochiTheme.textStyles.footnote,
                color = if (card.failed) scheme.error else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PowerCardCompact(
    card: OverviewCardUi.Power,
    onOpenUsage: () -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    MochiListSection(footer = compactStale(card.staleLabel)) {
        Column(
            Modifier
                .litCardPadding()
                .tapToActivate { onOpenUsage() },
        ) {
            LitCardTitle("寝室电费")
            Spacer(Modifier.height(8.dp))
            MoneyHero(card.kwh, "度", dimmed = card.kwh.isBlank(), busy = card.busy)
            Spacer(Modifier.height(4.dp))
            Text(
                text = listOfNotNull(
                    card.money.takeIf { it.isNotBlank() }?.let { "¥$it" },
                    card.room.takeIf { it.isNotBlank() },
                ).joinToString(" · "),
                style = MochiTheme.textStyles.footnote,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = card.forecast,
                style = MochiTheme.textStyles.footnote,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MoneyHero(amount: String, unit: String, dimmed: Boolean, busy: Boolean) {
    val scheme = MochiTheme.colorScheme
    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            text = amount.ifBlank { "—" },
            style = emph(MochiTheme.textStyles.titleLarge, FontWeight.Bold),
            color = if (dimmed) scheme.onSurfaceVariant else scheme.primary,
        )
        Spacer(Modifier.width(3.dp))
        Text(
            text = unit,
            style = MochiTheme.textStyles.footnote,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        Spacer(Modifier.weight(1f))
        if (busy) MochiActivityIndicator(size = 14.dp)
    }
}

@Composable
internal fun PowerUsageSheet(
    usage: List<OverviewCardUi.PowerUsagePointUi>,
    room: String,
    forecast: String,
    canRecharge: Boolean,
    onRecharge: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Medium))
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
        MochiSheetContent(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MochiListSection {
                if (usage.isEmpty()) {
                    MochiListRow(
                        title = "暂无每日用电记录",
                        subtitle = "刷新后才会拉取每日用量",
                        leading = { LitIcon(LitIcons.Power) },
                    )
                } else {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        PowerUsageChart(usage.takeLast(30), room)
                        if (forecast.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = forecast,
                                style = MochiTheme.textStyles.footnote,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            if (canRecharge) {
                MochiButton(
                    onClick = {
                        onDismiss()
                        onRecharge()
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    style = MochiButtonStyle.Filled,
                    minHeight = 48.dp,
                ) {
                    Text("充值")
                }
            }
        }
    }
}

@Composable
private fun PowerUsageChart(points: List<OverviewCardUi.PowerUsagePointUi>, room: String) {
    if (points.isEmpty()) return
    val scheme = MochiTheme.colorScheme
    val max = points.maxOf { it.kwh }.coerceAtLeast(0.1)
    val avg = points.sumOf { it.kwh } / points.size
    var selected by remember(points) { mutableIntStateOf(points.lastIndex) }
    val scroll = rememberScrollState()

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val viewport = maxWidth
        //一屏正好 7 天：列宽必须能被视口整除。
        val colW = viewport / 7
        val chartW = maxOf(viewport, colW * points.size)
        val colPx = with(LocalDensity.current) { colW.toPx() }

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
                    text = room.ifBlank { "每日用电" },
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().horizontalScroll(scroll)) {
                Canvas(
                    Modifier
                        .width(chartW)
                        .height(140.dp)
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

@Composable
internal fun BathCard(card: OverviewCardUi.Bath, onOpenTarget: (OverviewTarget) -> Unit) {
    val scheme = MochiTheme.colorScheme
    MochiListSection {
        Column(
            Modifier
                .litCardPadding()
                .tapToActivate { onOpenTarget(OverviewTarget.Bath) },
        ) {
            LitCardTitle("澡堂用水码")
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = card.code.ifBlank { "—" },
                    style = emph(MochiTheme.textStyles.titleLarge, FontWeight.Bold),
                    color = scheme.primary,
                )
                Spacer(Modifier.weight(1f))
                if (card.remaining.isNotBlank()) {
                    LitStatusPill(card.remaining, scheme.primary)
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

@Composable
internal fun CheckinCard(card: OverviewCardUi.Checkin, onOpenTarget: (OverviewTarget) -> Unit) {
    val scheme = MochiTheme.colorScheme
    MochiListSection {
        Column(
            Modifier
                .litCardPadding()
                .tapToActivate { onOpenTarget(OverviewTarget.Checkin) },
        ) {
            LitCardTitle("签到与查寝")
            if (card.statusText.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LitIcon(
                        name = if (card.signed) LitIcons.Success else LitIcons.Pending,
                        size = 22.dp,
                        tint = if (card.signed) scheme.primary else scheme.onSurfaceVariant,
                        filled = card.signed,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "查寝 · ${card.statusText}",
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
            if (card.attendanceStatusText.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LitIcon(
                        name = if (card.attendanceSigned) LitIcons.Success else LitIcons.Pending,
                        size = 22.dp,
                        tint = if (card.attendanceSigned) scheme.primary else scheme.onSurfaceVariant,
                        filled = card.attendanceSigned,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "今日签到 · ${card.attendanceStatusText}",
                            style = emph(MochiTheme.textStyles.body, FontWeight.Medium),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (card.attendanceAt.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = card.attendanceAt,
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
    }
}

@Composable
internal fun ExamsCard(card: OverviewCardUi.Exams, onOpenTarget: (OverviewTarget) -> Unit) {
    val scheme = MochiTheme.colorScheme
    val subtitle = if (card.rest.isEmpty()) null else "接下来 ${card.rest.size + 1} 场"
    MochiListSection(footer = subtitle) {
        Column(
            Modifier
                .litCardPadding()
                .tapToActivate { onOpenTarget(OverviewTarget.Exams) },
        ) {
            LitCardTitle("考试倒计时")
            Spacer(Modifier.height(8.dp))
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
                            LitStatusPill(card.next.note, scheme.primary)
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
                            LitStatusPill(item.note, scheme.primary)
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

@Composable
internal fun HomeworkCard(
    card: OverviewCardUi.Homework,
    onOpenTarget: (OverviewTarget) -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    val warnColor = if (scheme.isDark) Color(0xFFFF9F0A) else Color(0xFFD97706)
    val badgeColor = if (card.urgentCount > 0) scheme.error else scheme.primary
    val nextColor = when {
        card.next.urgent -> scheme.error
        card.next.warn -> warnColor
        else -> scheme.primary
    }
    val footer = if (card.totalCount > 3) "共 ${card.totalCount} 项待完成 · 点击查看全部" else null

    MochiListSection(footer = footer) {
        Column(
            Modifier
                .litCardPadding()
                .tapToActivate { onOpenTarget(OverviewTarget.Homework) },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                LitCardTitle("待完成作业")
                LitStatusPill("${card.totalCount} 项待交", badgeColor)
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = card.next.name,
                        style = emph(MochiTheme.textStyles.body, FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (card.next.course.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = card.next.course,
                            style = MochiTheme.textStyles.footnote,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = card.next.big,
                        style = emph(MochiTheme.textStyles.headlineMedium, FontWeight.Black),
                        color = nextColor,
                        maxLines = 1,
                    )
                    Text(
                        text = card.next.unit,
                        style = MochiTheme.textStyles.footnote,
                        color = scheme.onSurfaceVariant,
                    )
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
                            text = item.name,
                            style = MochiTheme.textStyles.footnote,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = item.shortLabel,
                            style = MochiTheme.textStyles.footnote,
                            color = when {
                                item.urgent -> scheme.error
                                item.warn -> warnColor
                                else -> scheme.onSurfaceVariant
                            },
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
