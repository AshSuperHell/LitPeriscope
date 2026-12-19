package com.luolit.app.feature.overview

import androidx.compose.foundation.background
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luolit.app.core.data.campus.PowerForecast
import com.luolit.app.core.designsystem.money.LitRechargeAmounts
import com.luolit.app.model.RechargeTarget
import com.luolit.app.model.RechargeUiState
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiMaterialsScope
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.utils.MochiHapticProfile
import ui.feice.mochi.utils.rememberMochiHaptics

/**
 * 充值弹层：校园卡与电费共用一份。
 *
 * ## 交互设计
 *
 * - 上方提供 `1 / 5 / 10 / 20 / 50 / 100` 六枚面额块，拖近或轻点即可经 Mochi 融球动效吸入底部金额胶囊累加；
 * - 刚打开弹窗从 `0` 元起手，附带「撤销 / 清零」快捷操作，避免上次金额残留导致手滑多充；
 * - 校园卡遵循农行通道 `10–500` 元整数限制，电费支持任意正整数金额组合；
 * - 金额仍只存放在弹层本地 `remember`，不进全局状态流。
 */
@Composable
fun LitRechargeSheet(
    state: RechargeUiState,
    onDismiss: () -> Unit,
    onSelectRoom: (String) -> Unit,
    onSubmit: (amount: String) -> Unit,
) {
    val sheetState = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Large))
    LaunchedEffect(state.target) { sheetState.show() }

    val scheme = MochiTheme.colorScheme
    val haptics = rememberMochiHaptics(MochiHapticProfile.IosLike)
    val history = remember(state.target) { mutableStateListOf<Int>() }
    var limitHint by remember(state.target) { mutableStateOf<String?>(null) }

    val totalAmount = history.sum()
    val minAmount = if (state.target == RechargeTarget.Card) LitRechargeAmounts.CardMin else 1
    val maxAmount = if (state.target == RechargeTarget.Card) LitRechargeAmounts.CardMax else LitRechargeAmounts.PowerMax
    val amountValid = totalAmount in minAmount..maxAmount

    val statusText = when {
        limitHint != null -> limitHint!!
        totalAmount == 0 -> "拖动或轻点面额融进金额栏"
        state.target == RechargeTarget.Card && totalAmount < minAmount ->
            "还差 ${minAmount - totalAmount} 元起充"
        else -> "已组合 ${history.size} 笔"
    }
    val statusColor = when {
        limitHint != null -> scheme.error
        state.target == RechargeTarget.Card && totalAmount in 1 until minAmount -> scheme.error
        else -> scheme.onSurfaceVariant
    }

    // Large 档弹层表面本身是 100% 不透明纯色，但 MochiSheet 默认仍会在底下对全屏跑一份
    // 4-pass AGSL 液态玻璃模糊（完全被纯色盖住看不见，却每帧白吃 6–10ms GPU/Issue）。
    // 这里对充值弹层关闭底层无效玻璃，让融球着色器独占整帧预算、稳跑 120fps。
    MochiMaterialsScope(NoSheetGlassMaterials) {
        MochiSheet(state = sheetState, onDismiss = onDismiss) {
        MochiSheetHeader(
            title = "${state.target.label}充值",
            actions = {
                MochiButton(
                    onClick = onDismiss,
                    style = MochiButtonStyle.Text,
                    minHeight = 36.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text("关闭")
                }
            },
        )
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

            MochiListCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    LitRechargeMetaballStage(
                        target = state.target,
                        denominations = LitRechargeAmounts.Denominations,
                        totalAmountProvider = { history.sum() },
                        maxAmount = maxAmount,
                        enabled = !state.busy,
                        onAdd = { value ->
                            history.add(value)
                            limitHint = null
                        },
                        onExceedLimit = {
                            limitHint = if (state.target == RechargeTarget.Card) {
                                "校园卡单次最高 $maxAmount 元"
                            } else {
                                "单次金额上限 $maxAmount 元"
                            }
                        },
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .height(1.dp)
                            .background(scheme.outlineVariant.copy(alpha = 0.4f)),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = statusText,
                            style = MochiTheme.textStyles.footnote,
                            color = statusColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        MochiButton(
                            onClick = {
                                if (history.isNotEmpty()) {
                                    history.removeAt(history.lastIndex)
                                    limitHint = null
                                    haptics.tick()
                                }
                            },
                            style = MochiButtonStyle.Text,
                            enabled = history.isNotEmpty() && !state.busy,
                            minHeight = 36.dp,
                            contentPadding = PaddingValues(horizontal = 10.dp),
                        ) {
                            Text("撤销")
                        }
                        MochiButton(
                            onClick = {
                                if (history.isNotEmpty()) {
                                    history.clear()
                                    limitHint = null
                                    haptics.tick()
                                }
                            },
                            style = MochiButtonStyle.Text,
                            enabled = history.isNotEmpty() && !state.busy,
                            minHeight = 36.dp,
                            contentPadding = PaddingValues(horizontal = 10.dp),
                        ) {
                            Text("清零")
                        }
                    }
                }
            }

            if (state.target == RechargeTarget.Power && totalAmount > 0) {
                val snapshot = state.powerSnapshot
                val estimate = remember(snapshot, totalAmount) {
                    if (snapshot == null) {
                        null
                    } else {
                        PowerForecast.estimateAfterRecharge(
                            currentKwh = snapshot.currentKwh,
                            currentMoney = snapshot.currentMoney,
                            dailyKwh = snapshot.dailyKwh,
                            rechargeYuan = totalAmount.toDouble(),
                        )
                    }
                }
                Text(
                    text = estimate?.summary ?: "用电数据不足，暂无法预测可用时间",
                    style = MochiTheme.textStyles.footnote,
                    color = if (estimate != null) scheme.primary else scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 14.dp),
                )
            }

            if (state.error == null) {
                Text(
                    text = if (state.target == RechargeTarget.Card) {
                        "农行通道支持 ${LitRechargeAmounts.CardMin}–${LitRechargeAmounts.CardMax} 元整数，充值后到账可能有几分钟延迟。"
                    } else {
                        "电费按组合金额下单，到账后剩余度数会在下次刷新时更新。"
                    },
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            } else {
                MochiListSection {
                    Text(
                        text = state.error,
                        style = MochiTheme.textStyles.footnote,
                        color = scheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }

            val payColors = MochiButtonDefaults.colors(MochiButtonStyle.Filled).let { base ->
                remember(base, scheme.primary, scheme.onPrimary) {
                    base.copy(
                        disabledContainer = scheme.primary.copy(alpha = 0.55f),
                        disabledContent = scheme.onPrimary.copy(alpha = 0.85f),
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                MochiButton(
                    onClick = {
                        if (amountValid) {
                            onSubmit(totalAmount.toString())
                        } else {
                            haptics.threshold()
                            limitHint = if (totalAmount == 0) {
                                "请先拖动或轻点面额组合金额"
                            } else {
                                "校园卡单次需满 $minAmount 元才能支付"
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    style = MochiButtonStyle.Filled,
                    colors = payColors,
                    enabled = state.canSubmit,
                    minHeight = 48.dp,
                ) {
                    if (state.busy) {
                        MochiActivityIndicator(size = 18.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("正在下单…")
                    } else if (totalAmount > 0) {
                        Text("去支付 ¥$totalAmount")
                    } else {
                        Text("去支付")
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
    }
}

private val NoSheetGlassMaterials = MochiMaterials(scrollEdge = null)
