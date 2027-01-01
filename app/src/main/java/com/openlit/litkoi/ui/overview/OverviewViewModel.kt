package com.openlit.litkoi.ui.overview

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.openlit.litkoi.core.model.Exam
import com.openlit.litkoi.core.data.sync.SyncChannel
import com.openlit.litkoi.data.AppContainer
import com.openlit.litkoi.data.hasCampusIdentity
import com.openlit.litkoi.feature.exams.HomeworkUiState
import com.openlit.litkoi.feature.overview.OverviewLayout
import com.openlit.litkoi.feature.overview.OverviewUiState
import com.openlit.litkoi.feature.overview.nowMinuteOf
import com.openlit.litkoi.feature.overview.overviewUiStateOf
import com.openlit.litkoi.model.AppearanceUiState
import com.openlit.litkoi.model.AttendanceUiState
import com.openlit.litkoi.model.BathUiState
import com.openlit.litkoi.model.CardUiState
import com.openlit.litkoi.model.CheckinUiState
import com.openlit.litkoi.model.EduUiState
import com.openlit.litkoi.model.Phase
import com.openlit.litkoi.model.PowerUiState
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

//combine 超过 5 条流先打包成 data class，避免 vararg 强转和下标错位。
class OverviewViewModel(
    edu: Flow<EduUiState>,
    card: Flow<CardUiState>,
    power: Flow<PowerUiState>,
    bath: Flow<BathUiState>,
    checkin: Flow<CheckinUiState>,
    attendance: Flow<AttendanceUiState> = flowOf(AttendanceUiState()),
    manualExams: Flow<List<Exam>>,
    layout: Flow<OverviewLayout>,
    appearance: Flow<AppearanceUiState>,
    private val refreshAll: () -> Unit,
    homework: Flow<HomeworkUiState> = flowOf(HomeworkUiState()),
    initial: OverviewUiState = OverviewUiState(isLoading = true),
) : ViewModel() {

    private val clock: Flow<Unit> = flow {
        while (true) {
            emit(Unit)
            delay(CLOCK_TICK_MS)
        }
    }

    private data class EduPart(
        val state: EduUiState,
        val layout: OverviewLayout,
    )

    private data class CampusPart(
        val card: CardUiState,
        val power: PowerUiState,
        val bath: BathUiState,
        val checkin: CheckinUiState,
        val attendance: AttendanceUiState,
    )

    private data class MiscPart(
        val exams: List<Exam>,
        val appearance: AppearanceUiState,
        val homework: HomeworkUiState,
    )

    private val eduPart: Flow<EduPart> = combine(edu, layout) { e, l -> EduPart(e, l) }

    private val campusPart: Flow<CampusPart> =
        combine(card, power, bath, checkin, attendance) { c, p, b, k, a -> CampusPart(c, p, b, k, a) }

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
            attendance = campus.attendance,
            manualExams = misc.exams,
            homeworks = misc.homework.items,
            ignoredHomeworkIds = misc.homework.ignoredIds,
            isLoading = eduState.state.phase == Phase.Loading && eduState.state.snapshot == null,
            isRefreshing = eduState.state.refreshing || campus.card.busy || campus.power.busy,
            readOnly = eduState.state.readOnly,
            expired = eduState.state.everExpired,
            refreshMark = eduState.state.refreshMark,
            refreshReason = eduState.state.refreshReason,
            today = LocalDate.now(),
            nowMinute = nowMinuteOf(LocalTime.now()),
            nowMillis = System.currentTimeMillis(),
        )
    }

    val ui: StateFlow<OverviewUiState> =
        merged.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    //教务（含课表/考试/成绩）、校园卡、电费由 edu/card/power 负责； 澡堂用水码与查寝状态也会出现在概览卡片里，必须一起刷，否则下拉只更新一半。
    //查寝没有身份时不发请求（列表里也不会画那张卡），避免每次下拉都白撞一次接口。
    fun refresh() = refreshAll()

    companion object {
        private const val CLOCK_TICK_MS = 30_000L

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
                attendance = container.attendance.ui,
                manualExams = container.exams.manual,
                layout = layout,
                appearance = container.appearance.ui,
                homework = container.homework.ui,
                refreshAll = {
                    val canRefreshEdu = container.edu.canRefreshEdu()
                    val channels = if (canRefreshEdu) setOf(SyncChannel.Exams, SyncChannel.Prefs)
                        else SyncChannel.entries.toSet()
                    container.dav.refresh(channels)
                    container.edu.refresh(onFinished = { refreshed ->
                        if (refreshed && canRefreshEdu) container.dav.refresh(setOf(SyncChannel.Timetable))
                    })
                    container.card.refresh()
                    container.power.fetch()
                    container.bath.refresh()
                    container.homework.loadIfDue(force = true)
                    //避免首次或 xsfwCookie 刚被清时下拉跳过查寝导致一直不更新。
                    if (container.store.hasCampusIdentity()) {
                        container.checkin.refreshStatus()
                        container.attendance.refreshStatus()
                    }
                },
            ) as T
        }
    }
}
