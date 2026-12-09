package com.luolit.app.data.dav

import android.os.Build
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.sync.DavConfig
import com.luolit.app.core.data.sync.SyncBundle
import com.luolit.app.core.data.sync.SyncItem
import com.luolit.app.core.data.sync.SyncFingerprint
import com.luolit.app.core.data.sync.SyncMerge
import com.luolit.app.core.data.sync.SyncPrefs
import com.luolit.app.core.data.sync.SyncScope
import com.luolit.app.core.data.sync.WebDav
import com.luolit.app.core.data.sync.WebDavClient
import com.luolit.app.data.Store
import com.luolit.app.model.DavPreset
import com.luolit.app.model.DavUiState
import com.luolit.app.model.RemoteStat
import com.luolit.app.model.SyncConflict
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

    /**
     * 冲突时暂存云端那份内容，用户选「用云端覆盖本机」时直接落盘。
     *
     * 只留在内存：它是「这一次冲突」的上下文，落盘会让下次启动误用一份过期的包。
     */
    private var conflictRemote: SyncBundle? = null

    /** 冲突时云端那份文件的哈希；选「用云端覆盖本机」后它成为新的比对基线。 */
    private var conflictRemoteHash: String = ""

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

    /**
     * 勾选 / 取消某一项同步内容。
     *
     * 只写偏好，不触发自动上传：这一下改的是「下次传什么」，
     * 立刻上传会把刚取消勾选的内容又推一次，反而让人以为没生效。
     */
    fun setSyncItem(item: SyncItem, on: Boolean) {
        val current = _ui.value.scope
        val next = if (on) current + item else current - item
        store.preference.davSyncScope = SyncScope.encode(next)
        _ui.update { it.copy(scope = next) }
    }

    /** 展开 / 收起「同步内容」明细。 */
    fun toggleScopeExpanded() {
        _ui.update { it.copy(scopeExpanded = !it.scopeExpanded) }
    }

    /* ---------------- 网盘数据统计 ---------------- */

    /**
     * 读一次云端包，数一遍各类型数据有多少。
     *
     * 只下载、不导入：用户想知道「云上到底存了什么」，
     * 而「下载」按下去就会算覆盖冲突，两件事不能混成一个按钮。
     */
    fun inspectRemote() = launch("正在读取网盘…") {
        val config = config()
        config.problem()?.let { return@launch fail(it) }
        val file = withContext(Dispatchers.IO) { WebDavClient(config).download() }
            ?: return@launch fail("云端还没有同步文件")
        val bundle = SyncBundle.decode(file.body)
            ?: return@launch fail("云端文件不是洛理Lite的同步包")
        val stats = withContext(Dispatchers.IO) { statsOf(bundle) }
        AuthLog.record("Dav", "inspect stats=${stats.joinToString { "${it.label}=${it.value}" }}")
        ok { it.copy(tested = true, remoteStats = stats) }
    }

    /** 关掉「网盘数据」对话框。 */
    fun dismissRemoteStats() {
        _ui.update { it.copy(remoteStats = null) }
    }

    /**
     * 配置表关掉时调一次：**配好就该开始同步**，不能让用户对着「已经配好」的页面猜下一步。
     *
     * 但方向不能替他决定，所以按云端有没有东西分两条路：
     *  - 云端没有文件 → 本机就是唯一一份，直接传上去；
     *  - 云端已有文件 → 不覆盖，拉下来走导入确认（有冲突时还会再问一次）。
     *
     * 放在这里而不是 [setPassword]：密码是逐字符输入的，每敲一个字就试一次连接，
     * 只会在密码还没输完时报一串错。
     */
    fun onConfigDone() {
        if (!_ui.value.configured) return
        if (_ui.value.busy || _ui.value.pendingConflict != null || _ui.value.pendingImport != null) return
        launch("正在检查云端…") {
            val config = config()
            config.problem()?.let { return@launch fail(it) }
            val file = withContext(Dispatchers.IO) {
                runCatching { WebDavClient(config).download() }.getOrNull()
            }
            if (file == null) {
                // 云端空着：本机这份就是唯一的数据，直接传，不用问
                uploadNow(force = true)
                return@launch ok { it }
            }
            val bundle = SyncBundle.decode(file.body)
                ?: return@launch fail("云端文件不是洛理Lite的同步包")
            val plan = withContext(Dispatchers.IO) {
                SyncMerge.plan(
                    remote = bundle,
                    localDataAt = store.dataAt,
                    localHasSnapshot = store.readSnapshot() != null ||
                        store.readManualExams().isNotEmpty(),
                    localPrefs = store.preference.exportPrefs(),
                    remoteHash = SyncFingerprint.of(file.body),
                )
            }
            // 走与「从网盘取回」完全相同的确认路径：用户点头才覆盖本机
            ok {
                it.copy(
                    tested = true,
                    pendingImport = plan,
                    message = "云端已有同步包，确认后导入",
                    messageOk = true,
                )
            }
        }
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
        // 上一次自动上传已经发现云端被改过、正等用户选方向：这时再自动推只会重复弹同一个框
        if (_ui.value.pendingConflict != null) return
        if (_ui.value.configured) uploadNow(force = false)
    }

    /**
     * 防抖自动上传：改主题、排序、提醒或电费/澡堂变动时调用，避免连点几下触发多次冲突上传。
     */
    fun scheduleAutoUpload(delayMs: Long = AUTO_UPLOAD_DEBOUNCE_MS) {
        if (!store.preference.davAutoUpload || !_ui.value.configured) return
        if (_ui.value.pendingConflict != null) return
        autoUploadJob?.cancel()
        autoUploadJob = scope.launch {
            delay(delayMs)
            if (!store.preference.davAutoUpload || !_ui.value.configured) return@launch
            if (_ui.value.pendingConflict != null) return@launch
            uploadNow(force = false)
        }
    }

    fun upload() = uploadNow(force = false)

    /**
     * 用户已经看过冲突、选择「用本机覆盖云端」之后的上传。
     *
     * 与 [upload] 唯一的区别是跳过哈希比对：这时候云端「被改过」正是用户刚确认过的事实，
     * 再拦一次只会让按钮点了没反应。
     */
    fun useLocalAfterConflict() {
        // 先收掉提示：对话框按钮是「先 onClick、再 onDismissRequest」，
        // 不在这里清掉的话随后的取消会把「正在上传」改写成「已取消，两边都没动」。
        if (_ui.value.pendingConflict != null) {
            conflictRemote = null
            conflictRemoteHash = ""
            _ui.update { it.copy(pendingConflict = null, mergeFromRemote = null) }
        }
        uploadNow(force = true)
    }

    private fun uploadNow(force: Boolean) = launch("正在上传…") {
        val config = config()
        config.problem()?.let { return@launch fail(it) }
        val scope = _ui.value.scope
        if (scope.isEmpty()) return@launch fail("同步内容一个都没勾选，先选要上传什么")

        // 上传前先看一眼云端：上次同步之后别处改过就先停下来问用户
        val remoteFile = withContext(Dispatchers.IO) {
            runCatching { WebDavClient(config).download() }.getOrNull()
        }
        val remoteHash = SyncFingerprint.of(remoteFile?.body.orEmpty())
        val remoteBundle = remoteFile?.body?.let { SyncBundle.decode(it) }
        val lastHash = store.preference.davLastRemoteHash
        val conflict = !force && (
            SyncFingerprint.conflicts(lastHash, remoteHash) ||
                SyncFingerprint.firstSyncNeedsConfirm(lastHash, remoteBundle?.dataAt ?: 0L, store.dataAt)
            )
        if (conflict) {
            conflictRemote = remoteBundle
            conflictRemoteHash = remoteHash
            return@launch ok {
                it.copy(
                    tested = true,
                    pendingConflict = SyncConflict(
                        remoteFrom = remoteBundle?.from.orEmpty(),
                        remoteAt = remoteBundle?.at ?: 0L,
                        remoteDataAt = remoteBundle?.dataAt ?: 0L,
                        localDataAt = store.dataAt,
                    ),
                    message = if (lastHash.isEmpty()) {
                        "云端已有一份更新的数据，先选用哪一份"
                    } else {
                        "云端在别处被改过，先选用哪一份"
                    },
                    messageOk = false,
                )
            }
        }

        val bundle = withContext(Dispatchers.IO) { buildLocalBundle(config, scope) }
        if (!bundle.hasData && bundle.prefs.isEmpty) {
            return@launch fail("勾选项里本机都没有数据，先刷新一次教务")
        }
        AuthLog.record(
            "Dav",
            "upload exams=${bundle.manualExams.size} snapshot=${bundle.snapshot != null} prefs=${!bundle.prefs.isEmpty}",
        )
        withContext(Dispatchers.IO) { WebDavClient(config).upload(SyncBundle.encode(bundle)) }
        val at = System.currentTimeMillis()
        withContext(Dispatchers.IO) {
            store.preference.davLastSyncAt = at
            store.preference.davLastRemoteHash = SyncFingerprint.of(SyncBundle.encode(bundle))
            store.preference.davLastRemoteFrom = bundle.from
        }
        ok {
            it.copy(
                tested = true,
                lastAt = at,
                pendingConflict = null,
                message = "已上传 · ${summary(bundle, scope)}",
                messageOk = true,
            )
        }
    }

    /** 按当前勾选项把本机数据打成一个同步包（上传用，不联网，除了「本机无考试」那一条）。 */
    private suspend fun buildLocalBundle(config: DavConfig, scope: Set<SyncItem>): SyncBundle {
        val localExams = if (SyncItem.EXAMS in scope) store.readManualExams() else emptyList()
        /*
         * 本机没有手动考试时，不要把空列表写进云端。
         *
         * 新装机/重装后一启动就会自动上传，早先这一下用 `exams=0` 的整包覆盖云端，
         * 另一台设备录入的专业课考试当场被冲掉（真机上就是这么丢的）。
         * 这时候把云端那份考试带回来一起上传，等于「空不覆盖非空」。
         * 代价是「把考试全删光」不会同步到云端 —— 比丢数据可接受。
         */
        val exams = if (SyncItem.EXAMS in scope && localExams.isEmpty()) {
            val remote = runCatching {
                WebDavClient(config).download()?.body?.let { SyncBundle.decode(it) }
            }.getOrNull()
            val kept = remote?.manualExams?.map { it.copy(manual = true) }.orEmpty()
            if (kept.isNotEmpty()) AuthLog.record("Dav", "upload 本机无考试，沿用云端 ${kept.size} 场")
            kept
        } else {
            localExams
        }
        return SyncBundle(
            at = System.currentTimeMillis(),
            from = Build.MODEL.orEmpty(),
            dataAt = if (SyncItem.SNAPSHOT in scope) store.dataAt else 0L,
            prefAt = store.preference.prefAt,
            snapshot = if (SyncItem.SNAPSHOT in scope) store.readSnapshot() else null,
            manualExams = exams,
            card = if (SyncItem.CARD in scope) {
                store.exportCard().takeIf { it.name.isNotBlank() || it.balance.isNotBlank() }
            } else {
                null
            },
            power = if (SyncItem.POWER in scope) store.exportPower() else null,
            bath = if (SyncItem.BATH in scope) store.exportBath() else null,
            checkin = if (SyncItem.CHECKIN in scope) store.exportCheckin() else null,
            prefs = if (SyncItem.PREFS in scope) store.preference.exportPrefs() else SyncPrefs(),
        )
    }

    fun download() = launch("正在下载…") {
        val config = config()
        config.problem()?.let { return@launch fail(it) }
        val file = withContext(Dispatchers.IO) { WebDavClient(config).download() }
            ?: return@launch fail("云端还没有同步文件，先在这台设备上传一次")
        val bundle = SyncBundle.decode(file.body)
            ?: return@launch fail("云端文件不是洛理Lite的同步包")
        AuthLog.record(
            "Dav",
            "download exams=${bundle.manualExams.size} snapshot=${bundle.snapshot != null} prefs=${!bundle.prefs.isEmpty}",
        )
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
                remoteHash = SyncFingerprint.of(file.body),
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

    /**
     * 把一份包按当前勾选项写进磁盘。
     *
     * 返回「快照是否写成功」；其它项失败不单独报（各自有兜底），只有快照失败会让
     * 界面显示的内容与云端不一致，所以单独返回给调用方说一句。
     */
    private fun writeIncoming(bundle: SyncBundle, scope: Set<SyncItem>): Boolean {
        val incoming = bundle.snapshot
        val snapshotOk = when {
            SyncItem.SNAPSHOT !in scope -> true
            incoming == null -> false
            else -> runCatching { store.writeSnapshot(incoming) }.isSuccess
        }
        /*
         * 云端这一份本来就只装手动考试，导入时不再看 `manual` 标记：
         * 早先按 `filter { it.manual }` 过滤，旧包一旦缺这个字段（反序列化成 false）
         * 整批考试就被静默丢掉 —— 提示写着「N 场手动考试」，页面上却一场都没有。
         */
        val exams = if (SyncItem.EXAMS in scope) {
            bundle.manualExams.map { it.copy(manual = true) }
        } else {
            null
        }
        val examsOk = exams?.let { store.writeManualExams(it) } ?: true
        AuthLog.record(
            "Dav",
            "import exams=${exams?.size ?: -1} ok=$examsOk snapshot=${bundle.snapshot != null} snapshotOk=$snapshotOk",
        )
        if (SyncItem.CARD in scope) bundle.card?.let { store.importCard(it) }
        if (SyncItem.POWER in scope) bundle.power?.let { store.importPower(it) }
        if (SyncItem.BATH in scope) bundle.bath?.let { store.importBath(it) }
        if (SyncItem.CHECKIN in scope) bundle.checkin?.let { store.importCheckin(it) }
        if (SyncItem.PREFS in scope) store.preference.importPrefs(bundle.prefs)
        return snapshotOk
    }

    fun confirmImport() {
        val plan = _ui.value.pendingImport ?: return
        val bundle = plan.bundle
        // 只写用户勾选的内容：没勾的那几项连碰都不碰
        val scope = _ui.value.scope

        val incoming = bundle.snapshot
        val snapshotOk = writeIncoming(bundle, scope)
        val at = System.currentTimeMillis()
        store.preference.davLastSyncAt = at
        /*
         * 记下刚导入那一份的哈希作为基线。
         *
         * 不记的话，下次自动上传会拿「导入前」的旧基线去比，发现云端「被改过」——
         * 而那份正是用户刚导入的，于是每改一次设置就弹一次冲突。
         */
        if (plan.remoteHash.isNotEmpty()) store.preference.davLastRemoteHash = plan.remoteHash
        if (bundle.from.isNotBlank()) store.preference.davLastRemoteFrom = bundle.from

        // 先让外壳重读，再收尾本块状态：重读会顺带把 pendingImport 之后要用的偏好换掉
        onImported()
        _ui.update {
            it.copy(
                pendingImport = null,
                pendingConflict = null,
                busy = false,
                busyLabel = "",
                lastAt = at,
                message = when {
                    incoming != null && !snapshotOk -> "快照写入失败，已保留本机原数据"
                    else -> "已导入 · ${summary(bundle, scope)}"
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

    /* ---------------- 冲突三选 ---------------- */

    /**
     * 冲突时选「用云端覆盖本机」。
     *
     * 与 [confirmImport] 走同一套落盘（按勾选项），区别是这里没有 `pendingImport`：
     * 那份包是刚才自动上传时顺手读到的，只存在内存里。
     * **必须幂等**：对话框按钮同样是「先 onClick、再 onDismissRequest」。
     */
    fun useRemoteAfterConflict() {
        val remote = conflictRemote
        if (_ui.value.pendingConflict == null || remote == null) {
            cancelPendingConflict()
            return
        }
        val scope = _ui.value.scope
        val snapshotOk = writeIncoming(remote, scope)
        val at = System.currentTimeMillis()
        store.preference.davLastSyncAt = at
        store.preference.davLastRemoteHash = conflictRemoteHash
        if (remote.from.isNotBlank()) store.preference.davLastRemoteFrom = remote.from
        conflictRemote = null
        conflictRemoteHash = ""
        onImported()
        _ui.update {
            it.copy(
                pendingConflict = null,
                mergeFromRemote = null,
                busy = false,
                busyLabel = "",
                lastAt = at,
                message = when {
                    remote.snapshot != null && !snapshotOk -> "快照写入失败，已保留本机原数据"
                    else -> "已用云端覆盖本机 · ${summary(remote, scope)}"
                },
                messageOk = true,
            )
        }
    }

    /** 冲突时选「合并」：按新旧算一份默认方向，打开逐项选择。 */
    fun openConflictMerge() {
        val remote = conflictRemote ?: return
        if (_ui.value.pendingConflict == null) return
        val local = scopeForMerge()
        val defaults = SyncMerge.defaultRemoteItems(remote = remote, localPrefAt = local.prefAt)
        _ui.update { it.copy(mergeFromRemote = defaults) }
    }

    /** 合并表里点「取消」：回到冲突提示，不写盘。 */
    fun closeConflictMerge() {
        if (_ui.value.mergeFromRemote == null) return
        _ui.update { it.copy(mergeFromRemote = null) }
    }

    /** 冲突时点「取消」：什么都不改，只把提示收掉。幂等。 */
    fun cancelPendingConflict() {
        // 合并表已经打开时，弹层自己的 dismiss 也会走到这里：
        // 那一下不能把用户刚打开的合并表一起关掉。
        if (_ui.value.mergeFromRemote != null) return
        if (_ui.value.pendingConflict == null) return
        conflictRemote = null
        conflictRemoteHash = ""
        _ui.update {
            it.copy(
                pendingConflict = null,
                mergeFromRemote = null,
                message = "已取消，本机与云端都未改动",
                messageOk = true,
            )
        }
    }

    /**
     * 合并表里点「合并并同步」：拼一份新包，先落本机再上传云端。
     *
     * 上传用 [uploadNow] 的 force 版本：云端「被改过」是用户刚在合并表里看过的前提，
     * 再拦一次只会让按钮点了没反应。
     */
    fun applyConflictMerge(fromRemotePrefs: Boolean) {
        val remote = conflictRemote ?: return
        val local = scopeForMerge()
        val merged = SyncMerge.merge(
            local = local,
            remote = remote,
            fromRemote = if (fromRemotePrefs) setOf(SyncItem.PREFS) else emptySet(),
        )
        val scope = _ui.value.scope
        val snapshotOk = writeIncoming(merged, scope)
        val at = System.currentTimeMillis()
        store.preference.davLastSyncAt = at
        conflictRemote = null
        conflictRemoteHash = ""
        onImported()
        _ui.update {
            it.copy(
                pendingConflict = null,
                mergeFromRemote = null,
                lastAt = at,
                message = if (snapshotOk) "已合并，正在上传…" else "快照写入失败，先保留本机原数据",
                messageOk = snapshotOk,
            )
        }
        if (snapshotOk) uploadNow(force = true)
    }

    /** 合并用的「本机这一份」：按当前勾选项打包，不联网。 */
    private fun scopeForMerge(): SyncBundle {
        val scope = _ui.value.scope
        return SyncBundle(
            at = System.currentTimeMillis(),
            from = Build.MODEL.orEmpty(),
            dataAt = if (SyncItem.SNAPSHOT in scope) store.dataAt else 0L,
            prefAt = store.preference.prefAt,
            snapshot = if (SyncItem.SNAPSHOT in scope) store.readSnapshot() else null,
            manualExams = if (SyncItem.EXAMS in scope) store.readManualExams() else emptyList(),
            card = if (SyncItem.CARD in scope) {
                store.exportCard().takeIf { it.name.isNotBlank() || it.balance.isNotBlank() }
            } else {
                null
            },
            power = if (SyncItem.POWER in scope) store.exportPower() else null,
            bath = if (SyncItem.BATH in scope) store.exportBath() else null,
            checkin = if (SyncItem.CHECKIN in scope) store.exportCheckin() else null,
            prefs = if (SyncItem.PREFS in scope) store.preference.exportPrefs() else SyncPrefs(),
        )
    }

    /**
     * 刷新失败时的静默兜底：在开启「刷新失败时读云端」且配置完整时，把云端数据补回来。
     *
     * 不提示失败——用户没主动点同步，弹一条「网盘也挂了」只会增加噪音。
     *
     * **只在「本机没有数据」时写盘**：这台设备上已经有一份可看的数据时，静默用云端那份
     * 盖掉它，等于用户什么都没点却丢了刚看到的内容。有数据的人要换版本，走设置页的
     * 「从网盘取回」，那里有确认框。
     */
    fun fetchFallback() {
        if (!store.preference.davAutoDownload || !_ui.value.configured) return
        val hasLocalData = store.readSnapshot() != null ||
            store.readManualExams().isNotEmpty() ||
            store.exportCard().name.isNotBlank() ||
            store.exportPower() != null ||
            store.exportBath() != null ||
            store.exportCheckin() != null
        if (hasLocalData) return
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) { WebDavClient(config()).download() } ?: return@launch
                val bundle = SyncBundle.decode(file.body) ?: return@launch
                val scope = _ui.value.scope
                withContext(Dispatchers.IO) {
                    if (SyncItem.SNAPSHOT in scope) bundle.snapshot?.let { store.writeSnapshot(it) }
                    if (SyncItem.EXAMS in scope) {
                        val manual = bundle.manualExams.map { it.copy(manual = true) }
                        if (manual.isNotEmpty()) store.writeManualExams(manual)
                    }
                    if (SyncItem.CARD in scope) bundle.card?.let { store.importCard(it) }
                    if (SyncItem.POWER in scope) bundle.power?.let { store.importPower(it) }
                    if (SyncItem.BATH in scope) bundle.bath?.let { store.importBath(it) }
                    if (SyncItem.CHECKIN in scope) bundle.checkin?.let { store.importCheckin(it) }
                    // 静默兜底只在本地从未改过偏好（新装机/清数据）时导入云端偏好，
                    // 否则会把用户在设置里刚调好的概览卡片顺序/显隐静默覆盖回旧备份。
                    if (SyncItem.PREFS in scope && store.preference.prefAt == 0L) {
                        store.preference.importPrefs(bundle.prefs)
                    }
                    store.preference.davLastSyncAt = System.currentTimeMillis()
                    // 刚写进本机的就是云端那一份，它必须成为下次上传的比对基线，
                    // 否则下一次自动上传会把自己的数据当成「云端被别处改过」。
                    store.preference.davLastRemoteHash = SyncFingerprint.of(file.body)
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

    /** 造一个「云端被别处改过」的现场：两份内容与提示都按真实流程挂上。 */
    fun setConflictForTest(remote: SyncBundle, remoteHash: String) {
        conflictRemote = remote
        conflictRemoteHash = remoteHash
        _ui.update {
            it.copy(
                pendingConflict = SyncConflict(
                    remoteFrom = remote.from,
                    remoteAt = remote.at,
                    remoteDataAt = remote.dataAt,
                    localDataAt = store.dataAt,
                ),
            )
        }
    }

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

    private fun statsOf(bundle: SyncBundle): List<RemoteStat> {
        val data = bundle.snapshot?.data
        val lessons = data?.weeks?.sumOf { it.lessons.size } ?: 0
        val eduExams = data?.exams?.size ?: 0
        val grades = data?.grades?.terms?.sumOf { it.items.size } ?: 0
        // 0 一律写「无」：写「0 节」会让人以为是同步失败，而不是云端本来就没有
        fun count(value: Int, unit: String): String = if (value > 0) "$value $unit" else "无"
        return listOf(
            RemoteStat("课表", count(lessons, "节")),
            RemoteStat("教务考试", count(eduExams, "场")),
            RemoteStat("成绩", count(grades, "门")),
            RemoteStat("手动考试", count(bundle.manualExams.size, "场")),
            RemoteStat(
                "校园卡余额",
                bundle.card?.balance?.takeIf { it.isNotBlank() } ?: "无",
            ),
            RemoteStat("电费", count(bundle.power?.daily?.size ?: 0, "天")),
            RemoteStat("澡堂", if (bundle.bath?.activeOrderNo?.isNotBlank() == true) "有预约" else "无"),
            RemoteStat("查寝", if (bundle.checkin?.lastDate?.isNotBlank() == true) "有记录" else "无"),
            RemoteStat("外观与设置", if (bundle.prefs.isEmpty) "无" else "有"),
        )
    }

    private fun touchPrefs() {
        store.preference.prefAt = System.currentTimeMillis()
    }

    private fun summary(bundle: SyncBundle, scope: Set<SyncItem> = SyncScope.ALL): String {
        val bits = buildList {
            if (SyncItem.SNAPSHOT in scope && bundle.snapshot != null) add("课表与成绩")
            if (SyncItem.EXAMS in scope && bundle.manualExams.isNotEmpty()) {
                add("${bundle.manualExams.size} 场手动考试")
            }
            if (SyncItem.CARD in scope && bundle.card != null) add("校园卡余额")
            if (SyncItem.POWER in scope && bundle.power != null && !bundle.power!!.isEmpty) add("寝室电费")
            if (SyncItem.BATH in scope && bundle.bath != null && !bundle.bath!!.isEmpty) add("澡堂记录")
            if (SyncItem.CHECKIN in scope && bundle.checkin != null && !bundle.checkin!!.isEmpty) add("查寝状态")
            if (SyncItem.PREFS in scope && !bundle.prefs.isEmpty) add("外观与设置")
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
            scope = SyncScope.parse(store.preference.davSyncScope),
            lastAt = store.preference.davLastSyncAt,
        )
    }
}
