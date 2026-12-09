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
 * 包里放的是「登录也补不回来的东西」，**只有两样**：
 *  - 手动考试：用户手敲的专业课考试，教务根本不发布；
 *  - 设备偏好：主题、字号、dock、触感、页面与卡片排布。
 *
 * 课表、成绩、校园卡余额、电费、澡堂、查寝**刻意不放**：它们都是服务端数据的缓存，
 * 换台设备登录一次就全回来了。塞进包里只会让包变大、让冲突变多，还要在「合并」里
 * 让用户为它们做没有意义的选择。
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
    /** 偏好版本时间：最后一次改主题/字号/排布/自动同步开关的时刻。 */
    @SerialName("prefAt") val prefAt: Long = 0L,
    val manualExams: List<Exam> = emptyList(),
    val prefs: SyncPrefs = SyncPrefs(),
) {
    /**
     * 一份什么都没有的包没有上传价值。
     *
     * 偏好单独一项时也算「有内容」：用户在新设备上还没登录教务，
     * 但想先把主题和页面排布同步过去，这是合理的。
     */
    val hasData: Boolean
        get() = manualExams.isNotEmpty()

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

/**
 * 本地存储用的 DTO：校园卡余额与读取时间。**不再进同步包**（官网能拉到）。
 *
 * 留着是因为 `Store.exportCard` / `importCard` 还在用它做本机读写，
 * 只是 WebDAV 那条路不再传它了。
 */
@Serializable
data class SyncCard(
    val balance: String = "",
    val name: String = "",
    val cardNo: String = "",
    val department: String = "",
    val validUntil: String = "",
    val at: Long = 0L,
)

/** 本地存储用的 DTO：寝室电费缓存。**不再进同步包**。 */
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

/** 本地存储用的 DTO：澡堂偏好与当前预约缓存。**不再进同步包**。 */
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

/** 本地存储用的 DTO：智能查寝最近记录。**不再进同步包**。 */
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
    /** 底部标签栏里被关掉的页面（逗号分隔的 key）。空串 = 全部显示。 */
    val navHidden: String = "",
    /** 显式标记本包携带了 [navHidden]（即使为空串「全部显示」），避免旧包缺字段覆盖本机。 */
    val hasNavHidden: Boolean = false,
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
            navHidden,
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
            !hasNavHidden &&
            !hasNickname &&
            themeSeed == 0L &&
            autoEduRefreshMinutes <= 0 &&
            autoCardRefreshMinutes <= 0
}

/**
 * 读到的一份云端同步包，附带冲突判定所需的信息。
 *
 * 包里只有手动考试与偏好两项，所以「会不会覆盖」也只有两个判断：
 * 本机已有考试而云端也有，以及两边设置不一样。
 */
data class ImportPlan(
    val bundle: SyncBundle,
    /** 云端偏好的版本时间。 */
    val remotePrefAt: Long,
    /** 本机的偏好版本时间（没改过时为 0）。 */
    val localPrefAt: Long,
    /** 云端有手动考试、本机也有 —— 导入会合并而不是覆盖，但要让用户知道。 */
    val overwritesData: Boolean,
    val overwritesPrefs: Boolean,
    /** 下载到的那份云端文件的内容哈希；导入后记下来，作为下次自动上传的冲突基线。 */
    val remoteHash: String = "",
    /**
     * 本机真实的手动考试场数。
     *
     * 只用来写弹层正文：本机 0 场、云端 4 场时，必须说「会导入 4 场」，
     * 而不是「本机没有可合并的内容」——后者读起来像「两边一样、什么都不用做」，
     * 用户正是被这句话骗过去的。
     */
    val localExamCount: Int = 0,
    /**
     * 本次**不会**写入的项（因为没勾选），以及它们在两边的差异。
     *
     * 空表示没有跳过项。非空时弹层必须明说「这些这次不动」，否则用户会以为
     * 点完就全同步了。
     */
    val skipped: List<String> = emptyList(),
) {
    /** 有没有需要用户点头的覆盖。 */
    val conflicts: Boolean get() = overwritesData || overwritesPrefs

    /** 云端那份里有几场手动考试。 */
    val remoteExamCount: Int get() = bundle.manualExams.size
}

/**
 * 同步冲突的判定规则（纯函数，单测直接喂数）。
 *
 * 包里只剩两项，所以规则也只有两条：
 *  1. **手动考试是并集**：两边都有的会合在一起，不丢东西；但本机一场都没有时
 *     直接写进去是「白捡」，不必打扰用户，所以只在**两边都有、且不完全一样**时提示一句；
 *  2. **偏好只要与本机不同就算覆盖**：偏好没有「新旧」可言，用户在当前设备上改过的
 *     主题与排布会被替换 —— 这是必须弹确认的主要原因。
 *
 * **内容完全一致时不算冲突**：同一个账号在两台设备上什么都没改，云端与本机的
 * 考试、设置逐项相同，就没有「选哪一份」这回事。只看「两边都有考试」会把这种
 * 情况误判成冲突，用户每次打开设置都被问一遍。
 */
object SyncMerge {

    fun plan(
        remote: SyncBundle,
        localPrefAt: Long,
        localExams: List<Exam>,
        localPrefs: SyncPrefs,
        remoteHash: String = "",
        scope: Set<SyncItem> = SyncScope.ALL,
    ): ImportPlan = ImportPlan(
        bundle = remote,
        remotePrefAt = remote.prefAt,
        localPrefAt = localPrefAt,
        overwritesData = localExams.isNotEmpty() &&
            remote.manualExams.isNotEmpty() &&
            !sameExams(localExams, remote.manualExams),
        // 云端偏好与本机不同才算覆盖：不然每次下载都弹确认，用户只会闭眼点「继续」
        overwritesPrefs = !remote.prefs.isEmpty && !samePrefs(localPrefs, remote.prefs),
        remoteHash = remoteHash,
        localExamCount = localExams.size,
        // 没勾的项这次不写：必须让弹层说出来，否则用户以为点完就全同步了
        skipped = skippedDifferences(localExams, localPrefs, remote, scope),
    )

    /**
     * 两份设置是不是同一份。
     *
     * 只比**值**，不比「这一项带没带」的三个布尔标记（`hasOverviewHidden` 等）：
     * 它们是序列化用的旁注 —— 本机把昵称清空后 `hasNickname=true, nickname=""`，
     * 而旧包是 `hasNickname=false, nickname=""`，两者语义完全相同。
     * 拿旁注一起比，用户清空一次昵称就会被永久判成「云端设置不一样」。
     */
    fun samePrefs(local: SyncPrefs, remote: SyncPrefs): Boolean = local.valuesOnly() == remote.valuesOnly()

    private fun SyncPrefs.valuesOnly(): SyncPrefs =
        copy(hasOverviewHidden = false, hasNickname = false, hasNavHidden = false)

    /**
     * 两份手动考试是不是同一批。
     *
     * 按 [unionExams] 的去重口径比，**不看顺序、不看 `manual` 标记**：
     * 旧包反序列化出来 `manual=false`，而本机这份恒为 true；顺序也可能因为
     * 排序时机不同而不同。只比「是不是同几场考试」。
     *
     * 两道判据与 [unionExams] 保持一致：
     *  - 同 id 集合相同 → 同一批（同一场考试的两个版本）；
     *  - 或**内容集合**相同 → 同一批（两台设备各敲了同一场，id 各自动生成）。
     *
     * 少了第 2 条，两台设备各敲一条一模一样的考试会被永久判成「不一样」，
     * 于是每次自动上传都弹一次冲突框 —— 用户只会闭眼点「继续」。
     */
    fun sameExams(local: List<Exam>, remote: List<Exam>): Boolean =
        local.map(::examKey).toSet() == remote.map(::examKey).toSet() ||
            local.map(::contentKey).toSet() == remote.map(::contentKey).toSet()

    /**
     * 云端那份与本机那份在**本次会写的那几项**上是否一致。
     *
     * 只比勾选项是有意的：勾选项决定「写什么」，没勾的项上传/取回都不会碰，
     * 所以它们不同也不该拦住流程 —— 否则每次自动上传都会因为一项永远同步不了的内容
     * 弹一次框，用户只会闭眼点「继续」。
     *
     * 但**「一致」不能只说给用户听**：没勾的项如果确实不同，界面必须另说一句
     * （见 [skippedDifferences]），否则就变成「云端 4 场、本机 5 场，却说一致」。
     */
    fun sameContent(
        localExams: List<Exam>,
        localPrefs: SyncPrefs,
        remote: SyncBundle,
        scope: Set<SyncItem> = SyncScope.ALL,
    ): Boolean {
        if (SyncItem.EXAMS in scope && !sameExams(localExams, remote.manualExams)) return false
        // 云端没带设置时谈不上「设置不同」：旧包可能整组缺字段
        if (SyncItem.PREFS in scope && !remote.prefs.isEmpty && !samePrefs(localPrefs, remote.prefs)) {
            return false
        }
        return true
    }

    /**
     * 哪些**没勾选**的项其实两边不同。
     *
     * 用来给「一致」补一句实话。没有它，用户看到「云端与本机一致，不需要导入」，
     * 而云端明明有 4 场、本机 5 场 —— 这是本项目最难排查的一类错：不报错，
     * 只是说了假话。
     *
     * 返回的是给人看的短语，例如「手动考试（云端 4 场 / 本机 5 场）」。
     */
    fun skippedDifferences(
        localExams: List<Exam>,
        localPrefs: SyncPrefs,
        remote: SyncBundle,
        scope: Set<SyncItem> = SyncScope.ALL,
    ): List<String> = buildList {
        if (SyncItem.EXAMS !in scope && !sameExams(localExams, remote.manualExams)) {
            add("手动考试（云端 ${remote.manualExams.size} 场 / 本机 ${localExams.size} 场）")
        }
        if (SyncItem.PREFS !in scope && !remote.prefs.isEmpty && !samePrefs(localPrefs, remote.prefs)) {
            add("外观与设置")
        }
    }

    /** 同上，直接拿两份包比。 */
    fun sameContent(local: SyncBundle, remote: SyncBundle, scope: Set<SyncItem> = SyncScope.ALL): Boolean =
        sameContent(local.manualExams, local.prefs, remote, scope)

    /** 给人看的一句话：云端那份偏好是哪天的。 */
    fun freshnessLabel(remotePrefAt: Long, localPrefAt: Long): String {
        val fmt = DateTimeFormatter.ofPattern("M月d日 HH:mm")
        fun stamp(millis: Long): String = if (millis <= 0L) {
            "未知"
        } else {
            LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(millis), ZoneId.systemDefault()).format(fmt)
        }
        val remote = stamp(remotePrefAt)
        return when {
            localPrefAt <= 0L -> "云端设置来自 $remote"
            remotePrefAt > localPrefAt -> "云端设置来自 $remote，比本机新"
            remotePrefAt == localPrefAt -> "云端设置来自 $remote，与本机相同"
            else -> "云端设置来自 $remote，比本机旧（本机 ${stamp(localPrefAt)}）"
        }
    }

    /**
     * 合并时设置用哪一边：云端更新才默认用云端。
     *
     * 手动考试不需要选：两边各敲的都要留（见 [merge] 的并集）。
     */
    fun defaultRemoteItems(remote: SyncBundle, localPrefAt: Long): Set<SyncItem> =
        if (remote.prefAt > localPrefAt) setOf(SyncItem.PREFS) else emptySet()

    /**
     * 按项拼一份新包。
     *
     * - **手动考试取并集**：两台设备各敲的专业课考试都要留下，按「日期 + 开始时间 + 课程 + 备注」
     *   去重，同一场在两边都有时以本机那份为准；
     * - **偏好整份二选一**：逐字段拼会得到用户没设过的组合。
     */
    fun merge(local: SyncBundle, remote: SyncBundle, fromRemote: Set<SyncItem>): SyncBundle =
        SyncBundle(
            at = System.currentTimeMillis(),
            from = local.from,
            prefAt = if (SyncItem.PREFS in fromRemote) remote.prefAt else local.prefAt,
            manualExams = unionExams(local.manualExams, remote.manualExams),
            prefs = if (SyncItem.PREFS in fromRemote) remote.prefs else local.prefs,
        )

    /**
     * 两份手动考试取并集：本机那份优先，按日期时间排好。
     *
     * 去重有两道，缺一不可：
     *  1. **同 id**：同一个 id 只能是同一场考试的两个版本（一边改了时间），保留本机那份；
     *  2. **内容完全相同**：两台设备各自敲了同一场（id 各自动生成、互不相同），
     *     那是同一场考试，不该并排显示两条。
     *
     * 第 2 道以前没有：真机上就出现过两条一模一样的 XXX（同课程、同日期、同时间），
     * 只因为 id 不同就被当成两场。按 id 去重是对的，但**内容一样时 id 不该是理由**。
     */
    fun unionExams(local: List<Exam>, remote: List<Exam>): List<Exam> {
        val seenKeys = HashSet<String>()
        val seenContent = HashSet<String>()
        return (local + remote)
            .filter { exam ->
                // 同 id 或内容完全相同，都只留第一条（本机在前）
                seenKeys.add(examKey(exam)) && seenContent.add(contentKey(exam))
            }
            .sortedWith(compareBy({ it.date }, { it.startTime }))
            .map { it.copy(manual = true) }
    }

    /**
     * 一场考试的**内容身份**：不看 id，只看用户能看见的那几项。
     *
     * 用来识别「两台设备各敲了同一场」。刻意包含 `note`（期中 / 期末 / 补考）：
     * 同一门课同一天同一时段但备注不同，确实是两场（比如正考与补考排在一起）。
     */
    fun contentKey(exam: Exam): String = listOf(
        exam.date,
        exam.startTime,
        exam.endTime,
        exam.course.trim(),
        exam.place.trim(),
        exam.seat.trim(),
        exam.term,
        exam.note,
    ).joinToString("|")

    /**
     * 两份列表里「同一个 id、但内容不同」的那几场。
     *
     * 只用来在导入提示里说一句「N 场有冲突，已保留本机版本」。
     * 没有它，用户永远不知道自己另一台设备上的修改被丢了。
     */
    fun conflictingDuplicates(local: List<Exam>, remote: List<Exam>): List<Exam> {
        val localById = local.filter { it.id.isNotBlank() }.associateBy { it.id }
        return remote.filter { r ->
            val l = localById[r.id] ?: return@filter false
            l != r
        }
    }

    /**
     * 一场考试的身份：能拿去重的那几个字段。
     *
     * 有 `id` 用 `id`（同一场考试改了时间也还是同一场）；没有就按内容拼 ——
     * 手敲的考试本来就没有 id。**这个口径同时给 [unionExams] 与 [sameExams] 用**，
     * 两边各写一份迟早会不一致，「合并去重」与「是否一致」对不上。
     */
    fun examKey(exam: Exam): String = if (exam.id.isNotBlank()) {
        "id:${exam.id}"
    } else {
        "${exam.date}|${exam.startTime}|${exam.course}|${exam.note}"
    }
}
