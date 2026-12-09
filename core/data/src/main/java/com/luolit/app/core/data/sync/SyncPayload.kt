package com.luolit.app.core.data.sync

import com.luolit.app.core.data.campus.PowerSample
import com.luolit.app.core.data.campus.ZhydService
import com.luolit.app.core.model.Exam
import com.luolit.app.core.model.Snapshot
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 跨设备同步包：**网盘上那一份**。
 *
 * 和已经删掉的「扫码同步」是两件事，必须分清：
 *
 * | | 旧：扫码同步 | 现在：WebDAV 同步 |
 * |---|---|---|
 * | 传的是什么 | 教务 cookie（把另一台设备直接登上来） | 本地数据与偏好 |
 * | 存在哪 | 别人屏幕上的二维码 | 用户自己的网盘目录 |
 * | 谁承担泄露风险 | 截图外传即失守 | 网盘账号本身 |
 *
 * 所以这一版**不再包含任何登录凭据**：教务 cookie、校园卡 cookie、网盘密码都不进
 * 同步包。换设备后仍然要各自登录一次教务、各自绑定一次校园卡 —— 这是刻意的，
 * 「把 cookie 写进网盘」等于把学校账号的会话交给第三方存储，收益只有省一次登录。
 *
 * 包里放的是「登录也补不回来的东西」：
 *  - 课表快照（`snapshot.json` 的内容）：没网、没登录时也能看；
 *  - 手动考试：用户手敲的专业课考试，丢了要重敲；
 *  - 校园卡余额：只是个数字与读取时间，不含凭据；
 *  - 设备偏好：主题、字号、dock、触感、页面与卡片排布。
 *
 * 几个字段都不参与序列化的「默认值」语义：全部给了缺省值，这样旧包少字段、
 * 新包多字段都能互相读（`ignoreUnknownKeys` + 缺省值），不需要做版本迁移。
 */
@Serializable
data class SyncBundle(
    /** 同步包结构版本；将来字段语义变了才升。 */
    @SerialName("v") val version: Int = CURRENT_VERSION,
    /** 生成时间（毫秒）。纯展示用，**不参与新旧判定**——设备时钟不可信。 */
    @SerialName("at") val at: Long = 0L,
    /** 生成它的设备名（Build.MODEL），界面只说「来自哪台设备」。 */
    @SerialName("from") val from: String = "",
    /**
     * 数据基准时间：这台设备上**最后一次成功从教务拉数据**的时刻。
     *
     * 新旧判定的唯一依据。用「数据的年龄」而不是「打包的时间」：手机时钟可能被改过，
     * 但一份 2026-11-12 拉的快照和一份 2026-11-01 拉的快照，哪个新是客观的。
     */
    @SerialName("dataAt") val dataAt: Long = 0L,
    /** 偏好版本时间：最后一次改主题/字号/排布/自动同步开关的时刻。 */
    @SerialName("prefAt") val prefAt: Long = 0L,
    val snapshot: Snapshot? = null,
    val manualExams: List<Exam> = emptyList(),
    /** 校园卡余额与读取时间；**没有 cookie**。 */
    val card: SyncCard? = null,
    /** 寝室电费展示、每日用电、预测采样与房间列表；**没有 cookie**。 */
    val power: SyncPower? = null,
    /** 澡堂默认浴室与当日预约记录；**没有 cookie**。 */
    val bath: SyncBath? = null,
    /** 智能查寝最近状态；**没有 cookie**。 */
    val checkin: SyncCheckin? = null,
    val prefs: SyncPrefs = SyncPrefs(),
) {
    /**
     * 一份什么都没有的包没有上传价值。
     *
     * 只看**数据**（快照 / 手动考试 / 余额 / 电费 / 澡堂 / 查寝）：偏好单独一项时也算「有内容」——
     * 用户在新设备上还没登录教务，但想先把主题和页面排布同步过去，这是合理的。
     */
    val hasData: Boolean
        get() = snapshot != null ||
            manualExams.isNotEmpty() ||
            card != null ||
            (power != null && !power.isEmpty) ||
            (bath != null && !bath.isEmpty) ||
            (checkin != null && !checkin.isEmpty)

    /** 整包都是空的（连偏好都没有）才叫空。 */
    val isEmpty: Boolean
        get() = !hasData && prefs.isEmpty

    companion object {
        const val CURRENT_VERSION = 1

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            encodeDefaults = true
            prettyPrint = true
        }

        fun encode(bundle: SyncBundle): String = json.encodeToString(SyncBundle.serializer(), bundle)

        /** 解析；不是同步包或字段对不上时返回 null（比如用户把别的 JSON 放进了同一路径）。 */
        fun decode(text: String): SyncBundle? = runCatching {
            json.decodeFromString(SyncBundle.serializer(), text)
        }.getOrNull()
    }
}

/** 同步包里的校园卡信息：只有数字和身份显示信息，没有任何凭据。 */
@Serializable
data class SyncCard(
    val balance: String = "",
    val name: String = "",
    val cardNo: String = "",
    val department: String = "",
    val validUntil: String = "",
    val at: Long = 0L,
)

/** 同步包里的寝室电费缓存：楼栋房号、读数、每日耗电明细、预测采样与房间列表；不含任何凭据。 */
@Serializable
data class SyncPower(
    val building: String = "",
    val room: String = "",
    val kwh: String = "",
    val money: String = "",
    val subsidy: String = "",
    val subsidyMoney: String = "",
    val at: Long = 0L,
    val dailyAt: Long = 0L,
    val dailyRoom: String = "",
    val daily: List<ZhydService.DailyUsage> = emptyList(),
    val history: List<PowerSample> = emptyList(),
    val devices: List<ZhydService.PowerDevice> = emptyList(),
) {
    val isEmpty: Boolean
        get() = building.isBlank() &&
            room.isBlank() &&
            kwh.isBlank() &&
            money.isBlank() &&
            subsidy.isBlank() &&
            subsidyMoney.isBlank() &&
            daily.isEmpty() &&
            history.isEmpty() &&
            devices.isEmpty()
}

/** 同步包里的澡堂偏好与当前预约缓存；不含任何凭据。 */
@Serializable
data class SyncBath(
    val defaultCode: String = "",
    val lastCode: String = "",
    val activeCode: String = "",
    val activeRoom: String = "",
    val activeRoomCode: String = "",
    val activeSlot: String = "",
    val activeDate: String = "",
    val activeOrderNo: String = "",
    val lastAt: Long = 0L,
) {
    val isEmpty: Boolean
        get() = defaultCode.isBlank() &&
            lastCode.isBlank() &&
            activeCode.isBlank() &&
            activeRoom.isBlank() &&
            activeOrderNo.isBlank()
}

/** 同步包里的智能查寝最近记录；不含任何凭据。 */
@Serializable
data class SyncCheckin(
    val lastDate: String = "",
    val lastStatus: String = "",
    val lastAt: Long = 0L,
) {
    val isEmpty: Boolean
        get() = lastDate.isBlank() && lastStatus.isBlank() && lastAt <= 0L
}

/** 同步包里的设备偏好。字段名与 [Store] 的键一致，导入时逐个写回。 */
@Serializable
data class SyncPrefs(
    val themeMode: String = "",
    val overviewOrder: String = "",
    val overviewHidden: String = "",
    /** 显式标记本包携带了 [overviewHidden]（即使为空串「全部显示」），避免旧包缺字段覆盖本机。 */
    val hasOverviewHidden: Boolean = false,
    /** 概览称呼：`real` / `nick`。空串 = 旧包没带。 */
    val nameMode: String = "",
    val nickname: String = "",
    /** 显式标记本包携带了 [nickname]（即使被清空），避免旧包缺字段覆盖本机。 */
    val hasNickname: Boolean = false,
    val dynamicColor: String = "",
    /** 主题色 ARGB；0 = 旧包没带。 */
    val themeSeed: Long = 0L,
    /** 液态玻璃开关：`on` / `off`；空串 = 旧包没带。 */
    val glassEffect: String = "",
    /** 课表视图：`week` / `day`；空串或旧版无效值（如 `Grid`）在导入时忽略。 */
    val scheduleViewMode: String = "",
    /** 提醒与保活开关：`on` / `off`；空串 = 旧包没带。 */
    val classReminderOn: String = "",
    val powerLowAlertOn: String = "",
    val checkinReminderOn: String = "",
    val keepAliveOn: String = "",
    /** 后台定时刷新开关与间隔（分钟，0 = 旧包没带）。 */
    val autoEduRefreshOn: String = "",
    val autoEduRefreshMinutes: Int = 0,
    val autoCardRefreshOn: String = "",
    val autoCardRefreshMinutes: Int = 0,
) {
    /** 有没有任何一项偏好可导入。 */
    val isEmpty: Boolean
        get() = listOf(
            themeMode,
            overviewOrder,
            overviewHidden,
            nameMode,
            nickname,
            dynamicColor,
            glassEffect,
            scheduleViewMode,
            classReminderOn,
            powerLowAlertOn,
            checkinReminderOn,
            keepAliveOn,
            autoEduRefreshOn,
            autoCardRefreshOn,
        ).all { it.isBlank() } &&
            !hasOverviewHidden &&
            !hasNickname &&
            themeSeed == 0L &&
            autoEduRefreshMinutes <= 0 &&
            autoCardRefreshMinutes <= 0
}

/**
 * 下载到本地、还没落盘的一份同步包，附带冲突判定所需的信息。
 */
data class ImportPlan(
    val bundle: SyncBundle,
    /** 云端的数据基准时间。 */
    val remoteDataAt: Long,
    /** 本机的数据基准时间（读不到快照时为 0）。 */
    val localDataAt: Long,
    /** 云端有本机设置里没有的东西（或比本机新）时，导入会覆盖本地。 */
    val overwritesData: Boolean,
    val overwritesPrefs: Boolean,
    /** 下载到的那份云端文件的内容哈希；导入后记下来，作为下次自动上传的冲突基线。 */
    val remoteHash: String = "",
) {
    /** 有没有需要用户点头的覆盖。 */
    val conflicts: Boolean get() = overwritesData || overwritesPrefs
}

/**
 * 同步冲突的判定规则（纯函数，单测直接喂数）。
 *
 * 三条规则，按顺序：
 *  1. **本地什么都没有 → 直接导入**。新装的机器、清过数据的机器都属于这一档，
 *     这时候谈不上「覆盖」，不需要确认；
 *  2. **数据新旧只看 `dataAt`**：云端基准时间比本地新，才认为云端更权威；
 *     云端更旧时仍然导入（用户主动点的「下载」），但确认框里要说明「云端更旧」；
 *  3. **偏好只要与本机不同就算覆盖**：偏好没有「新旧」可言，用户在当前设备上改过的
 *     主题与排布会被替换 —— 这是必须弹确认的主要原因。
 */
object SyncMerge {

    fun plan(
        remote: SyncBundle,
        localDataAt: Long,
        localHasSnapshot: Boolean,
        localPrefs: SyncPrefs,
        remoteHash: String = "",
    ): ImportPlan {
        val remoteHasData = remote.hasData
        // 本机已有数据时，导入一律会覆盖（哪怕是同一份），所以只在本机确实有东西时需要确认
        val overwritesData = remoteHasData && localHasSnapshot
        // 云端偏好与本机不同才算覆盖：不然每次下载都弹确认，用户只会闭眼点「继续」
        val overwritesPrefs = !remote.prefs.isEmpty && remote.prefs != localPrefs

        return ImportPlan(
            bundle = remote,
            remoteDataAt = remote.dataAt,
            localDataAt = localDataAt,
            overwritesData = overwritesData,
            overwritesPrefs = overwritesPrefs,
            remoteHash = remoteHash,
        )
    }

    /** 给人看的一句话：云端那份是哪天的、比本机新还是旧。 */
    fun freshnessLabel(remoteDataAt: Long, localDataAt: Long): String {
        val fmt = DateTimeFormatter.ofPattern("M月d日 HH:mm")
        fun stamp(millis: Long): String = if (millis <= 0L) {
            "未知"
        } else {
            LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(millis), ZoneId.systemDefault()).format(fmt)
        }
        val remote = stamp(remoteDataAt)
        return when {
            localDataAt <= 0L -> "云端数据 $remote"
            remoteDataAt > localDataAt -> "云端数据 $remote，比本机新"
            remoteDataAt == localDataAt -> "云端数据 $remote，与本机相同"
            else -> "云端数据 $remote，比本机旧（本机 ${stamp(localDataAt)}）"
        }
    }

    /**
     * 合并时真正需要用户选的项：**只有官网拉不到的东西**。
     *
     * 课表、成绩、校园卡余额、电费、澡堂、查寝都是服务端数据的缓存 —— 丢了刷新一次就回来，
     * 为它们让用户做选择纯属增加负担。真正不可再生的只有用户自己敲的手动考试和调好的设置。
     */
    val MERGE_ITEMS: List<SyncItem> = listOf(SyncItem.EXAMS, SyncItem.PREFS)

    /**
     * 合并时每一项的默认方向。
     *
     * 手动考试不看时间：它是用户自己敲的记录，两边都可能各加了几场，默认全部保留（见 [merge] 的并集）。
     * 偏好按 `prefAt` 比：用户在这台设备上刚调过主题，不该被云端更旧的设置盖掉。
     */
    fun defaultRemoteItems(remote: SyncBundle, localPrefAt: Long): Set<SyncItem> =
        MERGE_ITEMS.filter { item ->
            item == SyncItem.PREFS && remote.prefAt > localPrefAt
        }.toSet()

    /**
     * 按项拼一份新包。
     *
     * - **手动考试取并集**：两台设备各敲的专业课考试都要留下，按「日期 + 开始时间 + 课程 + 备注」
     *   去重，同一场在两边都有时以本机那份为准；
     * - **偏好整份二选一**：逐字段拼会得到用户没设过的组合；
     * - 其余缓存项一律用本机 —— 它们刷新一次就回来了，不需要合并。
     */
    fun merge(local: SyncBundle, remote: SyncBundle, fromRemote: Set<SyncItem>): SyncBundle =
        SyncBundle(
            at = System.currentTimeMillis(),
            from = local.from,
            dataAt = local.dataAt,
            prefAt = if (SyncItem.PREFS in fromRemote) remote.prefAt else local.prefAt,
            snapshot = local.snapshot,
            manualExams = unionExams(local.manualExams, remote.manualExams),
            card = local.card,
            power = local.power,
            bath = local.bath,
            checkin = local.checkin,
            prefs = if (SyncItem.PREFS in fromRemote) remote.prefs else local.prefs,
        )

    /** 两份手动考试取并集：本机那份优先，按日期时间排好。 */
    fun unionExams(local: List<Exam>, remote: List<Exam>): List<Exam> {
        fun key(exam: Exam): String = if (exam.id.isNotBlank()) {
            exam.id
        } else {
            "${exam.date}|${exam.startTime}|${exam.course}|${exam.note}"
        }
        val seen = HashSet<String>()
        return (local + remote)
            .filter { seen.add(key(it)) }
            .sortedWith(compareBy({ it.date }, { it.startTime }))
            .map { it.copy(manual = true) }
    }
}
