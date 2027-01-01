package com.openlit.litkoi.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.openlit.litkoi.core.data.security.SecretStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

//损坏密文读取失败时不崩溃并自动清理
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
        prefs.edit().putString("credentials.sso", "not-valid-base64").commit()

        val store = SecretStore(context)
        assertTrue(store.has(SecretStore.Scope.Sso))
        assertNull(store.load(SecretStore.Scope.Sso))
        assertFalse(store.has(SecretStore.Scope.Sso))
    }

    @Test
    fun `forgetAll 清除 Sso 凭证与遗留键`() {
        prefs.edit()
            .putString("credentials.sso", "a")
            .putString("credentials", "legacy")
            .commit()

        val store = SecretStore(context)
        store.forgetAll()
        assertFalse(store.has(SecretStore.Scope.Sso))
        assertFalse(prefs.contains("credentials"))
    }
}
