package com.luolit.app.model

import com.luolit.app.core.data.support.UpdateInfo

/**
 * 检查更新与应用内下载的状态。
 *
 * 用密封接口而不是「几个布尔位」：这些状态互斥，界面每次只画一种；
 * 拆成 `checking` / `hasUpdate` / `downloading` / `error` 几个字段就会出现
 * 「正在查又有错误」这种画不出来的组合。
 */
sealed interface UpdateUiState {

    /** 还没查过，或者查完关掉了提示。 */
    data object Idle : UpdateUiState

    data object Checking : UpdateUiState

    /** 已是最新版本。 */
    data object UpToDate : UpdateUiState

    /** 发现新版本，等用户点「下载」打开确认弹层。 */
    data class Available(val info: UpdateInfo) : UpdateUiState

    /** 已查到新版本，等用户在弹层里确认是否**应用内下载**。 */
    data class Confirm(val info: UpdateInfo) : UpdateUiState

    /**
     * 正在应用内下载。
     *
     * [percent] 为 null 表示还不知道总大小（服务器没给 `Content-Length`）；
     * [totalBytes] 为 0 表示连响应头都还没到，界面该显示「正在连接」而不是进度。
     * 光有百分比不够：网速慢时数字半天不动，用户会以为卡死，所以字节数也带上。
     *
     * [showDialog] 对应「后台下载」：收起弹层但任务继续跑，进度仍在设置页那一行上，
     * 点那一行能再把弹层叫回来。
     */
    data class Downloading(
        val info: UpdateInfo,
        val percent: Int?,
        val downloadedBytes: Long = 0L,
        val totalBytes: Long = 0L,
        val showDialog: Boolean = true,
    ) : UpdateUiState

    /**
     * 下载完成，等用户点「安装」（交给系统安装器）。
     *
     * [showDialog] 用来表达「弹层被收起」：文件还在、设置页那一行仍是「下载完成」，
     * 再点一下能重新弹出安装确认，而不是把已经下好的包丢掉重下。
     */
    data class Downloaded(
        val info: UpdateInfo,
        val path: String,
        val showDialog: Boolean = true,
    ) : UpdateUiState

    /**
     * 失败。[info] 不为空时界面给「重试」，否则只能关掉。
     *
     * 这里必须有一条能画出来的状态：以前失败只改状态、不弹任何东西，
     * 下载弹层直接消失，用户看到的就是「点了下载什么都没发生」。
     */
    data class Failed(val message: String, val info: UpdateInfo? = null) : UpdateUiState
}
