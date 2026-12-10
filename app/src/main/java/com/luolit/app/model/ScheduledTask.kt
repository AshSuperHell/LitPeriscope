package com.luolit.app.model

import kotlinx.serialization.Serializable
import java.net.URI

@Serializable
data class ScheduledTask(
    val id: String = "",
    val name: String = "",
    val startDay: Long,
    val endDay: Long = startDay,
    val time: String = "",
    val category: String = "",
    val note: String = "",
    val target: String = "",
    val targetIsApp: Boolean = false,
    val completedDays: Set<Long> = emptySet(),
) {
    fun occursOn(day: Long): Boolean = day in startDay..endDay

    fun overlaps(from: Long, to: Long): Boolean = startDay <= to && endDay >= from

    fun withCompletion(day: Long, done: Boolean): ScheduledTask {
        if (!occursOn(day)) return this
        return copy(completedDays = if (done) completedDays + day else completedDays - day)
    }

    fun validationError(): String? = when {
        name.isBlank() -> "请填写任务名称"
        endDay < startDay -> "结束日期须晚于或等于开始日期"
        target.isBlank() -> null
        targetIsApp && !PACKAGE_NAME.matches(target.trim()) -> "请输入有效的应用包名"
        !targetIsApp && !isWebUrl(target.trim()) -> "请输入以 https:// 或 http:// 开头的完整网址"
        else -> null
    }

    companion object {
        private val PACKAGE_NAME = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)*")

        private fun isWebUrl(text: String): Boolean = runCatching {
            val uri = URI(text)
            (uri.scheme.equals("https", ignoreCase = true) || uri.scheme.equals("http", ignoreCase = true)) &&
                !uri.host.isNullOrBlank()
        }.getOrDefault(false)
    }
}
