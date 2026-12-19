package com.luolit.app.model

import com.luolit.app.core.data.campus.BathService
import com.luolit.app.core.data.campus.WaterValveService

/**
 * 澡堂用水码（`ecard.lit.edu.cn/bathroom`）的界面状态。
 *
 * 三组「同名的忙碌位」是故意分开的，不要合并成一个 `busy`：
 * 预约和退订都跑在同一个页面上，用户点「预约」时按钮要转圈、但「退订」按钮不能跟着
 * 一起灰掉——反过来也一样。`terminalsBusy` 只是角落里那个「空闲位置」小数字在等回包，
 * 更不该让整页进入忙碌态。
 *
 * [selectedCode] / [selectedSlot] 是**界面当前选中的那一格**，和落盘的默认浴室
 * [defaultCode] 分开：用户临时点开 3 号楼看看空闲位，不等于把默认浴室改掉。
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
    /** 至少成功拉到过一次浴室列表。 */
    val loaded: Boolean = false,
    val defaultCode: String = "",
    val selectedCode: String = "",
    val selectedSlot: String = "",
    /** 当前选中浴室 + 时段还剩几个空位；null = 还没查到。 */
    val freeTerminals: Int? = null,
    val bathrooms: List<BathService.Bathroom> = emptyList(),
    val activeOrder: BathService.ActiveOrder? = null,
    val history: List<BathService.HistoryOrder> = emptyList(),
    val at: Long = 0L,
    /** 操作结果横幅（成功或失败），比 toast 停留久，方便对着抄用水码。 */
    val message: String? = null,
    val messageErr: Boolean = false,
    val error: String? = null,
    /** 已绑定的水控终端设备。 */
    val boundDevices: List<WaterValveService.BoundDevice> = emptyList(),
    val boundDevicesLoaded: Boolean = false,
    /** 本地记录的当前开阀设备（机器端可能已手动关闭，界面需始终保留一键清除出口）。 */
    val activeValve: WaterValveService.ActiveValve? = null,
    val valveOpeningCode: String? = null,
    val valveClosing: Boolean = false,
    val deviceManaging: Boolean = false,
) {
    /** 有没有一条待展示的用水码（决定首页要不要显示「当前用水码」入口）。 */
    val hasActiveOrder: Boolean get() = activeOrder != null
}
