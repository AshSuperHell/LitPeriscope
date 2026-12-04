package com.luolit.app.data.settings

import com.luolit.app.core.data.support.UpdateChecker
import com.luolit.app.core.data.support.compareVersions
import com.luolit.app.model.UpdateUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 检查更新：拉 Gitee Releases 最新一条，与本机版本比。
 *
 * 只做「查 + 给下载链接」，不做静默安装 —— APK 交给系统浏览器下载、用户手动点安装，
 * 这样不需要申请「安装未知来源应用」的权限。
 *
 * 状态自己一条流：查更新跟账号、跟教务、跟网盘都无关，失败也不该影响任何一块。
 */
class UpdateController(
    private val scope: CoroutineScope,
) {

    private val _ui = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val ui: StateFlow<UpdateUiState> = _ui.asStateFlow()

    /**
     * 手动检查。
     *
     * [currentVersion] 由调用方给：版本号来自 `PackageManager`，属于界面层的「关于」信息，
     * 不在这里再查一次包管理器。
     */
    fun check(currentVersion: String) {
        if (_ui.value == UpdateUiState.Checking) return
        _ui.value = UpdateUiState.Checking
        scope.launch {
            _ui.value = try {
                val info = UpdateChecker.latest()
                when {
                    info == null -> UpdateUiState.Failed("还没有发布过版本")
                    compareVersions(info.version, currentVersion) > 0 -> UpdateUiState.Available(info)
                    else -> UpdateUiState.UpToDate
                }
            } catch (e: Exception) {
                UpdateUiState.Failed(e.message ?: "检查更新失败")
            }
        }
    }

    /** 关掉结果提示，回到什么都没查过的样子。 */
    fun dismiss() {
        _ui.value = UpdateUiState.Idle
    }
}
