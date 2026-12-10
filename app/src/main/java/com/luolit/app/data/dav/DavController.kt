package com.luolit.app.data.dav

import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.sync.DavConfig
import com.luolit.app.core.data.sync.DavFile
import com.luolit.app.core.data.sync.ExamRecords
import com.luolit.app.core.data.sync.RecordSync
import com.luolit.app.core.data.sync.SyncChannel
import com.luolit.app.core.data.sync.SyncCodec
import com.luolit.app.core.data.sync.SyncRecords
import com.luolit.app.core.data.sync.TimetableRecords
import com.luolit.app.core.data.sync.WebDavClient
import com.luolit.app.core.data.sync.legacyPrefRecords
import com.luolit.app.data.AppEvent
import com.luolit.app.data.AppEvents
import com.luolit.app.data.Store
import com.luolit.app.model.DavPreset
import com.luolit.app.model.DavUiState
import com.luolit.app.model.RemoteStat
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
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

/** 三个 WebDAV 通道分别逐条合并修改和删除记录。 */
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
    private val syncLock = Any()

    /** 防抖窗口内累积的待同步通道（多次调用取并集，不能后一次覆盖前一次）。 */
    private val pendingChannels = mutableSetOf<SyncChannel>()
    private val pendingRefresh = mutableSetOf<SyncChannel>()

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

    private fun launch(label: String, onBusy: () -> Unit = {}, block: suspend () -> Outcome) {
        synchronized(syncLock) {
            if (_ui.value.busy) {
                onBusy()
                return
            }
            _ui.update { it.copy(busy = true, busyLabel = label, message = null) }
        }
        scope.launch {
            val outcome = try {
                block()
            } catch (e: CancellationException) {
                _ui.update { it.copy(busy = false, busyLabel = "") }
                throw e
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
                AuthLog.record("Dav", "操作失败：${outcome.message}")
                events.emit(AppEvent.SyncToast(outcome.message))
            }
            schedulePendingSync()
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
     * 关掉后仍可手动点「立即同步」。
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
                val examRecords = readRemote(client, SyncChannel.Exams).records
                val exams = ExamRecords.exams(examRecords.orEmpty())
                add(RemoteStat("考试", if (examRecords == null) "无" else "${exams.size} 场"))
                exams.forEach { exam ->
                    add(RemoteStat("　${exam.course}", "${exam.date} ${exam.startTime}-${exam.endTime}".trim()))
                }

                val prefs = readRemote(client, SyncChannel.Prefs).records
                add(RemoteStat("设置", when {
                    prefs == null -> "无"
                    RecordSync.values(prefs).isEmpty() -> "空"
                    else -> "有"
                }))
                val table = TimetableRecords.timetable(readRemote(client, SyncChannel.Timetable).records.orEmpty())
                add(RemoteStat("课程表", if (table == null) "无"
                    else "${table.weeks.size} 周 · ${table.weeks.sumOf { it.lessons.size }} 节"))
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

    fun sync() = syncNow(SyncChannel.entries.toSet(), requested = true)

    /** 用户主动刷新时即使关闭自动同步，也要尝试拉取云端的新内容。 */
    fun refresh(channels: Set<SyncChannel>) {
        if (configured()) syncNow(channels, requested = true)
    }

    fun autoSync(channels: Set<SyncChannel>) {
        if (!autoSyncReady()) return
        synchronized(syncLock) { pendingChannels += channels }
        schedulePendingSync()
    }

    private fun configured(): Boolean = store.preference.run {
        davServer.isNotBlank() && davUser.isNotBlank() && davHasPassword
    }

    private fun autoSyncReady(): Boolean = store.preference.davAutoUpload && configured()

    private fun schedulePendingSync() {
        synchronized(syncLock) {
            if (_ui.value.busy || !hasPendingSync()) return
            autoSyncJob?.cancel()
            autoSyncJob = scope.launch {
                delay(AUTO_SYNC_DEBOUNCE_MS)
                val (channels, requested) = synchronized(syncLock) {
                    if (_ui.value.busy || !hasPendingSync()) return@launch
                    autoSyncJob = null
                    val manual = pendingRefresh.isNotEmpty()
                    val batch = pendingRefresh + if (store.preference.davAutoUpload) pendingChannels else emptySet()
                    pendingRefresh.clear()
                    pendingChannels.clear()
                    batch to manual
                }
                if (channels.isNotEmpty()) syncNow(channels, requested)
            }
        }
    }

    private fun hasPendingSync() = configured() &&
        (pendingRefresh.isNotEmpty() || (store.preference.davAutoUpload && pendingChannels.isNotEmpty()))

    private fun syncNow(channels: Set<SyncChannel>, requested: Boolean = false) = launch("正在同步", onBusy = {
        (if (requested) pendingRefresh else pendingChannels).addAll(channels)
    }) {
        val config = config()
        config.problem()?.let { return@launch fail(it) }
        val client = WebDavClient(config)
        val notes = mutableListOf<String>()
        val errors = mutableListOf<String>()
        var completed = false
        for (channel in SyncChannel.entries.filter { it in channels }) {
            val result = try {
                withContext(Dispatchers.IO) { syncChannel(client, channel) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (e.auth) throw e
                errors += "${channel.label}：${e.message ?: "同步失败"}"
                continue
            }
            if (result.imported) onImported()
            if (result.note.isNotBlank()) notes += result.note
            if (result.error == null) completed = true else errors += "${channel.label}：${result.error}"
            if (result.pending) synchronized(syncLock) {
                (if (requested) pendingRefresh else pendingChannels).add(channel)
            }
        }
        val at = System.currentTimeMillis()
        if (completed) store.preference.davLastSyncAt = at
        if (errors.isNotEmpty()) return@launch fail((notes + errors).joinToString("；"))
        val message = notes.joinToString("；")
        if (message.isNotBlank()) events.emit(AppEvent.SyncToast(message))
        ok { it.copy(tested = true, lastAt = at, message = message.ifBlank { "云端与本机一致" }, messageOk = true) }
    }

    private data class Remote(val file: DavFile?, val records: SyncRecords?, val writerMode: Boolean = false)
    internal data class ChannelResult(
        val imported: Boolean = false,
        val pending: Boolean = false,
        val note: String = "",
        val error: String? = null,
    )

    private suspend fun readRemote(client: WebDavClient, channel: SyncChannel): Remote {
        val current = client.download(channel.recordsFile)
        val writerFiles = try {
            client.listWriterFiles(channel)
        } catch (e: ApiException) {
            if (e.auth || current?.hasStrongEtag == false) throw e
            // 有强版本号或还未建文件时，仍可使用受条件保护的同步。
            emptyList()
        }
        val writerMode = current?.hasStrongEtag == false || writerFiles.isNotEmpty()
        if (current != null || writerFiles.isNotEmpty()) {
            fun decode(file: DavFile): SyncRecords = RecordSync.decode(file.body)
                ?: throw ApiException(false, "云端${channel.label}同步文件无法读取")
            var records = current?.let(::decode).orEmpty()
            writerFiles.forEach { name ->
                client.download(name)?.let { records = RecordSync.merge(records, decode(it)) }
            }
            return Remote(current, records, writerMode)
        }
        val legacy = client.download(channel.file) ?: return Remote(null, null)
        fun versionTime(at: Long): Long = at.takeIf { it > 0L } ?: runCatching {
            ZonedDateTime.parse(legacy.lastModified, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
        }.getOrDefault(0L)
        val records = when (channel) {
            SyncChannel.Exams -> SyncCodec.decodeExams(legacy.body)?.let {
                RecordSync.seed(ExamRecords.values(it.exams), versionTime(it.at))
            }
            SyncChannel.Prefs -> SyncCodec.decodePrefs(legacy.body)?.let { legacyPrefRecords(it.prefs, versionTime(it.at)) }
            SyncChannel.Timetable -> SyncCodec.decodeTimetable(legacy.body)?.let {
                if (it.hasLessons) RecordSync.seed(TimetableRecords.values(it), versionTime(it.at)) else emptyMap()
            }
        } ?: throw ApiException(false, "旧版云端${channel.label}同步文件无法读取")
        return Remote(null, records)
    }

    private fun localRecords(channel: SyncChannel): SyncRecords = when (channel) {
        SyncChannel.Exams -> store.readExamRecords()
        SyncChannel.Prefs -> store.preference.readPrefRecords()
        SyncChannel.Timetable -> store.readTimetableRecords()
    }

    internal suspend fun syncChannel(client: WebDavClient, channel: SyncChannel): ChannelResult {
        var imported = false
        repeat(3) {
            val remote = readRemote(client, channel)
            val local = localRecords(channel)
            val incoming = remote.records.orEmpty()
            if (channel == SyncChannel.Timetable) {
                val localUser = store.readSnapshot()?.user?.id.orEmpty()
                val remoteUser = TimetableRecords.timetable(incoming)?.user?.id.orEmpty()
                if (localUser.isNotBlank() && remoteUser.isNotBlank() && !localUser.equals(remoteUser, ignoreCase = true)) {
                    return ChannelResult(note = "云端课表属于另一个教务账号，已跳过课表同步")
                }
            }
            val merged = RecordSync.merge(local, incoming)
            val upload = merged.isNotEmpty() && (merged != incoming || (remote.file == null && !remote.writerMode))
            // 先验证可读结构，避免将不认识的记录写到本机或云端。
            when (channel) {
                SyncChannel.Exams -> ExamRecords.exams(merged)
                SyncChannel.Timetable -> TimetableRecords.timetable(merged)
                SyncChannel.Prefs -> Unit
            }
            // 先接收已验证的网盘记录。即使之后写入失败，手机也能看到另一台设备上传的考试。
            imported = when (channel) {
                SyncChannel.Exams -> store.mergeExamRecords(merged)
                SyncChannel.Prefs -> store.preference.mergePrefRecords(merged)
                SyncChannel.Timetable -> store.mergeTimetableRecords(merged)
            } || imported
            if (upload) {
                val saved = try {
                    val body = RecordSync.encode(merged)
                    if (remote.writerMode) {
                        client.upload(channel.writerFile(store.davWriterId()), body)
                        true
                    } else {
                        client.uploadIfUnchanged(channel.recordsFile, body, remote.file)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return ChannelResult(
                        imported = imported,
                        note = if (imported) "${channel.label}已取回" else "",
                        error = e.message ?: "本机修改尚未上传",
                    )
                }
                if (!saved) return@repeat
            }
            val actual = localRecords(channel)
            // 读取和上传期间发生的本机编辑仍留在磁盘，排入下一轮。
            val pending = RecordSync.merge(merged, actual) != merged
            AuthLog.record("Dav", "records ${channel.key} local=${local.size} remote=${incoming.size} upload=$upload pending=$pending")
            return ChannelResult(imported, pending, if (imported || upload) "${channel.label}已同步" else "")
        }
        return ChannelResult(imported = imported, error = "同时被其他设备更新，请稍后重试")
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
