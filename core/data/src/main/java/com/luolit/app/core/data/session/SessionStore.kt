package com.luolit.app.core.data.session

import android.content.Context
import androidx.core.content.edit
import com.luolit.app.core.data.campus.XsfwService
import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.core.data.security.SyncSecret

//cookie 的加密 cookie 用 SyncSecret（Android Keystore 里一把不可导出的 AES-256，AES/GCM）加密后落盘。
//旧版是明文存 SharedPreferences，所以这里带一次迁移：第一次读到明文时加密写回、删掉原文。
class SessionStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    //明文（解密后）缓存，避免每次读 cookie 都动一次 Keystore。
    private val cache = HashMap<String, String>(4)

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
        set(value) = prefs.edit { putString(KEY_EDU_EVER_LOGGED_IN, if (value) "on" else "off") }

    val eduExpected: Boolean
        get() = loggedIn || sessionExpired || eduEverLoggedIn

    var eduCachePending: Boolean
        get() = num(KEY_EDU_CACHE_PENDING, 0L) != 0L
        set(value) = prefs.edit { putLong(KEY_EDU_CACHE_PENDING, if (value) 1L else 0L) }

    fun startEduSession(cookie: String) {
        eduCachePending = true
        eduEverLoggedIn = true
        this.cookie = cookie
        sessionExpired = false
    }

    fun expireEduSession() {
        eduCachePending = true
        cookie = ""
        sessionExpired = true
    }

    var sessionExpired: Boolean
        get() = num(KEY_EXPIRED, 0L) > 0L
        set(value) = prefs.edit { putLong(KEY_EXPIRED, if (value) System.currentTimeMillis() else 0L) }


    var userName: String
        get() = str(KEY_NAME)
        set(value) = prefs.edit { putString(KEY_NAME, value) }

    var userId: String
        get() = str(KEY_ID)
        set(value) = prefs.edit { putString(KEY_ID, value) }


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


    var zhydCookie: String
        get() = secret(KEY_ZHYD_COOKIE)
        set(value) { writeSecret(KEY_ZHYD_COOKIE, value) }

    val zhydBound: Boolean get() = zhydCookie.contains("JSESSIONID")


    fun clearCookie() {
        writeSecret(KEY_COOKIE, "")
        sessionExpired = false
        prefs.edit {
            remove(KEY_EXPIRED)
            remove(KEY_EDU_CACHE_PENDING)
            remove(KEY_EDU_EVER_LOGGED_IN)
        }
    }

    fun clearXsfw() {
        writeSecret(KEY_XSFW_COOKIE, "")
    }

    fun clearZhyd() {
        writeSecret(KEY_ZHYD_COOKIE, "")
    }

    fun clearCard() {
        writeSecret(KEY_CARD_COOKIE, "")
        prefs.edit { remove(KEY_CARD_EVER_BOUND) }
    }

    fun clearAll() {
        listOf(KEY_COOKIE, KEY_CARD_COOKIE, KEY_XSFW_COOKIE, KEY_ZHYD_COOKIE)
            .forEach { writeSecret(it, "") }
        prefs.edit {
            remove(KEY_EXPIRED)
            remove(KEY_EDU_CACHE_PENDING)
            remove(KEY_EDU_EVER_LOGGED_IN)
            remove(KEY_NAME)
            remove(KEY_ID)
        }
        secrets.forgetAll()
    }


    //迁移只发生一次，之后走缓存。
    private fun secret(key: String): String {
        cache[key]?.let { return it }

        val encrypted = prefs.getString(key + SUFFIX, null)
        if (!encrypted.isNullOrEmpty()) {
            val plain = SyncSecret.decrypt(encrypted)
            if (plain.isNotEmpty()) {
                cache[key] = plain
                return plain
            }
            prefs.edit { remove(key + SUFFIX) }
            return ""
        }

        val legacy = prefs.getString(key, null)
        if (legacy.isNullOrEmpty()) return ""

        writeSecret(key, legacy)
        return legacy
    }

    //false 表示 Keystore 不可用、退回了明文。
    private fun writeSecret(key: String, value: String): Boolean {
        cache[key] = value
        prefs.edit { remove(key) }
        if (value.isEmpty()) {
            prefs.edit { remove(key + SUFFIX) }
            return true
        }
        val blob = SyncSecret.encrypt(value)
        if (blob.isEmpty()) {
            prefs.edit().putString(key, value).commit()
            return false
        }
        return prefs.edit().putString(key + SUFFIX, blob).commit()
    }

    private fun str(key: String, def: String = ""): String = prefs.all[key] as? String ?: def

    private fun num(key: String, def: Long): Long = (prefs.all[key] as? Number)?.toLong() ?: def

    private companion object {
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
        const val KEY_ZHYD_COOKIE = "zhydCookie"
    }
}
