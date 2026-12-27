package com.luolit.app.core.data.security

import android.content.Context
import java.io.IOException
import org.json.JSONObject

/**
 * 自动登录凭证：账号密码用 [SyncSecret]（Android Keystore + AES-GCM）加密后存本机。
 *
 * **两套账号各存各的**，互不覆盖：
 *  - [Scope.Sso]：统一身份认证，用于校园卡（ecard）自动登录；
 *  - [Scope.Edu]：教务自有登录口（`/new/login`），用于教务自动登录。
 *
 * 旧版只有一份 `credentials`，语义上是统一身份认证，启动时迁移到 [Scope.Sso]。
 * 明文绝不落盘；换机、清 Keystore、卸载重装后旧密文解不开，就当没设置过，
 * 静默退回手动登录，不因为一条解不开的密文把启动卡住。
 */
class SecretStore(context: Context) {

    enum class Scope(internal val key: String) {
        Sso("credentials.sso"),
        Edu("credentials.edu"),
    }

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    init {
        migrateLegacy()
    }

    fun has(scope: Scope): Boolean = !prefs.getString(scope.key, null).isNullOrEmpty()

    /** @return 是否真的写进了磁盘。Keystore 不可用、磁盘写失败都返回 false。 */
    @Synchronized
    fun remember(scope: Scope, account: String, password: String): Boolean {
        val payload = JSONObject()
            .put("account", account)
            .put("password", password)
            .toString()
        val blob = SyncSecret.encrypt(payload)
        if (blob.isEmpty()) return false
        // 用 commit 而不是 apply：用户点完「保存」可能立刻杀进程或装新包，
        // apply 的异步写还没落盘就被带走，表现就是「每次安装保存的东西都没了」。
        return prefs.edit().putString(scope.key, blob).commit()
    }

    @Synchronized
    fun load(scope: Scope): Credentials? {
        val blob = prefs.getString(scope.key, null) ?: return null
        return try {
            val json = JSONObject(SyncSecret.decrypt(blob))
            val account = json.getString("account")
            val password = json.getString("password")
            if (account.isBlank() || password.isBlank()) null else Credentials(account, password)
        } catch (_: Exception) {
            forget(scope)
            null
        }
    }

    @Synchronized
    fun forget(scope: Scope) {
        if (!prefs.edit().remove(scope.key).commit()) throw IOException("无法清除本地凭证")
    }

    @Synchronized
    fun forgetAll() {
        val removed = prefs.edit()
            .remove(Scope.Sso.key)
            .remove(Scope.Edu.key)
            .remove(KEY_LEGACY)
            .commit()
        if (!removed) throw IOException("无法清除本地凭证")
    }

    data class Credentials(val account: String, val password: String)

    /** 旧版只有一个 `credentials`，按统一身份认证迁移。 */
    private fun migrateLegacy() {
        val legacy = prefs.getString(KEY_LEGACY, null) ?: return
        prefs.edit().apply {
            if (prefs.getString(Scope.Sso.key, null).isNullOrEmpty()) {
                putString(Scope.Sso.key, legacy)
            }
            remove(KEY_LEGACY)
        }.commit()
    }

    private companion object {
        const val PREFS = "litkb-secret"
        const val KEY_LEGACY = "credentials"
    }
}
