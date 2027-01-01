package com.openlit.litkoi.model

import com.openlit.litkoi.core.data.support.UpdateInfo

//用密封接口而不是「几个布尔位」：这些状态互斥，界面每次只画一种； 拆成 checking / hasUpdate / downloading / error 几个字段就会出现 「正在查又有错误」这种画不出来的组合。
sealed interface UpdateUiState {

    data object Idle : UpdateUiState

    data object Checking : UpdateUiState

    data object UpToDate : UpdateUiState

    data class Available(val info: UpdateInfo) : UpdateUiState

    data class Confirm(val info: UpdateInfo) : UpdateUiState

    //光有百分比不够：网速慢时数字半天不动，用户会以为卡死，所以字节数也带上。
    data class Downloading(
        val info: UpdateInfo,
        val percent: Int?,
        val downloadedBytes: Long = 0L,
        val totalBytes: Long = 0L,
        val showDialog: Boolean = true,
    ) : UpdateUiState

    data class Downloaded(
        val info: UpdateInfo,
        val path: String,
        val showDialog: Boolean = true,
    ) : UpdateUiState

    //info 不为空时界面给「重试」，否则只能关掉。
    data class Failed(val message: String, val info: UpdateInfo? = null) : UpdateUiState
}
