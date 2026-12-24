package com.luolit.app.feature.campus

import com.luolit.app.feature.bath.BathUiState
import com.luolit.app.feature.checkin.CheckinUiState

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

    fun checkinRow(state: CheckinUiState): CampusEntryUi {
        val value = when {
            !state.bound -> null
            state.signed && state.signedAt.isNotBlank() -> "${state.signedAt} 已签到"
            else -> state.statusText.takeIf { it.isNotBlank() }
        }
        return CampusEntryUi(
            key = "campus-checkin",
            title = "智能查寝",
            value = value,
        )
    }

    fun of(bath: BathUiState, checkin: CheckinUiState): List<CampusEntryUi> =
        listOf(bathRow(bath), checkinRow(checkin))
}
