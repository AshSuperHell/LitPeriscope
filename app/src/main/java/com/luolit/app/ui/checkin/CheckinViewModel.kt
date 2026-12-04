package com.luolit.app.ui.checkin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.luolit.app.data.AppContainer
import com.luolit.app.data.checkin.CheckinController
import com.luolit.app.feature.checkin.CheckinActions
import com.luolit.app.feature.checkin.CheckinMapper
import com.luolit.app.feature.checkin.CheckinUiState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * 查寝页的 ViewModel。
 *
 * 只做两件事：把 [CheckinController] 的原始状态翻成页面状态（[CheckinMapper]）、
 * 把界面的意图转回去。**没有任何业务判断** —— 定位够不够近、能不能签到、
 * 会话失效怎么续，全在 Controller 里。
 *
 * 这里不需要时钟：查寝的所有文案都是「已签到 / 未到时段」这类离散状态，
 * 没有「还剩 22 分钟」那种会随时间变的数字。
 */
class CheckinViewModel(
    private val controller: CheckinController,
) : ViewModel() {

    val ui: StateFlow<CheckinUiState> = controller.ui
        .map(CheckinMapper::of)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            CheckinMapper.of(controller.ui.value),
        )

    val actions: CheckinActions = object : CheckinActions {
        /** 应用内定位签到。扫码学校点不到这里 —— 界面按 [CheckinMapper.buttonOpensOfficial] 分流。 */
        override fun sign() = controller.submitCheckin()

        override fun locateNow() = controller.locateNow()

        /**
         * 重新读一次状态，顺手取定位。
         *
         * 与初次的区别：首次进页面只需要状态；下拉刷新时用户往往就在等「距离够不够」，
         * 所以带上定位 —— 但 Controller 内部仍会核对权限，没权限就只读状态。
         */
        override fun refresh() = controller.refreshStatus(withLocation = true)

        override fun openOfficial() = controller.requestOpenWeb()

        override fun dismissMessage() = controller.dismissMessage()
    }

    fun onWebResult(updated: Boolean) = controller.onWebFinished(updated)

    companion object {
        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                CheckinViewModel(container.checkin) as T
        }
    }
}