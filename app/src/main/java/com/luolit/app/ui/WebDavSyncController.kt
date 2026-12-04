package com.luolit.app.ui

import android.os.Build
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.sync.DavConfig
import com.luolit.app.core.data.sync.SyncBundle
import com.luolit.app.core.data.sync.SyncMerge
import com.luolit.app.core.data.sync.WebDav
import com.luolit.app.core.data.sync.WebDavClient
import com.luolit.app.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * WebDAV 同步管理器：配置维护、测试连接、手动上传/下载、导入确认与刷新失败兜底。
 */
internal class WebDavSyncController(
    private val store: Store,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<UiState>,
    private val onTouchPrefs: () -> Unit,
    private val onApplyRestoredPrefs: (UiState) -> UiState,
    private val onEnsureVisibleRoute: () -> Unit,
    /** 导入/兜底把磁盘上的手动考试换掉了，通知 `ExamController` 重新读一次。 */
    private val onExamsChanged: () -> Unit,
) {

    private sealed interface DavOutcome {
        data class Patch(val apply: (DavUi) -> DavUi) : DavOutcome
        data class Fail(val message: String) : DavOutcome
    }

    private fun ok(patch: (DavUi) -> DavUi): DavOutcome = DavOutcome.Patch(patch)
    private fun fail(message: String): DavOutcome = DavOutcome.Fail(message)

    fun loadDav(): DavUi = readDav(store)

    companion object {
        fun readDav(store: Store): DavUi = DavUi(
            server = store.preference.davServer,
            directory = store.preference.davDirectory,
            user = store.preference.davUser,
            hasPassword = store.preference.davHasPassword,
            file = store.preference.davFile.ifBlank { WebDav.DEFAULT_REMOTE_FILE },
            autoUpload = store.preference.davAutoUpload,
            autoDownload = store.preference.davAutoDownload,
            lastAt = store.preference.davLastSyncAt,
        )
    }

    private suspend fun davConfig(): DavConfig = withContext(Dispatchers.IO) {
        DavConfig(
            server = store.preference.davServer,
            directory = store.preference.davDirectory,
            user = store.preference.davUser,
            password = store.preference.davPassword,
            file = store.preference.davFile.ifBlank { WebDav.DEFAULT_REMOTE_FILE },
        )
    }

    private fun launchDav(label: String, block: suspend () -> DavOutcome) {
        if (state.value.dav.busy) return
        state.update { it.copy(dav = it.dav.copy(busy = true, busyLabel = label, message = null)) }
        scope.launch {
            val outcome = try {
                block()
            } catch (e: ApiException) {
                fail(e.message ?: "同步失败")
            } catch (e: Exception) {
                fail(e.message ?: "同步失败")
            }
            state.update { current ->
                current.copy(
                    dav = when (outcome) {
                        is DavOutcome.Patch -> outcome.apply(current.dav).copy(busy = false, busyLabel = "")
                        is DavOutcome.Fail -> current.dav.copy(
                            busy = false,
                            busyLabel = "",
                            message = outcome.message,
                            messageOk = false,
                        )
                    },
                )
            }
        }
    }

    fun applyPreset(preset: DavPreset) {
        store.preference.davServer = preset.server
        store.preference.davDirectory = preset.directory
        state.update {
            it.copy(dav = it.dav.copy(server = preset.server, directory = preset.directory, tested = null))
        }
    }

    fun setServer(value: String) {
        store.preference.davServer = value
        state.update { it.copy(dav = it.dav.copy(server = value, tested = null)) }
    }

    fun setDirectory(value: String) {
        store.preference.davDirectory = value
        state.update { it.copy(dav = it.dav.copy(directory = value, tested = null)) }
    }

    fun setUser(value: String) {
        store.preference.davUser = value
        state.update { it.copy(dav = it.dav.copy(user = value, tested = null)) }
    }

    fun setFile(value: String) {
        val file = value.trim().ifBlank { WebDav.DEFAULT_REMOTE_FILE }
        store.preference.davFile = file
        state.update { it.copy(dav = it.dav.copy(file = file)) }
    }

    fun setPassword(value: String) {
        store.preference.davPassword = value
        state.update { it.copy(dav = it.dav.copy(hasPassword = store.preference.davHasPassword, tested = null)) }
    }

    fun setAutoUpload(on: Boolean) {
        store.preference.davAutoUpload = on
        onTouchPrefs()
        state.update { it.copy(dav = it.dav.copy(autoUpload = on)) }
    }

    fun setAutoDownload(on: Boolean) {
        store.preference.davAutoDownload = on
        onTouchPrefs()
        state.update { it.copy(dav = it.dav.copy(autoDownload = on)) }
    }

    fun requestImport() {
        state.update { it.copy(phase = Phase.DavSetup, dav = it.dav.copy(message = null)) }
    }

    fun cancelImport() {
        state.update {
            it.copy(phase = if (it.snapshot != null) Phase.Ready else Phase.NeedLogin)
        }
    }

    fun test() = launchDav("正在连接…") {
        val config = davConfig()
        config.problem()?.let { return@launchDav fail(it) }
        val meta = WebDavClient(config).probe()
        ok {
            it.copy(
                tested = true,
                message = if (meta.exists) {
                    "连接成功，云端已有同步文件（${meta.length} 字节）"
                } else {
                    "连接成功，目录可写；云端还没有同步文件"
                },
                messageOk = true,
            )
        }
    }

    fun uploadIfConfigured() {
        if (!store.preference.davAutoUpload) return
        if (state.value.dav.configured) upload()
    }

    fun upload() = launchDav("正在上传…") {
        val config = davConfig()
        config.problem()?.let { return@launchDav fail(it) }
        val bundle = withContext(Dispatchers.IO) {
            SyncBundle(
                at = System.currentTimeMillis(),
                from = Build.MODEL.orEmpty(),
                dataAt = store.dataAt,
                prefAt = store.preference.prefAt,
                snapshot = store.readSnapshot(),
                manualExams = store.readManualExams(),
                card = store.exportCard().takeIf { it.name.isNotBlank() || it.balance.isNotBlank() },
                prefs = store.preference.exportPrefs(),
            )
        }
        if (!bundle.hasData && bundle.prefs.isEmpty) {
            return@launchDav fail("本机还没有可同步的数据，先刷新一次教务")
        }
        withContext(Dispatchers.IO) { WebDavClient(config).upload(SyncBundle.encode(bundle)) }
        val at = System.currentTimeMillis()
        withContext(Dispatchers.IO) { store.preference.davLastSyncAt = at }
        ok {
            it.copy(
                tested = true,
                lastAt = at,
                message = "已上传 · ${bundleSummary(bundle)}",
                messageOk = true,
            )
        }
    }

    fun download() = launchDav("正在下载…") {
        val config = davConfig()
        config.problem()?.let { return@launchDav fail(it) }
        val file = withContext(Dispatchers.IO) { WebDavClient(config).download() }
            ?: return@launchDav fail("云端还没有同步文件，先在这台设备上传一次")
        val bundle = SyncBundle.decode(file.body)
            ?: return@launchDav fail("云端文件不是洛理Lite的同步包")
        val plan = withContext(Dispatchers.IO) {
            SyncMerge.plan(
                remote = bundle,
                localDataAt = store.dataAt,
                localHasSnapshot = store.readSnapshot() != null,
                localPrefs = store.preference.exportPrefs(),
            )
        }
        ok {
            it.copy(
                tested = true,
                pendingImport = plan,
                message = if (plan.conflicts) "云端有可导入的数据，确认后生效" else "已准备好导入",
                messageOk = true,
            )
        }
    }

    fun confirmImport(loadCard: () -> CardUi) {
        val plan = state.value.dav.pendingImport ?: return
        val bundle = plan.bundle

        val incoming = bundle.snapshot
        val snapshotOk = incoming != null && runCatching { store.writeSnapshot(incoming) }.isSuccess
        val manual = bundle.manualExams.filter { it.manual }
        store.writeManualExams(manual)
        bundle.card?.let { store.importCard(it) }
        store.preference.importPrefs(bundle.prefs)
        val at = System.currentTimeMillis()
        store.preference.davLastSyncAt = at

        val restored = if (snapshotOk) store.readSnapshot() else state.value.snapshot
        val card = loadCard()
        val weekIndex = if (restored != null) TaskViewModel.weekIndexOfToday(restored) else state.value.weekIndex

        onExamsChanged()
        state.update { current ->
            val wasBlocked = current.phase == Phase.NeedLogin || current.phase == Phase.DavSetup
            val withPrefs = onApplyRestoredPrefs(current)
            withPrefs.copy(
                snapshot = restored,
                card = card,
                weekIndex = weekIndex,
                phase = if (wasBlocked && restored != null) Phase.Ready else current.phase,
                readOnly = if (wasBlocked && restored != null) true else current.readOnly,
                lastSyncAt = store.dataAt,
                dav = current.dav.copy(
                    pendingImport = null,
                    busy = false,
                    busyLabel = "",
                    lastAt = at,
                    message = when {
                        bundle.snapshot != null && !snapshotOk -> "快照写入失败，已保留本机原数据"
                        else -> "已导入 · ${bundleSummary(bundle)}"
                    },
                    messageOk = true,
                ),
            )
        }
        onEnsureVisibleRoute()
    }

    fun setPendingImportForTest(value: SyncBundle?) {
        if (value == null) {
            state.update { it.copy(dav = it.dav.copy(pendingImport = null)) }
            return
        }
        val plan = SyncMerge.plan(
            remote = value,
            localDataAt = store.dataAt,
            localHasSnapshot = store.readSnapshot() != null,
            localPrefs = store.preference.exportPrefs(),
        )
        state.update { it.copy(dav = it.dav.copy(pendingImport = plan)) }
    }

    fun cancelPendingImport() = state.update {
        it.copy(dav = it.dav.copy(pendingImport = null, message = "已取消导入，本机数据未改动", messageOk = true))
    }

    fun dismissMessage() = state.update { it.copy(dav = it.dav.copy(message = null)) }

    fun fetchFallback(loadCard: () -> CardUi) {
        if (!state.value.dav.configured) return
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) { WebDavClient(davConfig()).download() } ?: return@launch
                val bundle = SyncBundle.decode(file.body) ?: return@launch
                withContext(Dispatchers.IO) {
                    val snapshot = bundle.snapshot
                    if (snapshot != null) store.writeSnapshot(snapshot)
                    val manual = bundle.manualExams.filter { it.manual }
                    if (manual.isNotEmpty()) store.writeManualExams(manual)
                    bundle.card?.let { store.importCard(it) }
                    store.preference.importPrefs(bundle.prefs)
                    store.preference.davLastSyncAt = System.currentTimeMillis()
                }
                val syncedAt = store.preference.davLastSyncAt
                val restored = store.readSnapshot()
                onExamsChanged()
                state.update { current ->
                    val withPrefs = onApplyRestoredPrefs(current)
                    withPrefs.copy(
                        snapshot = restored ?: current.snapshot,
                        card = loadCard(),
                        weekIndex = if (restored != null) TaskViewModel.weekIndexOfToday(restored) else current.weekIndex,
                        lastSyncAt = store.dataAt,
                        dav = current.dav.copy(lastAt = syncedAt),
                    )
                }
            } catch (_: Exception) {
                // 兜底失败不打扰用户
            }
        }
    }

    private fun bundleSummary(bundle: SyncBundle): String {
        val bits = buildList {
            if (bundle.snapshot != null) add("课表与成绩")
            if (bundle.manualExams.isNotEmpty()) add("${bundle.manualExams.size} 场手动考试")
            if (bundle.card != null) add("校园卡余额")
            if (!bundle.prefs.isEmpty) add("外观与页面设置")
        }
        return if (bits.isEmpty()) "没有内容" else bits.joinToString(" · ")
    }
}
