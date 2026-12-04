package com.luolit.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.core.data.security.SecretStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [SecretStore] 凭证存储测试：
 *  - 旧版 `credentials` 键向 [SecretStore.Scope.Sso] 的迁移；
 *  - 损坏密文读取失败时不崩溃并自动清理；
 *  - [SecretStore.forget] / [SecretStore.forgetAll] 清除范围。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SecretStoreTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val prefs by lazy { context.getSharedPreferences("litkb-secret", Context.MODE_PRIVATE) }

    @Before
    fun reset() {
        prefs.edit().clear().commit()
    }

    @Test
    fun `旧版 credentials 自动迁移到 Scope_Sso 并移除旧键`() {
        prefs.edit().putString("credentials", "opaque-blob").commit()

        val store = SecretStore(context)
        assertTrue(store.has(SecretStore.Scope.Sso))
        assertFalse(prefs.contains("credentials"))
        assertEquals("opaque-blob", prefs.getString("credentials.sso", null))
    }

    @Test
    fun `损坏密文读取时返回 null 并自清理`() {
        prefs.edit().putString("credentials.edu", "not-valid-base64").commit()

        val store = SecretStore(context)
        assertTrue(store.has(SecretStore.Scope.Edu))
        assertNull(store.load(SecretStore.Scope.Edu))
        assertFalse(store.has(SecretStore.Scope.Edu))
    }

    @Test
    fun `forgetAll 同时清除 Sso 与 Edu 凭证`() {
        prefs.edit()
            .putString("credentials.sso", "a")
            .putString("credentials.edu", "b")
            .commit()

        val store = SecretStore(context)
        store.forgetAll()
        assertFalse(store.has(SecretStore.Scope.Sso))
        assertFalse(store.has(SecretStore.Scope.Edu))
    }
}
