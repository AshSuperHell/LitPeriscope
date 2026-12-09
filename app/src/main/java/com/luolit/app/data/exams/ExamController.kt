package com.luolit.app.data.exams

import com.luolit.app.core.data.jw.ManualExam
import com.luolit.app.core.data.sync.SyncMerge
import com.luolit.app.core.model.Exam
import com.luolit.app.data.AppEvents
import com.luolit.app.data.Store
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 手动期末考试：增、删、改。
 *
 * 教务只发布公共课考试，专业课的期末只能自己记 —— 这份数据完全在本地，
 * 和登录态无关，所以只读浏览时也允许编辑。
 *
 * **只管手动这一份**：教务考次在快照里，由 `EduController` 持有；两者怎么合并、
 * 按什么顺序排，是页面状态的一部分（`feature/exams/ExamsMapper`），不在这里。
 * 排序规则仍然只写一处，列表页、概览页的「下一场考试」、同步包导出三处共用。
 */
class ExamController(
    private val store: Store,
    private val events: AppEvents,
) {

    private val _manual = MutableStateFlow(store.readManualExams())
    val manual: StateFlow<List<Exam>> = _manual.asStateFlow()

    /**
     * 数据变更后的回调（当前由容器接上网盘自动上传）。
     *
     * 这是过渡形态：等 `DavController` 搬出来，这里改成直接调它的 `uploadIfConfigured()`，
     * 这个可变字段就删掉。
     */
    var onChanged: (() -> Unit)? = null

    /** 退出登录 / 完全退出后重新从磁盘读一次（数据可能已被清掉）。 */
    fun reload() {
        _manual.value = store.readManualExams()
    }

    /** 新增或修改一条。`id` 为空视为新增（界面上可能已经生成 id，不能拿空串当判据）。 */
    fun save(exam: Exam) {
        val current = _manual.value
        val isNew = current.none { it.id == exam.id }
        val entry = exam.copy(id = exam.id.ifBlank { ManualExam.newId() }, manual = true)
        /*
         * 同内容去重：两条除了 id 之外完全一样，就是同一场考试。
         *
         * 只按 id 去重不够 —— 两台设备各敲一条一模一样的（id 各自动生成），
         * 同步并集后就会并排出现两条（真机上出现过两条一模一样的 XXX）。
         * 编辑已有记录时，把「除了自己以外」的同内容记录清掉。
         */
        val sameContent = SyncMerge.contentKey(entry)
        val duplicates = current.filter {
            it.id != entry.id && SyncMerge.contentKey(it) == sameContent
        }
        val next = (current - duplicates.toSet())
            .filterNot { it.id == entry.id }
            .plus(entry)
            .sorted()
        if (!store.writeManualExams(next)) {
            events.toast("保存失败，请检查存储空间")
            return
        }
        _manual.value = next
        /*
         * 时间重叠只提示、不阻止。
         *
         * 一门课确实可能在同一时段排期中与期末、正考与补考；硬拦会让用户无法录入真实数据。
         * 但完全不提也不行：09:00-11:00 与 09:30-11:30 会并排留在列表里，
         * 概览的「下一场考试」按开始时间排，用户可能跑去错的那场。
         *
         * 排除自己（编辑已有记录时不能和自己比）。
         */
        val clashes = ManualExam.overlaps(entry, next, excludeId = entry.id)
        val base = when {
            duplicates.isNotEmpty() -> "已合并重复的同一场考试"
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
        val next = _manual.value.filterNot { it.id == id }
        if (!store.writeManualExams(next)) {
            events.toast("删除失败，请检查存储空间")
            return
        }
        _manual.value = next
        events.toast("已删除这场考试")
        onChanged?.invoke()
    }

    private fun List<Exam>.sorted(): List<Exam> =
        sortedWith(compareBy({ it.date }, { it.startMinute }, { it.course }))
}
