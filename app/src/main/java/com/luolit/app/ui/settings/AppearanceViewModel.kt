package com.luolit.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.luolit.app.data.AppContainer
import com.luolit.app.data.settings.AppearanceController
import com.luolit.app.model.AppearanceUiState
import com.luolit.app.model.NameMode
import com.luolit.app.model.ThemeMode
import kotlinx.coroutines.flow.StateFlow

class AppearanceViewModel(
    private val controller: AppearanceController,
) : ViewModel() {

    val ui: StateFlow<AppearanceUiState> = controller.ui

    fun onSystemDark(dark: Boolean) = controller.onSystemDark(dark)

    fun setThemeMode(mode: ThemeMode) = controller.setThemeMode(mode)

    fun setDynamicColor(on: Boolean) = controller.setDynamicColor(on)

    fun setThemeSeed(argb: Long) = controller.setThemeSeed(argb)

    fun setGlass(on: Boolean) = controller.setGlass(on)

    fun setNameMode(mode: NameMode) = controller.setNameMode(mode)

    fun setNickname(value: String) = controller.setNickname(value)

    companion object {
        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                AppearanceViewModel(container.appearance) as T
        }
    }
}
