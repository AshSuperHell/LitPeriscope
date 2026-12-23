package com.luolit.app.ui.charger

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.luolit.app.data.AppContainer
import com.luolit.app.data.charger.ChargerController
import com.luolit.app.feature.charger.ChargerActions
import com.luolit.app.feature.charger.ChargerDetailUiState
import com.luolit.app.feature.charger.ChargerListUiState
import com.luolit.app.feature.charger.ChargerMapper
import com.luolit.app.model.ChargerArea
import com.luolit.app.model.ChargerSort
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** 充电桩列表 / 详情共用一个 ViewModel，页面不做业务判断。 */
class ChargerViewModel(
    private val controller: ChargerController,
) : ViewModel() {

    val ui: StateFlow<ChargerListUiState> = controller.ui
        .map(ChargerMapper::map)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            ChargerMapper.map(controller.ui.value),
        )

    val detail: StateFlow<ChargerDetailUiState> = controller.detail
        .map(ChargerMapper::detail)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            ChargerMapper.detail(controller.detail.value),
        )

    val actions: ChargerActions = object : ChargerActions {
        override fun selectArea(area: ChargerArea) = controller.selectArea(area)
        override fun updateQuery(query: String) = controller.updateQuery(query)
        override fun selectSort(sort: ChargerSort) = controller.selectSort(sort)
        override fun refresh() = controller.refresh()
        override fun refreshIfStale() = controller.refreshIfStale()
        override fun locateNow() = controller.locateNow()
        override fun onLocationPermissionResult(granted: Boolean) =
            controller.onLocationPermissionResult(granted)
        override fun openDetail(id: Long) = controller.openDetail(id)
        override fun refreshDetail(id: Long) = controller.refreshDetail(id)
        override fun ensureStatuses(ids: List<Long>) = controller.ensureStatuses(ids)
        override fun loadMore() = controller.loadMore()
    }

    companion object {
        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                ChargerViewModel(container.chargers) as T
        }
    }
}
