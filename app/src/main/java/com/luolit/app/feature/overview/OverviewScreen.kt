package com.luolit.app.feature.overview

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
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.core.designsystem.icon.LitSettingsButton
import com.luolit.app.core.designsystem.theme.LitTheme
import com.luolit.app.model.RechargeTarget
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold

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
 *
 * 各张卡的实现按内容拆在同目录的 `Overview*Section.kt` 里；这里只留页面骨架与共用小件。
 */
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
    onReportLossCard: () -> Unit = {},
    onCancelLossCard: () -> Unit = {},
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
        onReportLossCard = onReportLossCard,
        onCancelLossCard = onCancelLossCard,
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
    onReportLossCard: () -> Unit,
    onCancelLossCard: () -> Unit,
    modifier: Modifier,
) {
    val refreshing = rememberUpdatedState(state.isRefreshing)
    // 两张「钱卡」各有一个半屏弹层：余额看详情并充值，电费看趋势并充值。
    // 卡被隐藏时这里自然拿不到，不会残留一个空弹层。
    var showBalance by rememberSaveable { mutableStateOf(false) }
    var showPowerUsage by rememberSaveable { mutableStateOf(false) }
    val balanceCard = state.cards.filterIsInstance<OverviewCardUi.Balance>().firstOrNull()
    val powerCard = state.cards.filterIsInstance<OverviewCardUi.Power>().firstOrNull()

    MochiLazyLargeTitleScaffold(
        title = state.greeting,
        subtitle = state.dateLabel,
        modifier = modifier,
        actions = {
            // 右上角放设置，不放刷新：下拉已经是刷新，两个入口是重复的，
            // 而设置是低频但必须够得着 —— 底部标签栏腾出来给了高频页。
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
            onReportLoss = onReportLossCard,
            onCancelLoss = onCancelLossCard,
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
    // 认得出是同一条内容，滚动位置与卡片内部状态（比如展开与否）跟着走。
    //
    // 例外是「校园卡余额 + 寝室电费」**相邻**时合成一行两列：两张都是「剩多少钱」，
    // 竖着摆白白占掉一屏。用户把它们拖开就退回各自占满一行 —— 顺序是用户的表达，
    // 不能为了配对擅自搬动卡片。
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
                    is OverviewCardUi.Semester -> SemesterCard(card, onJumpToWeek)
                    is OverviewCardUi.ThisWeek -> ThisWeekCard(card, onOpenTarget)
                }
            }
            index += 1
        }
    }
}

/** 概览上的两张「钱卡」：余额与电费。只有它们并排时合并成一行。 */
private fun OverviewCardUi.isMoneyCard(): Boolean =
    this is OverviewCardUi.Balance || this is OverviewCardUi.Power

// ---------------------------------------------------------------------------
// 共用小件
// ---------------------------------------------------------------------------
// 状态胶囊、卡片内边距、字阶加粗已抽到 core:designsystem
// （LitStatusPill / litCardPadding / emph），课表与成绩页共用同一份。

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

internal fun Modifier.tapToActivate(onClick: () -> Unit): Modifier = this.tapNoRipple(onClick)

internal fun Modifier.tapToToggle(onClick: () -> Unit): Modifier = this.tapNoRipple(onClick)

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
