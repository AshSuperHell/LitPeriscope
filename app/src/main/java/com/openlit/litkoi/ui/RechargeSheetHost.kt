package com.openlit.litkoi.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.openlit.litkoi.data.AppContainer
import com.openlit.litkoi.feature.overview.LitRechargeSheet
import com.openlit.litkoi.model.CardUiState
import com.openlit.litkoi.model.PowerUiState
import com.openlit.litkoi.model.RechargeTarget
import com.openlit.litkoi.model.RechargeUiState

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
        //多房间时电费读数只对应当前绑定房间；切到别的房间不能套用这间房的预测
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
