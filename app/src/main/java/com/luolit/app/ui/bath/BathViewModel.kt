package com.luolit.app.ui.bath

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.luolit.app.data.AppContainer
import com.luolit.app.data.campus.BathController
import com.luolit.app.feature.bath.BathActions
import com.luolit.app.feature.bath.BathMapper
import com.luolit.app.feature.bath.BathUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.LocalTime

/**
 * 澡堂页的 ViewModel：把 [BathController] 的原始状态翻成页面状态，把页面意图转回去。
 *
 * **没有业务判断** —— 时段怎么拆、空位什么时候查、失效怎么续签，全在 Controller 里；
 * 哪句提示说得对在 [BathMapper] 里。这里唯一自己管的是**时钟**：
 * 「还剩 22 分钟」必须随时间自己走，不然停在页面上半小时还是那四个字。
 *
 * 时钟节拍 30 秒，与概览页同节奏 —— 分钟级文案最多晚半分钟，用户感知不到。
 */
class BathViewModel(
    private val controller: BathController,
) : ViewModel() {

    /** 时钟：只发一个「现在」，值本身不重要，变化才是。 */
    private val clock: Flow<Unit> = flow {
        while (true) {
            emit(Unit)
            delay(CLOCK_TICK_MS)
        }
    }

    val ui: StateFlow<BathUiState> =
        combine(controller.ui, clock) { raw, _ -> map(raw) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), map(controller.ui.value))

    /** 页面意图。全部转给 Controller，本类不做二次判断。 */
    val actions: BathActions = object : BathActions {
        override fun selectBathroom(code: String) = controller.selectBathroom(code)

        override fun setDefaultBathroom(code: String) = controller.setDefaultBathroom(code)

        override fun selectSlot(slot: String) = controller.selectSlot(slot)

        /**
         * 下单用当前选中的浴室与时段。
         *
         * 这里读的是 **controller 的状态**而不是页面状态：两者只差「已过时段被过滤掉」
         * 这一层，而过滤只影响展示，选中项本身在 controller 里始终有效。
         */
        override fun order() {
            val raw = controller.ui.value
            controller.order(raw.selectedCode, raw.selectedSlot)
        }

        override fun revoke() {
            // 空串交给 Controller 走它的兜底（取当前订单号）
            controller.revoke("")
        }

        override fun refresh() = controller.refresh()

        override fun openOfficial() = controller.requestOpenWeb()

        override fun dismissMessage() = controller.dismissMessage()

        override fun openValve(poscode: String) = controller.openValve(poscode)

        override fun closeValve() = controller.closeValve()

        override fun dismissActiveValve() = controller.dismissActiveValve()

        override fun bindDevice(poscode: String) = controller.bindDevice(poscode)

        override fun unbindDevice(poscode: String) = controller.unbindDevice(poscode)
    }

    private fun map(raw: com.luolit.app.model.BathUiState): BathUiState =
        BathMapper.of(
            raw = raw,
            today = LocalDate.now(),
            nowMinute = BathMapper.nowMinuteOf(LocalTime.now()),
            nowMillis = System.currentTimeMillis(),
        )

    companion object {
        /** 时钟节拍：30 秒。与概览页一致。 */
        private const val CLOCK_TICK_MS = 30_000L

        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                BathViewModel(container.bath) as T
        }
    }
}