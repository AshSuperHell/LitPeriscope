package com.openlit.litkoi.ui.attendance

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.openlit.litkoi.data.AppContainer
import com.openlit.litkoi.data.attendance.AttendanceController
import com.openlit.litkoi.feature.attendance.AttendanceActions
import com.openlit.litkoi.feature.attendance.AttendanceMapper
import com.openlit.litkoi.feature.attendance.AttendanceUiState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class AttendanceViewModel(
    private val controller: AttendanceController,
) : ViewModel() {

    val ui: StateFlow<AttendanceUiState> = controller.ui
        .map(AttendanceMapper::of)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            AttendanceMapper.of(controller.ui.value),
        )

    val actions: AttendanceActions = object : AttendanceActions {
        override fun refresh() = controller.refreshStatus(withLocation = true)

        override fun locateNow() = controller.locateNow()

        override fun sign(rwbh: String) = controller.submitSign(rwbh)

        override fun openOfficial(rwbh: String?) = controller.requestOpenWeb(rwbh)

        override fun dismissMessage() = controller.dismissMessage()
    }

    fun onWebResult(updated: Boolean) = controller.onWebFinished(updated)

    companion object {
        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                AttendanceViewModel(container.attendance) as T
        }
    }
}
