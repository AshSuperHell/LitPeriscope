package com.luolit.app.feature.overview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.component.LitCardTitle
import com.luolit.app.core.designsystem.component.LitStatusPill
import com.luolit.app.core.designsystem.component.emph
import com.luolit.app.core.designsystem.component.litCardPadding
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import com.luolit.app.model.RechargeTarget
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme

/**
 * 校园卡余额：中间一个大数字，下面一行卡号，右下角是读到时间。
 *
 * [compact] 是「和寝室电费并排」时的半宽版本，见 [MoneyCardsRow]。
 */
@Composable
internal fun BalanceCard(
    card: OverviewCardUi.Balance,
    onOpenTarget: (OverviewTarget) -> Unit,
    onOpenRecharge: (RechargeTarget) -> Unit,
    compact: Boolean = false,
) {
    if (compact) {
        BalanceCardCompact(card, onOpenTarget, onOpenRecharge)
        return
    }
    val scheme = MochiTheme.colorScheme
    MochiListSection {
        // 这张卡**必须点得动**：红字「登录已失效」就写在这里，用户自然想点它。
        // 落点是设置 → 账户分组页（那里有「统一身份」一行可以重新绑定），
        // 而不是设置首页 —— 让用户再找一层就是又一次「点了没反应」。
        Column(
            Modifier
                .litCardPadding()
                .tapToActivate { onOpenTarget(OverviewTarget.Card) },
        ) {
            LitCardTitle("校园卡余额")
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = if (card.balance.isBlank()) "—" else card.balance,
                    style = emph(MochiTheme.textStyles.largeTitle, FontWeight.Bold),
                    // 首页的主数字统一用主题色（和成绩页的大绩点、考试倒计时一致）；
                    // 过期但有用：数字退回次要色而不是抹掉，配合下面那行「上次读到…」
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

/**
 * 寝室电费：剩余度数 + 折合金额，下面一条预测。
 *
 * [compact] 是「和校园卡余额并排」时的半宽版本，见 [MoneyCardsRow]。
 */
@Composable
internal fun PowerCard(
    card: OverviewCardUi.Power,
    onOpenRecharge: (RechargeTarget) -> Unit,
    compact: Boolean = false,
) {
    if (compact) {
        PowerCardCompact(card, onOpenRecharge)
        return
    }
    val scheme = MochiTheme.colorScheme
    MochiListSection {
        Column(Modifier.litCardPadding()) {
            LitCardTitle("寝室电费")
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = if (card.kwh.isBlank()) "—" else card.kwh,
                    // 与余额卡同一个字号与颜色：两张「充钱」卡的主数字应该一样大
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
 * 校园卡余额 + 寝室电费并排。
 *
 * 两张都是「还剩多少钱、怎么充」，竖着占两屏却都没有新信息，并排后一屏能同时看到。
 * 只有**在概览顺序里相邻**时才并排（默认布局就是相邻）：用户把其中一张拖走，
 * 说明他不希望它们绑在一起，此时退回各自占满一行。
 *
 * 半宽版的结构刻意做成两张卡一样：主数字 → 两行说明 → 充值按钮 → 卡片下方的读到时间，
 * 这样并排时高度对得齐。正文放不下的一律省略号，宁可少说也不要折行把卡片撑歪。
 */
@Composable
internal fun MoneyCardsRow(
    first: OverviewCardUi,
    second: OverviewCardUi,
    onOpenTarget: (OverviewTarget) -> Unit,
    onOpenRecharge: (RechargeTarget) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.weight(1f)) {
            MoneyCell(first, onOpenTarget, onOpenRecharge)
        }
        Box(Modifier.weight(1f)) {
            MoneyCell(second, onOpenTarget, onOpenRecharge)
        }
    }
}

@Composable
private fun MoneyCell(
    card: OverviewCardUi,
    onOpenTarget: (OverviewTarget) -> Unit,
    onOpenRecharge: (RechargeTarget) -> Unit,
) {
    when (card) {
        is OverviewCardUi.Balance -> BalanceCard(card, onOpenTarget, onOpenRecharge, compact = true)
        is OverviewCardUi.Power -> PowerCard(card, onOpenRecharge, compact = true)
        // 调用方只会在两张「钱卡」相邻时进来；这里留空而不是抛异常，
        // 免得以后加新卡型时因为布局判断漏了而崩在首屏
        else -> Unit
    }
}

/**
 * 半宽卡的页脚时刻。
 *
 * 去掉「上次读到」四个字：半宽卡片下的说明区只有一行宽，加上前缀会折成两行，
 * 而日期 + 钟点放在卡片正下方，本身就是「这个数字是什么时候读到的」。
 */
private fun compactStale(label: String): String? =
    label.removePrefix("上次读到 ").ifBlank { null }

@Composable
private fun BalanceCardCompact(
    card: OverviewCardUi.Balance,
    onOpenTarget: (OverviewTarget) -> Unit,
    onOpenRecharge: (RechargeTarget) -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    MochiListSection(
        // 读到时间放在卡片下方：并排时它是次要信息，塞进卡里会把两张卡挤成不一样高
        footer = if (card.failed) null else compactStale(card.staleLabel),
    ) {
        Column(
            Modifier
                .litCardPadding()
                .tapToActivate { onOpenTarget(OverviewTarget.Card) },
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
                // 失效时这行改说原因：红字放在卡里，用户自然会点整卡去重登
                text = if (card.failed) "登录已失效，数字可能不准" else card.detail,
                style = MochiTheme.textStyles.footnote,
                color = if (card.failed) scheme.error else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (card.canRecharge) {
                Spacer(Modifier.height(8.dp))
                MochiBarButton(
                    text = "充值",
                    onClick = { onOpenRecharge(RechargeTarget.Card) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !card.recharging,
                )
            }
        }
    }
}

@Composable
private fun PowerCardCompact(
    card: OverviewCardUi.Power,
    onOpenRecharge: (RechargeTarget) -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    MochiListSection(footer = compactStale(card.staleLabel)) {
        Column(Modifier.litCardPadding()) {
            LitCardTitle("寝室电费")
            Spacer(Modifier.height(8.dp))
            MoneyHero(card.kwh, "度", dimmed = card.kwh.isBlank(), busy = card.busy)
            Spacer(Modifier.height(4.dp))
            Text(
                // 钱放在房间前面：半宽下房间名一定被截断，截在末尾不影响「还能用多少钱」
                text = listOf(card.money.takeIf { it.isNotBlank() }?.let { "¥$it" }, card.room)
                    .filterNotNull()
                    .joinToString(" · "),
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
            if (card.canRecharge) {
                Spacer(Modifier.height(8.dp))
                MochiBarButton(
                    text = "充值",
                    onClick = { onOpenRecharge(RechargeTarget.Power) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !card.recharging,
                )
            }
        }
    }
}

/** 半宽卡的主数字：比整行版小一档，还是主题色粗体。 */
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

/**
 * 智能查寝：一行状态 + 距离。
 *
 * 整卡可点，落地是查寝页 —— 签到、重新定位、看为什么不能签都在那一页。
 * 卡上不给「签到」按钮：签到要核对位置，摆在首页上会让人盲点。
 */
@Composable
internal fun CheckinCard(card: OverviewCardUi.Checkin, onOpenTarget: (OverviewTarget) -> Unit) {
    val scheme = MochiTheme.colorScheme
    MochiListSection {
        Column(
            Modifier
                .litCardPadding()
                .tapToActivate { onOpenTarget(OverviewTarget.Checkin) },
        ) {
            LitCardTitle("智能查寝")
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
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
