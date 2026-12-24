package com.luolit.app.ui.overview

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.luolit.app.core.model.Exam
import com.luolit.app.core.data.sync.SyncChannel
import com.luolit.app.data.AppContainer
import com.luolit.app.data.hasCampusIdentity
import com.luolit.app.feature.exams.HomeworkUiState
import com.luolit.app.feature.overview.OverviewLayout
import com.luolit.app.feature.overview.OverviewUiState
import com.luolit.app.feature.overview.nowMinuteOf
import com.luolit.app.feature.overview.overviewUiStateOf
import com.luolit.app.model.AppearanceUiState
import com.luolit.app.model.BathUiState
import com.luolit.app.model.CardUiState
import com.luolit.app.model.CheckinUiState
import com.luolit.app.model.EduUiState
import com.luolit.app.model.Phase
import com.luolit.app.model.PowerUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.LocalTime

/**
 * 概览页的 ViewModel：把六条数据流合成一份 UI 状态，把页面的意图转回去。
 *
 * **没有任何业务判断** —— 「哪张卡有内容」「现在算不算在上课」「还剩多久」
 * 全在 [overviewUiStateOf] 与 `OverviewLogic` 里，那些是纯函数，能在 JVM 单测里跑。
 *
 * 这里唯一自己管的是**时钟**：概览上所有「还剩 65 分」「25 分钟后」都要随时间自己走。
 * 30 秒一跳，与课表页同节奏 —— 分钟级文案最多晚半分钟，用户感知不到；再密就是白烧电。
 *
 * ## combine 为什么分两层
 *
 * `kotlinx.coroutines` 只为 2~5 个流提供了带类型的 `combine` 重载，9 个流只能走
 * vararg 版本拿 `Array<*>`，那就要在每个下标上写一次强转 —— 加一条流就得数一遍下标，
 * 顺序错了编译器也不会拦。这里把流分成三组，各自在自己的 `combine` 里就是带类型的，
 * 光看形参就知道谁是谁。
 */
class OverviewViewModel(
    edu: Flow<EduUiState>,
    card: Flow<CardUiState>,
    power: Flow<PowerUiState>,
    bath: Flow<BathUiState>,
    checkin: Flow<CheckinUiState>,
    manualExams: Flow<List<Exam>>,
    layout: Flow<OverviewLayout>,
    appearance: Flow<AppearanceUiState>,
    private val refreshAll: () -> Unit,
    homework: Flow<HomeworkUiState> = flowOf(HomeworkUiState()),
    initial: OverviewUiState = OverviewUiState(isLoading = true),
) : ViewModel() {

    /** 时钟：只发一个「现在」，值本身不重要，变化才是。 */
    private val clock: Flow<Unit> = flow {
        while (true) {
            emit(Unit)
            delay(CLOCK_TICK_MS)
        }
    }

    /** 教务那一侧：快照 + 阶段 + 只读标记，都来自 `EduController`。 */
    private data class EduPart(
        val state: EduUiState,
        val layout: OverviewLayout,
    )

    /** 校园卡那一侧：余额 + 电费 + 澡堂 + 查寝。 */
    private data class CampusPart(
        val card: CardUiState,
        val power: PowerUiState,
        val bath: BathUiState,
        val checkin: CheckinUiState,
    )

    /** 其他：手动考试 + 外观称呼 + 超星学习通作业。 */
    private data class MiscPart(
        val exams: List<Exam>,
        val appearance: AppearanceUiState,
        val homework: HomeworkUiState,
    )

    private val eduPart: Flow<EduPart> = combine(edu, layout) { e, l -> EduPart(e, l) }

    private val campusPart: Flow<CampusPart> =
        combine(card, power, bath, checkin) { c, p, b, k -> CampusPart(c, p, b, k) }

    private val miscPart: Flow<MiscPart> =
        combine(manualExams, appearance, homework) { e, a, h -> MiscPart(e, a, h) }

    private val merged: Flow<OverviewUiState> = combine(
        eduPart,
        campusPart,
        miscPart,
        clock,
    ) { eduState, campus, misc, _ ->
        overviewUiStateOf(
            snapshot = eduState.state.snapshot,
            layout = eduState.layout,
            nameMode = misc.appearance.nameMode,
            nickname = misc.appearance.nickname,
            card = campus.card,
            power = campus.power,
            bath = campus.bath,
            checkin = campus.checkin,
            manualExams = misc.exams,
            homeworks = misc.homework.items,
            ignoredHomeworkIds = misc.homework.ignoredIds,
            // 「首屏还没有任何快照」才算加载中：已有缓存时后台刷新不该整屏转圈
            isLoading = eduState.state.phase == Phase.Loading && eduState.state.snapshot == null,
            // 三块都可能各自在忙；只要有一块在跑，下拉指示器就该继续转
            isRefreshing = eduState.state.refreshing || campus.card.busy || campus.power.busy,
            readOnly = eduState.state.readOnly,
            expired = eduState.state.everExpired,
            // 不传 EduUiState.error：它是「上一次刷新某个账户报了错」，会一直留着，
            // 拿它画常驻横幅会说出与当下不符的话（详见 OverviewUiState 的 KDoc）。
            refreshMark = eduState.state.refreshMark,
            refreshReason = eduState.state.refreshReason,
            today = LocalDate.now(),
            nowMinute = nowMinuteOf(LocalTime.now()),
            nowMillis = System.currentTimeMillis(),
        )
    }

    val ui: StateFlow<OverviewUiState> =
        merged.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    /**
     * 下拉刷新：一次把概览上出现的数据都刷一遍。
     *
     * 教务（含课表/考试/成绩）、校园卡、电费由 `edu`/`card`/`power` 负责；
     * 澡堂用水码与查寝状态也会出现在概览卡片里，必须一起刷，否则下拉只更新一半。
     * 查寝没有身份时不发请求（列表里也不会画那张卡），避免每次下拉都白撞一次接口。
     */
    fun refresh() = refreshAll()

    companion object {
        /** 时钟节拍：30 秒。分钟级文案最多晚半分钟。 */
        private const val CLOCK_TICK_MS = 30_000L

        /**
         * @param layout 卡片排布。它由 `TaskViewModel` 持有（设置页改完要立刻生效），
         *   这里只读不写 —— 排布的修改入口只有 `TaskViewModel.moveOverviewSection`
         *   那一组，再多开一个写入口就会出现「设置页改了、首页没跟着」。
         */
        fun factory(
            container: AppContainer,
            layout: StateFlow<OverviewLayout>,
        ) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = OverviewViewModel(
                edu = container.edu.ui,
                card = container.card.ui,
                power = container.power.ui,
                bath = container.bath.ui,
                checkin = container.checkin.ui,
                manualExams = container.exams.manual,
                layout = layout,
                appearance = container.appearance.ui,
                homework = container.homework.ui,
                refreshAll = {
                    // 概览下拉 = **全刷新**：教务、校园卡、电费、澡堂、查寝各拉一次。
                    // 这一页是「我什么都想知道最新」的入口，所以不做最小化。
                    //
                    // 手动考试与偏好独立于教务刷新，本机有旧教务缓存也应马上拉取。
                    container.dav.refresh(setOf(SyncChannel.Exams, SyncChannel.Prefs))
                    container.edu.refresh(onFinished = { container.dav.refresh(setOf(SyncChannel.Timetable)) })
                    container.card.refresh()
                    container.power.fetch()
                    container.bath.refresh()
                    container.homework.loadIfDue(force = true)
                    // 只要本机持有统一身份，概览下拉就顺手刷新今日查寝状态；
                    // 避免首次或 xsfwCookie 刚被清时下拉跳过查寝导致一直不更新。
                    if (container.store.hasCampusIdentity()) {
                        container.checkin.refreshStatus()
                    }
                },
            ) as T
        }
    }
}