package com.openlit.litkoi.data.exams

import com.openlit.litkoi.core.data.jw.ManualExam
import com.openlit.litkoi.core.data.sync.SyncMerge
import com.openlit.litkoi.core.model.Exam
import com.openlit.litkoi.data.AppEvents
import com.openlit.litkoi.data.Store
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

//教务只发布公共课考试，专业课的期末只能自己记，这份数据完全在本地，和登录态无关，所以只读浏览时也允许编辑。
class ExamController(
    private val store: Store,
    private val events: AppEvents,
) {

    private val _manual = MutableStateFlow(store.readManualExams())
    val manual: StateFlow<List<Exam>> = _manual.asStateFlow()

    var onChanged: (() -> Unit)? = null

    fun reload() {
        _manual.value = store.readManualExams()
    }

    //id 为空视为新增（界面上可能已经生成 id，不能拿空串当判据）。
    fun save(exam: Exam) {
        val entry = exam.copy(id = exam.id.ifBlank { ManualExam.newId() }, manual = true)
        val sameContent = SyncMerge.contentKey(entry)
        var isNew = false
        var removedDuplicate = false
        val next = store.editManualExams { current ->
            isNew = current.none { it.id == entry.id }
            val duplicates = current.filter { it.id != entry.id && SyncMerge.contentKey(it) == sameContent }
            removedDuplicate = duplicates.isNotEmpty()
            (current - duplicates.toSet()).filterNot { it.id == entry.id } + entry
        }
        if (next == null) {
            events.toast("保存失败，请检查存储空间")
            return
        }
        _manual.value = next
        //排除自己（编辑已有记录时不能和自己比）。
        val clashes = ManualExam.overlaps(entry, next, excludeId = entry.id)
        val base = when {
            removedDuplicate -> "已合并重复的同一场考试"
            isNew -> "已添加考试"
            else -> "已保存修改"
        }
        if (clashes.isNotEmpty()) {
            val names = clashes.take(2).joinToString("、") { it.course }
            val more = if (clashes.size > 2) " 等 ${clashes.size} 场" else ""
            events.toast("$base，但与 $names$more 时间重叠")
        } else {
            events.toast(base)
        }
        onChanged?.invoke()
    }

    fun delete(id: String) {
        if (id.isBlank()) return
        val next = store.editManualExams { current -> current.filterNot { it.id == id } }
        if (next == null) {
            events.toast("删除失败，请检查存储空间")
            return
        }
        _manual.value = next
        events.toast("已删除这场考试")
        onChanged?.invoke()
    }

}
