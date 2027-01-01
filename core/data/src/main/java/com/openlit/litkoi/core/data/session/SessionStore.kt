package com.openlit.litkoi.core.data.session

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.openlit.litkoi.core.data.campus.XsfwService
import com.openlit.litkoi.core.data.security.SecretStore
import com.openlit.litkoi.core.data.security.SyncSecret
import java.io.IOException

//cookie 的加密 cookie 用 SyncSecret（Android Keystore 里一把不可导出的 AES-256，AES/GCM）加密后落盘。
//旧版是明文存 SharedPreferences，所以这里带一次迁移：第一次读到明文时加密写回、删掉原文。
class SessionStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    //密文变化时丢弃解密缓存，其他 Store 写入的新会话立即可读。
    private data class CachedSecret(val encrypted: String, val plain: String)
    private val cache = HashMap<String, CachedSecret>(4)

    val secrets by lazy { SecretStore(appContext) }


    var cookie: String
        get() = secret(KEY_COOKIE)
        set(value) { writeSecret(KEY_COOKIE, value) }

    val loggedIn: Boolean get() = cookie.contains("JSESSIONID")

    var eduEverLoggedIn: Boolean
        get() = when (val raw = prefs.all[KEY_EDU_EVER_LOGGED_IN]) {
            is String -> raw == "on"
            is Number -> raw.toLong() > 0L
            is Boolean -> raw
            else -> false
        }
        set(value) = commit { putString(KEY_EDU_EVER_LOGGED_IN, if (value) "on" else "off") }

    val eduExpected: Boolean
        get() = loggedIn || sessionExpired || eduEverLoggedIn

    var eduCachePending: Boolean
        get() = num(KEY_EDU_CACHE_PENDING, 0L) != 0L
        set(value) = commit { putLong(KEY_EDU_CACHE_PENDING, if (value) 1L else 0L) }

    fun startEduSession(cookie: String) {
        writeSecret(KEY_COOKIE, cookie) {
            putLong(KEY_EDU_CACHE_PENDING, 1L)
            putString(KEY_EDU_EVER_LOGGED_IN, "on")
            remove(KEY_EXPIRED)
        }
    }

    fun renewEduSession(cookie: String) {
        writeSecret(KEY_COOKIE, cookie) {
            putString(KEY_EDU_EVER_LOGGED_IN, "on")
            remove(KEY_EXPIRED)
        }
    }

    fun expireEduSession() {
        writeSecret(KEY_COOKIE, "") {
            putLong(KEY_EDU_CACHE_PENDING, 1L)
            putLong(KEY_EXPIRED, System.currentTimeMillis())
        }
    }

    var sessionExpired: Boolean
        get() = num(KEY_EXPIRED, 0L) > 0L
        set(value) = commit { putLong(KEY_EXPIRED, if (value) System.currentTimeMillis() else 0L) }


    var userName: String
        get() = str(KEY_NAME)
        set(value) = commit { putString(KEY_NAME, value) }

    var userId: String
        get() = str(KEY_ID)
        set(value) = commit { putString(KEY_ID, value) }


    var cardCookie: String
        get() = secret(KEY_CARD_COOKIE)
        set(value) { writeSecret(KEY_CARD_COOKIE, value) }

    val cardBound: Boolean get() = cardCookie.contains("JSESSIONID")

    //写回统一用 "on"/"off"：与同文件其他开关一致，也让上面那段兼容只承担「认老数据」。
    var cardEverBound: Boolean
        get() = when (val raw = prefs.all[KEY_CARD_EVER_BOUND]) {
            is String -> raw == "on"
            is Number -> raw.toLong() > 0L
            is Boolean -> raw
            else -> false
        }
        set(value) = prefs.edit { putString(KEY_CARD_EVER_BOUND, if (value) "on" else "off") }

    val casFingerprint: String
        get() = str(KEY_CAS_FINGERPRINT).ifBlank {
            val random = java.security.SecureRandom()
            val value = buildString(32) {
                repeat(32) { append("0123456789abcdef"[random.nextInt(16)]) }
            }
            prefs.edit { putString(KEY_CAS_FINGERPRINT, value) }
            value
        }


    var xsfwCookie: String
        get() = secret(KEY_XSFW_COOKIE)
        set(value) { writeSecret(KEY_XSFW_COOKIE, value) }

    val xsfwBound: Boolean get() = XsfwService.hasSession(xsfwCookie)


    var attendanceCookie: String
        get() = secret(KEY_ATTENDANCE_COOKIE)
        set(value) { writeSecret(KEY_ATTENDANCE_COOKIE, value) }

    val attendanceBound: Boolean get() = XsfwService.hasSession(attendanceCookie)


    var zhydCookie: String
        get() = secret(KEY_ZHYD_COOKIE)
        set(value) { writeSecret(KEY_ZHYD_COOKIE, value) }

    val zhydBound: Boolean get() = zhydCookie.contains("JSESSIONID")


    fun clearCookie() {
        writeSecret(KEY_COOKIE, "") {
            remove(KEY_EXPIRED)
            remove(KEY_EDU_CACHE_PENDING)
            remove(KEY_EDU_EVER_LOGGED_IN)
        }
    }

    fun clearXsfw() {
        writeSecret(KEY_XSFW_COOKIE, "")
    }

    fun clearAttendance() {
        writeSecret(KEY_ATTENDANCE_COOKIE, "")
    }

    fun clearZhyd() {
        writeSecret(KEY_ZHYD_COOKIE, "")
    }

    fun clearCard() {
        writeSecret(KEY_CARD_COOKIE, "") { remove(KEY_CARD_EVER_BOUND) }
    }

    fun clearAll() {
        clearSecrets(listOf(KEY_COOKIE, KEY_CARD_COOKIE, KEY_XSFW_COOKIE, KEY_ATTENDANCE_COOKIE, KEY_ZHYD_COOKIE)) {
            remove(KEY_EXPIRED)
            remove(KEY_EDU_CACHE_PENDING)
            remove(KEY_EDU_EVER_LOGGED_IN)
            remove(KEY_NAME)
            remove(KEY_ID)
        }
        secrets.forgetAll()
    }


    private fun secret(key: String): String = synchronized(secretLock) {
        val encrypted = prefs.getString(key + SUFFIX, null)
        if (!encrypted.isNullOrEmpty()) {
            cache[key]?.takeIf { it.encrypted == encrypted }?.let { return@synchronized it.plain }
            val plain = SyncSecret.decrypt(encrypted)
            if (plain.isNotEmpty()) {
                cache[key] = CachedSecret(encrypted, plain)
                return@synchronized plain
            }
            cache.remove(key)
            return@synchronized ""
        }
        cache.remove(key)
        val legacy = prefs.getString(key, null)
        if (legacy.isNullOrEmpty()) return@synchronized ""
        if (prefs.contains(key)) {
            val blob = SyncSecret.encrypt(legacy)
            if (blob.isNotEmpty()) {
                commit { remove(key); putString(key + SUFFIX, blob) }
                cache[key] = CachedSecret(blob, legacy)
            }
        }
        legacy
    }

    private fun writeSecret(
        key: String,
        value: String,
        extra: SharedPreferences.Editor.() -> Unit = {},
    ) = synchronized(secretLock) {
        cache.remove(key)
        val blob = if (value.isEmpty()) "" else SyncSecret.encrypt(value)
        commit {
            remove(key)
            remove(key + SUFFIX)
            if (blob.isNotEmpty()) putString(key + SUFFIX, blob)
            else if (value.isNotEmpty()) putString(key, value)
            extra()
        }
        if (blob.isNotEmpty()) cache[key] = CachedSecret(blob, value)
        Unit
    }

    private fun clearSecrets(keys: List<String>, extra: SharedPreferences.Editor.() -> Unit) {
        synchronized(secretLock) {
            keys.forEach(cache::remove)
            commit {
                keys.forEach {
                    remove(it)
                    remove(it + SUFFIX)
                }
                extra()
            }
        }
    }

    private fun commit(change: SharedPreferences.Editor.() -> Unit) {
        if (!prefs.edit().apply(change).commit()) throw IOException("无法保存本机会话")
    }

    private fun str(key: String, def: String = ""): String = prefs.all[key] as? String ?: def

    private fun num(key: String, def: Long): Long = (prefs.all[key] as? Number)?.toLong() ?: def

    private companion object {
        val secretLock = Any()
        const val FILE = "litkb"
        const val SUFFIX = ".enc"
        const val KEY_COOKIE = "cookie"
        const val KEY_EXPIRED = "sessionExpired"
        const val KEY_EDU_CACHE_PENDING = "eduCachePending"
        const val KEY_EDU_EVER_LOGGED_IN = "eduEverLoggedIn"
        const val KEY_NAME = "userName"
        const val KEY_ID = "userId"
        const val KEY_CARD_COOKIE = "cardCookie"
        const val KEY_CARD_EVER_BOUND = "cardEverBound"
        const val KEY_CAS_FINGERPRINT = "casFingerprint"
        const val KEY_XSFW_COOKIE = "xsfwCookie"
        const val KEY_ATTENDANCE_COOKIE = "attendanceCookie"
        const val KEY_ZHYD_COOKIE = "zhydCookie"
    }
}
