package com.openlit.litkoi.core.data.sync

import com.openlit.litkoi.core.model.Exam
import com.openlit.litkoi.core.model.Span
import com.openlit.litkoi.core.model.Term
import com.openlit.litkoi.core.model.User
import com.openlit.litkoi.core.model.Week
import java.security.MessageDigest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

//三个通道分开存：一个文件装多类数据时，一处变化会整包判断和重传。
enum class SyncChannel(val key: String, val file: String, val label: String) {
    Exams("exams", "luolit-exams.json", "手动考试"),
    Prefs("prefs", "luolit-prefs.json", "外观与设置"),
    Timetable("timetable", "luolit-timetable.json", "课程表"),
    ;

    val recordsFile: String get() = file.removeSuffix(".json") + "-v2.json"

    private val writerPrefix: String get() = recordsFile.removeSuffix(".json") + "-"

    fun writerFile(writerId: String): String = "$writerPrefix$writerId.json"
    fun isWriterFile(name: String): Boolean =
        name.startsWith(writerPrefix) && name.endsWith(".json") &&
            name.removePrefix(writerPrefix).removeSuffix(".json").matches(WriterId)

    private companion object {
        val WriterId = Regex("[0-9a-f]{32}")
    }
}

//只有接收方清，上传方自己不碰，否则窗口短到另一台设备还没醒就过期了。
//标记参与内容哈希（见 SyncCodec.hashExams 的注释），否则内容没变时接收方会认为「云端没变」，按本地覆盖云端，根本看不到这条指令。
interface CoverNext {
    val coverNext: String
}

@Serializable
data class ExamSync(
    @SerialName("v") val version: Int = 1,
    @SerialName("at") val at: Long = 0L,
    @SerialName("from") val from: String = "",
    //编号而不是布尔：接收方清完要把「已执行过哪条」记住，否则上传方还没清掉时，同一个接收方会反复执行同一条指令。
    @SerialName("coverNext") override val coverNext: String = "",
    val exams: List<Exam> = emptyList(),
) : CoverNext

@Serializable
data class PrefSync(
    @SerialName("v") val version: Int = 1,
    @SerialName("at") val at: Long = 0L,
    @SerialName("from") val from: String = "",
    @SerialName("coverNext") override val coverNext: String = "",
    val prefs: SyncPrefs = SyncPrefs(),
) : CoverNext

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
    val hasLessons: Boolean get() = weeks.any { it.lessons.isNotEmpty() }
}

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

    fun hashExams(value: ExamSync): String = sha256(encodeExams(value.copy(at = 0L, from = "")))

    fun hashPrefs(value: PrefSync): String = sha256(encodePrefs(value.copy(at = 0L, from = "")))

    fun hashTimetable(value: TimetableSync): String =
        sha256(encodeTimetable(value.copy(at = 0L, from = "")))

    fun newCoverId(): String = java.util.UUID.randomUUID().toString().replace("-", "").take(12)

    fun sha256(text: String): String {
        if (text.isBlank()) return ""
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
