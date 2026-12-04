package com.luolit.app.data

import android.content.Context
import com.luolit.app.core.data.security.SyncSecret
import org.json.JSONObject

/** 仅保存在本机，永不加入同步数据。 */
internal class CardPasswordVault(context: Context, name: String = "card_password_vault") {
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    fun read(): Pair<String, String>? = runCatching {
        val encrypted = prefs.getString("credentials", "").orEmpty()
        val data = JSONObject(SyncSecret.decrypt(encrypted))
        data.getString("username") to data.getString("password")
    }.getOrNull()

    fun save(username: String, password: String): Boolean {
        val json = JSONObject().put("username", username).put("password", password).toString()
        val encrypted = SyncSecret.encrypt(json)
        return encrypted.isNotEmpty() && prefs.edit().putString("credentials", encrypted).commit()
    }

    fun clear() { prefs.edit().clear().apply() }
}
