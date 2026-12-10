package com.luolit.app.data.dav

import android.os.Build
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.sync.DavConfig
import com.luolit.app.core.data.sync.ExamSync
import com.luolit.app.core.data.sync.PrefSync
import com.luolit.app.core.data.sync.SyncChannel
import com.luolit.app.core.data.sync.SyncCodec
import com.luolit.app.core.data.sync.SyncMerge
import com.luolit.app.core.data.sync.SyncPrefs
import com.luolit.app.core.data.sync.TimetableSync
import com.luolit.app.core.data.sync.WebDav
import com.luolit.app.core.data.sync.WebDavClient
import com.luolit.app.data.AppEvent
import com.luolit.app.data.AppEvents
import com.luolit.app.data.Store
import com.luolit.app.model.DavPreset
import com.luolit.app.model.DavUiState
import com.luolit.app.model.RemoteStat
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
 * WebDAV 同步：三类数据分开存、分开判断、分开传。
 *
 * ## 唯一的规则
 *
 * 每次同步，每一类数据只问一件事：**云端那份和我上次同步时比，变了吗？**
 *
 * | 云端 | 动作 | 为什么 |
 * |---|---|---|
 * | 没变 | 用本地覆盖云端 | 云端还是我上次传的样子，本地改了什么（包括删除）就该生效 |
 * | 变了 | 合并 | 别的设备动过，上面可能有本地没有的东西，并集谁都不丢 |
 *
 * 判断依据只有云端，因为「本地改没改」不需要判断：本地改了就传，
 * 而云端没变时传上去正好把本地的删除也带过去。
 *
 * ## 为什么分三个文件
 *
 * 一个文件装三样东西时，云端文件一变就不知道是哪一类变了，只能三样一起判断、
 * 一起弹框 —— 改个主题会重传整份考试，考试合并完还要纠缠设置用哪边。
 *
 * ## 课程表为什么也传
 *
 * 另一台设备不登录教务、只靠网盘就能看到课表。代价是那边的课表停在
 * 「上次同步时的样子」，不会自己刷新。
 */
class DavController(
    private val store: Store,
    private val scope: CoroutineScope,
    private val events: AppEvents = AppEvents(),
) {

    private val _ui = MutableStateFlow(read(store))
    val ui: StateFlow<DavUiState> = _ui.asStateFlow()

    /** 同步写完磁盘：外壳重读快照、偏好、考试。 */
    var onImported: () -> Unit = {}

    /** 自动同步的防抖任务：连续改几项设置合并成一次同步。 */
    private var autoSyncJob: Job? = null

    /** 防抖窗口内累积的待同步通道（多次调用取并集，不能后一次覆盖前一次）。 */
    private val pendingChannels = mutableSetOf<SyncChannel>()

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
            // 失败一律要提示：静默失败时用户只看到「点了没反应」
            if (outcome is Outcome.Fail) {
                events.emit(AppEvent.SyncToast(outcome.message))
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

    /**
     * 拨「自动同步」。
     *
     * 开着时：考试页下拉刷新、保存/删除考试都会自动触发同步。
     * 关掉后：什么都不自动触发，只能手动点「本地覆盖云端」。
     *
     * 这个开关本身要落盘，但**不能触发一次同步**：用户只是关掉它，
     * 立刻传一次会把刚改的开关状态推上去，反而让人以为没生效。
     */
    fun setAutoSync(on: Boolean) {
        store.preference.davAutoUpload = on
        _ui.update { it.copy(autoUpload = on) }
    }

    /* ---------------- 网盘数据统计（纯只读） ---------------- */

    /**
     * 读一遍云端三个文件，列出具体内容。
     *
     * **纯只读**：只 GET、只统计、只显示。不写盘、不上传、不改基线 ——
     * 用户只是想看看云上到底存了什么，点一下不该产生任何副作用。
     */
    fun inspectRemote() = launch("正在读取") {
        val config = config()
        config.problem()?.let { return@launch fail(it) }
        val client = WebDavClient(config)
        val stats = withContext(Dispatchers.IO) {
            buildList {
                val exams = client.download(SyncChannel.Exams.file)?.body
                    ?.let(SyncCodec::decodeExams)
                if (exams == null) {
                    add(RemoteStat("考试", "无"))
                } else if (exams.exams.isEmpty()) {
                    add(RemoteStat("考试", "空"))
                } else {
                    add(RemoteStat("考试", "${exams.exams.size} 场"))
                    // 列出具体内容：只给个数时，用户看不出「我删掉的那几场还在不在」
                    exams.exams.forEach { exam ->
                        add(
                            RemoteStat(
                                label = "　${exam.course}",
                                value = "${exam.date} ${exam.startTime}-${exam.endTime}".trim(),
                            ),
                        )
                    }
                }

                val prefs = client.download(SyncChannel.Prefs.file)?.body
                    ?.let(SyncCodec::decodePrefs)
                add(
                    RemoteStat(
                        "设置",
                        when {
                            prefs == null -> "无"
                            prefs.prefs.isEmpty -> "空"
                            else -> "有"
                        },
                    ),
                )

                val table = client.download(SyncChannel.Timetable.file)?.body
                    ?.let(SyncCodec::decodeTimetable)
                add(
                    RemoteStat(
                        "课程表",
                        when {
                            table == null -> "无"
                            table.weeks.isEmpty() -> "空"
                            else -> "${table.weeks.size} 周 · ${table.weeks.sumOf { it.lessons.size }} 节"
                        },
                    ),
                )
            }
        }
        AuthLog.record("Dav", "inspect ${stats.joinToString { "${it.label}=${it.value}" }}")
        ok { it.copy(tested = true, remoteStats = stats) }
    }

    /** 关掉「网盘数据」对话框。 */
    fun dismissRemoteStats() {
        _ui.update { it.copy(remoteStats = null) }
    }

    /* ---------------- 连接测试 ---------------- */

    fun test() = launch("正在连接") {
        val config = config()
        config.problem()?.let { return@launch fail(it) }
        val meta = WebDavClient(config).probe()
        // 连接通了就把 `_ui` 的账号信息补上：`_ui` 是构造时读的快照，
        // 用户刚填的账号密码只在偏好里，不同步过来的话设置页会一直显示「未配置」。
        val saved = store.preference
        _ui.update {
            it.copy(
                user = saved.davUser,
                hasPassword = saved.davHasPassword,
                server = saved.davServer,
                directory = saved.davDirectory,
            )
        }
        // 连接成功 = 配置真的能用了：立刻同步一次。
        // 不然用户看到「连接成功」却什么都没发生，还得自己去课表页下拉。
        autoSync(SyncChannel.entries.toSet())
        ok {
            it.copy(
                tested = true,
                message = if (meta.exists) "连接成功，云端已有数据" else "连接成功，云端暂无数据",
                messageOk = true,
            )
        }
    }

    /* ---------------- 自动同步 ---------------- */

    /**
     * 自动同步：只处理**真正变了的那几路**。
     *
     * 为什么必须带 [channels]：以前三个通道永远一起跑，于是「教务刷新完改的是课表」
     * 也会顺手把考试重传一遍、弹一句「考试已覆盖云端」—— 用户切到考试页正好撞上，
     * 看起来就是「切个页面就同步」。
     *
     * 每个调用点只传它自己改动的那一路：
     *  - 改主题 / 提醒 / 页面排布 → [SyncChannel.Prefs]
     *  - 增删改考试 → [SyncChannel.Exams]
     *  - 考试页下拉 → 考试 + 课表（下拉时教务也会重拉）
     *
     * 防抖窗口内多次调用会**累加**：先改主题再改考试，两路都会同步，
     * 不能因为后一次覆盖了前一次就漏掉设置。
     *
     * 关掉开关、配置不全、上一次还没跑完时静默跳过。
     */
    fun autoSync(channels: Set<SyncChannel>) {
        if (!store.preference.davAutoUpload) return
        /*
         * 配置是否齐全**直接看偏好**，不看 `_ui`。
         *
         * `_ui` 是 `DavController` 构造时读一次的快照；用户在设置页或引导页填完
         * 账号密码后，那两份值只写进了偏好，`_ui.user` / `_ui.hasPassword` 可能还是空的。
         * 于是 `configured` 为 false，`autoSync` 每次都在这里静默 return ——
         * 表现就是「配好了网盘，课表页下拉多少次都不动」，而日志里连一条同步记录都没有。
         */
        val prefs = store.preference
        val configured = prefs.davServer.isNotBlank() &&
            prefs.davUser.isNotBlank() &&
            prefs.davHasPassword
        if (!configured) return
        if (_ui.value.busy) return
        /*
         * 设置弹层挂着时**只挡住设置那一路**，考试与课表照常同步。
         *
         * 以前这里是无条件 `return`：用户把设置弹层放在那儿没选，接着去改了考试，
         * 那场考试就永远传不上去 —— 而他完全看不出是弹层害的。
         */
        val allowed = if (_ui.value.pendingPrefs != null) {
            channels - SyncChannel.Prefs
        } else {
            channels
        }
        if (allowed.isEmpty()) return
        pendingChannels += allowed
        autoSyncJob?.cancel()
        autoSyncJob = scope.launch {
            delay(AUTO_SYNC_DEBOUNCE_MS)
            val again = store.preference
            val stillReady = again.davServer.isNotBlank() &&
                again.davUser.isNotBlank() &&
                again.davHasPassword
            if (!again.davAutoUpload || !stillReady) return@launch
            if (_ui.value.busy) return@launch
            val batch = pendingChannels.toSet()
            pendingChannels.clear()
            if (batch.isEmpty()) return@launch
            syncNow(channels = batch)
        }
    }

    /**
     * 手动「上传本机」：**先弹确认，不直接执行**。
     *
     * 上传会打一条一次性覆盖指令，别的设备下次刷新时本机数据会被云端整份替换，
     * 可能导致那边新加的东西丢失。这种不可撤销的动作不能点一下就发生。
     */
    fun overwriteCloud() {
        if (_ui.value.busy) return
        _ui.update { it.copy(pendingOverwrite = true) }
    }

    /** 关掉「上传本机」确认层，什么都不做（点外面 / 返回键）。 */
    fun cancelOverwrite() {
        if (!_ui.value.pendingOverwrite) return
        _ui.update { it.copy(pendingOverwrite = false) }
    }

    /** 确认层里拖完滑块：真的开始上传。 */
    fun confirmOverwrite() {
        if (!_ui.value.pendingOverwrite) return
        _ui.update { it.copy(pendingOverwrite = false) }
        launch("正在上传") {
            val config = config()
            config.problem()?.let { return@launch fail(it) }
            val client = WebDavClient(config)
            withContext(Dispatchers.IO) { pushAll(client) }
            val at = System.currentTimeMillis()
            store.preference.davLastSyncAt = at
            events.emit(AppEvent.SyncToast("已上传"))
            ok {
                it.copy(
                    tested = true,
                    lastAt = at,
                    message = "已上传，其他设备下次刷新将按本机覆盖",
                    messageOk = true,
                )
            }
        }
    }

    /**
     * 同步的实体：只处理 [channels] 里那几路，各自判断、各自处理。
     *
     * 成功与失败都要提示：失败由 [launch] 统一发 toast，成功在这里发。
     * 提示内容只包含**真的发生了变化**的那几路（见 `syncChannels` 的 notes）。
     */
    private fun syncNow(
        channels: Set<SyncChannel> = SyncChannel.entries.toSet(),
    ) {
        if (_ui.value.busy) return
        _ui.update { it.copy(busy = true, busyLabel = "正在同步", message = null) }
        scope.launch {
            val outcome = try {
                val config = config()
                config.problem()?.let { throw ApiException(false, it) }
                val client = WebDavClient(config)
                val notes = withContext(Dispatchers.IO) { syncChannels(client, channels) }
                val at = System.currentTimeMillis()
                store.preference.davLastSyncAt = at
                // 设置那条如果有冲突，界面会弹二选一，这里先把考试与课表的结果说出来
                val text = notes.filter { it.isNotBlank() }.joinToString("；")
                if (text.isNotBlank()) events.emit(AppEvent.SyncToast(text))
                ok {
                    it.copy(
                        tested = true,
                        lastAt = at,
                        message = text.ifBlank { "云端与本机一致" },
                        messageOk = true,
                    )
                }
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
            if (outcome is Outcome.Fail) {
                events.emit(AppEvent.SyncToast(outcome.message))
            }
        }
    }

    /**
     * 逐路处理 [channels] 里的通道，返回给人看的说明。
     *
     * 每一路都是同一套：
     *  1. 读云端 + 算内容哈希
     *  2. 和基线比：一致 → 本地覆盖云端；不一致或没基线 → 按类型处理
     *  3. **内容真的变了才上传**（[contentChanged]）
     *  4. 写基线
     *
     * 第 3 步是「切个页面就弹同步提示」的直接解药：以前不管内容变没变都 PUT 一遍、
     * 都往提示队列里塞一句话，于是用户什么也没改也会被告知「已覆盖云端」。
     */
    private suspend fun syncChannels(
        client: WebDavClient,
        channels: Set<SyncChannel>,
    ): List<String> {
        val notes = mutableListOf<String>()
        // 课表被云端覆盖过：写完盘要让界面重读快照，否则课表页还显示旧的
        var timetableImported = false
        // 云端带回了考试：写完盘要让 `ExamController` 重读，否则考试页还是旧的
        var examsImported = false

        // ---- 手动考试：云端没变就覆盖，变了就并集 ----
        if (SyncChannel.Exams in channels) run {
            val remote = runCatching { client.download(SyncChannel.Exams.file)?.body }
                .getOrNull()
                ?.let(SyncCodec::decodeExams)
            val localExams = store.readManualExams()
            val baseline = store.preference.davExamsHash
            val remoteHash = remote?.let(SyncCodec::hashExams) ?: ""
            // 没基线 = 首次同步，一律按「云端有别的设备的东西」处理，走合并
            val unchanged = baseline.isNotEmpty() && remoteHash == baseline

            /*
             * 云端带着一次性覆盖指令：**只有接收方执行**。
             *
             * 上传方点「上传本机」后，云端就是它自己那份，指令也在里面。它若也执行，
             * 等于白盖一遍、还顺手把指令清掉 —— 另一台设备永远收不到。
             * 所以先比对「这条指令是不是我发起的」：是本机发起就原样保留，交给接收方清。
             *
             * 保留而不是提前清，是因为**清得太早等于没发**：上传方一同步就抹掉标记，
             * 另一台设备下次醒来时看到的是普通数据，按并集又把删掉的并回来。
             */
            val cover = remote?.coverNext.orEmpty()
            val coverMine = cover.isNotEmpty() && store.preference.davExamsCoverDone == cover
            if (remote != null && cover.isNotEmpty() && !coverMine) {
                // 接收方：云端整份盖到本机，删除才会真的传播过来
                store.writeManualExams(remote.exams)
                examsImported = true
                store.preference.davExamsCoverDone = cover
                // 清掉指令再传回去：一次性，别的设备之后看到的就是普通数据
                val cleared = remote.copy(coverNext = "")
                client.upload(SyncChannel.Exams.file, SyncCodec.encodeExams(cleared))
                store.preference.davExamsHash = SyncCodec.hashExams(cleared)
                notes += "考试已按云端覆盖"
                AuthLog.record(
                    "Dav",
                    "cover exams applied remote=${remote.exams.size} cover=$cover",
                )
                return@run
            }

            val toUpload: ExamSync
            var localChanged = false
            if (remote == null || unchanged) {
                // 云端没有 / 云端没变：本地覆盖云端（本地的删除会生效）
                toUpload = ExamSync(
                    at = System.currentTimeMillis(),
                    from = Build.MODEL.orEmpty(),
                    exams = localExams,
                )
                localChanged = remote == null || SyncCodec.hashExams(toUpload) != remoteHash
                if (localChanged) {
                    notes += if (remote == null) {
                        "考试已上传"
                    } else {
                        "考试已同步"
                    }
                }
            } else {
                // 云端被改过：并集，谁都不丢
                val merged = SyncMerge.unionExams(localExams, remote.exams)
                val added = merged.size - localExams.size
                if (added > 0) {
                    store.writeManualExams(merged)
                    /*
                     * 本机一场都没有时别说「合并」—— 那是一次纯粹的下载。
                     * 新设备第一次同步的提示如果是「考试已合并（新增 4 场）」，
                     * 用户会以为自己本来就有考试、被并进了别的东西。
                     */
                    notes += if (localExams.isEmpty()) {
                        "考试已下载"
                    } else {
                        "考试已合并（新增 $added 场）"
                    }
                    // 写盘之后 `ExamController` 的内存列表还是旧的：不重读的话，
                    // 提示说「新增 3 场」，考试页却一场都没多。
                    examsImported = true
                } else {
                    notes += "考试已同步"
                }
                toUpload = ExamSync(
                    at = System.currentTimeMillis(),
                    from = Build.MODEL.orEmpty(),
                    exams = merged,
                )
                localChanged = true
            }
            if (localChanged) {
                client.upload(SyncChannel.Exams.file, SyncCodec.encodeExams(toUpload))
            }
            store.preference.davExamsHash = SyncCodec.hashExams(toUpload)
            AuthLog.record(
                "Dav",
                "sync exams local=${localExams.size} remote=${remote?.exams?.size ?: -1} " +
                    "upload=${if (localChanged) toUpload.exams.size else 0} unchanged=$unchanged",
            )
        }

        // ---- 课程表：本机没有就取回，有就按同一套规则 ----
        if (SyncChannel.Timetable in channels) run {
            val remote = runCatching { client.download(SyncChannel.Timetable.file)?.body }
                .getOrNull()
                ?.let(SyncCodec::decodeTimetable)
            val snapshot = store.readSnapshot()
            val baseline = store.preference.davTimetableHash
            val remoteHash = remote?.let(SyncCodec::hashTimetable) ?: ""
            val unchanged = baseline.isNotEmpty() && remoteHash == baseline
            val localId = snapshot?.user?.id.orEmpty()
            val remoteId = remote?.user?.id.orEmpty()
            if (localId.isNotBlank() && remoteId.isNotBlank() && !localId.equals(remoteId, ignoreCase = true)) {
                notes += "云端课表属于另一个教务账号，已跳过课表同步"
                return@run
            }

            /*
             * 一次性覆盖指令：只认别处写的。
             *
             * 课表本来就有「云端为准」这条规则，但那只在**云端内容变了**时才生效。
             * 点「上传本机」时内容往往没变（只是用户想强制同步一次），指令就落不到
             * 接收方眼里 —— 它按「云端没变」走本地覆盖，反而把云端那份顶回去。
             */
            val cover = remote?.coverNext.orEmpty()
            if (remote != null && cover.isNotEmpty()) {
                if (store.preference.davTimetableCoverDone == cover) {
                    val cleared = remote.copy(coverNext = "")
                    client.upload(SyncChannel.Timetable.file, SyncCodec.encodeTimetable(cleared))
                    store.preference.davTimetableHash = SyncCodec.hashTimetable(cleared)
                    AuthLog.record("Dav", "cover timetable cleared own cover=$cover")
                    return@run
                }
                if (remote.hasLessons) {
                    store.writeSyncedTimetable(remote)
                    timetableImported = true
                    store.preference.davTimetableCoverDone = cover
                    val cleared = remote.copy(coverNext = "")
                    client.upload(SyncChannel.Timetable.file, SyncCodec.encodeTimetable(cleared))
                    store.preference.davTimetableHash = SyncCodec.hashTimetable(cleared)
                    notes += "课程表已按云端覆盖"
                    AuthLog.record(
                        "Dav",
                        "cover timetable applied remote=${remote.weeks.size} cover=$cover",
                    )
                }
                // 云端课表是空的就别拿它覆盖本机 —— 那会把这边完整的课表抹掉
                return@run
            }

            val local = snapshot?.let {
                TimetableSync(
                    at = System.currentTimeMillis(),
                    from = Build.MODEL.orEmpty(),
                    term = it.data.term,
                    currentWeek = it.data.currentWeek,
                    today = it.data.today,
                    span = it.data.span,
                    weeks = it.data.weeks,
                    user = it.user,
                )
            }

            when {
                // 本机没有课表（没登录过教务，只靠网盘）：云端有就取回来
                local == null || !local.hasLessons -> {
                    if (remote != null && remote.hasLessons) {
                        store.writeSyncedTimetable(remote)
                        store.preference.davTimetableHash = SyncCodec.hashTimetable(remote)
                        notes += "课程表已下载"
                        // **必须通知界面重读快照**：写盘之后内存里那份还是空的，
                        // 不重读的话用户看到的就是「提示说下载了，课表页还是空的」。
                        timetableImported = true
                    }
                }
                // 云端没变：本地覆盖云端 —— 只有本地课表真的变了才传
                remote == null || unchanged -> {
                    val localHash = SyncCodec.hashTimetable(local)
                    if (localHash != remoteHash) {
                        client.upload(SyncChannel.Timetable.file, SyncCodec.encodeTimetable(local))
                        notes += "课程表已同步"
                    }
                    store.preference.davTimetableHash = localHash
                }
                // 云端被改过：另一台设备登录教务拉过新课表，以它为准
                else -> {
                    /*
                     * **云端课表是空的就不要拿它覆盖本机。**
                     *
                     * 「云端被改过」不等于「云端有内容」：另一台设备可能刚装好、
                     * 没登录教务，同步时上传了一份空课表。那种情况拿它覆盖本机，
                     * 用户这边完整的课表就没了 —— 而他是无辜的。
                     * 本机有课表时，空云端一律当「没数据」，反过来把本机传上去。
                     */
                    if (!remote.hasLessons) {
                        val localHash = SyncCodec.hashTimetable(local)
                        client.upload(SyncChannel.Timetable.file, SyncCodec.encodeTimetable(local))
                        store.preference.davTimetableHash = localHash
                        notes += "课程表已同步"
                    } else {
                        store.writeSyncedTimetable(remote)
                        store.preference.davTimetableHash = SyncCodec.hashTimetable(remote)
                        notes += "课程表已更新"
                        // 同上：写了盘必须让界面重读，否则课表页还是旧的那份
                        timetableImported = true
                    }
                }
            }
            AuthLog.record(
                "Dav",
                "sync timetable local=${local?.weeks?.size ?: -1} " +
                    "remote=${remote?.weeks?.size ?: -1} unchanged=$unchanged",
            )
        }

        // ---- 设置：不合并，云端变了就弹二选一 ----
        if (SyncChannel.Prefs in channels) run {
            val remote = runCatching { client.download(SyncChannel.Prefs.file)?.body }
                .getOrNull()
                ?.let(SyncCodec::decodePrefs)
            val localPrefs = store.preference.exportPrefs()
            val baseline = store.preference.davPrefsHash
            val remoteHash = remote?.let(SyncCodec::hashPrefs) ?: ""
            val unchanged = baseline.isNotEmpty() && remoteHash == baseline

            /*
             * 一次性覆盖指令：设置不合并、也不弹二选一，直接用云端那份。
             *
             * 用户点「上传本机」就是明确表态「以我这份为准」，接收方再弹一次
             * 「保留本机 / 使用云端」等于把同一个问题问两遍。
             */
            val cover = remote?.coverNext.orEmpty()
            if (remote != null && cover.isNotEmpty()) {
                if (store.preference.davPrefsCoverDone == cover) {
                    val cleared = remote.copy(coverNext = "")
                    client.upload(SyncChannel.Prefs.file, SyncCodec.encodePrefs(cleared))
                    store.preference.davPrefsHash = SyncCodec.hashPrefs(cleared)
                    AuthLog.record("Dav", "cover prefs cleared own cover=$cover")
                    return@run
                }
                store.preference.importPrefs(remote.prefs)
                onImported()
                store.preference.davPrefsCoverDone = cover
                val cleared = remote.copy(coverNext = "")
                client.upload(SyncChannel.Prefs.file, SyncCodec.encodePrefs(cleared))
                store.preference.davPrefsHash = SyncCodec.hashPrefs(cleared)
                notes += "设置已按云端覆盖"
                AuthLog.record("Dav", "cover prefs applied cover=$cover")
                return@run
            }

            if (remote != null && !unchanged && !remote.prefs.isEmpty &&
                !SyncMerge.samePrefs(localPrefs, remote.prefs)
            ) {
                // 云端设置与本机不同：设置没法合并，让用户选
                _ui.update { it.copy(pendingPrefs = remote.prefs) }
                notes += "设置需要选择"
            } else {
                val local = PrefSync(
                    at = System.currentTimeMillis(),
                    from = Build.MODEL.orEmpty(),
                    prefs = localPrefs,
                )
                val localHash = SyncCodec.hashPrefs(local)
                // 内容没变就不传：否则每次同步都把云端 mtime 顶掉，另一台设备
                // 会一直看到「云端变了」，然后反复走合并
                if (localHash != remoteHash) {
                    client.upload(SyncChannel.Prefs.file, SyncCodec.encodePrefs(local))
                    notes += if (remote == null) "设置已上传" else "设置已同步"
                }
                store.preference.davPrefsHash = localHash
            }
            AuthLog.record(
                "Dav",
                "sync prefs remote=${remote != null} unchanged=$unchanged " +
                    "pending=${_ui.value.pendingPrefs != null}",
            )
        }

        // 课表或考试被云端覆盖过：写盘只改了磁盘，内存里那份还是旧的。
        // 必须让外壳重读，否则用户看到「提示说已覆盖本机 / 带回 N 场」，页面上却什么都没变。
        if (timetableImported || examsImported) onImported()

        return notes
    }

    /** 「本地覆盖云端」：不看云端、不判断，本地是什么就传什么，并附带一次性覆盖指令。 */
    private suspend fun pushAll(client: WebDavClient) {
        /*
         * 三路各打一个一次性覆盖指令。
         *
         * 光上传不够：另一台设备拿到的云端内容与它自己的基线不一致时按规则走并集，
         * 被删的那条又会被并回来 —— 用户点了「上传本机」，删掉的东西却还在。
         * 指令让接收方整份覆盖，删除才真的传过去。
         */
        val examCover = SyncCodec.newCoverId()
        val exams = ExamSync(
            at = System.currentTimeMillis(),
            from = Build.MODEL.orEmpty(),
            coverNext = examCover,
            exams = store.readManualExams(),
        )
        client.upload(SyncChannel.Exams.file, SyncCodec.encodeExams(exams))
        store.preference.davExamsHash = SyncCodec.hashExams(exams)
        // 记住是自己发的：否则本机下次同步会把这条指令当成别处来的，白盖一遍再清掉
        store.preference.davExamsCoverDone = examCover

        val prefCover = SyncCodec.newCoverId()
        val prefs = PrefSync(
            at = System.currentTimeMillis(),
            from = Build.MODEL.orEmpty(),
            coverNext = prefCover,
            prefs = store.preference.exportPrefs(),
        )
        client.upload(SyncChannel.Prefs.file, SyncCodec.encodePrefs(prefs))
        store.preference.davPrefsHash = SyncCodec.hashPrefs(prefs)
        store.preference.davPrefsCoverDone = prefCover

        store.readSnapshot()?.let { snapshot ->
            val tableCover = SyncCodec.newCoverId()
            val table = TimetableSync(
                at = System.currentTimeMillis(),
                from = Build.MODEL.orEmpty(),
                coverNext = tableCover,
                term = snapshot.data.term,
                currentWeek = snapshot.data.currentWeek,
                today = snapshot.data.today,
                span = snapshot.data.span,
                weeks = snapshot.data.weeks,
                user = snapshot.user,
            )
            if (table.hasLessons) {
                client.upload(SyncChannel.Timetable.file, SyncCodec.encodeTimetable(table))
                store.preference.davTimetableHash = SyncCodec.hashTimetable(table)
                store.preference.davTimetableCoverDone = tableCover
            }
        }
    }

    /* ---------------- 设置冲突：二选一 ---------------- */

    /**
     * 用云端设置覆盖本机。
     *
     * 顺序是「先写盘、再上传、最后记基线」：基线必须在云端真的拿到这份内容之后才更新。
     * 反过来先记基线，一旦上传失败，下次同步就会认为「云端没变」，把用户刚选的云端设置
     * 当成本机设置覆盖回去 —— 用户看到的就是「选了云端，结果还是本机的」。
     */
    fun useRemotePrefs() {
        val remote = _ui.value.pendingPrefs ?: return
        store.preference.importPrefs(remote)
        onImported()
        pushPrefs("已使用云端设置")
    }

    /** 用本机设置覆盖云端。 */
    fun useLocalPrefs() {
        pushPrefs("已上传本机设置")
    }

    /**
     * 关掉设置冲突弹层，**什么都不做**。
     *
     * 点外面 / 按返回键走这里。以前这两个动作直接接了 [useLocalPrefs]，
     * 于是「我想先想想」变成了「立刻用本机覆盖云端」—— 一个不可撤销的上传。
     * 取消就是取消：基线不动、云端不动，下次同步会再问一次。
     */
    fun cancelPendingPrefs() {
        if (_ui.value.pendingPrefs == null) return
        _ui.update { it.copy(pendingPrefs = null) }
    }

    /** 关掉弹层、按本机那份写云端。 */
    private fun pushPrefs(success: String) {
        val prefs = PrefSync(
            at = System.currentTimeMillis(),
            from = Build.MODEL.orEmpty(),
            prefs = store.preference.exportPrefs(),
        )
        _ui.update { it.copy(pendingPrefs = null, busy = true, busyLabel = "正在上传") }
        scope.launch {
            val error = runCatching {
                val config = config()
                config.problem()?.let { throw ApiException(false, it) }
                WebDavClient(config).upload(SyncChannel.Prefs.file, SyncCodec.encodePrefs(prefs))
            }.exceptionOrNull()
            if (error == null) {
                store.preference.davPrefsHash = SyncCodec.hashPrefs(prefs)
                _ui.update {
                    it.copy(busy = false, busyLabel = "", message = success, messageOk = true)
                }
                events.emit(AppEvent.SyncToast(success))
            } else {
                // 写盘已经发生了（选云端时），但云端没更新：必须说出来，
                // 否则下次同步会把它当成「云端没变」再覆盖一遍。
                val text = error.message ?: "上传失败"
                _ui.update {
                    it.copy(busy = false, busyLabel = "", message = text, messageOk = false)
                }
                events.emit(AppEvent.SyncToast(text))
            }
        }
    }

    /** 打开项目仓库主页（关于页点「洛理Lite」）。 */
    fun openRepository() = Unit

    /** 测试入口：造一个「云端设置与本机不同」的现场。 */
    internal fun setPendingPrefsForTest(value: SyncPrefs?) {
        _ui.update { it.copy(pendingPrefs = value) }
    }

    companion object {

        /** 自动同步防抖：连续改几项设置合并成一次。 */
        private const val AUTO_SYNC_DEBOUNCE_MS = 1_500L

        /** 密码写盘失败（Keystore 不可用）时的提示。 */
        private const val KEYSTORE_FAILED = "密码没能保存：本机密钥库不可用，换台设备或重装后再试"

        fun read(store: Store): DavUiState = DavUiState(
            server = store.preference.davServer,
            directory = store.preference.davDirectory,
            user = store.preference.davUser,
            hasPassword = store.preference.davHasPassword,
            autoUpload = store.preference.davAutoUpload,
            lastAt = store.preference.davLastSyncAt,
        )
    }
}
