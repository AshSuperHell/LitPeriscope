package com.luolit.app.ui.checkin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.luolit.app.data.AppContainer
import com.luolit.app.data.checkin.CheckinController
import com.luolit.app.model.CheckinUiState
import kotlinx.coroutines.flow.StateFlow

/**
 * 查寝页的 ViewModel。
 *
 * 只做两件事：把 [CheckinController] 的状态转出去、把界面的意图转回来。
 * **没有任何业务判断** —— 定位够不够近、能不能签到、会话失效怎么续，
 * 全在 Controller 里，这样它们能在 JVM 单测里跑，不用起 Compose。
 */
class CheckinViewModel(
    private val controller: CheckinController,
) : ViewModel() {

    val ui: StateFlow<CheckinUiState> = controller.ui

    fun refresh(withLocation: Boolean = false) = controller.refreshStatus(withLocation)

    fun locate() = controller.locateNow()

    fun submit() = controller.submitCheckin()

    /** 签到失败时去官方页手动签到。 */
    fun openOfficialPage() = controller.requestOpenWeb()

    fun onWebResult(updated: Boolean) = controller.onWebFinished(updated)

    companion object {
        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                CheckinViewModel(container.checkin) as T
        }
    }
}
