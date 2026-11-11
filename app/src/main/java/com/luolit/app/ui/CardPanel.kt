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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
 * 余额来自一校通（和教务不是一套账号），所以它有三种状态，且**每种都要说清为什么**：
 *
 *  1. 没绑定 → 给一个绑定入口，而不是显示「--」让人猜；
 *  2. 有数字 → 大字余额 + 卡号 + 读取时间；
 *  3. 登录态失效 → 数字**留着**并标「上次读到」，同时把按钮换成重新绑定。
 *
 * 第 3 种是刻意的：余额是「钱」，一个明确标了时间的旧数字，比一片空白有用；
 * 但不能假装它还准，所以不可刷新的状态必须写在卡片上。
 */
@Composable
fun CardBalanceCard(
    card: CardUi,
    onBind: () -> Unit,
    onRefresh: () -> Unit,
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
                    Text(
                        cardCaption(card),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (card.error != null) MaterialTheme.colorScheme.error else muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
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
            CardAction(card = card, onBind = onBind, onRefresh = onRefresh)
        }
    }
}

/**
 * 右侧动作。
 *
 * 四种状态各给一个**唯一**动作，不做「绑定 / 刷新」并排：
 * 没绑定时刷新没有意义，绑好了再问要不要绑定只会让用户犹豫。
 */
@Composable
private fun CardAction(card: CardUi, onBind: () -> Unit, onRefresh: () -> Unit) {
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
        else -> Box(
            modifier = Modifier
                .size(Dim.actionSize)
                .clip(CircleShape)
                .background(LocalExtraColors.current.cardAlt)
                .hapticClickable(onClick = onRefresh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Refresh,
                contentDescription = "刷新余额",
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 副行：先交代状态（失效了没有），再交代卡片身份，末尾是读到的时间。 */
internal fun cardCaption(card: CardUi, now: Long = System.currentTimeMillis()): String {
    val parts = buildList {
        if (card.error != null) {
            // 失效时只留「状态 + 时间」：卡号是次要信息，塞进去会把时间挤成省略号，
            // 而这时候用户唯一想知道的就是「这数字是什么时候的」。卡号去设置页看
            add("登录已失效")
            add(cardTimeLabel(card, now))
            return@buildList
        }
        if (card.cardNo.isNotBlank()) add("卡号 ${card.cardNo}")
        add(cardTimeLabel(card, now))
    }
    return parts.joinToString(" · ")
}

/**
 * 「21:23 读到」/「11月11日 21:23 读到」/「还没读到过余额」。
 *
 * 当天只给时刻、跨天补上日期：同一句话里既不想丢掉「什么时候的」，也不想每次都塞满。
 * 失效时改成「上次读到 …」——数字还在，但必须让人看出它不是现在的数。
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
