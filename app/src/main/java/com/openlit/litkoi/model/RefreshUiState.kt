package com.openlit.litkoi.model

data class RefreshUiState(
    val eduOn: Boolean = false,
    val eduMinutes: Int = 60,
    val cardOn: Boolean = false,
    val cardMinutes: Int = 60,
) {

    val summary: String
        get() = when {
            eduOn && cardOn -> "教务与校园卡都开着"
            eduOn -> "只开教务"
            cardOn -> "只开校园卡"
            else -> "都关着"
        }

    companion object {
        val INTERVALS: List<Int> = listOf(30, 60, 120, 360, 720)

        fun label(minutes: Int): String = when {
            minutes < 60 -> "$minutes 分钟"
            minutes < 1440 -> "${minutes / 60} 小时"
            else -> "${minutes / 1440} 天"
        }
    }
}