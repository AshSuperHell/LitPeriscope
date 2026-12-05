package com.luolit.app.model

/**
 * 智能查寝（`xsfw.sec.lit.edu.cn`）的界面状态。
 *
 * 放在 `model` 而不是 `ui`：它由 `data` 层的 `CheckinController` 产出、被页面消费，
 * 两边都不该依赖对方的包。
 *
 * [openWebRequest] 这类「请打开某个页面」的计数器不在这里 —— 那是一次性事件，
 * 走 `AppEvents` 的通道，不再占用状态对象里的一个字段。
 */
data class CheckinUiState(
    /**
     * 本机是否有统一身份（校园卡会话、绑过卡的痕迹、Sso 凭证或 CAS 的 TGC 任一）。
     * false 时页面显示「去绑定」；为 true 时即使这次没刷到，也显示真实原因。
     */
    val bound: Boolean = false,
    val busy: Boolean = false,
    val locating: Boolean = false,
    val signing: Boolean = false,
    val loaded: Boolean = false,
    val cqfs: String = "",
    val kqrq: String = "",
    val inDate: Boolean = false,
    val inTime: Boolean = false,
    val hasQd: Boolean = false,
    val qdsj: String = "",
    val isZcgs: Boolean = false,
    val isWg: Boolean = false,
    val isQj: Boolean = false,
    val isCqmd: Boolean = false,
    val canSign: Boolean = false,
    val statusText: String = "",
    val nearestName: String = "",
    val distanceMeters: Int? = null,
    val allowMeters: Int? = null,
    val inRange: Boolean? = null,
    val accuracyMeters: Int? = null,
    val at: Long = 0L,
    val message: String? = null,
    val messageErr: Boolean = false,
    val error: String? = null,
)
