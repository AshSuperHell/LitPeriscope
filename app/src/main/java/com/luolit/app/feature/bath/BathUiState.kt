package com.luolit.app.feature.bath

/**
 * 澡堂预约页的完整状态。
 *
 * 与 `model/BathUiState` 的区别只有一个但很重要：那份**装着 `core:data` 的
 * `BathService.Bathroom` 等类型**，是给 `data` 层与概览 mapper 用的；这一份是
 * `feature` 层的，`FeatureBoundaryTest` 不许 `feature` 反向依赖 `app.data`，
 * 而 `BathService` 在 `core:data` 里（这层允许），但页面要能在 JVM 单测里跑，
 * 所以把「画得出来的文字」全在 [BathMapper] 里算好，页面不碰原始模型。
 *
 * 三组忙碌位分开，不合并成一个 `busy`：预约和退订在同一个页面上，
 * 点「预约」时按钮要转圈、「退订」不能跟着灰掉 —— 反过来也一样。
 */
data class BathUiState(
    /**
     * 本机是否有统一身份（校园卡会话、绑过卡的痕迹、Sso 凭证或 CAS 的 TGC 任一）。
     * false 时页面显示「去绑定」；为 true 时即使这次没刷到，也显示真实原因。
     */
    val bound: Boolean = false,
    val busy: Boolean = false,
    val ordering: Boolean = false,
    val revoking: Boolean = false,
    val terminalsBusy: Boolean = false,
    /** 至少成功拉到过一次浴室列表。没拉到过时页面分不清「没开放」和「没登录」。 */
    val loaded: Boolean = false,
    /** 当前订单（用水码）。 */
    val active: ActiveOrderUi? = null,
    val selectedCode: String = "",
    val selectedSlot: String = "",
    val defaultCode: String = "",
    val bathrooms: List<BathroomUi> = emptyList(),
    /** 当前选中浴室 + 时段还剩几个空位；null = 还没查到。 */
    val freeTerminals: Int? = null,
    val history: List<HistoryOrderUi> = emptyList(),
    val at: Long = 0L,
    val message: String? = null,
    val messageErr: Boolean = false,
    val error: String? = null,
    val boundDevices: List<BoundDeviceUi> = emptyList(),
    val boundDevicesLoaded: Boolean = false,
    val activeValve: ActiveValveUi? = null,
    val valveOpeningCode: String? = null,
    val valveClosing: Boolean = false,
    val deviceManaging: Boolean = false,
) {
    /** 有没有一条待展示的用水码。 */
    val hasActive: Boolean get() = active != null

    val selectedBathroom: BathroomUi? get() = bathrooms.firstOrNull { it.code == selectedCode }

    /** 当前选中项是否能下单：得选了浴室、选了时段、且没有正在进行的订单。 */
    val canOrder: Boolean
        get() = bound && !ordering && !revoking && !busy && selectedCode.isNotBlank() &&
            selectedSlot.isNotBlank() && active == null
}

/**
 * 一间浴室。
 *
 * [slots] 是「14:00-14:30」这种原始写法 —— 保留原样，因为下单时要原封不动传回去。
 * 展示用的 [openRange] 另外算。
 *
 * **刻意没有性别字段。** 接口的 `sex` 是 `"0"` / `"1"` 这种码，界面上没法自查，
 * 标错了会把用户引到错误的浴室 —— 真机上就有人照着「开元校区第二浴池 · 女」
 * 去找男浴，而那一间的名字里根本没写性别。名字里写了「九都校区男浴」的行，
 * 标题本身就把性别说清了，副标题再标一遍只是占宽度。
 *
 * `data` 层的 `BathService.Bathroom.sex` 留着：它决定时段长度（男浴 / 女浴
 * 分组不一样），那是真用途，只是**不上界面**。
 */
data class BathroomUi(
    val code: String,
    val name: String,
    /** 「14:00 - 22:00」 */
    val openRange: String,
    val slots: List<String>,
    /** 该浴室是当前默认浴室。 */
    val isDefault: Boolean,
)

/** 一条进行中的预约 —— 也就是那张用水码。 */
data class ActiveOrderUi(
    /** 六位码，唯一要念出来的数字。 */
    val code: String,
    val roomName: String,
    /** 「14:00 - 14:30」 */
    val timeRange: String,
    /** 「还剩 12 分钟」；已结束或算不出来时为空串。 */
    val remaining: String,
    /** 「今天 / 12月5日」。跨天时要说清是哪天，光看「14:00」不够。 */
    val dateLabel: String,
    val orderNo: String,
)

/** 一条历史预约。 */
data class HistoryOrderUi(
    val roomName: String,
    val status: String,
    val dateLabel: String,
    val timeRange: String,
    val code: String,
    /** 取消过 / 已完成 —— 决定这一行的颜色。 */
    val canceled: Boolean,
)

/** 一台已绑定的水控终端设备。 */
data class BoundDeviceUi(
    val poscode: String,
    val isActive: Boolean = false,
)

/** 本地记录的正在开启的水阀设备。 */
data class ActiveValveUi(
    val poscode: String,
    val elapsedLabel: String,
    /** 开启超过 5 分钟时提示「可能已在机器上关水」。 */
    val staleHint: Boolean = false,
)

/**
 * 澡堂页的全部意图。
 *
 * 做成接口而不是给页面塞十几个 lambda：与 `SettingsActions` 同一套理由，
 * 增删动作只改这里与实现方，页面签名不会跟着膨胀。
 */
interface BathActions {
    /** 换选中的浴室（不改变落盘的默认浴室）。 */
    fun selectBathroom(code: String)

    /** 把某间浴室设为默认 —— 下次进来直接选中它。 */
    fun setDefaultBathroom(code: String)

    /** 换时段。 */
    fun selectSlot(slot: String)

    /** 下预约单。 */
    fun order()

    /** 退订当前订单。 */
    fun revoke()

    /** 重新拉一次浴室列表与当前订单。 */
    fun refresh()

    /** 打开官方澡堂页（接口拒绝时的兜底入口）。 */
    fun openOfficial()

    /** 清掉操作结果横幅。 */
    fun dismissMessage()

    /** 开启指定 6 位设备号的水阀（支持绑定设备或临时输码）。 */
    fun openValve(poscode: String)

    /** 远程关闭当前水阀（遇到 WATER10005 时自动同步清除本地态）。 */
    fun closeValve()

    /** 纯本地清除开阀状态（用户在机器上手动关水后用）。 */
    fun dismissActiveValve()

    /** 绑定 6 位设备号。 */
    fun bindDevice(poscode: String)

    /** 解绑指定设备。 */
    fun unbindDevice(poscode: String)
}