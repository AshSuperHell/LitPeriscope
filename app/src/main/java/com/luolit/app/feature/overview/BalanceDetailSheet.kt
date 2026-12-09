package com.luolit.app.feature.overview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.component.emph
import com.luolit.app.core.designsystem.icon.LitIcon
import com.luolit.app.core.designsystem.icon.LitIcons
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme

/**
 * 校园卡详情弹层：余额、持卡人、卡号，以及充值 / 重新登录。
 *
 * 卡片本身不再放充值按钮：弹层里有完整的上下文（这张卡是谁的、什么时候读到的），
 * 充值与重新登录也都能在同一个地方完成。半屏足够，不挡概览。
 *
 * **没有消费记录**：学校流水接口（`/selftrade/queryCardSelfTradeList`）目前对这套部署
 * 一律返回 `success=false`「服务异常」，连官网页面自己的请求也一样，客户端接不了。
 * 等学校修好或从微哨拿到可用凭证再加，别在这里放一个永远转圈的入口。
 */
@Composable
internal fun BalanceDetailSheet(
    card: OverviewCardUi.Balance,
    onRecharge: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Medium))
    LaunchedEffect(Unit) { sheetState.show() }

    MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetHeader(
            title = "校园卡",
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
            } else if (card.canRecharge) {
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
            // 留一点底部空隙，按钮不贴着弹层下沿
            Spacer(Modifier.height(8.dp))
        }
    }
}
