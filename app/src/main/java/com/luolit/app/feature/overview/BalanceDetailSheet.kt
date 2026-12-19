package com.luolit.app.feature.overview

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.component.emph
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.core.model.CardTrade
import com.luolit.app.core.model.weekdayLabelOfIso
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiAlign
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDropdown
import ui.feice.mochi.basic.MochiDropdownDefaults
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiConfirmationDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme

private enum class TradeFilter(val label: String) {
    All("全部"),
    Income("充值"),
    Expense("支出"),
}

private val TRADE_RANGE_OPTIONS = listOf(
    7 to "近一周",
    30 to "近30天",
    90 to "近90天",
)

/**
 * 校园卡详情弹层：默认半屏展示余额、持卡人、卡号与充值；
 * 上拉至全屏（或点击底部轻提示）后才按需展开并加载消费流水。
 */
@Composable
internal fun BalanceDetailSheet(
    card: OverviewCardUi.Balance,
    onRecharge: () -> Unit,
    onOpenSettings: () -> Unit,
    onLoadTrades: (days: Int, force: Boolean) -> Unit,
    onLoadCardStatus: (force: Boolean) -> Unit = {},
    onReportLoss: () -> Unit = {},
    onCancelLoss: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    val sheetState = rememberMochiSheetState(
        detents = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
        initial = MochiSheetDetent.Medium,
    )
    LaunchedEffect(Unit) { sheetState.show() }
    LaunchedEffect(card.failed) {
        if (!card.failed) onLoadCardStatus(false)
    }

    // 初始在半屏态不显示、也不请求流水；上拉到超过半屏阈值或点击底部提示后才展开并懒加载
    var tradesExpanded by remember { mutableStateOf(false) }
    var selectedDays by remember { mutableIntStateOf(7) }
    var filter by remember { mutableStateOf(TradeFilter.All) }
    var confirmLoss by remember { mutableStateOf(false) }
    var confirmUnhang by remember { mutableStateOf(false) }

    val density = LocalDensity.current
    val screenHeightPx = with(density) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    val expandTopThresholdPx = screenHeightPx * 0.28f

    LaunchedEffect(tradesExpanded, selectedDays) {
        if (tradesExpanded) {
            onLoadTrades(selectedDays, false)
        }
    }

    MochiSheet(
        state = sheetState,
        onDismiss = onDismiss,
    ) {
        MochiSheetHeader(
            title = "校园卡",
            modifier = Modifier.onGloballyPositioned { coords ->
                val topY = coords.positionInWindow().y
                // 半屏升起过程中 topY 停在 ~45%-55% 屏高，只有上拉进入 Large 档才会小于 28% 屏高
                if (!tradesExpanded && topY > 0f && topY < expandTopThresholdPx) {
                    tradesExpanded = true
                }
            },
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
        MochiSheetContent(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MochiListSection {
                MochiListRow(
                    title = "余额",
                    subtitle = card.staleLabel.ifBlank { null },
                    leading = { LitIcon(LitIcons.Card) },
                    trailing = {
                        Text(
                            text = if (card.balance.isBlank()) "—" else "${card.balance} 元",
                            style = emph(MochiTheme.textStyles.body, FontWeight.Bold),
                            color = if (card.failed) scheme.onSurfaceVariant else scheme.primary,
                        )
                    },
                )
                if (card.holder.isNotBlank()) {
                    MochiListRow(
                        title = "持卡人",
                        trailing = { Text(card.holder) },
                    )
                }
                if (card.detail.isNotBlank()) {
                    MochiListRow(
                        title = "卡号",
                        trailing = { Text(card.detail) },
                    )
                }
                if (!card.failed) {
                    val isLost = card.cardStatus.contains("挂失")
                    MochiListRow(
                        title = "卡状态",
                        subtitle = card.statusError?.takeIf { it.isNotBlank() && card.cardStatus.isBlank() },
                        trailing = {
                            when {
                                card.statusBusy -> MochiActivityIndicator(size = 14.dp)
                                card.cardStatus.isNotBlank() -> Text(
                                    text = card.cardStatus,
                                    color = if (isLost) scheme.error else scheme.primary,
                                )
                                else -> Text(
                                    text = "点此刷新",
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        },
                        onClick = { onLoadCardStatus(true) },
                    )
                }
            }

            if (card.failed) {
                MochiListSection {
                    Text(
                        text = "登录已失效，余额可能不是最新的。重新登录并刷新即可恢复。",
                        style = MochiTheme.textStyles.footnote,
                        color = scheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
                MochiBarButton(
                    text = "重新登录",
                    onClick = onOpenSettings,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
            } else {
                if (card.canRecharge) {
                    MochiButton(
                        onClick = onRecharge,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        style = MochiButtonStyle.Filled,
                        enabled = !card.recharging,
                        minHeight = 48.dp,
                    ) {
                        Text("充值")
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MochiButton(
                        onClick = { confirmLoss = true },
                        modifier = Modifier.weight(1f),
                        style = MochiButtonStyle.Tonal,
                        enabled = !card.lossBusy,
                        minHeight = 44.dp,
                    ) {
                        Text(if (card.lossBusy) "处理中…" else "卡片挂失")
                    }
                    MochiButton(
                        onClick = { confirmUnhang = true },
                        modifier = Modifier.weight(1f),
                        style = MochiButtonStyle.Tonal,
                        enabled = !card.lossBusy,
                        minHeight = 44.dp,
                    ) {
                        Text(if (card.lossBusy) "处理中…" else "卡片解挂")
                    }
                }
            }

            if (!tradesExpanded) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { tradesExpanded = true }
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LitIcon(
                        name = LitIcons.ChevronUp,
                        size = 14.dp,
                        tint = scheme.onSurfaceVariant.copy(alpha = 0.72f),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "上拉或点此查看消费流水",
                        style = MochiTheme.textStyles.footnote,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }

            AnimatedVisibility(
                visible = tradesExpanded,
                enter = fadeIn() + expandVertically(),
            ) {
                CardTradesSection(
                    card = card,
                    selectedDays = selectedDays,
                    filter = filter,
                    onSelectDays = { days -> selectedDays = days },
                    onSelectFilter = { next -> filter = next },
                    onRefresh = { onLoadTrades(selectedDays, true) },
                )
            }

            Spacer(Modifier.height(8.dp))
        }
    }

    MochiConfirmationDialog(
        visible = confirmLoss,
        onDismissRequest = { confirmLoss = false },
        title = "确认挂失校园卡？",
        message = "挂失后实体卡与消费功能将立即冻结。找回后可在此点击「卡片解挂」恢复使用。",
        actions = persistentListOf(
            MochiDialogAction(
                label = "取消",
                role = MochiDialogActionRole.Cancel,
                onClick = { confirmLoss = false },
            ),
            MochiDialogAction(
                label = "确认挂失",
                role = MochiDialogActionRole.Destructive,
                onClick = {
                    confirmLoss = false
                    onReportLoss()
                },
            ),
        ),
    )

    MochiConfirmationDialog(
        visible = confirmUnhang,
        onDismissRequest = { confirmUnhang = false },
        title = "确认解挂校园卡？",
        message = "解挂后校园卡将恢复正常刷卡消费，请确认卡片已在手中。",
        actions = persistentListOf(
            MochiDialogAction(
                label = "取消",
                role = MochiDialogActionRole.Cancel,
                onClick = { confirmUnhang = false },
            ),
            MochiDialogAction(
                label = "确认解挂",
                onClick = {
                    confirmUnhang = false
                    onCancelLoss()
                },
            ),
        ),
    )
}

@Composable
private fun CardTradesSection(
    card: OverviewCardUi.Balance,
    selectedDays: Int,
    filter: TradeFilter,
    onSelectDays: (Int) -> Unit,
    onSelectFilter: (TradeFilter) -> Unit,
    onRefresh: () -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    val today = remember { LocalDate.now() }
    val cutoffDate = remember(today, selectedDays) {
        today.minusDays((selectedDays - 1).toLong()).toString()
    }
    val inRange = remember(card.trades, cutoffDate) {
        card.trades.filter { it.dateKey.isBlank() || it.dateKey >= cutoffDate }
    }
    val filtered = remember(inRange, filter) {
        when (filter) {
            TradeFilter.All -> inRange
            TradeFilter.Expense -> inRange.filter { !it.isIncome }
            TradeFilter.Income -> inRange.filter { it.isIncome }
        }
    }
    val totalExpense = remember(inRange) {
        inRange.filter { it.amount < 0.0 }.sumOf { abs(it.amount) }
    }
    val totalIncome = remember(inRange) {
        inRange.filter { it.amount > 0.0 }.sumOf { it.amount }
    }
    val grouped = remember(filtered) {
        filtered.groupBy { it.dateKey }
            .entries
            .sortedByDescending { it.key }
    }
    val rangeItems = remember {
        persistentListOf(*TRADE_RANGE_OPTIONS.map { MochiItem(it.second) }.toTypedArray())
    }
    val filterItems = remember {
        persistentListOf(*TradeFilter.entries.map { MochiItem(it.label) }.toTypedArray())
    }
    val rangeIndex = TRADE_RANGE_OPTIONS.indexOfFirst { it.first == selectedDays }.coerceAtLeast(0)
    val filterIndex = TradeFilter.entries.indexOf(filter).coerceAtLeast(0)
    var rangeOpen by remember { mutableStateOf(false) }
    var filterOpen by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "消费流水",
            style = emph(MochiTheme.textStyles.titleMedium, FontWeight.SemiBold),
            color = scheme.onSurface,
            modifier = Modifier.padding(horizontal = 20.dp),
        )

        // 一排三个控件：时间范围、收支类型、刷新
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MochiDropdown(
                expanded = rangeOpen,
                onExpandedChange = { rangeOpen = it },
                items = rangeItems,
                selectedIndex = rangeIndex,
                onItemClick = { index ->
                    rangeOpen = false
                    TRADE_RANGE_OPTIONS.getOrNull(index)?.let { onSelectDays(it.first) }
                },
                modifier = Modifier.weight(1f),
                menuWidth = 148.dp,
                buttonMinHeight = 36.dp,
                buttonPadding = PaddingValues(horizontal = 12.dp),
                buttonContent = {
                    Text(
                        text = TRADE_RANGE_OPTIONS.getOrNull(rangeIndex)?.second.orEmpty(),
                        style = MochiTheme.textStyles.body,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(4.dp))
                    LitIcon(name = LitIcons.ChevronDown, size = 14.dp)
                },
            )
            MochiDropdown(
                expanded = filterOpen,
                onExpandedChange = { filterOpen = it },
                items = filterItems,
                selectedIndex = filterIndex,
                onItemClick = { index ->
                    filterOpen = false
                    TradeFilter.entries.getOrNull(index)?.let(onSelectFilter)
                },
                modifier = Modifier.weight(1f),
                menuWidth = 124.dp,
                buttonMinHeight = 36.dp,
                buttonPadding = PaddingValues(horizontal = 12.dp),
                behavior = MochiDropdownDefaults.behavior(align = MochiAlign.End),
                buttonContent = {
                    Text(
                        text = filter.label,
                        style = MochiTheme.textStyles.body,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(4.dp))
                    LitIcon(name = LitIcons.ChevronDown, size = 14.dp)
                },
            )
            MochiButton(
                onClick = onRefresh,
                enabled = !card.tradesBusy,
                style = MochiButtonStyle.Tonal,
                minHeight = 36.dp,
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) {
                if (card.tradesBusy) {
                    MochiActivityIndicator(size = 12.dp)
                    Spacer(Modifier.width(5.dp))
                }
                Text(if (card.tradesBusy) "刷新中" else "刷新")
            }
        }

        // 汇总卡片
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(scheme.surfaceContainer)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SummaryMetric(
                label = "总支出",
                value = "¥${formatMoney(totalExpense)}",
                valueColor = scheme.onSurface,
            )
            SummaryMetric(
                label = "总充值",
                value = "+¥${formatMoney(totalIncome)}",
                valueColor = scheme.primary,
            )
            SummaryMetric(
                label = "笔数",
                value = "${inRange.size} 笔",
                valueColor = scheme.onSurfaceVariant,
            )
        }

        // 错误提示（若有缓存仍保留展示，仅在顶部轻提示）
        card.tradesError?.takeIf { it.isNotBlank() }?.let { err ->
            MochiListSection {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = err,
                        style = MochiTheme.textStyles.footnote,
                        color = scheme.error,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    MochiButton(
                        onClick = onRefresh,
                        style = MochiButtonStyle.Text,
                        minHeight = 32.dp,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text("重试")
                    }
                }
            }
        }

        // 列表主体
        when {
            card.tradesBusy && filtered.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    MochiActivityIndicator(size = 24.dp)
                }
            }

            filtered.isEmpty() -> {
                MochiListSection {
                    Text(
                        text = if (card.tradesError != null) {
                            "暂未拉取到消费流水"
                        } else {
                            "该时间段内暂无记录"
                        },
                        style = MochiTheme.textStyles.footnote,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                    )
                }
            }

            else -> {
                grouped.forEach { (dateKey, items) ->
                    val daySpent = items.filter { it.amount < 0.0 }.sumOf { abs(it.amount) }
                    val header = buildString {
                        append(formatDateGroup(dateKey, today))
                        if (daySpent > 0.0) {
                            append(" · 支出 ¥${formatMoney(daySpent)}")
                        }
                    }
                    MochiListSection(header = header) {
                        items.forEach { trade ->
                            TradeRow(trade = trade)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryMetric(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MochiTheme.textStyles.footnote,
            color = MochiTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = emph(MochiTheme.textStyles.body, FontWeight.SemiBold),
            color = valueColor,
        )
    }
}

@Composable
private fun TradeRow(trade: CardTrade) {
    val scheme = MochiTheme.colorScheme
    MochiListRow(
        title = trade.merchant,
        subtitle = trade.clockLabel.ifBlank { trade.time },
        trailing = {
            Text(
                text = trade.amountText,
                style = emph(MochiTheme.textStyles.body, FontWeight.SemiBold),
                color = if (trade.isIncome) scheme.primary else scheme.onSurface,
            )
        },
    )
}

private fun formatMoney(value: Double): String = String.format(Locale.US, "%.2f", value)

private fun formatDateGroup(dateKey: String, today: LocalDate): String {
    val date = runCatching { LocalDate.parse(dateKey) }.getOrNull() ?: return dateKey.ifBlank { "未知日期" }
    val md = "${date.monthValue}月${date.dayOfMonth}日"
    return when (date) {
        today -> "今天 · $md"
        today.minusDays(1) -> "昨天 · $md"
        else -> "$md ${weekdayLabelOfIso(date.dayOfWeek.value)}"
    }
}
