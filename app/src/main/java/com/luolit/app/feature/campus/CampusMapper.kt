package com.luolit.app.feature.campus

import com.luolit.app.feature.bath.BathUiState
import com.luolit.app.feature.checkin.CheckinUiState

/**
 * 「校园生活」页：用水服务与查寝两个入口。
 *
 * 两件事在数据上互不相干（一个用水码、一个签到），但在用户心里是同一类
 * ——「宿舍楼里的事」，和课表成绩那种学业数据不是一回事。它们合成一个标签页。
 *
 * 每一行只占一行（标题 + 行尾值）：`MochiListRow` 带副标题时右侧箭头会按整行居中，
 * 与标题错位；状态和下一步都收进行尾值，页面只负责画。
 */
data class CampusEntryUi(
    val key: String,
    val title: String,
    val value: String?,
)

object CampusMapper {

    /** 用水服务入口：有正在用的码就把码摆出来，否则直接说当前状态。 */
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

    /**
     * 查寝入口。
     *
     * 状态文字用查寝页自己的口径（[CheckinUiState.statusText]），不再在这里另写一套
     * —— 同一件事两处说法不同，是设置页踩过最多次的坑。
     */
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
