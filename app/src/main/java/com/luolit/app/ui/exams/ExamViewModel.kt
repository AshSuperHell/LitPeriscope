package com.luolit.app.ui.exams

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.luolit.app.core.data.sync.SyncChannel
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

    /**
     * 刷新。
     *
     * 两件事：先重新拉教务（考试是日历接口里 lx=ks 的事件，没有单独接口），
     * **刷完之后**再同步考试与课表 —— 用户下拉就是想「拿到最新的」，网盘那份也算。
     *
     * 同步放在 `onFinished` 里，而不是「先 refresh 再 autoSync」：后者只有 1.5 秒防抖，
     * 教务还没回来就传了，上传的是**上一轮的旧数据**。
     *
     * **没登录教务时必须照样同步。**
     * 那种情况 `edu.refresh()` 什么都刷不到，`changed` 永远是 false ——
     * 以前就因此永远不触发同步，而这一页恰恰是「只靠网盘看考试」那台设备
     * 唯一能拿到考试的地方（真机上撞到过：云端 4 场，页面一片空白）。
     */
    fun refresh() {
        val eduReady = edu.ui.value.phase != Phase.NeedLogin
        if (!eduReady) {
            // 没登录教务：直接按考试 + 课表同步，云端有就取回来
            dav.autoSync(setOf(SyncChannel.Exams, SyncChannel.Timetable))
            return
        }
        edu.refresh(
            onFinished = { changed ->
                // 教务没刷到新内容也要同步：本地可能还没同步过，
                // 或者云端有另一台设备刚传上来的考试。
                val snapshot = edu.ui.value.snapshot
                if (changed || snapshot == null || snapshot.data.exams.isEmpty()) {
                    dav.autoSync(setOf(SyncChannel.Exams, SyncChannel.Timetable))
                }
            },
        )
    }

    companion object {
        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                ExamViewModel(container.exams, container.edu, container.dav) as T
        }
    }
}
