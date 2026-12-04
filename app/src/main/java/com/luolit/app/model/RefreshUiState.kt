package com.luolit.app.model

/**
 * 后台定时刷新的设置：教务（课表 / 考试 / 成绩）与校园卡（余额 / 寝室电费）各一组。
 *
 * **为什么不放进 `NotifyUiState`**：那一组讲的是「你开了提醒」与「系统让不让发通知」，
 * 缺通知权限时整组要一起降级；而定时刷新不发通知，把这个代价说进提醒的 footer 里
 * 会让「还差通知权限」变成一句不准的话。
 *
 * 这里的四个值都是**用户明确选择的**配置，不是系统状态，所以没有「允许 / 不允许」字段。
 */
data class RefreshUiState(
    val eduOn: Boolean = false,
    /** 分钟。15 到 1440，越界由 `PreferenceStore` 夹住。 */
    val eduMinutes: Int = 60,
    val cardOn: Boolean = false,
    val cardMinutes: Int = 60,
) {

    /** 页面上给一眼看懂的摘要，和 `SettingsPage` 首页入口右侧那个值同源。 */
    val summary: String
        get() = when {
            eduOn && cardOn -> "教务与校园卡都开着"
            eduOn -> "只开教务"
            cardOn -> "只开校园卡"
            else -> "都关着"
        }

    companion object {
        /** 间隔选项。太短没有意义（教务一次拉取要串好几个接口），太长等于没开。 */
        val INTERVALS: List<Int> = listOf(30, 60, 120, 360, 720)

        fun label(minutes: Int): String = when {
            minutes < 60 -> "$minutes 分钟"
            minutes < 1440 -> "${minutes / 60} 小时"
            else -> "${minutes / 1440} 天"
        }
    }
}