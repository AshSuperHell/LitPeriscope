package com.openlit.litkoi.model

enum class RechargeTarget(val label: String) {
    Card("校园卡"),

    Power("电费"),
}

//rooms 只有电费会用：一个账号名下可能有好几个房间（寝室 + 教研室），充值前必须明确充哪个。
data class RechargeUiState(
    val target: RechargeTarget,
    val busy: Boolean = false,
    val error: String? = null,
    val rooms: List<Room> = emptyList(),
    val selectedRoomId: String = "",
    val powerSnapshot: PowerSnapshot? = null,
) {
    data class Room(val id: String, val label: String)

    data class PowerSnapshot(
        val currentKwh: Double?,
        val currentMoney: Double?,
        val dailyKwh: Double?,
    )

    val canSubmit: Boolean
        get() = !busy && (target == RechargeTarget.Card || selectedRoomId.isNotBlank())
}