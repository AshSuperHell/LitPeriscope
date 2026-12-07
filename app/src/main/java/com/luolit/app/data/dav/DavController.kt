package com.luolit.app.data.dav

import android.os.Build
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.sync.DavConfig
import com.luolit.app.core.data.sync.SyncBundle
import com.luolit.app.core.data.sync.SyncMerge
import com.luolit.app.core.data.sync.WebDav
import com.luolit.app.core.data.sync.WebDavClient
import com.luolit.app.data.Store
import com.luolit.app.model.DavPreset
import com.luolit.app.model.DavUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * WebDAV 同步（默认坚果云）：配置维护、测试连接、上传、下载、导入确认、刷新失败兜底。
 *
 * 它是**独立的一块**：同步失败不影响教务数据，教务失效也不影响同步。所以状态自己拿，
 * 不和 `UiState` 混在一起。
 *
 * 唯一越界的地方是「导入之后要重读哪些东西」：快照、周次、偏好、只读态、概览排布
 * 仍由外壳 `TaskViewModel` 汇总，所以这里只负责**把磁盘写对**，写完调 [onImported]，
 * 由外壳决定怎么刷新界面。兜底导入走 [onFallbackLoaded]，区别是
 * 兜底不该改变登录阶段。
 *
 * 两个回调是可变字段而不是构造参数，因为容器在 `Application` 里先于 ViewModel 创建；
 * 这和 `ExamController.onChanged` 是同一套做法。
 */
class DavController(
    private val store: Store,
    private val scope: CoroutineScope,
) {

    private val _ui = MutableStateFlow(read(store))
    val ui: StateFlow<DavUiState> = _ui.asStateFlow()

    /** 用户确认导入、磁盘已写完：外壳重读快照、偏好、考试、校园卡。 */
    var onImported: () -> Unit = {}

    /** 刷新失败后的静默兜底把数据补回来了：外壳只重读，不动登录阶段。 */
    var onFallbackLoaded: () -> Unit = {}

    /** 偏好或缓存高频改动时的防抖上传任务：连续改几项设置合并成一次上传。 */
    private var autoUploadJob: Job? = null

    private sealed interface Outcome {
        data class Patch(val apply: (DavUiState) -> DavUiState) : Outcome
        data class Fail(val message: String) : Outcome
    }

    private fun ok(patch: (DavUiState) -> DavUiState): Outcome = Outcome.Patch(patch)

    private fun fail(message: String): Outcome = Outcome.Fail(message)

    private suspend fun config(): DavConfig = withContext(Dispatchers.IO) {
        DavConfig(
            server = store.preference.davServer,
            directory = store.preference.davDirectory,
            user = store.preference.davUser,
            password = store.preference.davPassword,
            file = store.preference.davFile.ifBlank { WebDav.DEFAULT_REMOTE_FILE },
        )
    }

    private fun launch(label: String, block: suspend () -> Outcome) {
        if (_ui.value.busy) return
        _ui.update { it.copy(busy = true, busyLabel = label, message = null) }
        scope.launch {
            val outcome = try {
                block()
            } catch (e: ApiException) {
                fail(e.message ?: "同步失败")
            } catch (e: Exception) {
                fail(e.message ?: "同步失败")
            }
            _ui.update { current ->
                when (outcome) {
                    is Outcome.Patch -> outcome.apply(current).copy(busy = false, busyLabel = "")
                    is Outcome.Fail -> current.copy(
                        busy = false,
                        busyLabel = "",
                        message = outcome.message,
                        messageOk = false,
                    )
                }
            }
        }
    }

    /* ---------------- 配置 ---------------- */

    fun applyPreset(preset: DavPreset) {
        store.preference.davServer = preset.server
        store.preference.davDirectory = preset.directory
        _ui.update { it.copy(server = preset.server, directory = preset.directory, tested = null) }
    }

    fun setServer(value: String) {
        store.preference.davServer = value
        _ui.update { it.copy(server = value, tested = null) }
    }

    fun setDirectory(value: String) {
        store.preference.davDirectory = value
        _ui.update { it.copy(directory = value, tested = null) }
    }

    fun setUser(value: String) {
        store.preference.davUser = value
        _ui.update { it.copy(user = value, tested = null) }
    }

    fun setFile(value: String) {
        val file = value.trim().ifBlank { WebDav.DEFAULT_REMOTE_FILE }
        store.preference.davFile = file
        _ui.update { it.copy(file = file) }
    }

    fun setPassword(value: String) {
        store.preference.davPassword = value
        val saved = store.preference.davHasPassword
        // 加密走 Keystore，个别机型会失败，而 SyncSecret 有意把失败降级成空串
        // （为了不把设置页打崩）。代价是「输了密码但没存上」看起来跟「没输」一模一样，
        // 所以这里必须把它说出来 —— 否则用户只会觉得「密码保存不了」。
        val failed = value.isNotEmpty() && !saved
        _ui.update {
            it.copy(
                hasPassword = saved,
                tested = null,
                message = when {
                    failed -> KEYSTORE_FAILED
                    it.message == KEYSTORE_FAILED -> null   // 换了个能存下的密码，旧报错要收掉
                    else -> it.message
                },
                messageOk = !failed,
            )
        }
    }

    fun setAutoUpload(on: Boolean) {
        store.preference.davAutoUpload = on
        touchPrefs()
        _ui.update { it.copy(autoUpload = on) }
    }

    fun setAutoDownload(on: Boolean) {
        store.preference.davAutoDownload = on
        touchPrefs()
        _ui.update { it.copy(autoDownload = on) }
    }

    /* ---------------- 连接与同步 ---------------- */

    fun test() = launch("正在连接…") {
        val config = config()
        config.problem()?.let { return@launch fail(it) }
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

    /** 数据变了就推一次；没开自动上传、或配置不全时静默跳过。 */
    fun uploadIfConfigured() {
        if (!store.preference.davAutoUpload) return
        if (_ui.value.configured) upload()
    }

    /**
     * 防抖自动上传：改主题、排序、提醒或电费/澡堂变动时调用，避免连点几下触发多次冲突上传。
     */
    fun scheduleAutoUpload(delayMs: Long = AUTO_UPLOAD_DEBOUNCE_MS) {
        if (!store.preference.davAutoUpload || !_ui.value.configured) return
        autoUploadJob?.cancel()
        autoUploadJob = scope.launch {
            delay(delayMs)
            if (!store.preference.davAutoUpload || !_ui.value.configured) return@launch
            upload()
        }
    }

    fun upload() = launch("正在上传…") {
        val config = config()
        config.problem()?.let { return@launch fail(it) }
        val bundle = withContext(Dispatchers.IO) {
            SyncBundle(
                at = System.currentTimeMillis(),
                from = Build.MODEL.orEmpty(),
                dataAt = store.dataAt,
                prefAt = store.preference.prefAt,
                snapshot = store.readSnapshot(),
                manualExams = store.readManualExams(),
                card = store.exportCard().takeIf { it.name.isNotBlank() || it.balance.isNotBlank() },
                power = store.exportPower(),
                bath = store.exportBath(),
                checkin = store.exportCheckin(),
                prefs = store.preference.exportPrefs(),
            )
        }
        if (!bundle.hasData && bundle.prefs.isEmpty) {
            return@launch fail("本机还没有可同步的数据，先刷新一次教务")
        }
        withContext(Dispatchers.IO) { WebDavClient(config).upload(SyncBundle.encode(bundle)) }
        val at = System.currentTimeMillis()
        withContext(Dispatchers.IO) { store.preference.davLastSyncAt = at }
        ok {
            it.copy(
                tested = true,
                lastAt = at,
                message = "已上传 · ${summary(bundle)}",
                messageOk = true,
            )
        }
    }

    fun download() = launch("正在下载…") {
        val config = config()
        config.problem()?.let { return@launch fail(it) }
        val file = withContext(Dispatchers.IO) { WebDavClient(config).download() }
            ?: return@launch fail("云端还没有同步文件，先在这台设备上传一次")
        val bundle = SyncBundle.decode(file.body)
            ?: return@launch fail("云端文件不是洛理Lite的同步包")
        val plan = withContext(Dispatchers.IO) {
            val localHasData = store.readSnapshot() != null ||
                store.readManualExams().isNotEmpty() ||
                store.exportPower() != null ||
                store.exportBath() != null ||
                store.exportCheckin() != null
            SyncMerge.plan(
                remote = bundle,
                localDataAt = store.dataAt,
                localHasSnapshot = localHasData,
                localPrefs = store.preference.exportPrefs(),
            )
        }
        // 本机没有可覆盖的东西（新装机、清过数据）时不弹确认 —— SyncMerge 的规则 1 就是这么
        // 定的：这时候谈不上「覆盖」，弹一次只会让人多点一下。有冲突才挂 pendingImport 等确认。
        if (!plan.conflicts) {
            _ui.update { it.copy(tested = true, pendingImport = plan) }
            confirmImport()
            return@launch ok { it }
        }
        ok {
            it.copy(
                tested = true,
                pendingImport = plan,
                message = "云端有可导入的数据，确认后生效",
                messageOk = true,
            )
        }
    }

    /* ---------------- 导入 ---------------- */

    fun confirmImport() {
        val plan = _ui.value.pendingImport ?: return
        val bundle = plan.bundle

        val incoming = bundle.snapshot
        val snapshotOk = incoming != null && runCatching { store.writeSnapshot(incoming) }.isSuccess
        store.writeManualExams(bundle.manualExams.filter { it.manual })
        bundle.card?.let { store.importCard(it) }
        bundle.power?.let { store.importPower(it) }
        bundle.bath?.let { store.importBath(it) }
        bundle.checkin?.let { store.importCheckin(it) }
        store.preference.importPrefs(bundle.prefs)
        val at = System.currentTimeMillis()
        store.preference.davLastSyncAt = at

        // 先让外壳重读，再收尾本块状态：重读会顺带把 pendingImport 之后要用的偏好换掉
        onImported()
        _ui.update {
            it.copy(
                pendingImport = null,
                busy = false,
                busyLabel = "",
                lastAt = at,
                message = when {
                    bundle.snapshot != null && !snapshotOk -> "快照写入失败，已保留本机原数据"
                    else -> "已导入 · ${summary(bundle)}"
                },
                messageOk = true,
            )
        }
    }

    /**
     * 取消这次导入。
     *
     * **必须幂等**：`MochiConfirmationDialog` 点任何按钮都是「先 onClick、再 onDismissRequest」，
     * 所以用户点「导入」之后这个函数还会被调一次。不设防的话它会把刚写好的
     * 「已导入 · …」改写成「已取消导入，本机数据未改动」—— 数据进去了，界面却说没导
     * （真机上撞到过，见 `docs/DEFECTS.md` D15）。
     */
    fun cancelPendingImport() {
        if (_ui.value.pendingImport == null) return
        _ui.update { it.copy(pendingImport = null, message = "已取消导入，本机数据未改动", messageOk = true) }
    }

    /**
     * 刷新失败时的静默兜底：在开启「刷新失败时读云端」且配置完整时，把云端数据补回来。
     *
     * 不提示失败——用户没主动点同步，弹一条「网盘也挂了」只会增加噪音。
     */
    fun fetchFallback() {
        if (!store.preference.davAutoDownload || !_ui.value.configured) return
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) { WebDavClient(config()).download() } ?: return@launch
                val bundle = SyncBundle.decode(file.body) ?: return@launch
                withContext(Dispatchers.IO) {
                    bundle.snapshot?.let { store.writeSnapshot(it) }
                    val manual = bundle.manualExams.filter { it.manual }
                    if (manual.isNotEmpty()) store.writeManualExams(manual)
                    bundle.card?.let { store.importCard(it) }
                    bundle.power?.let { store.importPower(it) }
                    bundle.bath?.let { store.importBath(it) }
                    bundle.checkin?.let { store.importCheckin(it) }
                    // 静默兜底只在本地从未改过偏好（新装机/清数据）时导入云端偏好，
                    // 否则会把用户在设置里刚调好的概览卡片顺序/显隐静默覆盖回旧备份。
                    if (store.preference.prefAt == 0L) {
                        store.preference.importPrefs(bundle.prefs)
                    }
                    store.preference.davLastSyncAt = System.currentTimeMillis()
                }
                val syncedAt = store.preference.davLastSyncAt
                onFallbackLoaded()
                _ui.update { it.copy(lastAt = syncedAt) }
            } catch (_: Exception) {
                // 兜底失败不打扰用户
            }
        }
    }

    /* ---------------- 测试辅助 ---------------- */

    fun setPendingImportForTest(value: SyncBundle?) {
        if (value == null) {
            _ui.update { it.copy(pendingImport = null) }
            return
        }
        val plan = SyncMerge.plan(
            remote = value,
            localDataAt = store.dataAt,
            localHasSnapshot = store.readSnapshot() != null,
            localPrefs = store.preference.exportPrefs(),
        )
        _ui.update { it.copy(pendingImport = plan) }
    }

    private fun touchPrefs() {
        store.preference.prefAt = System.currentTimeMillis()
    }

    private fun summary(bundle: SyncBundle): String {
        val bits = buildList {
            if (bundle.snapshot != null) add("课表与成绩")
            if (bundle.manualExams.isNotEmpty()) add("${bundle.manualExams.size} 场手动考试")
            if (bundle.card != null) add("校园卡余额")
            if (bundle.power != null && !bundle.power!!.isEmpty) add("寝室电费")
            if (bundle.bath != null && !bundle.bath!!.isEmpty) add("澡堂记录")
            if (bundle.checkin != null && !bundle.checkin!!.isEmpty) add("查寝状态")
            if (!bundle.prefs.isEmpty) add("外观与设置")
        }
        return if (bits.isEmpty()) "没有内容" else bits.joinToString(" · ")
    }

    companion object {

        /** 偏好变更自动上传防抖间隔，避免连续调整设置引发重复上传。 */
        private const val AUTO_UPLOAD_DEBOUNCE_MS = 1_500L

        /** 密码写盘失败（Keystore 不可用）时的提示。单独抽出来是为了能收掉旧报错。 */
        private const val KEYSTORE_FAILED = "密码没能保存：本机密钥库不可用，换台设备或重装后再试"

        /** 从磁盘读一份界面状态（同步时间也一起读，进程重建后仍显示「上次同步于…」）。 */
        fun read(store: Store): DavUiState = DavUiState(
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
}
