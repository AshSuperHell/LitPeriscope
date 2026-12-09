package com.luolit.app.data.dav

import android.os.Build
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.jw.ManualExam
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
import com.luolit.app.data.AppEvent
import com.luolit.app.data.AppEvents
import com.luolit.app.data.Store
import com.luolit.app.model.DavPreset
import com.luolit.app.model.DavUiState
import com.luolit.app.model.RemoteStat
import com.luolit.app.model.SyncChoice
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
 * WebDAV 同步（默认坚果云）：配置维护、测试连接、上传、下载、导入确认。
 *
 * 它是**独立的一块**：同步失败不影响教务数据，教务失效也不影响同步。所以状态自己拿，
 * 不和 `UiState` 混在一起。
 *
 * 唯一越界的地方是「导入之后要重读哪些东西」：快照、周次、偏好、只读态、概览排布
 * 仍由外壳 `TaskViewModel` 汇总，所以这里只负责**把磁盘写对**，写完调 [onImported]，
 * 由外壳决定怎么刷新界面。
 *
 * 回调是可变字段而不是构造参数，因为容器在 `Application` 里先于 ViewModel 创建；
 * 这和 `ExamController.onChanged` 是同一套做法。
 */
class DavController(
    private val store: Store,
    private val scope: CoroutineScope,
    /**
     * 一次性事件通道：自动上传成功要给一句可见提示。
     *
     * 默认给一个空实现是为了让单测能直接 `DavController(store, scope)` ——
     * 那些测试只关心落盘结果，不关心提示。
     */
    private val events: AppEvents = AppEvents(),
) {

    private val _ui = MutableStateFlow(read(store))
    val ui: StateFlow<DavUiState> = _ui.asStateFlow()

    /** 用户确认导入、磁盘已写完：外壳重读快照、偏好、考试、校园卡。 */
    var onImported: () -> Unit = {}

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
     * 云端没有文件时本机就是唯一一份，直接传上去；云端已有文件时和三选走同一条路 ——
     * 这里和「上传被拦」「手动取回」没有区别，都是「两份都有，选一份」。
     *
     * 放在这里而不是 [setPassword]：密码是逐字符输入的，每敲一个字就试一次连接，
     * 只会在密码还没输完时报一串错。
     */
    fun onConfigDone() {
        if (!_ui.value.configured) return
        if (_ui.value.busy || _ui.value.pending != null) return
        launch("正在检查云端…") {
            val config = config()
            config.problem()?.let { return@launch fail(it) }
            val file = withContext(Dispatchers.IO) {
                runCatching { WebDavClient(config).download() }.getOrNull()
            }
            if (file == null) {
                // 云端空着：本机这份就是唯一的数据，直接传，不用问。
                // 走实体而不是 uploadNow：后者会再进一次 launch，被 busy 挡掉。
                return@launch uploadBody(force = true)
            }
            val bundle = SyncBundle.decode(file.body)
                ?: return@launch fail("云端文件不是洛理Lite的同步包")
            val remoteHash = SyncFingerprint.of(file.body)
            // 内容一模一样就没什么可选的：记下基线直接收工，别拿一个三选框拦住用户。
            if (isSameContent(bundle)) {
                return@launch ok {
                    rememberRemoteBaseline(remoteHash, bundle)
                    it.copy(
                        tested = true,
                        message = "云端与本机一致，不需要选择",
                        messageOk = true,
                    )
                }
            }
            val plan = withContext(Dispatchers.IO) {
                SyncMerge.plan(
                    remote = bundle,
                    localPrefAt = store.preference.prefAt,
                    localExams = store.readManualExams(),
                    localPrefs = store.preference.exportPrefs(),
                    remoteHash = remoteHash,
                    scope = _ui.value.scope,
                )
            }
            ok {
                it.copy(
                    tested = true,
                    pending = SyncChoice(plan, SyncChoice.Reason.FirstSetup),
                    message = "云端已有同步包，选一份继续",
                    messageOk = true,
                )
            }
        }
    }

    /**
     * 云端那份与本机在**当前勾选项**上是不是完全一致。
     *
     * 一致时任何一条路径（首次配置、手动取回、自动上传被拦）都不该弹三选框：
     * 两份数据一样，「用本机覆盖云端」和「用云端覆盖本机」的结果完全相同，
     * 问了也只是让用户闭眼点一个。真正的差别只在文件的打包时间与设备名。
     *
     * 注意它只回答「**会写的那几项**一样吗」。没勾的项可能不同，那由
     * [skippedHint] 单独补一句 —— 否则就变成「云端 4 场、本机 5 场，却说一致」。
     */
    private suspend fun isSameContent(remote: SyncBundle): Boolean = withContext(Dispatchers.IO) {
        SyncMerge.sameContent(
            localExams = store.readManualExams(),
            localPrefs = store.preference.exportPrefs(),
            remote = remote,
            scope = _ui.value.scope,
        )
    }

    /**
     * 「一致」但**没勾的项确实不同**时，补一句实话。
     *
     * 返回 null 表示真的没有差别，可以照常说「一致」。
     * 非空时调用方要把它拼进提示，让用户知道有东西没同步、以及为什么。
     */
    private suspend fun skippedHint(remote: SyncBundle): String? = withContext(Dispatchers.IO) {
        val skipped = SyncMerge.skippedDifferences(
            localExams = store.readManualExams(),
            localPrefs = store.preference.exportPrefs(),
            remote = remote,
            scope = _ui.value.scope,
        )
        if (skipped.isEmpty()) null else "未勾选、这次不处理：${skipped.joinToString("、")}"
    }

    /** 内容一致时把云端哈希记成新基线：否则下一次自动上传又会把这份当成「别处改过」。 */
    private fun rememberRemoteBaseline(hash: String, remote: SyncBundle) {
        if (hash.isNotEmpty()) store.preference.davLastRemoteHash = hash
        if (remote.from.isNotBlank()) store.preference.davLastRemoteFrom = remote.from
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
        if (_ui.value.pending != null) return
        if (_ui.value.configured) uploadNow(force = false)
    }

    /**
     * 防抖自动上传：改主题、排序、提醒或电费/澡堂变动时调用，避免连点几下触发多次冲突上传。
     */
    fun scheduleAutoUpload(delayMs: Long = AUTO_UPLOAD_DEBOUNCE_MS) {
        if (!store.preference.davAutoUpload || !_ui.value.configured) return
        if (_ui.value.pending != null) return
        autoUploadJob?.cancel()
        autoUploadJob = scope.launch {
            delay(delayMs)
            if (!store.preference.davAutoUpload || !_ui.value.configured) return@launch
            if (_ui.value.pending != null) return@launch
            uploadNow(force = false)
        }
    }

    fun upload() = uploadNow(force = false)

    /**
     * 用户已经看过三选、选择「用本机覆盖云端」之后的上传。
     *
     * 与 [upload] 唯一的区别是跳过哈希比对：这时候云端「被改过」正是用户刚确认过的事实，
     * 再拦一次只会让按钮点了没反应。
     */
    fun useLocal() {
        // 先收掉弹层：对话框按钮是「先 onClick、再 onDismissRequest」，
        // 不在这里清掉的话随后的取消会把「正在上传」改写成「已取消，两边都没动」。
        if (_ui.value.pending != null) {
            _ui.update { it.copy(pending = null, mergeFromRemote = null) }
        }
        uploadNow(force = true)
    }

    private fun uploadNow(force: Boolean) = launch("正在上传…") { uploadBody(force) }

    /**
     * 上传的实体。抽出来是为了让 [onConfigDone] 在「云端空着」时直接复用，
     * 而不是在 `launch` 里再调一次 [uploadNow] —— 那会被 `launch` 开头的
     * `if (busy) return` 挡掉，表现就是「配好网盘什么都没发生」。
     */
    private suspend fun uploadBody(force: Boolean): Outcome {
        val config = config()
        config.problem()?.let { return fail(it) }
        val scope = _ui.value.scope
        if (scope.isEmpty()) return fail("同步内容一个都没勾选，先选要上传什么")

        // 上传前先看一眼云端：上次同步之后别处改过就先停下来问用户
        val remoteFile = withContext(Dispatchers.IO) {
            runCatching { WebDavClient(config).download() }.getOrNull()
        }
        val remoteHash = SyncFingerprint.of(remoteFile?.body.orEmpty())
        val remoteBundle = remoteFile?.body?.let { SyncBundle.decode(it) }
        val lastHash = store.preference.davLastRemoteHash
        // 本机真实数据（不是打包结果）：下面所有「一致 / 要不要导入」的判断都基于它
        var localExams = withContext(Dispatchers.IO) { store.readManualExams() }
        val localPrefs = withContext(Dispatchers.IO) { store.preference.exportPrefs() }
        /*
         * 云端有手动考试、本机一场都没有：**直接取回，不问**。
         *
         * 这是同步规则里「白捡」那一条的落地。规则早就写在 [SyncMerge.plan] 的注释里
         * （本机空着谈不上覆盖），但代码从来没真的写过盘 —— 只有 [buildLocalBundle] 的
         * 兜底把云端那几场抄进包里原样传回去。结果是提示「已上传 · 4 场手动考试」，
         * 本机却还是 0 场，用户看到「云端有 4 场、本地没有、却说一致」。
         *
         * 直接写入是安全的：本机没有可以丢的东西，两边也不可能「各有各的」。
         */
        val adopted = if (SyncItem.EXAMS in scope && localExams.isEmpty()) {
            val remoteExams = remoteBundle?.manualExams.orEmpty()
            if (remoteExams.isNotEmpty() && withContext(Dispatchers.IO) {
                    store.writeManualExams(remoteExams.map { it.copy(manual = true) })
                }
            ) {
                AuthLog.record("Dav", "upload 本机无考试，先取回云端 ${remoteExams.size} 场")
                localExams = withContext(Dispatchers.IO) { store.readManualExams() }
                remoteExams.size
            } else {
                0
            }
        } else {
            0
        }

        val conflict = !force && (
            SyncFingerprint.conflicts(lastHash, remoteHash) ||
                SyncFingerprint.firstSyncNeedsConfirm(
                    lastHash,
                    remotePrefAt = remoteBundle?.prefAt ?: 0L,
                    localPrefAt = store.preference.prefAt,
                )
            )

        val bundle = withContext(Dispatchers.IO) { buildLocalBundle(config, scope, knownRemote = remoteBundle) }
        if (!bundle.hasData && bundle.prefs.isEmpty) {
            return fail("勾选项里本机都没有数据，先刷新一次教务")
        }
        if (conflict) {
            val remote = remoteBundle ?: return fail("云端文件不是洛理Lite的同步包")
            /*
             * 比的是**本机真实数据**，不是 [bundle]。
             *
             * [buildLocalBundle] 有一条「本机没有考试就把云端那份抄进来」的兜底（防止空包
             * 冲掉云端）。拿它去跟云端比，本机 0 场、云端 4 场时会得出「完全一致」，
             * 于是既不导入也不上传，还提示「云端与本机一致」—— 用户看到的就是
             * 「云端有 4 场，本地没有，却说一致」。这个判断必须用本机那份原始列表。
             */
            // 哈希变了只说明**文件**变了（打包时间、设备名都算），不代表数据变了。
            // 逐项比过：考试是同一批、设置逐字段相同，就没有「用哪一份」这回事，
            // 记下新基线即可 —— 否则每次同步都会因为时间戳变化弹一次冲突框。
            if (SyncMerge.sameContent(localExams, localPrefs, remote, scope)) {
                withContext(Dispatchers.IO) { rememberRemoteBaseline(remoteHash, remote) }
                return ok {
                    it.copy(
                        tested = true,
                        pending = null,
                        message = "云端与本机一致，已更新同步基线",
                        messageOk = true,
                    )
                }
            }
            val plan = withContext(Dispatchers.IO) {
                SyncMerge.plan(
                    remote = remote,
                    localPrefAt = store.preference.prefAt,
                    localExams = localExams,
                    localPrefs = localPrefs,
                    remoteHash = remoteHash,
                    scope = scope,
                )
            }
            return ok {
                it.copy(
                    tested = true,
                    pending = SyncChoice(plan, SyncChoice.Reason.Conflict),
                    message = "云端那份变了，先选用哪一份",
                    messageOk = false,
                )
            }
        }

        AuthLog.record(
            "Dav",
            "upload exams=${bundle.manualExams.size} prefs=${!bundle.prefs.isEmpty} auto=${!force}",
        )
        withContext(Dispatchers.IO) { WebDavClient(config).upload(SyncBundle.encode(bundle)) }
        val at = System.currentTimeMillis()
        withContext(Dispatchers.IO) {
            store.preference.davLastSyncAt = at
            store.preference.davLastRemoteHash = SyncFingerprint.of(SyncBundle.encode(bundle))
            store.preference.davLastRemoteFrom = bundle.from
        }
        /*
         * 自动上传必须给一句提示。
         *
         * 它是**默认开着**的，会在用户看不见的地方改写云端：新建一场考试、改个主题，
         * 云端就变了，界面上却什么都不发生。用户对「云端到底有没有我的数据」因此
         * 无法建立任何信任 —— 真机上撞到过：新建考试后云端已被改，用户以为没同步。
         *
         * 手动上传不弹（用户自己点的，设置页已经有结果行）。
         */
        if (!force) {
            events.emit(AppEvent.SyncToast("已自动同步到网盘 · ${summary(bundle, scope)}"))
        }
        return ok {
            it.copy(
                tested = true,
                lastAt = at,
                pending = null,
                // 刚把云端的考试取回来时说清这件事：否则用户只看到「已上传」，不知道本机多了几场
                message = when {
                    adopted > 0 -> "已取回云端 $adopted 场手动考试 · ${summary(bundle, scope)}"
                    !force -> "已自动上传 · ${summary(bundle, scope)}"
                    else -> "已上传 · ${summary(bundle, scope)}"
                },
                messageOk = true,
            )
        }
    }
    /**
     * 按当前勾选项把本机数据打成一个同步包（上传用，不联网，除了要读云端那一条）。
     *
     * **没勾选的项必须原样带过去，不能写空**：上传是整包覆盖，`exams = emptyList()`
     * 就等于「云端那些考试全删了」。取消勾选「手动考试」再改个主题，云端考试会当场清空
     * —— 这是整包上传最容易犯的错，比「本机空着覆盖非空」还隐蔽。
     *
     * [knownRemote] 是刚读到的那份云端包，传进来就不用为了「沿用云端」再下一次。
     */
    private suspend fun buildLocalBundle(
        config: DavConfig,
        scope: Set<SyncItem>,
        knownRemote: SyncBundle? = null,
    ): SyncBundle {
        val remote = if (SyncItem.EXAMS !in scope || SyncItem.PREFS !in scope) {
            knownRemote ?: runCatching {
                WebDavClient(config).download()?.body?.let { SyncBundle.decode(it) }
            }.getOrNull()
        } else {
            knownRemote
        }

        val localExams = if (SyncItem.EXAMS in scope) store.readManualExams() else emptyList()
        val exams = when {
            // 没勾：原样沿用云端，绝不写空
            SyncItem.EXAMS !in scope -> {
                val kept = remote?.manualExams.orEmpty()
                if (kept.isNotEmpty()) AuthLog.record("Dav", "upload 未勾考试，沿用云端 ${kept.size} 场")
                kept
            }
            /*
             * 勾了但本机一场都没有：也不要把空列表写进云端。
             *
             * 新装机/重装后一启动就会自动上传，早先这一下用 `exams=0` 的整包覆盖云端，
             * 另一台设备录入的专业课考试当场被冲掉（真机上就是这么丢的）。
             * 这时候把云端那份考试带回来一起上传，等于「空不覆盖非空」。
             * 代价是「把考试全删光」不会同步到云端 —— 比丢数据可接受。
             */
            localExams.isEmpty() -> {
                val kept = remote?.manualExams?.map { it.copy(manual = true) }.orEmpty()
                if (kept.isNotEmpty()) AuthLog.record("Dav", "upload 本机无考试，沿用云端 ${kept.size} 场")
                kept
            }
            else -> localExams
        }

        return SyncBundle(
            at = System.currentTimeMillis(),
            from = Build.MODEL.orEmpty(),
            prefAt = store.preference.prefAt,
            manualExams = exams,
            // 同理：没勾设置就沿用云端那份，别把整组设置清空
            prefs = if (SyncItem.PREFS in scope) {
                store.preference.exportPrefs()
            } else {
                remote?.prefs ?: SyncPrefs()
            },
        )
    }

    fun download() {
        /*
         * 一个都没勾时直接说清楚，别去比「一致」。
         *
         * 上传那条路早就有这道拦截，取回没有：两个 if 都不进，`sameContent` 恒为 true，
         * 于是点多少次取回都只得到「云端与本机一致」。
         *
         * 放在协程外面是为了**立刻**给出反馈：这条判断纯本地，不该等一个网络任务排队。
         */
        if (_ui.value.scope.isEmpty()) {
            _ui.update {
                it.copy(message = "同步内容一个都没勾选，先选要取回什么", messageOk = false)
            }
            return
        }
        launch("正在下载…") {
            val config = config()
            config.problem()?.let { return@launch fail(it) }
            val file = withContext(Dispatchers.IO) { WebDavClient(config).download() }
                ?: return@launch fail("云端还没有同步文件，先在这台设备上传一次")
            val bundle = SyncBundle.decode(file.body)
                ?: return@launch fail("云端文件不是洛理Lite的同步包")
            AuthLog.record(
                "Dav",
                "download exams=${bundle.manualExams.size} prefs=${!bundle.prefs.isEmpty}",
            )
            val remoteHash = SyncFingerprint.of(file.body)
            /*
             * 「本机一场都没有、云端有」必须弹框，不能判成一致。
             *
             * [isSameContent] 按**勾选项**比较：没勾「手动考试」时考试根本不参与，
             * 只要设置相同就返回「一致」。于是云端 4 场、本机 0 场，界面上却说
             * 「不需要导入」，那 4 场永远进不来（真机上撞到过）。
             * 这种情况必须越过勾选判断，让用户看到并选择。
             */
            val localExamsNow = withContext(Dispatchers.IO) { store.readManualExams() }
            val missingExams = localExamsNow.isEmpty() && bundle.manualExams.isNotEmpty()
            if (!missingExams && isSameContent(bundle)) {
                val skipped = skippedHint(bundle)
                return@launch ok {
                    rememberRemoteBaseline(remoteHash, bundle)
                    it.copy(
                        tested = true,
                        message = skipped?.let { "云端与本机一致；$it" }
                            ?: "云端与本机一致，不需要导入",
                        messageOk = true,
                    )
                }
            }
            val plan = withContext(Dispatchers.IO) {
                SyncMerge.plan(
                    remote = bundle,
                    localPrefAt = store.preference.prefAt,
                    localExams = store.readManualExams(),
                    localPrefs = store.preference.exportPrefs(),
                    remoteHash = remoteHash,
                    scope = _ui.value.scope,
                )
            }
            ok {
                it.copy(
                    tested = true,
                    pending = SyncChoice(plan, SyncChoice.Reason.Download),
                    // 点名要导入什么，别只说「有数据」：用户下一步要判断「值不值得覆盖本机」
                    message = when {
                        missingExams && SyncItem.EXAMS !in _ui.value.scope ->
                            // 没勾手动考试时下载进来也不会写，必须先说清楚
                            "云端有 ${plan.remoteExamCount} 场考试，但「同步内容」里没勾选"
                        plan.remoteExamCount > 0 && plan.localExamCount == 0 ->
                            "云端有 ${plan.remoteExamCount} 场手动考试，本机还没有"
                        else -> "云端有可导入的数据，确认后生效"
                    },
                    messageOk = !(missingExams && SyncItem.EXAMS !in _ui.value.scope),
                )
            }
        }
    }
    /* ---------------- 导入 ---------------- */

    /**
     * 把一份包按当前勾选项写进磁盘。
     *
     * 只处理两项：手动考试（**并集**，不覆盖本机已有的）与偏好。
     *
     * 返回写盘结果，而不是 `Unit`：这个仓库最常见的坏法是「静默失效」——
     * 写盘失败只记一行日志，界面照样说「已导入」，用户看到的就是
     * 「点了取回但考试没回来」（真机上撞到过）。调用方必须能把失败说出来。
     */
    private fun writeIncoming(bundle: SyncBundle, scope: Set<SyncItem>): ImportResult {
        var examCount = 0
        var examFailed = false
        var overlapCount = 0
        var duplicateCount = 0
        /*
         * 云端这一份本来就只装手动考试，导入时不再看 `manual` 标记：
         * 早先按 `filter { it.manual }` 过滤，旧包一旦缺这个字段（反序列化成 false）
         * 整批考试就被静默丢掉 —— 提示写着「N 场手动考试」，页面上却一场都没有。
         *
         * 用并集而不是覆盖：两台设备各敲的考试都该留下。
         */
        if (SyncItem.EXAMS in scope) {
            val before = store.readManualExams()
            val overwritten = SyncMerge.conflictingDuplicates(before, bundle.manualExams).size
            val merged = SyncMerge.unionExams(before, bundle.manualExams)
            examFailed = !store.writeManualExams(merged)
            // 写后读一次：磁盘满了、目录只读这类失败 writeText 不一定抛，只有读回来才知道
            val after = if (examFailed) before.size else store.readManualExams().size
            examCount = after
            /*
             * 并集可能造出新的时间重叠：两台设备各自录了一条，合起来撞在一起，
             * 而用户并没有逐条确认过合并结果。所以导入后再查一次，有重叠就说出来。
             */
            if (!examFailed) {
                overlapCount = ManualExam.overlapsIn(store.readManualExams()).size
            }
            AuthLog.record(
                "Dav",
                "import exams before=${before.size} merged=${merged.size} after=$after " +
                    "overlaps=$overlapCount overwritten=$overwritten ok=${!examFailed}",
            )
            // 同 id 被本机版本盖掉的场次也要让用户知道，否则另一台设备的修改等于凭空消失
            duplicateCount = overwritten
        }
        if (SyncItem.PREFS in scope) store.preference.importPrefs(bundle.prefs)
        return ImportResult(
            examsInScope = SyncItem.EXAMS in scope,
            examCount = examCount,
            examFailed = examFailed,
            overlapCount = overlapCount,
            duplicateCount = duplicateCount,
        )
    }

    /**
     * 一次导入到底写进去了什么。
     *
     * 存在的理由：用户点完「用云端覆盖本机」，界面必须能回答「那几场考试去哪了」。
     * 只说「已导入」而不说条数，写盘失败和没勾选看起来一模一样。
     */
    private data class ImportResult(
        /** 「同步内容」里勾了手动考试。没勾时考试那部分本来就不该动。 */
        val examsInScope: Boolean,
        /** 写完之后本机一共有几场。 */
        val examCount: Int,
        val examFailed: Boolean,
        /** 导入后时间重叠的场数。并集可能把两台设备的记录拼成冲突，必须让用户知道。 */
        val overlapCount: Int = 0,
        /** 同 id 但内容不同、最终保留本机版本的场数。 */
        val duplicateCount: Int = 0,
    ) {
        /** 把结果拼成一句能让人判断的话；[remoteCount] 是云端带了几场。 */
        fun describe(remoteCount: Int): String {
            val head = when {
                examFailed -> "手动考试写入失败，请检查存储空间后重试"
                !examsInScope && remoteCount > 0 ->
                    "「同步内容」里没勾选手动考试，所以 ${remoteCount} 场没有导入"
                remoteCount > 0 -> "本机现有 $examCount 场手动考试"
                else -> "没有手动考试"
            }
            val notes = buildList {
                if (duplicateCount > 0) add("$duplicateCount 场与云端同 id，已保留本机版本")
                if (overlapCount > 0) add("其中 $overlapCount 场时间重叠")
            }
            return if (notes.isEmpty()) head else "$head（${notes.joinToString("；")}）"
        }

        val ok: Boolean get() = !examFailed
    }

    fun confirmImport() {
        val choice = _ui.value.pending ?: return
        val plan = choice.plan
        val bundle = plan.bundle
        // 只写用户勾选的内容：没勾的那几项连碰都不碰
        val scope = _ui.value.scope

        val result = writeIncoming(bundle, scope)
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

        // 先让外壳重读，再收尾本块状态：重读会顺带把 pending 之后要用的偏好换掉
        onImported()
        _ui.update {
            it.copy(
                pending = null,
                busy = false,
                busyLabel = "",
                lastAt = at,
                // 说清写进去了几场：只说「已导入」的话，写盘失败和没勾选看起来一模一样
                message = "已导入 · ${result.describe(bundle.manualExams.size)}",
                messageOk = result.ok,
            )
        }
    }

    /**
     * 取消这次选择。
     *
     * **必须幂等**：`MochiConfirmationDialog` 点任何按钮都是「先 onClick、再 onDismissRequest」，
     * 所以用户点「导入」之后这个函数还会被调一次。不设防的话它会把刚写好的
     * 「已导入 · …」改写成「已取消，本机数据未改动」—— 数据进去了，界面却说没导
     * （真机上撞到过，见 `docs/DEFECTS.md` D15）。
     */
    fun cancelPending() {
        // 合并框已经打开时，弹层自己的 dismiss 也会走到这里：
        // 那一下不能把用户刚打开的合并框一起关掉。
        if (_ui.value.mergeFromRemote != null) return
        if (_ui.value.pending == null) return
        _ui.update {
            it.copy(
                pending = null,
                message = "已取消，本机与云端都未改动",
                messageOk = true,
            )
        }
    }

    /* ---------------- 三选：本机 / 云端 / 合并 ---------------- */

    /**
     * 用云端覆盖本机：按勾选项落盘，并把云端哈希记成新的比对基线。
     *
     * 三条路（下载、上传被拦、刚配好网盘）都走这里 —— 它们的区别只在来由，
     * 落盘与记基线的规则完全一样。**必须幂等**：对话框按钮是「先 onClick、再 onDismissRequest」。
     */
    fun useRemote() {
        val plan = _ui.value.pending?.plan ?: return
        val remote = plan.bundle
        val scope = _ui.value.scope
        val result = writeIncoming(remote, scope)
        val at = System.currentTimeMillis()
        store.preference.davLastSyncAt = at
        if (plan.remoteHash.isNotEmpty()) store.preference.davLastRemoteHash = plan.remoteHash
        if (remote.from.isNotBlank()) store.preference.davLastRemoteFrom = remote.from
        onImported()
        _ui.update {
            it.copy(
                pending = null,
                mergeFromRemote = null,
                busy = false,
                busyLabel = "",
                lastAt = at,
                message = "已用云端覆盖本机 · ${result.describe(remote.manualExams.size)}",
                messageOk = result.ok,
            )
        }
    }

    /** 选「合并」：按新旧算一份默认方向，打开合并框。 */
    fun openMerge() {
        val plan = _ui.value.pending?.plan ?: return
        val local = scopeForMerge()
        val defaults = SyncMerge.defaultRemoteItems(remote = plan.bundle, localPrefAt = local.prefAt)
        _ui.update { it.copy(mergeFromRemote = defaults) }
    }

    /** 合并框里点「取消」：回到三选，不写盘。 */
    fun closeMerge() {
        if (_ui.value.mergeFromRemote == null) return
        _ui.update { it.copy(mergeFromRemote = null) }
    }

    /**
     * 合并框里选完设置：拼一份新包，先落本机再上传云端。
     *
     * 上传用 [uploadNow] 的 force 版本：云端「被改过」是用户刚在三选里看过的前提，
     * 再拦一次只会让按钮点了没反应。
     */
    fun applyMerge(fromRemotePrefs: Boolean) {
        val remote = _ui.value.pending?.plan?.bundle ?: return
        val local = scopeForMerge()
        val merged = SyncMerge.merge(
            local = local,
            remote = remote,
            fromRemote = if (fromRemotePrefs) setOf(SyncItem.PREFS) else emptySet(),
        )
        val scope = _ui.value.scope
        val result = writeIncoming(merged, scope)
        val at = System.currentTimeMillis()
        store.preference.davLastSyncAt = at
        onImported()
        _ui.update {
            it.copy(
                pending = null,
                mergeFromRemote = null,
                lastAt = at,
                message = if (result.ok) {
                    "已合并 · ${result.describe(merged.manualExams.size)}，正在上传…"
                } else {
                    "合并写入失败 · ${result.describe(merged.manualExams.size)}"
                },
                messageOk = result.ok,
            )
        }
        if (result.ok) uploadNow(force = true)
    }

    /** 合并用的「本机这一份」：按当前勾选项打包，不联网。 */
    private fun scopeForMerge(): SyncBundle {
        val scope = _ui.value.scope
        return SyncBundle(
            at = System.currentTimeMillis(),
            from = Build.MODEL.orEmpty(),
            prefAt = store.preference.prefAt,
            manualExams = if (SyncItem.EXAMS in scope) store.readManualExams() else emptyList(),
            prefs = if (SyncItem.PREFS in scope) store.preference.exportPrefs() else SyncPrefs(),
        )
    }

    /* ---------------- 测试辅助 ---------------- */

    /** 造一个「云端那份读到了、等用户选方向」的现场，与真实流程挂同一个状态。 */
    fun setPendingForTest(
        value: SyncBundle?,
        reason: SyncChoice.Reason = SyncChoice.Reason.Conflict,
        remoteHash: String = "",
    ) {
        if (value == null) {
            _ui.update { it.copy(pending = null) }
            return
        }
        val plan = SyncMerge.plan(
            remote = value,
            localPrefAt = store.preference.prefAt,
            localExams = store.readManualExams(),
            localPrefs = store.preference.exportPrefs(),
            remoteHash = remoteHash,
            scope = _ui.value.scope,
        )
        _ui.update { it.copy(pending = SyncChoice(plan, reason)) }
    }

    private fun statsOf(bundle: SyncBundle): List<RemoteStat> {
        fun count(value: Int, unit: String): String = if (value > 0) "$value $unit" else "无"
        return listOf(
            RemoteStat("手动考试", count(bundle.manualExams.size, "场")),
            RemoteStat("外观与设置", if (bundle.prefs.isEmpty) "无" else "有"),
        )
    }

    private fun touchPrefs() {
        store.preference.prefAt = System.currentTimeMillis()
    }

    private fun summary(bundle: SyncBundle, scope: Set<SyncItem> = SyncScope.ALL): String {
        val bits = buildList {
            if (SyncItem.EXAMS in scope && bundle.manualExams.isNotEmpty()) {
                add("${bundle.manualExams.size} 场手动考试")
            }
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
                        scope = SyncScope.parse(store.preference.davSyncScope),
            lastAt = store.preference.davLastSyncAt,
        )
    }
}
