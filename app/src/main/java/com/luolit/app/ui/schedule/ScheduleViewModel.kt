package com.luolit.app.ui.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.luolit.app.core.data.sync.SyncChannel
import com.luolit.app.data.AppContainer
import com.luolit.app.data.edu.EduController
import com.luolit.app.feature.schedule.ScheduleUiState
import com.luolit.app.feature.schedule.ScheduleViewMode
import com.luolit.app.feature.schedule.scheduleUiStateOf
import com.luolit.app.model.Phase
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * 课表页的 ViewModel：把教务快照与「现在」合成一条页面状态，把页面意图转回去。
 *
 * 没有业务判断 —— 分组、进行中/已结束、课程配色下标都在 `feature/schedule/ScheduleMapper`，
 * 页面只负责画。
 *
 * **周次选择不放在这里**：和成绩页的学期筛选是两种东西。学期筛选是「这次打开页面选了什么」，
 * 爱存在 ViewModel 里；课表的当前周是 `EduUiState.weekIndex` —— 概览页、下一节课提醒、
 * 桌面小组件读的都是同一个值，各页各存一份马上会出现「课表显示第 8 周、小组件显示第 9 周」。
 * 所以这里只做转发。
 */
class ScheduleViewModel(
    private val edu: EduController,
    private val dav: com.luolit.app.data.dav.DavController,
    private val scheduleViewMode: StateFlow<String>,
    private val onSelectViewMode: (String) -> Unit,
) : ViewModel() {

    private val viewMode = scheduleViewMode.map { ScheduleViewMode.of(it) }

    /**
     * 每隔一段推一次的「现在」。
     *
     * 页面里唯一随时间变化的是「正在上课 / 已上完」两个布尔值，分界是一节课的起止分钟。
     * 走 30 秒而不是 1 秒：1 秒的精度对分钟级分界毫无意义，却会让整页每秒重组一次。
     * 状态相等时 `StateFlow` 会自己吞掉这次发射，所以稳定期间不会有额外重组。
     */
    private val clock: StateFlow<Long> = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(CLOCK_TICK_MS)
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = 0L,
    )

    val ui: StateFlow<ScheduleUiState> = combine(
        edu.ui,
        viewMode,
        clock,
    ) { eduState, mode, _ ->
        scheduleUiStateOf(
            snapshot = eduState.snapshot,
            weekIndex = eduState.weekIndex,
            viewMode = mode,
            // 快照还没到才算「加载中」：有缓存时首屏就该立刻有内容
            isLoading = eduState.phase == Phase.Loading && eduState.snapshot == null,
            isRefreshing = eduState.refreshing,
            readOnly = eduState.readOnly,
            error = eduState.error,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ScheduleUiState(isLoading = true),
    )

    fun selectWeek(index: Int) = edu.setWeek(index)

    fun selectViewMode(mode: ScheduleViewMode) {
        if (ScheduleViewMode.of(scheduleViewMode.value) == mode) return
        onSelectViewMode(mode.key)
    }

    fun backToThisWeek() = edu.jumpToToday()

    /**
     * 课表下拉。
     *
     * **最小刷新**：只重拉教务（课表是教务数据），刷完之后只同步课表那一路 ——
     * 这一页与考试、设置无关，不该顺手把它们的云端文件也重写一遍。
     *
     * 同步放在 [EduController.refresh] 的 `onFinished` 里，而不是「先 refresh 再
     * autoSync」：后者只有 1.5 秒防抖，教务还没回来，传上去的是**旧课表**。
     *
     * **没登录教务时必须照样同步。**
     * 那种情况 `edu.refresh()` 什么都刷不到（它连 cookie 都没有），`changed` 永远是
     * false —— 以前就因此永远不触发同步，而这一页恰恰是「只靠网盘看课表」的
     * 那台设备唯一能拿到课表的地方。真机上撞到过：云端 19 周课表，本地一片空白。
     */
    fun refresh() {
        if (!edu.canRefreshEdu()) {
            // 没登录教务：直接按课表那一路同步，云端有就取回来
            dav.autoSync(setOf(SyncChannel.Timetable))
            return
        }
        edu.refresh(
            onFinished = { changed ->
                // 教务没刷到新内容也要同步一次：本地课表可能还没同步过，
                // 或者云端有另一台设备刚传上来的课表。
                if (changed || !edu.canRefreshEdu() || edu.ui.value.readOnly ||
                    edu.ui.value.snapshot?.data?.weeks.isNullOrEmpty()
                ) {
                    dav.autoSync(setOf(SyncChannel.Timetable))
                }
            },
        )
    }

    companion object {
        private const val CLOCK_TICK_MS = 30_000L

        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                ScheduleViewModel(
                    edu = container.edu,
                    dav = container.dav,
                    scheduleViewMode = container.scheduleViewMode,
                    onSelectViewMode = container::setScheduleViewMode,
                ) as T
        }
    }
}
