package com.luolit.app.ui.exams

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.luolit.app.core.model.Exam
import com.luolit.app.data.AppContainer
import com.luolit.app.data.exams.ExamController
import com.luolit.app.model.ExamsUiState
import kotlinx.coroutines.flow.StateFlow

/**
 * 考试页的 ViewModel：把 [ExamController] 的状态转给页面，把页面的意图转回去。
 *
 * 没有业务判断 —— 排序、落盘、提示文案都在 Controller 里，页面只负责画。
 */
class ExamViewModel(
    private val controller: ExamController,
) : ViewModel() {

    val ui: StateFlow<ExamsUiState> = controller.ui

    fun selectTerm(code: String) = controller.selectTerm(code)

    fun save(exam: Exam) = controller.save(exam)

    fun delete(id: String) = controller.delete(id)

    companion object {
        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                ExamViewModel(container.exams) as T
        }
    }
}
