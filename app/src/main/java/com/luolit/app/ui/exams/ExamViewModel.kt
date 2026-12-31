package com.luolit.app.ui.exams

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.luolit.app.core.data.sync.SyncChannel
import com.luolit.app.core.model.ScheduleWeeks
import com.luolit.app.data.AppContainer
import com.luolit.app.data.edu.EduController
import com.luolit.app.data.exams.ExamController
import com.luolit.app.feature.exams.ExamDraft
import com.luolit.app.feature.exams.ExamsUiState
import com.luolit.app.feature.exams.examsUiStateOf
import com.luolit.app.model.Phase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

class ExamViewModel(
    private val controller: ExamController,
    private val edu: EduController,
    private val dav: com.luolit.app.data.dav.DavController,
) : ViewModel() {

    private val selectedTerm = MutableStateFlow("")

    val ui: StateFlow<ExamsUiState> = combine(
        edu.ui,
        controller.manual,
        selectedTerm,
    ) { eduState, manual, term ->
        examsUiStateOf(
            fetched = eduState.snapshot?.data?.exams.orEmpty(),
            manual = manual,
            selectedTerm = term,
            isLoading = eduState.phase == Phase.Loading && eduState.snapshot == null,
            isRefreshing = eduState.refreshing,
            readOnly = eduState.readOnly,
            error = eduState.error,
            weeks = ScheduleWeeks.pad(eduState.snapshot?.data?.weeks.orEmpty()),
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ExamsUiState(isLoading = true),
    )

    fun selectTerm(code: String) {
        selectedTerm.value = code
    }

    fun save(draft: ExamDraft) = controller.save(draft.toExam())

    fun delete(id: String) = controller.delete(id)

    fun refresh() {
        if (!edu.canRefreshEdu()) {
            dav.refresh(setOf(SyncChannel.Exams, SyncChannel.Timetable))
            return
        }
        dav.refresh(setOf(SyncChannel.Exams))
        edu.refresh(onFinished = { if (it) dav.refresh(setOf(SyncChannel.Timetable)) })
    }
    companion object {
        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                ExamViewModel(container.exams, container.edu, container.dav) as T
        }
    }
}
