package com.luolit.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.luolit.app.data.AppContainer
import com.luolit.app.data.settings.AppearanceController
import com.luolit.app.model.AppearanceUiState
import com.luolit.app.model.DockStyle
import com.luolit.app.model.FontScale
import com.luolit.app.model.NameMode
import com.luolit.app.model.ThemeMode
import kotlinx.coroutines.flow.StateFlow

/**
 * 外观与称呼的 ViewModel。
 *
 * 和别的页不同，它不只服务设置页：`MainActivity` 也要读 [ui] 里的 `dark` / `dynamicColor`
 * 去决定主题。所以它在主界面就一直活着。
 */
class AppearanceViewModel(
    private val controller: AppearanceController,
) : ViewModel() {

    val ui: StateFlow<AppearanceUiState> = controller.ui

    /** 系统深浅变了（含首次进入时的当前值）。 */
    fun onSystemDark(dark: Boolean) = controller.onSystemDark(dark)

    fun setThemeMode(mode: ThemeMode) = controller.setThemeMode(mode)

    fun setFontScale(value: FontScale) = controller.setFontScale(value)

    fun setDockStyle(style: DockStyle) = controller.setDockStyle(style)

    fun setDynamicColor(on: Boolean) = controller.setDynamicColor(on)

    fun setAmoled(on: Boolean) = controller.setAmoled(on)

    fun setScheduleViewMode(mode: String) = controller.setScheduleViewMode(mode)

    fun setHideEmptyWeekend(on: Boolean) = controller.setHideEmptyWeekend(on)

    fun setScheduleDays(days: Int) = controller.setScheduleDays(days)

    fun setHaptics(on: Boolean) = controller.setHaptics(on)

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
