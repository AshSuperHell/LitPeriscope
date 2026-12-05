package com.luolit.app.feature.checkin

import com.luolit.app.model.CheckinUiState as RawCheckinUiState

/**
 * 查寝打卡页的完整状态。
 *
 * 与 `model/CheckinUiState` 分开：那份是 `data` 层的原始状态（含一堆 `cqfs` / `isZcgs`
 * 这类接口字段名），这一份只有「画得出来的东西」。翻译在 [CheckinMapper] 里做，
 * 页面不碰原始字段 —— 于是这个页面能在 JVM 单测里跑。
 *
 * [verdict] 是这个页面唯一真正重要的字段：**现在能不能签、不能签是因为什么**。
 * 它必须是一个结构而不是一句文案，因为「不能签」有六种完全不同的原因，
 * 而每一种的下一步动作都不一样（等时段 / 去官方页扫码 / 什么都不用做）。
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
    /** 至少成功读到过一次状态。没读到过时不能说「今天不用签」。 */
    val loaded: Boolean = false,
    /** 今天签到没有。 */
    val signed: Boolean = false,
    /** 签到时刻「21:03」；没签为空串。 */
    val signedAt: String = "",
    /** 「已签到 / 可立即签到 / 未到时段 / 离校请假…」 */
    val statusText: String = "",
    /** 为什么是这个状态，一句话解释。 */
    val statusDetail: String = "",
    /** 现在能不能一键签到。 */
    val canSign: Boolean = false,
    /**
     * 能不能签由谁决定 —— 决定页面显示「一键签到」按钮还是「打开官方查寝页」按钮。
     *
     * 分这三种是因为**只有 [Mode.Location] 我们能自己做**；另外两种强行做只会失败。
     */
    val mode: SignMode = SignMode.Unknown,
    /** 最近签到点名字。 */
    val nearestName: String = "",
    /** 距最近签到点多少米；没有定位时 null。 */
    val distanceMeters: Int? = null,
    /** 允许范围多少米。 */
    val allowMeters: Int? = null,
    /** 在不在范围内；没定位时为 null。 */
    val inRange: Boolean? = null,
    /** 定位精度多少米。 */
    val accuracyMeters: Int? = null,
    val at: Long = 0L,
    val message: String? = null,
    val messageErr: Boolean = false,
    val error: String? = null,
) {
    /**
     * 签到按钮该不该亮。
     *
     * 不只看 [canSign]：还得有定位、且在范围内。否则按钮点下去必然被
     * `CheckinController` 里那道距离检查拦下来 —— 让用户白点一次再报错，
     * 不如一开始就说清楚差多远。
     */
    val canSubmit: Boolean
        get() = bound && canSign && !signing && !busy && mode == SignMode.Location &&
            inRange == true

    /** 距离那一行怎么说。没定位时不画。 */
    val distanceLabel: String?
        get() {
            val dist = distanceMeters ?: return null
            val allow = allowMeters
            return when {
                inRange == true -> "$nearestName · 距此 $dist 米（允许 $allow 米内）"
                inRange == false -> "$nearestName · 距此 $dist 米，超出 $allow 米"
                else -> "$nearestName · 距此 $dist 米"
            }
        }
}

/** 这个学校的查寝是哪种签到方式。 */
enum class SignMode {
    /** 定位签到 —— 我们能在应用内一键完成。 */
    Location,

    /** 扫码签到 —— 必须到现场用官方页扫，我们代不了。 */
    QrCode,

    /** 其它方式（或者还没读到）。 */
    Unknown,
}

/**
 * 查寝页的全部意图。
 *
 * [openOfficial] 与 [sign] 是**两个不同的动作**，不能合成一个「去签到」：
 * 扫码查寝只能打开官方页，定位查寝才能一键完成。合成一个的话，
 * 扫码学校的用户点下去只会看到一句失败。
 */
interface CheckinActions {
    fun sign()
    fun locateNow()
    fun refresh()
    fun openOfficial()
    fun dismissMessage()
}