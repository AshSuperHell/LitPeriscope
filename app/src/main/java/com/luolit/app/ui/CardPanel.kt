package com.luolit.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luolit.app.ui.theme.Dim
import com.luolit.app.ui.theme.LocalExtraColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val CARD_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日 HH:mm")

/**
 * 概览页的校园卡余额卡。
 *
 * 余额来自一校通（和教务不是一套账号），所以它有三种状态：
 *
 *  1. 没绑定 → 右侧给一个绑定入口，而不是显示「--」让人猜；
 *  2. 有数字 → 只留大字余额，副行（卡号、读到时间）已按需求去掉；
 *  3. 登录态失效 → 数字压暗留着，按钮换成「重新绑定」。
 *
 * **副行不再显示卡号与读取时间**：概览是「一眼看余额」的地方，卡号和「21:23 读到」
 * 属于核对信息时才要的东西，需要时去 设置 → 账户管理（那里仍然有）。
 * 代价是失效时没有「上次读到几点」这句话，所以失效态靠两处区分：数字压暗 + 按钮变
 * 「重新绑定」——比一行小字更早被看见。
 */
@Composable
fun CardBalanceCard(
    card: CardUi,
    onBind: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val muted = LocalExtraColors.current.muted
    val accent = MaterialTheme.colorScheme.primary

    Card(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "校园卡余额",
                    style = MaterialTheme.typography.labelSmall,
                    color = muted,
                )
                Spacer(Modifier.height(Dim.xs))
                if (card.hasBalance) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            // 失效时数字压暗：一眼能看出「这不是现在的数」
                            card.balance,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Black,
                            color = if (card.bound) accent else muted,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Spacer(Modifier.width(Dim.xs))
                        Text(
                            "元",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (card.bound) accent else muted,
                            // 3dp 是把「元」的下沿对齐到金额的基线，属于字距微调
                            modifier = Modifier.padding(bottom = 3.dp),
                        )
                    }
                    Spacer(Modifier.height(Dim.xs))
                } else {
                    Text(
                        when {
                            card.busy -> "正在读取…"
                            card.error != null -> card.error
                            else -> "绑定后一眼看到饭卡余额"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (card.error != null) MaterialTheme.colorScheme.error else muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(Dim.gap))
            CardAction(card = card, onBind = onBind)
        }
    }
}

/**
 * 右侧动作。
 *
 * 四种状态各给一个**唯一**动作，不做「绑定 / 刷新」并排：
 * 没绑定时刷新没有意义，绑好了再问要不要绑定只会让用户犹豫。
 *
 * **卡片里不再放刷新按钮**：刷新统一走全局下拉刷新（它会同时刷教务、
 * 一卡通、再同步 WebDAV），卡片里的小刷新只能刷余额、容易让人以为「刷过了」。
 * 已绑定且正常时右侧留空（余额和读取时间本身就是状态说明）。
 */
@Composable
private fun CardAction(card: CardUi, onBind: () -> Unit) {
    when {
        card.busy -> Box(
            modifier = Modifier.size(Dim.actionSize),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        // 登录态失效 / 没绑过：两条路都通向绑定页
        !card.bound -> ActionButton(
            text = if (card.hasBalance) "重新绑定" else "绑定",
            onClick = onBind,
        )
        // 已绑定且正常：不放刷新按钮，交给全局下拉刷新
    }
}

/**
 * 「21:23 读到」/「11月11日 21:23 读到」/「还没读到过余额」。
 *
 * 当天只给时刻、跨天补上日期：同一句话里既不想丢掉「什么时候的」，也不想每次都塞满。
 * 失效时改成「上次读到 …」——数字还在，但必须让人看出它不是现在的数。
 *
 * 现在只出现在**设置 → 账户管理**里：概览卡按用户要求只留金额与按钮，
 * 时间这类「二线信息」在需要核对时才去账户页看。
 */
internal fun cardTimeLabel(card: CardUi, now: Long = System.currentTimeMillis()): String {
    if (card.at <= 0L) {
        // 有数字却没有时间，是历史数据缺字段（或手工改过偏好）：
        // 说「还没读到过余额」会和上面的数字自相矛盾
        return if (card.hasBalance) "读取时间未知" else "还没读到过余额"
    }
    val at = Instant.ofEpochMilli(card.at).atZone(ZoneId.systemDefault())
    val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
    val label = if (at.toLocalDate() == today) {
        at.format(DateTimeFormatter.ofPattern("HH:mm"))
    } else {
        at.format(CARD_FMT)
    }
    return if (card.error != null) "上次读到 $label" else "$label 读到"
}

/**
 * 设置页用的一行说明：部门与有效期。
 *
 * 不带姓名——上面「账户」那块已经写了名字，同一屏里出现两次只是占地方。
 */
internal fun cardDetailLabel(card: CardUi): String {
    val bits = listOf(
        if (card.department.isNotBlank()) "部门 ${card.department}" else "",
        if (card.validUntil.isNotBlank()) "有效期至 ${card.validUntil}" else "",
    ).filter { it.isNotBlank() }
    return bits.joinToString(" · ").ifBlank { "已绑定校园卡" }
}
