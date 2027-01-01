package com.openlit.litkoi.feature.campus

import com.openlit.litkoi.feature.attendance.AttendanceMapper
import com.openlit.litkoi.feature.attendance.AttendanceUiState
import com.openlit.litkoi.feature.bath.BathUiState
import com.openlit.litkoi.feature.checkin.CheckinUiState

data class CampusEntryUi(
    val key: String,
    val title: String,
    val value: String?,
)

object CampusMapper {

    fun bathRow(state: BathUiState): CampusEntryUi {
        val active = state.active
        val value = when {
            !state.bound -> "未绑定"
            !active?.code.isNullOrBlank() -> active!!.code
            state.loaded && state.bathrooms.isEmpty() -> "今日未开放"
            else -> "未预约"
        }
        return CampusEntryUi(
            key = "campus-bath",
            title = "用水服务",
            value = value,
        )
    }

    fun checkinRow(
        state: CheckinUiState,
        attendance: AttendanceUiState = AttendanceUiState(),
    ): CampusEntryUi {
        val value = when {
            !state.bound && !attendance.bound -> null
            attendance.bound -> combinedValue(state, attendance)
            !state.bound -> AttendanceMapper.summaryOf(attendance)
            state.signed && state.signedAt.isNotBlank() -> "${state.signedAt} 已签到"
            else -> state.statusText.takeIf { it.isNotBlank() }
        }
        return CampusEntryUi(
            key = "campus-checkin",
            title = "签到与查寝",
            value = value,
        )
    }

    private fun combinedValue(checkin: CheckinUiState, attendance: AttendanceUiState): String? {
        val parts = buildList {
            if (checkin.bound) {
                val text = when {
                    checkin.signed -> "已签"
                    !checkin.loaded -> null
                    else -> shortOf(checkin.statusText)
                }
                text?.let { add("查寝$it") }
            }
            AttendanceMapper.summaryOf(attendance)?.let { add("签到${shortOf(it)}") }
        }
        return parts.joinToString(" · ").takeIf { it.isNotBlank() }
    }

    private fun shortOf(text: String): String = when (text.trim()) {
        "可立即签到", "待签到" -> "待签"
        "已签到" -> "已签"
        "未到时段" -> "未到"
        "今日无需签到", "今日无任务" -> "无任务"
        "离校请假", "已请假" -> "请假"
        "不在名单" -> "无名单"
        "非考勤日" -> "无考勤"
        else -> text.trim()
    }

    fun of(
        bath: BathUiState,
        checkin: CheckinUiState,
        attendance: AttendanceUiState = AttendanceUiState(),
    ): List<CampusEntryUi> =
        listOf(bathRow(bath), checkinRow(checkin, attendance))
}
