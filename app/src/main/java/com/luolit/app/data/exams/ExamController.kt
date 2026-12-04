package com.luolit.app.data.exams

import com.luolit.app.core.data.jw.ManualExam
import com.luolit.app.core.model.Exam
import com.luolit.app.data.AppEvents
import com.luolit.app.data.Store
import com.luolit.app.model.ExamsUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 手动期末考试：增、删、按学期筛选。
 *
 * 教务只发布公共课考试，专业课的期末只能自己记 —— 这份数据完全在本地，
 * 和登录态无关，所以只读浏览时也允许编辑。
 *
 * 排序规则（日期 → 开始时间 → 课程名）放在这里而不是页面：列表页、概览页的
 * 「下一场考试」、同步包导出三处都要按同一顺序，谁都不该自己再排一遍。
 */
class ExamController(
    private val store: Store,
    private val events: AppEvents,
) {

    private val _ui = MutableStateFlow(
        ExamsUiState(manual = store.readManualExams()),
    )
    val ui: StateFlow<ExamsUiState> = _ui.asStateFlow()

    /**
     * 数据变更后的回调（当前由 `TaskViewModel` 接上网盘自动上传）。
     *
     * 这是过渡形态：等 `DavController` 搬出来，这里改成直接调它的 `uploadIfConfigured()`，
     * 这个可变字段就删掉。
     */
    var onChanged: (() -> Unit)? = null

    /** 退出登录 / 完全退出后重新从磁盘读一次（数据可能已被清掉）。 */
    fun reload() {
        _ui.update { it.copy(manual = store.readManualExams()) }
    }

    fun selectTerm(code: String) = _ui.update { it.copy(term = code) }

    /** 新增或修改一条。`id` 为空视为新增（界面上可能已经生成 id，不能拿空串当判据）。 */
    fun save(exam: Exam) {
        val current = _ui.value.manual
        val isNew = current.none { it.id == exam.id }
        val entry = exam.copy(id = exam.id.ifBlank { ManualExam.newId() }, manual = true)
        val next = (current.filterNot { it.id == entry.id } + entry).sorted()
        store.writeManualExams(next)
        _ui.update { it.copy(manual = next) }
        events.toast(if (isNew) "已添加考试" else "已保存修改")
        onChanged?.invoke()
    }

    fun delete(id: String) {
        if (id.isBlank()) return
        val next = _ui.value.manual.filterNot { it.id == id }
        store.writeManualExams(next)
        _ui.update { it.copy(manual = next) }
        events.toast("已删除这场考试")
        onChanged?.invoke()
    }

    private fun List<Exam>.sorted(): List<Exam> =
        sortedWith(compareBy({ it.date }, { it.startMinute }, { it.course }))
}
