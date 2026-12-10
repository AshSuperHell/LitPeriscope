package com.luolit.app.core.data.sync

import com.luolit.app.core.model.Exam
import com.luolit.app.core.model.Span
import com.luolit.app.core.model.Term
import com.luolit.app.core.model.User
import com.luolit.app.core.model.Week
import java.security.MessageDigest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 三类同步数据**分开存、分开判断、分开传**。
 *
 * 为什么拆开：一个文件装三样东西时，云端文件一变就不知道是哪一类变了，
 * 只能三样一起判断、一起弹框 —— 改个主题会重传整份考试，考试合并完还要
 * 纠缠设置用哪边。拆开之后每一类有自己的基线和自己的规则，互不干扰。
 *
 * | 通道 | 文件 | 云端变了怎么办 |
 * |---|---|---|
 * | [Exams] | `luolit-exams.json` | 并集，自动 |
 * | [Prefs] | `luolit-prefs.json` | 弹二选一（设置没法合并） |
 * | [Timetable] | `luolit-timetable.json` | 云端覆盖本地（教务数据以云端为准） |
 *
 * 课程表也进同步包：另一台设备不登录教务，只靠网盘就能看到课表。
 * 代价是那边的课表是「上次同步时的样子」，不会自己刷新。
 */
enum class SyncChannel(val key: String, val file: String, val label: String) {
    Exams("exams", "luolit-exams.json", "手动考试"),
    Prefs("prefs", "luolit-prefs.json", "外观与设置"),
    Timetable("timetable", "luolit-timetable.json", "课程表"),
    ;

    /** 旧客户端仍可读取旧文件，但无法覆盖逐条同步的版本。 */
    val recordsFile: String get() = file.removeSuffix(".json") + "-v2.json"

    /** 不提供强 ETag 的服务器按安装实例存文件，每个实例只写自己那份。 */
    private val writerPrefix: String get() = recordsFile.removeSuffix(".json") + "-"

    fun writerFile(writerId: String): String = "$writerPrefix$writerId.json"
    fun isWriterFile(name: String): Boolean =
        name.startsWith(writerPrefix) && name.endsWith(".json") &&
            name.removePrefix(writerPrefix).removeSuffix(".json").matches(WriterId)

    private companion object {
        val WriterId = Regex("[0-9a-f]{32}")
    }
}

/**
 * 一次性覆盖指令。
 *
 * 用户在设置里点「上传本机」，意思不只是「把我这份传上去」，还包括
 * **「我删掉的东西，别的设备也要跟着删」** —— 单纯上传做不到这点：另一台设备
 * 拿到的云端内容与它自己的基线不一致，按规则会走并集，被删的那条又被并回来。
 *
 * 所以上传时打一个标记，**接收方**看到它就把云端内容整份盖到本机、然后清掉标记。
 * 只有接收方清，上传方自己不碰 —— 否则窗口短到另一台设备还没醒就过期了。
 *
 * 标记参与内容哈希（见 [SyncCodec.hashExams] 的注释），否则内容没变时
 * 接收方会认为「云端没变」，按本地覆盖云端，根本看不到这条指令。
 */
interface CoverNext {
    /** 非空 = 这是一条覆盖指令，值是指令编号，用来识别「同一条指令已经执行过」。 */
    val coverNext: String
}

/** 手动考试通道。 */
@Serializable
data class ExamSync(
    @SerialName("v") val version: Int = 1,
    /** 打包时刻。**不参与内容哈希**，也不参与新旧判断。 */
    @SerialName("at") val at: Long = 0L,
    /** 打包它的设备名，只用于界面显示。 */
    @SerialName("from") val from: String = "",
    /**
     * 非空 = 一次性覆盖指令（见 [CoverNext]）。
     *
     * 编号而不是布尔：接收方清完要把「已执行过哪条」记住，否则上传方还没清掉时，
     * 同一个接收方会反复执行同一条指令。
     */
    @SerialName("coverNext") override val coverNext: String = "",
    val exams: List<Exam> = emptyList(),
) : CoverNext

/** 设置通道。 */
@Serializable
data class PrefSync(
    @SerialName("v") val version: Int = 1,
    @SerialName("at") val at: Long = 0L,
    @SerialName("from") val from: String = "",
    @SerialName("coverNext") override val coverNext: String = "",
    val prefs: SyncPrefs = SyncPrefs(),
) : CoverNext

/** 课程表通道：只放展示需要的字段，不含成绩与登录态。 */
@Serializable
data class TimetableSync(
    @SerialName("v") val version: Int = 1,
    @SerialName("at") val at: Long = 0L,
    @SerialName("from") val from: String = "",
    @SerialName("coverNext") override val coverNext: String = "",
    val term: Term = Term(),
    val currentWeek: Int = 0,
    val today: String = "",
    val span: Span = Span(),
    val weeks: List<Week> = emptyList(),
    val user: User = User(),
) : CoverNext {
    /** 有没有真正的课表内容；空课表不该覆盖云端。 */
    val hasLessons: Boolean get() = weeks.any { it.lessons.isNotEmpty() }
}

/**
 * 通道的序列化与**内容哈希**。
 *
 * 哈希只算内容：`at` 与 `from` 一律先清零再算。少了这一步，内容一个字没改、
 * 只是重新打包一次，哈希就变了 —— 会被误判成「云端被别的设备改过」，
 * 于是该覆盖的时候走了合并，用户刚删掉的考试又被并集加回来。
 */
object SyncCodec {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    fun encodeExams(value: ExamSync): String = json.encodeToString(ExamSync.serializer(), value)

    fun encodePrefs(value: PrefSync): String = json.encodeToString(PrefSync.serializer(), value)

    fun encodeTimetable(value: TimetableSync): String =
        json.encodeToString(TimetableSync.serializer(), value)

    fun decodeExams(text: String): ExamSync? =
        runCatching { json.decodeFromString(ExamSync.serializer(), text) }.getOrNull()

    fun decodePrefs(text: String): PrefSync? =
        runCatching { json.decodeFromString(PrefSync.serializer(), text) }.getOrNull()

    fun decodeTimetable(text: String): TimetableSync? =
        runCatching { json.decodeFromString(TimetableSync.serializer(), text) }.getOrNull()

    /** 内容哈希：打包时刻与设备名不参与。 */
    fun hashExams(value: ExamSync): String = sha256(encodeExams(value.copy(at = 0L, from = "")))

    fun hashPrefs(value: PrefSync): String = sha256(encodePrefs(value.copy(at = 0L, from = "")))

    fun hashTimetable(value: TimetableSync): String =
        sha256(encodeTimetable(value.copy(at = 0L, from = "")))

    /**
     * 生成一条新的覆盖指令编号。
     *
     * 用随机串而不是布尔：接收方要记住「哪条指令已经执行过」，
     * 布尔值无法区分「这是新的指令」和「上一条还没清掉」。
     */
    fun newCoverId(): String = java.util.UUID.randomUUID().toString().replace("-", "").take(12)

    /** 空内容返回空串（云端没有文件时用）。 */
    fun sha256(text: String): String {
        if (text.isBlank()) return ""
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
