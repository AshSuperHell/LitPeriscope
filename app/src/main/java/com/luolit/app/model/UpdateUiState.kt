package com.luolit.app.model

import com.luolit.app.core.data.support.UpdateInfo

/**
 * 检查更新的四种状态。
 *
 * 用密封接口而不是「几个布尔位」：这四种状态互斥，界面每次只画一种；
 * 拆成 `checking` / `hasUpdate` / `error` 三个字段就会出现「正在查又有错误」这种
 * 画不出来的组合。
 */
sealed interface UpdateUiState {

    /** 还没查过，或者查完关掉了提示。 */
    data object Idle : UpdateUiState

    data object Checking : UpdateUiState

    /** 已是最新版本。 */
    data object UpToDate : UpdateUiState

    /** 发现新版本。 */
    data class Available(val info: UpdateInfo) : UpdateUiState

    /** 已查到新版本，等用户在弹层里确认是否**应用内下载**。 */
    data class Confirm(val info: UpdateInfo) : UpdateUiState

    /** 正在应用内下载；[percent] 为 null 表示服务器没给长度。 */
    data class Downloading(val info: UpdateInfo, val percent: Int?) : UpdateUiState

    /** 下载完成，等用户点「安装」（交给系统安装器）。 */
    data class Downloaded(val info: UpdateInfo, val path: String) : UpdateUiState

    data class Failed(val message: String) : UpdateUiState
}
