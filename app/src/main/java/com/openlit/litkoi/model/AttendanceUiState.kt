package com.openlit.litkoi.model

data class AttendancePointState(
    val code: String,
    val name: String,
    val lng: Double,
    val lat: Double,
    val radiusMeters: Double,
)

data class AttendanceTaskUiState(
    val rwbh: String,
    val title: String,
    val startDate: String = "",
    val endDate: String = "",
    val startTime: String = "",
    val endTime: String = "",
    val qdfs: String = "",
    val qdfsLabel: String = "",
    val qdpl: String = "",
    val qdplLabel: String = "",
    val sfqj: Boolean = false,
    val qjxssfqd: Boolean = false,
    val finished: Boolean = false,
    val todayNeeded: Boolean = false,
    val signed: Boolean = false,
    val signedAt: String = "",
    val signedPlace: String = "",
    val inWindow: Boolean = false,
    val allowOutOfRange: Boolean = false,
    val needsAdditional: Boolean = false,
    val curTime: String = "",
    val points: List<AttendancePointState> = emptyList(),
    val nearestName: String = "",
    val distanceMeters: Int? = null,
    val allowMeters: Int? = null,
    val inRange: Boolean? = null,
) {
    val needsLocation: Boolean get() = qdfs.contains('1')
    val needsScan: Boolean get() = qdfs.contains('2') || qdfs.contains('3')
    val needsPhoto: Boolean get() = qdfs.contains('4')
    val nativeLocationOnly: Boolean
        get() = needsLocation && !needsScan && !needsPhoto && !needsAdditional
    val blockedByLeave: Boolean get() = sfqj && !qjxssfqd
    val canSign: Boolean
        get() = todayNeeded && inWindow && !signed && !finished && !blockedByLeave
}

data class AttendanceUiState(
    val bound: Boolean = false,
    val busy: Boolean = false,
    val locating: Boolean = false,
    val signingTask: String? = null,
    val loaded: Boolean = false,
    val tasks: List<AttendanceTaskUiState> = emptyList(),
    val accuracyMeters: Int? = null,
    val at: Long = 0L,
    val message: String? = null,
    val messageErr: Boolean = false,
    val error: String? = null,
)
