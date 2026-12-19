package com.luolit.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.luolit.app.data.AppContainer
import com.luolit.app.feature.overview.LitRechargeSheet
import com.luolit.app.model.CardUiState
import com.luolit.app.model.PowerUiState
import com.luolit.app.model.RechargeTarget
import com.luolit.app.model.RechargeUiState

/**
 * 充值弹层：校园卡与电费共用同一个 sheet，只在这里决定是哪一个。
 *
 * 从 `MainActivity` 拆出来，让主入口只剩页面编排。房间列表来自电费状态
 * （一个账号可能有好几个房间），校园卡没有这一步；只读一个房间时自动选中 ——
 * 让用户为一个只有一种选择的选项再点一次是白费一步。
 */
@Composable
internal fun RechargeSheetHost(
    container: AppContainer,
    target: RechargeTarget,
    cardState: CardUiState,
    powerState: PowerUiState,
    onDismiss: () -> Unit,
) {
    val rechargeState = when (target) {
        RechargeTarget.Card -> RechargeUiState(
            target = target,
            busy = cardState.recharging,
            error = cardState.rechargeError,
        )

        RechargeTarget.Power -> {
            val rooms = powerState.devices
                .filter { it.roomId.isNotBlank() }
                .map { device ->
                    RechargeUiState.Room(
                        id = device.roomId,
                        label = listOf(device.buildName, device.room)
                            .filter { it.isNotBlank() }
                            .joinToString(" ")
                            .ifBlank { device.roomId },
                    )
                }
            RechargeUiState(
                target = target,
                busy = powerState.recharging,
                error = powerState.rechargeError,
                rooms = rooms,
                selectedRoomId = rooms.singleOrNull()?.id.orEmpty(),
                powerSnapshot = RechargeUiState.PowerSnapshot(
                    currentKwh = powerState.kwh.trim().toDoubleOrNull(),
                    currentMoney = powerState.money.trim().toDoubleOrNull(),
                    dailyKwh = powerState.dailyKwh,
                ),
            )
        }
    }
    var powerRoom by remember(target) { mutableStateOf("") }
    val effective = if (target == RechargeTarget.Power) {
        val selected = powerRoom.ifBlank { rechargeState.selectedRoomId }
        val selectedLabel = rechargeState.rooms.firstOrNull { it.id == selected }?.label.orEmpty()
        // 多房间时电费读数只对应当前绑定房间；切到别的房间不能套用这间房的预测
        val snapshotFitsSelected = rechargeState.rooms.size <= 1 ||
            powerState.room.isBlank() ||
            selectedLabel.contains(powerState.room)
        rechargeState.copy(
            selectedRoomId = selected,
            powerSnapshot = rechargeState.powerSnapshot.takeIf { snapshotFitsSelected },
        )
    } else {
        rechargeState
    }
    // `key(target)` 让它换目标时重建，不会把上一次充值的金额与错误带过去。
    key(target) {
        LitRechargeSheet(
            state = effective,
            onDismiss = onDismiss,
            onSelectRoom = { powerRoom = it },
            onSubmit = { amount ->
                when (target) {
                    RechargeTarget.Card -> container.card.recharge(amount.toIntOrNull() ?: 0)
                    RechargeTarget.Power -> container.power.recharge(
                        amountRaw = amount,
                        roomId = effective.selectedRoomId,
                    )
                }
            },
        )
    }
}
