package com.luolit.app.core.data.jw

import android.content.Context
import android.util.Log
import java.io.File
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 统一身份认证（CAS / 校园卡 / 寝室电费）诊断日志。
 *
 * 隐私边界：
 *  - **绝不记录** Cookie 明文值、密码、学号、姓名、卡号、ticket 原文；
 *  - 只记录 Cookie 键名（如 `JSESSIONID,TGC`）、域名与路径、HTTP 状态码、重定向目标域与耗时；
 *  - 写入应用私有目录 `files/auth-diag.log` 并限制在 [MAX_BYTES] 以内，超限自动截断保留最新一半。
 */
object AuthLog {

    private const val TAG = "AuthDiag"
    private const val FILE_NAME = "auth-diag.log"
    private const val MAX_BYTES = 256 * 1024
    private const val TRIM_KEEP_BYTES = 128 * 1024

    private val lock = Any()
    private val fmt = ThreadLocal.withInitial { SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US) }
    private val URL_JSESSIONID = Regex(""";jsessionid=[^/?#]*""", RegexOption.IGNORE_CASE)
    private val MSG_ACCOUNT_BRACKET = Regex("""(帐号|账号)\s*\[[^\]]+\]""")
    private val MSG_ID_BRACKET = Regex("""\[[A-Za-z]?\d{6,14}\]""")
    private val MSG_STU_ID = Regex("""\b[A-Za-z]\d{7,12}\b""")

    @Volatile
    private var logFile: File? = null

    fun attach(context: Context) {
        val dir = context.applicationContext?.filesDir ?: context.filesDir ?: return
        synchronized(lock) {
            if (logFile == null) {
                logFile = File(dir, FILE_NAME)
            }
        }
    }

    fun record(scope: String, message: String) {
        val safeMessage = sanitizeMessage(message)
        val stamp = fmt.get()?.format(Date()) ?: ""
        val line = "$stamp [$scope] $safeMessage"
        runCatching { Log.i(TAG, "[$scope] $safeMessage") }
        val file = logFile ?: return
        synchronized(lock) {
            runCatching {
                file.appendText("$line\n", Charsets.UTF_8)
                trimIfNeeded(file)
            }
        }
    }

    fun readAll(): String {
        val file = logFile ?: return ""
        return synchronized(lock) {
            runCatching {
                if (!file.exists()) "" else file.readText(Charsets.UTF_8)
            }.getOrDefault("")
        }
    }

    fun clear() {
        val file = logFile ?: return
        synchronized(lock) {
            runCatching {
                if (file.exists()) file.writeText("", Charsets.UTF_8)
            }
        }
    }

    /** 只提取 Cookie 键名（不记值），空串返回 "none"。 */
    fun cookieKeys(cookie: String?): String {
        if (cookie.isNullOrBlank()) return "none"
        val keys = cookie.split(';')
            .mapNotNull { part ->
                val eq = part.indexOf('=')
                val name = (if (eq >= 0) part.substring(0, eq) else part).trim()
                name.takeIf { it.isNotEmpty() }
            }
            .distinct()
        return if (keys.isEmpty()) "none" else keys.joinToString(",")
    }

    /** 脱敏 URL：仅保留 host + path，并标记是否携带 ticket/service 参数（不记录值）。 */
    fun sanitizeUrl(url: String?): String {
        if (url.isNullOrBlank()) return "empty"
        return runCatching {
            val uri = URI.create(url)
            val host = uri.host ?: "?"
            val rawPath = uri.rawPath.orEmpty().ifEmpty { "/" }
            val path = URL_JSESSIONID.replace(rawPath, ";jsessionid=***")
            val query = uri.rawQuery.orEmpty()
            val tags = buildList {
                if (query.contains("ticket=")) add("ticket")
                if (query.contains("service=")) add("service")
                if (query.contains("execution=")) add("execution")
            }
            if (tags.isEmpty()) "$host$path" else "$host$path?[${tags.joinToString(",")}]"
        }.getOrElse { "invalid-url" }
    }

    /** 脱敏错误消息里的学号/账号（如 `您的帐号[B24041316]已在别处登录`）。 */
    fun sanitizeMessage(message: String?): String {
        if (message.isNullOrBlank()) return ""
        return message
            .let { MSG_ACCOUNT_BRACKET.replace(it, "$1[***]") }
            .let { MSG_ID_BRACKET.replace(it, "[***]") }
            .let { MSG_STU_ID.replace(it, "***") }
    }

    private fun trimIfNeeded(file: File) {
        if (file.length() <= MAX_BYTES) return
        val bytes = file.readBytes()
        val start = (bytes.size - TRIM_KEEP_BYTES).coerceAtLeast(0)
        // 对齐到下一个换行符，避免截断在半行或 UTF-8 多字节中间
        var lineStart = start
        while (lineStart < bytes.size && bytes[lineStart] != '\n'.code.toByte()) {
            lineStart++
        }
        if (lineStart < bytes.size) lineStart++ else lineStart = start
        val kept = String(bytes, lineStart, bytes.size - lineStart, Charsets.UTF_8)
        file.writeText("... (older logs trimmed) ...\n$kept", Charsets.UTF_8)
    }
}
