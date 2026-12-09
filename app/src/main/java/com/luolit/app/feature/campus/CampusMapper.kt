package com.luolit.app.feature.campus

import com.luolit.app.feature.bath.BathUiState
import com.luolit.app.feature.checkin.CheckinUiState

/**
 * 「校园生活」页：澡堂与查寝两个入口。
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
     * 澡堂入口。
     *
     * 用水码直接当行尾的值：这是用户点进来最想看的东西，摆在标签页上就少一次点击。
     * 没订单时不给值 —— 写「无」是噪音，副标题已经说清下一步。
     */
    fun bathRow(state: BathUiState): CampusEntryUi {
        val active = state.active
        return CampusEntryUi(
            key = "campus-bath",
            title = "澡堂预约",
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
            // 副标题只放「下一步做什么」，不复述状态：值那半边已经写了「非考勤日」，
            // 副标题再写「今天不是考勤日」既重复，又让人以为漏了什么。
            else -> state.statusDetail.takeIf(::hasNextStep)
        },
        value = state.statusText.takeIf { it.isNotBlank() && state.bound },
    )

    /** 解释里有没有能照着做的动作。没有就只剩一句复述，不如不写。 */
    private fun hasNextStep(detail: String): Boolean =
        detail.isNotBlank() && NEXT_STEP_WORDS.any { detail.contains(it) }

    private val NEXT_STEP_WORDS = listOf("下拉", "刷新", "到点", "现场", "官方页", "范围", "核对", "绑定")

    fun of(bath: BathUiState, checkin: CheckinUiState): List<CampusEntryUi> =
        listOf(bathRow(bath), checkinRow(checkin))
}
