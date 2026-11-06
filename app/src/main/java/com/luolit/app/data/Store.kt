package com.luolit.app.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 应用私有存储。
 *
 * 登录态 Cookie 单独放在一个不是备份范围内的文件里；课表快照可能有几十 KB，
 * 用文件存而不是 SharedPreferences，避免在主线程做一次大字符串解析。
 */
class Store(private val context: Context) {

    private val prefs = context.getSharedPreferences("litkb", Context.MODE_PRIVATE)
    private val dataFile = File(context.filesDir, "snapshot.json")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    var cookie: String
        get() = prefs.getString(KEY_COOKIE, "").orEmpty()
        set(value) = prefs.edit { putString(KEY_COOKIE, value) }

    val loggedIn: Boolean get() = cookie.contains("JSESSIONID")

    var theme: String
        get() = prefs.getString(KEY_THEME, "system") ?: "system"
        set(value) = prefs.edit { putString(KEY_THEME, value) }

    var fontScale: String
        get() = prefs.getString(KEY_FONT, "Large") ?: "Large"
        set(value) = prefs.edit { putString(KEY_FONT, value) }

    var userName: String
        get() = prefs.getString(KEY_NAME, "").orEmpty()
        set(value) = prefs.edit { putString(KEY_NAME, value) }

    var userId: String
        get() = prefs.getString(KEY_ID, "").orEmpty()
        set(value) = prefs.edit { putString(KEY_ID, value) }

    var dataAt: Long
        get() = prefs.getLong(KEY_AT, 0L)
        set(value) = prefs.edit { putLong(KEY_AT, value) }

    fun readSnapshot(): Snapshot? {
        if (!dataFile.exists()) return null
        return runCatching { json.decodeFromString<Snapshot>(dataFile.readText()) }.getOrNull()
    }

    fun writeSnapshot(snapshot: Snapshot) {
        runCatching { dataFile.writeText(json.encodeToString(Snapshot.serializer(), snapshot)) }
        dataAt = System.currentTimeMillis()
        userName = snapshot.user.name
        userId = snapshot.user.id
        com.luolit.app.widget.ScheduleWidget.refresh(context)
    }

    fun clearData() {
        runCatching { dataFile.delete() }
        prefs.edit { remove(KEY_AT) }
        com.luolit.app.widget.ScheduleWidget.refresh(context)
    }

    fun clearCookie() {
        prefs.edit { remove(KEY_COOKIE) }
    }

    fun clearAll() {
        clearData()
        prefs.edit { clear() }
    }

    private companion object {
        const val KEY_COOKIE = "cookie"
        const val KEY_THEME = "theme"
        const val KEY_FONT = "fontScale"
        const val KEY_NAME = "userName"
        const val KEY_ID = "userId"
        const val KEY_AT = "dataAt"
    }
}
