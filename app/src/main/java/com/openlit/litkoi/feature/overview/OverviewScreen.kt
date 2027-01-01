package com.openlit.litkoi.feature.overview

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.openlit.litkoi.core.designsystem.icon.LitIcon
import com.openlit.litkoi.core.designsystem.icon.LitIcons
import com.openlit.litkoi.core.designsystem.icon.LitSettingsButton
import com.openlit.litkoi.core.designsystem.theme.LitTheme
import com.openlit.litkoi.model.RechargeTarget
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold

@Composable
fun OverviewScreen(
    state: OverviewUiState,
    onRefresh: () -> Unit,
    onJumpToWeek: (Int) -> Unit,
    onOpenTarget: (OverviewTarget) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenRecharge: (RechargeTarget) -> Unit,
    onLoadCardTrades: (days: Int, force: Boolean) -> Unit = { _, _ -> },
    onLoadCardStatus: (force: Boolean) -> Unit = {},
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
        onLoadCardTrades = onLoadCardTrades,
        onLoadCardStatus = onLoadCardStatus,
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
    onLoadCardTrades: (days: Int, force: Boolean) -> Unit,
    onLoadCardStatus: (force: Boolean) -> Unit,
    modifier: Modifier,
) {
    val refreshing = rememberUpdatedState(state.isRefreshing)
    var showBalance by rememberSaveable { mutableStateOf(false) }
    var showPowerUsage by rememberSaveable { mutableStateOf(false) }
    val balanceCard = state.cards.filterIsInstance<OverviewCardUi.Balance>().firstOrNull()
    val powerCard = state.cards.filterIsInstance<OverviewCardUi.Power>().firstOrNull()

    MochiLazyLargeTitleScaffold(
        title = state.greeting,
        subtitle = state.dateLabel,
        modifier = modifier,
        actions = {
            LitSettingsButton(onClick = onOpenSettings)
        },
        onRefresh = {
            onRefresh()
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
            onOpenBalance = { if (balanceCard != null) showBalance = true },
            onOpenPowerUsage = { if (powerCard != null) showPowerUsage = true },
        )
    }

    if (showBalance && balanceCard != null) {
        BalanceDetailSheet(
            card = balanceCard,
            onRecharge = {
                showBalance = false
                onOpenRecharge(RechargeTarget.Card)
            },
            onOpenSettings = {
                showBalance = false
                onOpenTarget(OverviewTarget.Card)
            },
            onLoadTrades = onLoadCardTrades,
            onLoadCardStatus = onLoadCardStatus,
            onDismiss = { showBalance = false },
        )
    }

    if (showPowerUsage && powerCard != null) {
        PowerUsageSheet(
            usage = powerCard.usage,
            room = powerCard.room,
            forecast = powerCard.forecast,
            canRecharge = powerCard.canRecharge,
            onRecharge = { onOpenRecharge(RechargeTarget.Power) },
            onDismiss = { showPowerUsage = false },
        )
    }
}

private fun LazyListScope.overviewItems(
    state: OverviewUiState,
    onJumpToWeek: (Int) -> Unit,
    onOpenTarget: (OverviewTarget) -> Unit,
    onOpenBalance: () -> Unit,
    onOpenPowerUsage: () -> Unit,
) {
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
                                RefreshNotice.Tone.Notice -> LitIcons.Cache
                            },
                        )
                    },
                )
            }
        }
    }

    if (state.isEmpty && state.cards.isEmpty()) {
        //三种原因，说法必须分开，用户看到的第一句话决定了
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

    //用户把它们拖开就退回各自占满一行，顺序是用户的表达
    //不能为了配对擅自搬动卡片。
    val cards = state.cards
    var index = 0
    while (index < cards.size) {
        val card = cards[index]
        val next = cards.getOrNull(index + 1)
        if (card.isMoneyCard() && next?.isMoneyCard() == true) {
            item(key = "money-${card.section.name}-${next.section.name}") {
                MoneyCardsRow(card, next, onOpenBalance, onOpenPowerUsage)
            }
            index += 2
        } else {
            item(key = card.section.name) {
                when (card) {
                    is OverviewCardUi.Timeline -> TimelineCard(card)
                    is OverviewCardUi.Balance -> BalanceCard(card, onOpenBalance)
                    is OverviewCardUi.Power -> PowerCard(card, onOpenPowerUsage)
                    is OverviewCardUi.Bath -> BathCard(card, onOpenTarget)
                    is OverviewCardUi.Checkin -> CheckinCard(card, onOpenTarget)
                    is OverviewCardUi.Exams -> ExamsCard(card, onOpenTarget)
                    is OverviewCardUi.Homework -> HomeworkCard(card, onOpenTarget)
                    is OverviewCardUi.Semester -> SemesterCard(card, onJumpToWeek)
                    is OverviewCardUi.ThisWeek -> ThisWeekCard(card, onOpenTarget)
                }
            }
            index += 1
        }
    }
}

private fun OverviewCardUi.isMoneyCard(): Boolean =
    this is OverviewCardUi.Balance || this is OverviewCardUi.Power


private fun Modifier.tapNoRipple(onClick: () -> Unit): Modifier = this.composed {
    val source = remember { MutableInteractionSource() }
    clickable(
        interactionSource = source,
        indication = null,
        onClick = onClick,
    )
}

internal fun Modifier.tapToActivate(onClick: () -> Unit): Modifier = this.tapNoRipple(onClick)

internal fun Modifier.tapToToggle(onClick: () -> Unit): Modifier = this.tapNoRipple(onClick)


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
        OverviewCardUi.Power(
            room = "子衿学生公寓 子衿楼-222",
            kwh = "35.81",
            money = "20.05",
            forecast = "预计 12-19 用完（约 13 天 · 日均 2.9 度）",
            staleLabel = "上次读到 21:23",
            busy = false,
            canRecharge = true,
            recharging = false,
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
