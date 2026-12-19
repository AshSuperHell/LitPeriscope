package com.luolit.app.model

/**
 * 充值的目标：校园卡还是寝室电费。
 *
 * 两者是**两套后端**（卡走农行下单、电费走智慧用电支付页），充值流程、金额规则、
 * 支付页标题都不同，但用户眼里的动作是同一件。用一个枚举把「同一个动作、两套实现」
 * 归一，界面就能只写一份弹层。
 */
enum class RechargeTarget(val label: String) {
    /** 校园卡：整数金额，10–500 元。 */
    Card("校园卡"),

    /** 寝室电费：两位小数，按房间充。 */
    Power("电费"),
}

/**
 * 充值弹层的界面状态。
 *
 * 金额不放在这里 —— 它属于「用户正在输入的东西」，由弹层自己用 `remember` 持有。
 * 存进状态流会让每次按键都往上游推一次，还会在弹层重开时残留上一次的数字。
 *
 * [rooms] 只有电费会用：一个账号名下可能有好几个房间（寝室 + 教研室），充值前必须
 * 明确充哪个。校园卡恒为空。
 */
data class RechargeUiState(
    val target: RechargeTarget,
    /** 进行中：下单请求已发出，等支付页地址。 */
    val busy: Boolean = false,
    /** 上一次失败的原因。空表示没有错误。 */
    val error: String? = null,
    /** 电费可充值的房间；校园卡为空。 */
    val rooms: List<Room> = emptyList(),
    /** 选中的房间 id；电费且只有一个房间时自动选中它。 */
    val selectedRoomId: String = "",
    /** 电费充值预测所需快照；校园卡为空。 */
    val powerSnapshot: PowerSnapshot? = null,
) {
    data class Room(val id: String, val label: String)

    data class PowerSnapshot(
        val currentKwh: Double?,
        val currentMoney: Double?,
        val dailyKwh: Double?,
    )

    /** 能不能下单：不忙、有错误也允许重试、电费还得选好房间。 */
    val canSubmit: Boolean
        get() = !busy && (target == RechargeTarget.Card || selectedRoomId.isNotBlank())
}