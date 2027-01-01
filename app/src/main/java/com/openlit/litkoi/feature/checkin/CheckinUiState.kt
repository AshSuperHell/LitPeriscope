package com.openlit.litkoi.feature.checkin

import com.openlit.litkoi.model.CheckinUiState as RawCheckinUiState

//verdict 必须是结构而不是一句文案：不能签有六种原因，下一步动作各不相同。
data class CheckinUiState(
    val bound: Boolean = false,
    val busy: Boolean = false,
    val locating: Boolean = false,
    val signing: Boolean = false,
    //没读到过时不能说「今天不用签」。
    val loaded: Boolean = false,
    val signed: Boolean = false,
    val signedAt: String = "",
    val statusText: String = "",
    val statusDetail: String = "",
    val canSign: Boolean = false,
    //分这三种是因为只有 Mode.Location 我们能自己做；另外两种强行做只会失败。
    val mode: SignMode = SignMode.Unknown,
    val nearestName: String = "",
    val distanceMeters: Int? = null,
    val allowMeters: Int? = null,
    val inRange: Boolean? = null,
    val accuracyMeters: Int? = null,
    val at: Long = 0L,
    val message: String? = null,
    val messageErr: Boolean = false,
    val error: String? = null,
) {
    val canSubmit: Boolean
        get() = bound && canSign && !signing && !busy && mode == SignMode.Location &&
            inRange == true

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

enum class SignMode {
    Location,

    //扫码签到，必须到现场用官方页扫，我们代不了。
    QrCode,

    Unknown,
}

//openOfficial 与 sign 是两个不同的动作，不能合成一个「去签到」：扫码查寝只能打开官方页，定位查寝才能一键完成。
interface CheckinActions {
    fun sign()
    fun locateNow()
    fun refresh()
    fun openOfficial()
    fun dismissMessage()
}