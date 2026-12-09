package com.luolit.app.data.settings

import com.luolit.app.core.data.support.UpdateChecker
import com.luolit.app.core.data.support.UpdateDownloader
import com.luolit.app.core.data.support.compareVersions
import com.luolit.app.data.AppEvent
import com.luolit.app.data.AppEvents
import com.luolit.app.data.Store
import com.luolit.app.model.UpdateUiState
import com.luolit.app.notify.UpdateCheckPolicy
import java.io.File
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 检查更新：拉 GitHub Releases 最新一条，与本机版本比。
 *
 * 查到新版本后**在应用内下载**（确认弹层 → 下载进度 → 系统安装器），不再把用户
 * 甩给浏览器：浏览器下载完还要用户自己去找文件，很多机型上直接下成 `.bin`。
 * 安装仍交给系统（`ACTION_VIEW` + FileProvider），不申请静默安装。
 *
 * 状态自己一条流：查更新跟账号、跟教务、跟网盘都无关，失败也不该影响任何一块。
 */
class UpdateController(
    private val scope: CoroutineScope,
    private val events: AppEvents,
    private val store: Store,
) {

    private val _ui = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val ui: StateFlow<UpdateUiState> = _ui.asStateFlow()

    private val _autoCheck = MutableStateFlow(store.preference.autoUpdateCheck)
    val autoCheck: StateFlow<Boolean> = _autoCheck.asStateFlow()

    /** 设置页拨「自动检查更新」：落盘即可，真正触发在每次打开应用时。 */
    fun setAutoCheck(on: Boolean) {
        store.preference.autoUpdateCheck = on
        _autoCheck.value = on
    }

    /**
     * 每天 9 点后第一次打开应用时调用。
     *
     * 用「本地日期」而不是 24 小时滚动窗口：用户 8 点开过一次，9 点后再开仍应该查；
     * 同一天下午反复开则不再发请求。
     */
    fun checkAutoIfDue(currentVersion: String) {
        if (!store.preference.autoUpdateCheck) return
        val now = LocalDateTime.now()
        if (!UpdateCheckPolicy.isDue(store.preference.updateLastCheckDate, now)) return
        store.preference.updateLastCheckDate = UpdateCheckPolicy.today(now)
        runCheck(currentVersion, auto = true)
    }

    /**
     * 手动检查。
     *
     * [currentVersion] 由调用方给：版本号来自 `PackageManager`，属于界面层的「关于」信息，
     * 不在这里再查一次包管理器。
     */
    fun check(currentVersion: String) {
        runCheck(currentVersion, auto = false)
    }

    private fun runCheck(currentVersion: String, auto: Boolean) {
        if (_ui.value == UpdateUiState.Checking) return
        _ui.value = UpdateUiState.Checking
        scope.launch {
            val next = try {
                val info = UpdateChecker.latest()
                when {
                    info == null -> UpdateUiState.Failed("还没有发布过版本")
                    compareVersions(info.version, currentVersion) > 0 -> UpdateUiState.Available(info)
                    else -> UpdateUiState.UpToDate
                }
            } catch (e: Exception) {
                UpdateUiState.Failed(e.message ?: "检查更新失败")
            }
            _ui.value = next

            // 自动检查不在设置页，给一句 toast；同一个版本只提示一次
            if (auto && next is UpdateUiState.Available) {
                val version = next.info.version
                if (store.preference.updateNotifiedVersion != version) {
                    store.preference.updateNotifiedVersion = version
                    events.toast("发现新版本 $version，可在 设置 → 关于 查看")
                }
            }
        }
    }

    /**
     * 点「检查更新」那一行（或查到新版本后再点）。
     *
     * 有 APK 直链时打开**应用内确认弹层**，由用户确认后下载；没有直链才回退到
     * GitHub Releases 页面（那里至少能手动下）。
     */
    fun openDownload() {
        val info = (_ui.value as? UpdateUiState.Available)?.info ?: return
        if (info.apkUrl.isNullOrBlank()) {
            val url = info.pageUrl.takeIf { it.isNotBlank() } ?: UpdateChecker.RELEASES_PAGE
            events.emit(AppEvent.OpenExternal(url))
            return
        }
        _ui.value = UpdateUiState.Confirm(info)
    }

    /** 确认弹层里点「下载」：开始应用内下载，进度写回状态。 */
    fun startDownload() {
        val info = when (val state = _ui.value) {
            is UpdateUiState.Confirm -> state.info
            is UpdateUiState.Available -> state.info
            else -> return
        }
        val url = info.apkUrl?.takeIf { it.isNotBlank() } ?: return
        if (_ui.value is UpdateUiState.Downloading) return
        _ui.value = UpdateUiState.Downloading(info, null)
        scope.launch {
            try {
                val dir = File(store.appContext.cacheDir, "updates").apply { mkdirs() }
                val target = File(dir, "luolit-${info.version}.apk")
                if (target.exists()) target.delete()
                UpdateDownloader.download(url, target) { percent ->
                    _ui.value = UpdateUiState.Downloading(info, percent)
                }
                _ui.value = UpdateUiState.Downloaded(info, target.absolutePath)
            } catch (e: Exception) {
                _ui.value = UpdateUiState.Failed("下载失败：${e.message ?: "未知错误"}")
            }
        }
    }

    /** 下载完成后的「安装」：把文件交给系统安装器（未知来源权限在界面层处理）。 */
    fun installDownloaded() {
        val path = (_ui.value as? UpdateUiState.Downloaded)?.path ?: return
        events.emit(AppEvent.InstallApk(path))
    }

    /** 打开项目仓库主页（关于页点「洛理Lite」）。 */
    fun openRepository() {
        events.emit(AppEvent.OpenExternal(UpdateChecker.REPOSITORY))
    }

    /** 关掉结果提示，回到什么都没查过的样子。 */
    fun dismiss() {
        _ui.value = UpdateUiState.Idle
    }
}
