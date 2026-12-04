package com.luolit.app.ui.bath

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.luolit.app.data.AppContainer
import com.luolit.app.data.campus.BathController
import com.luolit.app.model.BathUiState
import kotlinx.coroutines.flow.StateFlow

/**
 * 澡堂用水码页的 ViewModel：把 [BathController] 的状态转给页面，把页面的意图转回去。
 *
 * 没有业务判断 —— 时段怎么拆、空位什么时候查、失效怎么续签，全在 Controller 里。
 */
class BathViewModel(
    private val controller: BathController,
) : ViewModel() {

    val ui: StateFlow<BathUiState> = controller.ui

    fun refresh() = controller.refresh()

    /** 把某间浴室设为默认（首页「去洗澡」直接跳这里）。 */
    fun setDefaultBathroom(code: String) = controller.setDefaultBathroom(code)

    fun selectBathroom(code: String) = controller.selectBathroom(code)

    fun selectSlot(slot: String) = controller.selectSlot(slot)

    fun order(code: String, slot: String) = controller.order(code, slot)

    fun revoke(orderNo: String) = controller.revoke(orderNo)

    companion object {
        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                BathViewModel(container.bath) as T
        }
    }
}
