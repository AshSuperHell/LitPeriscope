package com.luolit.app.feature.overview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.luolit.app.core.designsystem.money.LitRechargeAmounts
import com.luolit.app.model.RechargeTarget
import com.luolit.app.model.RechargeUiState
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.theme.MochiTheme

/**
 * 充值弹层：校园卡与电费共用一份。
 *
 * ## 为什么不让两处各写一遍
 *
 * 底层是两套后端（卡走农行下单、电费走智慧用电支付页），但对用户是同一个动作：
 * 「选个金额 → 确认 → 去支付」。两处各画一份的话，迟早出现「校园卡有 200 没有 300、
 * 电费能填小数但校园卡不能」这类差异，而差异本身又没有理由。
 *
 * 差异只体现在三个参数上：快选档位（[LitRechargeAmounts.Card] / `Power`）、
 * 金额规则（整数 / 两位小数）、是否需要选房间（电费要）。
 *
 * ## 金额为什么不进状态流
 *
 * 正在输入的数字属于「这次弹层」，不属应用状态。存进 `StateFlow` 会让每次按键都往
 * 上游推一次重组，而且关掉再打开会残留上一次的金额 —— 用户上次充了 500，这次打开
 * 就预填 500，手一滑就多充了。
 */
@Composable
fun LitRechargeSheet(
    state: RechargeUiState,
    onDismiss: () -> Unit,
    onSelectRoom: (String) -> Unit,
    onSubmit: (amount: String) -> Unit,
) {
    val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Medium))
    LaunchedEffect(state.target) { sheetState.show() }

    // 默认金额取档位中间那挡：两边最常充的都不是最大值，预填 500 会让人误以为已经选好
    val presets = when (state.target) {
        RechargeTarget.Card -> LitRechargeAmounts.Card.map { it.toString() }
        RechargeTarget.Power -> LitRechargeAmounts.Power
    }
    var amount by remember(state.target) { mutableStateOf(presets.getOrElse(1) { presets.first() }) }

    // 输入框里可能是用户手打的半成品（"1."、"."），只在提交时判合法性，
    // 边打边报错会把「还没打完」当成错误
    val normalized = LitRechargeAmounts.normalize(amount)
    val ruleHint = when (state.target) {
        RechargeTarget.Card -> "10–500 元整数"
        RechargeTarget.Power -> "最多两位小数"
    }

    MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetHeader(title = "${state.target.label}充值")
        MochiSheetContent(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.rooms.size > 1) {
                MochiListSection(header = "充到哪个房间") {
                    state.rooms.forEach { room ->
                        MochiListRow(
                            title = room.label,
                            checked = room.id == state.selectedRoomId,
                            onClick = { onSelectRoom(room.id) },
                        )
                    }
                }
            }

            MochiListSection(
                header = "金额",
                footer = when {
                    state.error != null -> null
                    state.target == RechargeTarget.Card -> "农行通道只收整数，充值后到账可能有几分钟延迟。"
                    else -> "电费按金额充，到账后剩余度数会在下次刷新时更新。"
                },
            ) {
                MochiChipGroup(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    presets.forEach { preset ->
                        MochiChip(
                            label = preset,
                            selected = amount == preset,
                            onClick = { amount = preset },
                        )
                    }
                }
                MochiListTextFieldRow(
                    value = amount,
                    onValueChange = { amount = it },
                    label = "金额",
                    placeholder = ruleHint,
                    // 金额键盘：手机默认给数字，不用切到符号页
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (state.target == RechargeTarget.Card) {
                            KeyboardType.Number
                        } else {
                            KeyboardType.Decimal
                        },
                    ),
                )
            }

            // 错误单独占一行、用错误色，而不是塞进输入框的 placeholder ——
            // 「下单失败」「金额不对」是两回事，混在一起用户分不清该改哪里
            state.error?.let { message ->
                MochiListSection {
                    Text(
                        text = message,
                        style = MochiTheme.textStyles.footnote,
                        color = MochiTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }

            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                MochiButton(
                    onClick = { normalized?.let(onSubmit) },
                    modifier = Modifier.fillMaxWidth(),
                    style = MochiButtonStyle.Filled,
                    enabled = state.canSubmit && normalized != null,
                    minHeight = 48.dp,
                ) {
                    if (state.busy) {
                        MochiActivityIndicator(size = 18.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("正在下单…")
                    } else {
                        Text("去支付")
                    }
                }
            }
            // 留一点底部空隙，按钮不贴着弹层下沿
            Spacer(Modifier.height(8.dp))
        }
    }
}