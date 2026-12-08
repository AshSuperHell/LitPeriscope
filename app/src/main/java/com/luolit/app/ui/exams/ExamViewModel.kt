package com.luolit.app.ui.exams

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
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

/**
 * 考试页的 ViewModel：把教务考次与手动记录合成一条页面状态，把页面的意图转回去。
 *
 * 没有业务判断 —— 合并、排序、倒计时文案在 `feature/exams/ExamsMapper`，
 * 落盘与提示在 [ExamController]，页面只负责画。
 *
 * 学期筛选留在 ViewModel 而不是 Controller：它是「这次打开页面选了什么」，
 * 换页、重启都不必保留，和成绩页的学期选择同一套做法。
 */
class ExamViewModel(
    private val controller: ExamController,
    private val edu: EduController,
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
            // 快照还没到才算「加载中」：有缓存时首屏就该立刻有内容
            isLoading = eduState.phase == Phase.Loading && eduState.snapshot == null,
            isRefreshing = eduState.refreshing,
            readOnly = eduState.readOnly,
            error = eduState.error,
            weeks = eduState.snapshot?.data?.weeks.orEmpty(),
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

    /** 刷新走教务那一块：考试是日历接口里 lx=ks 的事件，没有单独的考试接口。 */
    fun refresh() = edu.refresh()

    companion object {
        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                ExamViewModel(container.exams, container.edu) as T
        }
    }
}
