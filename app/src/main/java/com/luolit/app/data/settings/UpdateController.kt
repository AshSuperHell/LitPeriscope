package com.luolit.app.data.settings

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.support.UpdateChecker
import com.luolit.app.core.data.support.UpdateDownloader
import com.luolit.app.core.data.support.UpdateInfo
import com.luolit.app.core.data.support.compareVersions
import com.luolit.app.data.AppEvent
import com.luolit.app.data.AppEvents
import com.luolit.app.data.Store
import com.luolit.app.model.UpdateUiState
import com.luolit.app.notify.AppNotifier
import com.luolit.app.notify.UpdateCheckPolicy
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 使用官方 GitHub Releases 确认版本和摘要，下载后验证安装包再交给系统安装器。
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

    /** 当前检查任务：避免自动检查未改 UI 为 Checking 时连续 onResume 并发请求。 */
    private var checkJob: Job? = null

    /** 当前下载任务。取消 / 重试都要先停掉它，否则两个协程会同时往一个文件里写。 */
    private var downloadJob: Job? = null

    /** 每次开始/取消都递增，旧协程的回调与收尾据此失效，避免取消后又被写回旧状态。 */
    @Volatile
    private var downloadAttempt = 0

    /** 当前尚未完成的临时文件；取消时立即删除，避免留下半截文件。 */
    @Volatile
    private var downloadTemp: File? = null

    /** 通知栏进度节流状态：避免每次 write buffer 都刷一次系统通知。 */
    @Volatile
    private var lastNotifyAtMs: Long = 0L

    @Volatile
    private var lastNotifyPercent: Int? = null

    /** 设置页拨「自动检查更新」：落盘即可，真正触发在每次打开应用时。 */
    fun setAutoCheck(on: Boolean) {
        store.preference.autoUpdateCheck = on
        _autoCheck.value = on
    }

    /**
     * 回到前台时调用：按「成功冷却 2 小时 / 失败退避 30 分钟」决定要不要悄悄检查一次。
     *
     * 探测流程先经国内镜像（失效则直连兜底）拉 `releases.atom` 轻量探版本号（不吃 API 配额），
     * 确认有新版本才拉 API（同样镜像优先 → 直连兜底）拿正式版更新说明与 APK 直链并**直接弹窗提醒**。
     */
    fun checkAutoIfDue(currentVersion: String) {
        if (!store.preference.autoUpdateCheck) return
        val nowMs = System.currentTimeMillis()
        if (!UpdateCheckPolicy.isDue(store.preference.updateLastCheckAt, store.preference.updateLastFailAt, nowMs)) {
            return
        }
        runCheck(currentVersion, auto = true)
    }

    /**
     * 手动检查（永远重新请求远端，不被旧的 `Available` 结果锁死，修复 U8）。
     *
     * [currentVersion] 由调用方给：版本号来自 `PackageManager`，属于界面层的「关于」信息，
     * 不在这里再查一次包管理器。
     */
    fun check(currentVersion: String) {
        runCheck(currentVersion, auto = false)
    }

    private fun runCheck(currentVersion: String, auto: Boolean) {
        // 正在下载/确认/已下载时不打断用户当前操作
        val current = _ui.value
        if (current is UpdateUiState.Downloading) return
        if (current == UpdateUiState.Checking) return
        if (checkJob?.isActive == true) return
        if (auto && (current is UpdateUiState.Confirm || current is UpdateUiState.Downloaded)) return
        if (!auto) _ui.value = UpdateUiState.Checking
        checkJob = scope.launch {
            val nowMs = System.currentTimeMillis()
            val result = try {
                val info = fetchLatest()
                when {
                    info == null -> UpdateCheckOutcome.NoRelease
                    compareVersions(info.version, currentVersion) > 0 -> UpdateCheckOutcome.HasUpdate(info)
                    else -> UpdateCheckOutcome.UpToDate
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UpdateCheckOutcome.Error(e.message ?: "检查更新失败")
            }

            when (result) {
                is UpdateCheckOutcome.HasUpdate -> {
                    store.preference.updateLastCheckAt = nowMs
                    store.preference.updateLastFailAt = 0L
                    val info = result.info
                    if (auto) {
                        // 自动检查查到新版本直接弹窗提醒；同一版本只自动弹一次
                        if (store.preference.updateNotifiedVersion != info.version) {
                            store.preference.updateNotifiedVersion = info.version
                            _ui.value = UpdateUiState.Confirm(info)
                        } else if (_ui.value is UpdateUiState.Idle || _ui.value is UpdateUiState.UpToDate) {
                            _ui.value = UpdateUiState.Available(info)
                        }
                    } else {
                        store.preference.updateNotifiedVersion = info.version
                        _ui.value = UpdateUiState.Confirm(info)
                    }
                }
                UpdateCheckOutcome.UpToDate -> {
                    store.preference.updateLastCheckAt = nowMs
                    store.preference.updateLastFailAt = 0L
                    if (!auto) {
                        _ui.value = UpdateUiState.UpToDate
                    } else if (_ui.value is UpdateUiState.Idle) {
                        _ui.value = UpdateUiState.UpToDate
                    }
                }
                UpdateCheckOutcome.NoRelease -> {
                    store.preference.updateLastFailAt = nowMs
                    if (!auto) _ui.value = UpdateUiState.Failed("还没有发布过版本")
                }
                is UpdateCheckOutcome.Error -> {
                    store.preference.updateLastFailAt = nowMs
                    if (!auto) _ui.value = UpdateUiState.Failed(result.message)
                }
            }
        }
    }

    private suspend fun fetchLatest(): UpdateInfo? = try {
        UpdateChecker.latest()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val tag = UpdateChecker.latestTagViaRedirect()
        if (tag == null) throw e
        UpdateChecker.fallbackInfoForTag(tag)
    }

    private sealed interface UpdateCheckOutcome {
        data class HasUpdate(val info: UpdateInfo) : UpdateCheckOutcome
        data object UpToDate : UpdateCheckOutcome
        data object NoRelease : UpdateCheckOutcome
        data class Error(val message: String) : UpdateCheckOutcome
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
            is UpdateUiState.Downloaded -> _ui.update { current ->
                if (current is UpdateUiState.Downloaded) current.copy(showDialog = true) else current
            }
            // 后台下载中再点这一行：把进度弹层叫回来（用 update 防止和进度回调互相覆盖）
            is UpdateUiState.Downloading -> _ui.update { current ->
                if (current is UpdateUiState.Downloading) current.copy(showDialog = true) else current
            }
            // 下载失败后弹层被收起：重新给确认，用户还能再试一次
            is UpdateUiState.Failed -> state.info?.let(::openConfirm)
            else -> Unit
        }
    }

    private fun openConfirm(info: UpdateInfo) {
        if (info.downloadUrls.isEmpty()) {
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
        val urls = info.downloadUrls
        val digest = info.apkSha256
        if (urls.isEmpty() || digest == null) {
            events.emit(AppEvent.OpenExternal(info.pageUrl))
            return
        }
        if (downloadJob?.isActive == true) return

        val attempt = ++downloadAttempt
        val dir = updateCacheDir().apply { mkdirs() }
        val target = File(dir, "luolit-$attempt.apk")
        // 用带 attempt 的临时文件：旧任务即使晚一点才退出，也不会写进新任务的文件
        val temp = File(dir, "luolit-$attempt.apk.part-$attempt")
        downloadTemp = temp
        lastNotifyAtMs = 0L
        lastNotifyPercent = null
        _ui.value = UpdateUiState.Downloading(info, percent = null)
        downloadJob = scope.launch {
            clearPartFiles(dir, keep = temp)
            try {
                if (temp.exists()) temp.delete()
                UpdateDownloader.downloadVerified(urls, temp, digest) { progress ->
                    if (attempt != downloadAttempt) return@downloadVerified
                    var inBackground = false
                    // 与后台下载 / 打开弹层做原子更新：不能覆盖 showDialog，
                    // 否则刚点完「后台下载」会被下一秒的进度回调重新把弹层弹出来
                    _ui.update { current ->
                        if (current is UpdateUiState.Downloading && current.info.version == info.version) {
                            inBackground = !current.showDialog
                            current.copy(
                                percent = progress.percent,
                                downloadedBytes = progress.downloaded,
                                totalBytes = progress.total.coerceAtLeast(0L),
                            )
                        } else {
                            current
                        }
                    }
                    if (inBackground) {
                        maybeNotifyProgress(
                            version = info.version,
                            percent = progress.percent,
                            downloaded = progress.downloaded,
                            total = progress.total.coerceAtLeast(0L),
                            force = false,
                        )
                    }
                }
                if (attempt != downloadAttempt) {
                    temp.delete()
                    return@launch
                }
                if (target.exists()) target.delete()
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                verifyPackage(target, info)
                if (attempt == downloadAttempt) {
                    clearPartFiles(dir, keep = downloadTemp)
                    clearOldApks(dir, keep = target)
                    downloadTemp = null
                    val wasBackground = (_ui.value as? UpdateUiState.Downloading)?.showDialog == false
                    _ui.value = UpdateUiState.Downloaded(info, target.absolutePath)
                    if (wasBackground) {
                        AppNotifier.showUpdateDownloaded(store.appContext, info.version)
                        events.toast("新版本 ${info.version} 下载完成，点击安装")
                    } else {
                        AppNotifier.cancelUpdate(store.appContext)
                    }
                } else {
                    target.delete()
                }
            } catch (e: CancellationException) {
                // 用户点了取消：只删本任务的临时文件，避免误删紧接着重开的新任务碎片
                temp.delete()
                target.delete()
                if (attempt == downloadAttempt) {
                    clearPartFiles(dir, keep = downloadTemp)
                    AppNotifier.cancelUpdate(store.appContext)
                }
                throw e
            } catch (e: Exception) {
                temp.delete()
                target.delete()
                if (attempt == downloadAttempt) {
                    clearPartFiles(dir, keep = downloadTemp)
                    downloadTemp = null
                    val msg = e.message?.takeIf { it.isNotBlank() } ?: "下载失败，请重试"
                    val wasBackground = (_ui.value as? UpdateUiState.Downloading)?.showDialog == false
                    AppNotifier.cancelUpdate(store.appContext)
                    _ui.update { current ->
                        if (current is UpdateUiState.Downloading && current.info.version == info.version) {
                            UpdateUiState.Failed(message = msg, info = info)
                        } else {
                            current
                        }
                    }
                    if (wasBackground) {
                        events.toast("更新下载失败：$msg")
                    }
                }
            } finally {
                if (downloadTemp == temp) downloadTemp = null
            }
        }
    }

    /** 下载中点「取消」：停掉任务、清空全部临时缓存并撤回进度通知，退回「有新版本」。 */
    fun cancelDownload() {
        val state = _ui.value as? UpdateUiState.Downloading
        // 先让旧协程的所有回调/收尾全部失效
        downloadAttempt++
        downloadJob?.cancel()
        downloadJob = null
        // 立即删除当前临时文件与目录下遗留的全部 `.apk.part-*` 碎片
        downloadTemp?.delete()
        downloadTemp = null
        clearPartFiles(updateCacheDir())
        AppNotifier.cancelUpdate(store.appContext)
        lastNotifyAtMs = 0L
        lastNotifyPercent = null
        if (state != null) {
            _ui.update { current ->
                if (current is UpdateUiState.Downloading && current.info.version == state.info.version) {
                    UpdateUiState.Available(state.info)
                } else {
                    current
                }
            }
        }
    }

    /**
     * 下载中点「后台下载」：收起弹层，任务继续跑并在通知栏展示进度与「取消下载」按钮。
     */
    fun backgroundDownload() {
        val state = _ui.value as? UpdateUiState.Downloading ?: return
        // 对话框按钮是「先 onClick、再 onDismissRequest」，已收起时直接幂等返回避免重复 toast
        if (!state.showDialog) return
        _ui.update { current ->
            if (current is UpdateUiState.Downloading) current.copy(showDialog = false) else current
        }
        val posted = maybeNotifyProgress(
            version = state.info.version,
            percent = state.percent,
            downloaded = state.downloadedBytes,
            total = state.totalBytes,
            force = true,
        )
        events.toast(
            if (posted) "已转入后台下载，可在通知栏查看进度"
            else "已在后台下载，可在 设置 → 关于 查看进度",
        )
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
        scope.launch {
            try {
                val file = File(state.path)
                val digest = state.info.apkSha256 ?: throw ApiException(false, "缺少官方安装包摘要")
                UpdateDownloader.verifySha256(file, digest)
                verifyPackage(file, state.info)
                if ((_ui.value as? UpdateUiState.Downloaded)?.path == state.path) {
                    events.emit(AppEvent.InstallApk(state.path))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if ((_ui.value as? UpdateUiState.Downloaded)?.path == state.path) {
                    File(state.path).delete()
                    _ui.value = UpdateUiState.Failed(e.message ?: "安装包验证失败", state.info)
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun verifyPackage(file: File, release: UpdateInfo) = withContext(Dispatchers.IO) {
        val pm = store.appContext.packageManager
        val packageName = store.appContext.packageName
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
            else PackageManager.GET_SIGNATURES
        val installed = pm.getPackageInfo(packageName, flags)
        val archive = pm.getPackageArchiveInfo(file.absolutePath, flags)
            ?: throw ApiException(false, "无法验证安装包签名或读取包信息")
        if (archive.packageName != packageName) throw ApiException(false, "安装包包名不匹配")
        val version = release.version.trim().removePrefix("v").removePrefix("V")
        val parts = version.takeIf { it.matches(Regex("\\d+\\.\\d+\\.\\d+")) }
            ?.split('.')?.mapNotNull(String::toIntOrNull).orEmpty()
        val expectedCode = parts.takeIf { it.size == 3 && it[0] >= 0 && it[1] in 0..99 && it[2] in 0..99 }
            ?.let { it[0] * 10_000L + it[1] * 100L + it[2] }
        val archiveCode = PackageInfoCompat.getLongVersionCode(archive)
        if (archive.versionName != version || archiveCode != expectedCode ||
            archiveCode <= PackageInfoCompat.getLongVersionCode(installed)
        ) throw ApiException(false, "安装包版本与官方发布不匹配或不是升级")
        val currentSigning = signers(installed)
        if (currentSigning.isEmpty() || signers(archive) != currentSigning) {
            throw ApiException(false, "安装包签名与当前应用不一致")
        }
    }

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<android.content.pm.Signature> =
        (if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures)
            ?.toSet().orEmpty()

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
            is UpdateUiState.Confirm -> {
                // 点「不再提醒」（或关掉更新确认框）时确保该版本已记为已提醒，后续不再自动弹窗
                store.preference.updateNotifiedVersion = state.info.version
                UpdateUiState.Available(state.info)
            }
            is UpdateUiState.Downloaded -> state.copy(showDialog = false)
            is UpdateUiState.Failed -> state.info?.let { UpdateUiState.Available(it) } ?: UpdateUiState.Idle
            // 弹层已经收起（只剩设置页那一行）时再调一次不能把它冲成 Idle：
            // 对话框按钮是「先 onClick、再 onDismissRequest」，取消与下载都会连续走两遍这里。
            is UpdateUiState.Available -> return
            else -> UpdateUiState.Idle
        }
    }

    private fun updateCacheDir(): File = File(store.appContext.cacheDir, "updates")

    private fun clearPartFiles(dir: File, keep: File? = null) {
        runCatching {
            dir.listFiles()
                ?.filter { it != keep && it.name.contains(".apk.part-") }
                ?.forEach { it.delete() }
        }
    }

    private fun clearOldApks(dir: File, keep: File) {
        runCatching {
            dir.listFiles()
                ?.filter { it != keep && it.name.endsWith(".apk", ignoreCase = true) }
                ?.forEach { it.delete() }
        }
    }

    private fun maybeNotifyProgress(
        version: String,
        percent: Int?,
        downloaded: Long,
        total: Long,
        force: Boolean,
    ): Boolean {
        val now = System.currentTimeMillis()
        val percentStep = percent != null && (lastNotifyPercent == null || percent >= (lastNotifyPercent ?: 0) + 2)
        if (!force && !percentStep && now - lastNotifyAtMs < 600L) return false
        lastNotifyAtMs = now
        lastNotifyPercent = percent
        val detail = when {
            percent != null && total > 0L -> "已完成 $percent%（${formatSize(downloaded)} / ${formatSize(total)}）"
            downloaded > 0L -> "已获取 ${formatSize(downloaded)}"
            else -> "正在连接服务器…"
        }
        return AppNotifier.showUpdateProgress(store.appContext, version, percent, detail)
    }

    private fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 KB"
        val kb = bytes / 1024.0
        return if (kb < 1024.0) {
            "${kb.toInt().coerceAtLeast(1)} KB"
        } else {
            String.format(Locale.US, "%.1f MB", kb / 1024.0)
        }
    }
}
