package com.openlit.litkoi.feature.attendance

data class AttendanceTaskUi(
    val rwbh: String,
    val title: String,
    val timeRange: String,
    val methodLabel: String,
    val statusText: String,
    val statusDetail: String,
    val signed: Boolean = false,
    val signedAt: String = "",
    val signedPlace: String = "",
    val canSign: Boolean = false,
    val nativeLocationOnly: Boolean = false,
    val needsLocation: Boolean = false,
    val allowOutOfRange: Boolean = false,
    val nearestName: String = "",
    val distanceMeters: Int? = null,
    val allowMeters: Int? = null,
    val inRange: Boolean? = null,
    val accuracyMeters: Int? = null,
    val buttonLabel: String = "",
    val buttonEnabled: Boolean = false,
    val buttonOpensOfficial: Boolean = false,
    val footer: String? = null,
) {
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

    val canSubmit: Boolean
        get() = canSign && nativeLocationOnly && (inRange == true || (allowOutOfRange && inRange == false))
}

data class AttendanceUiState(
    val bound: Boolean = false,
    val busy: Boolean = false,
    val locating: Boolean = false,
    val signingTask: String? = null,
    val loaded: Boolean = false,
    val tasks: List<AttendanceTaskUi> = emptyList(),
    val message: String? = null,
    val messageErr: Boolean = false,
    val error: String? = null,
)

interface AttendanceActions {
    fun refresh()
    fun locateNow()
    fun sign(rwbh: String)
    fun openOfficial(rwbh: String? = null)
    fun dismissMessage()
}
