package com.openlit.litkoi.ui.checkin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.openlit.litkoi.data.AppContainer
import com.openlit.litkoi.data.checkin.CheckinController
import com.openlit.litkoi.feature.checkin.CheckinActions
import com.openlit.litkoi.feature.checkin.CheckinMapper
import com.openlit.litkoi.feature.checkin.CheckinUiState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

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
        override fun sign() = controller.submitCheckin()

        override fun locateNow() = controller.locateNow()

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