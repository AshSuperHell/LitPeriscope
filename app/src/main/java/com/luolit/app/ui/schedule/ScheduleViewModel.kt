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

class ScheduleViewModel(
    private val edu: EduController,
    private val dav: com.luolit.app.data.dav.DavController,
    private val scheduleViewMode: StateFlow<String>,
    private val onSelectViewMode: (String) -> Unit,
) : ViewModel() {

    private val viewMode = scheduleViewMode.map { ScheduleViewMode.of(it) }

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

    fun refresh() {
        if (!edu.canRefreshEdu()) {
            dav.refresh(setOf(SyncChannel.Exams, SyncChannel.Timetable))
            return
        }
        dav.refresh(setOf(SyncChannel.Exams))
        edu.refresh(onFinished = { if (it) dav.refresh(setOf(SyncChannel.Timetable)) })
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
