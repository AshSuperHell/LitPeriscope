package com.luolit.app.data.settings

import com.luolit.app.core.data.support.UpdateChecker
import com.luolit.app.core.data.support.UpdateDownloader
import com.luolit.app.core.data.support.UpdateInfo
import com.luolit.app.core.data.support.compareVersions
import com.luolit.app.data.AppEvent
import com.luolit.app.data.AppEvents
import com.luolit.app.data.Store
import com.luolit.app.model.UpdateUiState
import com.luolit.app.notify.UpdateCheckPolicy
import java.io.File
import java.time.LocalDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 检查更新：拉 GitHub Releases 最新一条，与本机版本比。
 *
 * 查到新版本后**在应用内下载**（确认弹层 → 连接 / 进度 → 系统安装器），不再把用户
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

    /** 当前下载任务。取消 / 重试都要先停掉它，否则两个协程会同时往一个文件里写。 */
    private var downloadJob: Job? = null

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
        // 正在下载时不打断：那会把用户刚点下的任务和文件一起丢掉
        if (_ui.value is UpdateUiState.Downloading) return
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

            // 手动检查是用户主动点的，查到就直接把确认弹层摆出来（带更新说明），
            // 不用再让他点第二下「点此下载安装」。自动检查则只发 toast，不打扰。
            _ui.value = if (!auto && next is UpdateUiState.Available) {
                UpdateUiState.Confirm(next.info)
            } else {
                next
            }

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
        when (val state = _ui.value) {
            is UpdateUiState.Available -> openConfirm(state.info)
            // 弹层被收起后再点这一行：把弹层重新打开，而不是从头再查一遍
            is UpdateUiState.Downloaded -> _ui.value = state.copy(showDialog = true)
            // 后台下载中再点这一行：把进度弹层叫回来
            is UpdateUiState.Downloading -> _ui.value = state.copy(showDialog = true)
            // 下载失败后弹层被收起：重新给确认，用户还能再试一次
            is UpdateUiState.Failed -> state.info?.let(::openConfirm)
            else -> Unit
        }
    }

    private fun openConfirm(info: UpdateInfo) {
        if (info.apkUrl.isNullOrBlank()) {
            val url = info.pageUrl.takeIf { it.isNotBlank() } ?: UpdateChecker.RELEASES_PAGE
            events.emit(AppEvent.OpenExternal(url))
            return
        }
        _ui.value = UpdateUiState.Confirm(info)
    }

    /** 确认弹层里点「下载」：开始应用内下载，连接与进度都写回状态。 */
    fun startDownload() {
        val info = when (val state = _ui.value) {
            is UpdateUiState.Confirm -> state.info
            is UpdateUiState.Available -> state.info
            is UpdateUiState.Failed -> state.info ?: return
            else -> return
        }
        val url = info.apkUrl?.takeIf { it.isNotBlank() } ?: return
        if (downloadJob?.isActive == true) return

        _ui.value = UpdateUiState.Downloading(info, percent = null)
        downloadJob = scope.launch {
            val dir = File(store.appContext.cacheDir, "updates").apply { mkdirs() }
            val target = File(dir, "luolit-${info.version}.apk")
            try {
                if (target.exists()) target.delete()
                UpdateDownloader.download(url, target) { progress ->
                    // 后台下载时弹层已收起，别让每一次进度回调把它弹回来
                    val showDialog = (_ui.value as? UpdateUiState.Downloading)?.showDialog ?: true
                    _ui.value = UpdateUiState.Downloading(
                        info = info,
                        percent = progress.percent,
                        downloadedBytes = progress.downloaded,
                        totalBytes = progress.total.coerceAtLeast(0L),
                        showDialog = showDialog,
                    )
                }
                _ui.value = UpdateUiState.Downloaded(info, target.absolutePath)
            } catch (e: CancellationException) {
                // 用户点了取消：半截文件留着只会让下次「文件已存在」误判，直接删
                target.delete()
                throw e
            } catch (e: Exception) {
                target.delete()
                _ui.value = UpdateUiState.Failed(
                    message = e.message?.takeIf { it.isNotBlank() } ?: "下载失败，请重试",
                    info = info,
                )
            }
        }
    }

    /** 下载中点「取消」：停掉任务，退回「有新版本」，用户随时能再来一次。 */
    fun cancelDownload() {
        val info = (_ui.value as? UpdateUiState.Downloading)?.info ?: return
        downloadJob?.cancel()
        downloadJob = null
        _ui.value = UpdateUiState.Available(info)
    }

    /**
     * 下载中点「后台下载」：收起弹层，任务继续跑。
     *
     * 大包在弱网下要下好几分钟，逼用户盯着一个不能关的弹层没道理；
     * 收起后进度仍在「设置 → 关于」那一行上，点它能把弹层叫回来。
     * 完成时照常弹「下载完成」，不会因为后台就静默装上去。
     */
    fun backgroundDownload() {
        val state = _ui.value as? UpdateUiState.Downloading ?: return
        _ui.value = state.copy(showDialog = false)
    }

    /** 失败后点「重试」：复用同一个版本信息，重新下载。 */
    fun retryDownload() {
        val info = (_ui.value as? UpdateUiState.Failed)?.info ?: return
        _ui.value = UpdateUiState.Confirm(info)
        startDownload()
    }

    /** 下载完成后的「安装」：把文件交给系统安装器（未知来源权限在界面层处理）。 */
    fun installDownloaded() {
        val state = _ui.value as? UpdateUiState.Downloaded ?: return
        if (!File(state.path).isFile) {
            // 缓存被系统清掉了：别让用户对着「安装」按钮点半天没反应
            _ui.value = UpdateUiState.Failed("安装包已被系统清理，请重新下载", state.info)
            return
        }
        events.emit(AppEvent.InstallApk(state.path))
    }

    /** 打开项目仓库主页（关于页点「洛理Lite」）。 */
    fun openRepository() {
        events.emit(AppEvent.OpenExternal(UpdateChecker.REPOSITORY))
    }

    /**
     * 关掉弹层。
     *
     * **不能一律回到 `Idle`**：Mochi 的对话框是「先 onClick、再 onDismissRequest」，
     * 点「下载」之后紧接着就会走这里 —— 一律置 `Idle` 会把刚进的「正在下载」冲掉，
     * 表现就是弹层一闪而过、什么都没下。所以这里按状态分别处理：
     * 下载中忽略、确认中退回「有新版本」、已下载只把弹层收起。
     */
    fun dismiss() {
        _ui.value = when (val state = _ui.value) {
            is UpdateUiState.Downloading -> return
            is UpdateUiState.Confirm -> UpdateUiState.Available(state.info)
            is UpdateUiState.Downloaded -> state.copy(showDialog = false)
            is UpdateUiState.Failed -> state.info?.let { UpdateUiState.Available(it) } ?: UpdateUiState.Idle
            // 弹层已经收起（只剩设置页那一行）时再调一次不能把它冲成 Idle：
            // 对话框按钮是「先 onClick、再 onDismissRequest」，取消与下载都会连续走两遍这里。
            is UpdateUiState.Available -> return
            else -> UpdateUiState.Idle
        }
    }
}
