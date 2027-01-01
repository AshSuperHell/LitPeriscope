package com.openlit.litkoi.ui.bath

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.openlit.litkoi.core.data.campus.BathAutoCancelPolicy
import com.openlit.litkoi.data.AppContainer
import com.openlit.litkoi.data.campus.BathController
import com.openlit.litkoi.data.settings.NotifyController
import com.openlit.litkoi.feature.bath.BathActions
import com.openlit.litkoi.feature.bath.BathMapper
import com.openlit.litkoi.feature.bath.BathUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.LocalTime

//这里唯一自己管的是时钟：「还剩 22 分钟」必须随时间自己走，不然停在页面上半小时还是那四个字。
class BathViewModel(
    private val controller: BathController,
    private val notify: NotifyController,
) : ViewModel() {

    private val clock: Flow<Unit> = flow {
        while (true) {
            emit(Unit)
            delay(CLOCK_TICK_MS)
        }
    }

    val ui: StateFlow<BathUiState> =
        combine(controller.ui, notify.ui, clock) { raw, notifyUi, _ ->
            map(raw, notifyUi.keepAliveOn)
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            map(controller.ui.value, notify.ui.value.keepAliveOn),
        )

    val actions: BathActions = object : BathActions {
        override fun selectBathroom(code: String) = controller.selectBathroom(code)

        override fun setDefaultBathroom(code: String) = controller.setDefaultBathroom(code)

        override fun selectSlot(slot: String) = controller.selectSlot(slot)

        override fun order() {
            val raw = controller.ui.value
            controller.order(raw.selectedCode, raw.selectedSlot)
        }

        override fun revoke() {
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

        override fun setAutoCancelEnabled(on: Boolean) = controller.setAutoCancelEnabled(on)

        override fun setAutoCancelMode(mode: BathAutoCancelPolicy.Mode) = controller.setAutoCancelMode(mode)

        override fun enableKeepAliveAndAutoCancel() = controller.enableKeepAliveAndAutoCancel()

        override fun setAutoCancelMinutes(minutes: Int) = controller.setAutoCancelMinutes(minutes)

        override fun checkAutoCancelNow() = controller.checkAutoCancelNow()

        override fun markAutoCancelGuideSeen() = controller.markAutoCancelGuideSeen()
    }

    private fun map(raw: com.openlit.litkoi.model.BathUiState, keepAliveOn: Boolean): BathUiState =
        BathMapper.of(
            raw = raw,
            today = LocalDate.now(),
            nowMinute = BathMapper.nowMinuteOf(LocalTime.now()),
            nowMillis = System.currentTimeMillis(),
            keepAliveOn = keepAliveOn,
        )

    companion object {
        private const val CLOCK_TICK_MS = 30_000L

        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                BathViewModel(container.bath, container.notify) as T
        }
    }
}