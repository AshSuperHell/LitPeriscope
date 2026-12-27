package com.luolit.app.core.data.session

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.luolit.app.core.data.campus.XsfwService
import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.core.data.security.SyncSecret
import java.io.IOException

/**
 * 登录凭据：教务 cookie、校园卡 cookie、查寝 cookie、电费 cookie、账号信息。
 *
 * 与偏好分开的理由不是「文件要分开」，而是**清理时机不同**：退出登录要清掉这里的一切，
 * 但主题、字号、页面排布得留着；反过来同步偏好包时不能把凭据带出去。
 *
 * ## cookie 的加密
 *
 * cookie 用 [SyncSecret]（Android Keystore 里一把不可导出的 AES-256，AES/GCM）加密后落盘。
 * 教务 cookie 本身就是登录态，拿到它等于能看这个人的成绩课表；校园卡 cookie 同理。
 * 旧版是明文存 SharedPreferences，所以这里带一次迁移：第一次读到明文时加密写回、删掉原文。
 *
 * 解密结果在内存里缓存一份——Keystore 加解密比读字符串慢一个量级，
 * 而 [loggedIn] 这类判断在界面重组时会被频繁读。
 */
class SessionStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** 明文（解密后）缓存，避免每次读 cookie 都动一次 Keystore。 */
    private data class CachedSecret(val encrypted: String, val plain: String)
    private val cache = HashMap<String, CachedSecret>(4)

    /** 自动登录用的学号/密码（独立文件 + 独立 Keystore 别名）。 */
    val secrets by lazy { SecretStore(appContext) }

    /* ---- 教务 --------------------------------------------------------- */

    var cookie: String
        get() = secret(KEY_COOKIE)
        set(value) { writeSecret(KEY_COOKIE, value) }

    val loggedIn: Boolean get() = cookie.contains("JSESSIONID")

    /** 新会话首次拉取完成前，磁盘上的快照仍属于原来的数据来源。 */
    var eduCachePending: Boolean
        get() = num(KEY_EDU_CACHE_PENDING, 0L) != 0L
        set(value) = commit { putLong(KEY_EDU_CACHE_PENDING, if (value) 1L else 0L) }

    fun startEduSession(cookie: String) {
        writeSecret(KEY_COOKIE, cookie) {
            putLong(KEY_EDU_CACHE_PENDING, 1L)
            remove(KEY_EXPIRED)
        }
    }

    fun expireEduSession() {
        writeSecret(KEY_COOKIE, "") {
            putLong(KEY_EDU_CACHE_PENDING, 1L)
            putLong(KEY_EXPIRED, System.currentTimeMillis())
        }
    }

    /**
     * 登录态被判失效过（教务返回未登录）。
     *
     * 单独记一个标记而不是靠「cookie 为空」推断：401 之后 cookie 已经清掉，
     * 但缓存数据还留着，重新打开时要能认出「这是只读浏览」而不是「从没登录过」。
     */
    var sessionExpired: Boolean
        get() = num(KEY_EXPIRED, 0L) > 0L
        set(value) = commit { putLong(KEY_EXPIRED, if (value) System.currentTimeMillis() else 0L) }

    /* ---- 账号信息 ----------------------------------------------------- */

    var userName: String
        get() = str(KEY_NAME)
        set(value) = commit { putString(KEY_NAME, value) }

    var userId: String
        get() = str(KEY_ID)
        set(value) = commit { putString(KEY_ID, value) }

    /* ---- 校园卡（一校通） ---------------------------------------------- */

    var cardCookie: String
        get() = secret(KEY_CARD_COOKIE)
        set(value) { writeSecret(KEY_CARD_COOKIE, value) }

    val cardBound: Boolean get() = cardCookie.contains("JSESSIONID")

    /**
     * 绑定过就算 true，解绑也不清——用来区分「从没绑过」和「绑过但解绑了」。
     *
     * **读取必须同时兼容 `"on"` 与数字**。这一项历来存的是 `"on"/"off"`（与 [PreferenceStore]
     * 里那些开关同一套写法），但拆 Store 时这一处被误改成 `putLong(...)`，于是老用户的
     * `"on"` 在新代码里读成 `false` —— 表现是「明明绑过卡，刷新时却完全不判校园卡」。
     * 只改回读 `"on"` 又会把已经被写成 `1L` 的机器判成 `false`，所以两种都要认。
     *
     * 写回统一用 `"on"/"off"`：与同文件其他开关一致，也让上面那段兼容只承担「认老数据」。
     */
    var cardEverBound: Boolean
        get() = when (val raw = prefs.all[KEY_CARD_EVER_BOUND]) {
            is String -> raw == "on"
            is Number -> raw.toLong() > 0L
            is Boolean -> raw
            else -> false
        }
        set(value) = prefs.edit { putString(KEY_CARD_EVER_BOUND, if (value) "on" else "off") }

    /**
     * 统一身份认证页面的设备指纹，自动重登时复用同一个「浏览器」。
     *
     * 服务端按它区分「同一台设备」，每次登录都变会被当成异常设备；
     * 首次使用时生成一次后落盘，退出登录也不清——它描述的是设备，不是账号。
     */
    val casFingerprint: String
        get() = str(KEY_CAS_FINGERPRINT).ifBlank {
            val random = java.security.SecureRandom()
            val value = buildString(32) {
                repeat(32) { append("0123456789abcdef"[random.nextInt(16)]) }
            }
            prefs.edit { putString(KEY_CAS_FINGERPRINT, value) }
            value
        }

    /* ---- 查寝（xsfw） -------------------------------------------------- */

    var xsfwCookie: String
        get() = secret(KEY_XSFW_COOKIE)
        set(value) { writeSecret(KEY_XSFW_COOKIE, value) }

    val xsfwBound: Boolean get() = XsfwService.hasSession(xsfwCookie)

    /* ---- 电费（zhyd） -------------------------------------------------- */

    var zhydCookie: String
        get() = secret(KEY_ZHYD_COOKIE)
        set(value) { writeSecret(KEY_ZHYD_COOKIE, value) }

    val zhydBound: Boolean get() = zhydCookie.contains("JSESSIONID")

    /* ---- 清理 --------------------------------------------------------- */

    /** 退出教务登录：清 cookie 与失效标记，保留缓存数据（下次登录前仍可只读浏览）。 */
    fun clearCookie() {
        writeSecret(KEY_COOKIE, "") {
            remove(KEY_EXPIRED)
            remove(KEY_EDU_CACHE_PENDING)
        }
    }

    fun clearXsfw() {
        writeSecret(KEY_XSFW_COOKIE, "")
    }

    fun clearZhyd() {
        writeSecret(KEY_ZHYD_COOKIE, "")
    }

    fun clearCard() {
        writeSecret(KEY_CARD_COOKIE, "") { remove(KEY_CARD_EVER_BOUND) }
    }

    /** 清掉所有凭据（换人登录、彻底退出）。缓存与偏好不在这里清。 */
    fun clearAll() {
        clearSecrets(listOf(KEY_COOKIE, KEY_CARD_COOKIE, KEY_XSFW_COOKIE, KEY_ZHYD_COOKIE)) {
            remove(KEY_EXPIRED)
            remove(KEY_EDU_CACHE_PENDING)
            remove(KEY_NAME)
            remove(KEY_ID)
        }
        secrets.forgetAll()
    }

    /* ---- 加密存储 ----------------------------------------------------- */

    /**
     * 读一个凭据。
     *
     * 优先读密文槽（`<key>.enc`）；没有密文但存在明文旧值时就地迁移——
     * 加密写回、删掉明文。迁移只发生一次，之后走缓存。
     */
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
        /** 与偏好共用同一个文件，老数据不需要迁移就能读到。 */
        const val FILE = "litkb"
        const val SUFFIX = ".enc"
        const val KEY_COOKIE = "cookie"
        const val KEY_EXPIRED = "sessionExpired"
        const val KEY_EDU_CACHE_PENDING = "eduCachePending"
        const val KEY_NAME = "userName"
        const val KEY_ID = "userId"
        const val KEY_CARD_COOKIE = "cardCookie"
        const val KEY_CARD_EVER_BOUND = "cardEverBound"
        const val KEY_CAS_FINGERPRINT = "casFingerprint"
        const val KEY_XSFW_COOKIE = "xsfwCookie"
        const val KEY_ZHYD_COOKIE = "zhydCookie"
    }
}
