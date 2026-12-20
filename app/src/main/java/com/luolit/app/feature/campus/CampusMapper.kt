package com.luolit.app.feature.campus

import com.luolit.app.feature.bath.BathUiState
import com.luolit.app.feature.checkin.CheckinUiState

/**
 * 「校园生活」页：用水服务与查寝两个入口。
 *
 * 这两件事在数据上互不相干（一个用水码、一个签到），但在用户心里是同一类
 * ——「宿舍楼里的事」，和课表成绩那种学业数据不是一回事。所以它们合成一个标签页，
 * 而不是各自占一个标签位。
 *
 * [value] 放「一眼就能确认状态」的那个值（用水码、签到状态），[subtitle] 放一句
 * 补充；两者都由这里算好，页面只负责画 —— 与其它 mapper 同一套分工。
 */
data class CampusEntryUi(
    val key: String,
    val title: String,
    val subtitle: String?,
    val value: String?,
)

object CampusMapper {

    /**
     * 用水服务入口。
     *
     * 用水码直接当行尾的值：这是用户点进来最想看的东西，摆在标签页上就少一次点击。
     * 没订单时不给值 —— 写「无」是噪音，副标题已经说清下一步。
     */
    fun bathRow(state: BathUiState): CampusEntryUi {
        val active = state.active
        return CampusEntryUi(
            key = "campus-bath",
            title = "用水服务",
            subtitle = when {
                !state.bound -> "绑定统一身份后可预约"
                active != null -> active.timeRange.ifBlank { null }
                state.loaded && state.bathrooms.isEmpty() -> "今天没有开放的浴室"
                else -> null
            },
            // 有正在用的码就把码摆出来，没有就直接说「未预约」——
            // 两句话都在行尾，副标题不再重复一遍。
            value = active?.code?.takeIf { it.isNotBlank() } ?: "未预约",
        )
    }

    /**
     * 查寝入口。
     *
     * 状态文字用查寝页自己的口径（[CheckinUiState.statusText]），不再在这里另写一套
     * —— 同一件事两处说法不同，是设置页踩过最多次的坑。
     */
    fun checkinRow(state: CheckinUiState): CampusEntryUi = CampusEntryUi(
        key = "campus-checkin",
        title = "智能查寝",
        subtitle = when {
            !state.bound -> "绑定统一身份后可签到"
            state.signed -> if (state.signedAt.isNotBlank()) "${state.signedAt} 已签到" else "今天已完成签到"
            // 入口行只放简短下一步，完整解释留给查寝详情页，避免小字折行撑高行。
            else -> conciseNextStep(state)
        },
        value = state.statusText.takeIf { it.isNotBlank() && state.bound },
    )

    private fun conciseNextStep(state: CheckinUiState): String? {
        val detail = state.statusDetail
        return when {
            detail.isBlank() -> null
            detail.contains("下拉") || detail.contains("刷新") -> "下拉刷新状态"
            detail.contains("核对") || detail.contains("位置") -> "核对位置后签到"
            detail.contains("范围") -> "进入范围后签到"
            detail.contains("扫码") || detail.contains("现场") -> "需到现场扫码"
            detail.contains("官方页") -> "用官方页签到"
            detail.contains("到点") || detail.contains("时段") -> "到点后可签到"
            detail.contains("绑定") -> "绑定统一身份后可签到"
            else -> null
        }
    }

    fun of(bath: BathUiState, checkin: CheckinUiState): List<CampusEntryUi> =
        listOf(bathRow(bath), checkinRow(checkin))
}
