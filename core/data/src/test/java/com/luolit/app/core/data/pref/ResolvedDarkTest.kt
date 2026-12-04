package com.luolit.app.core.data.pref

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [PreferenceStore.resolvedDark] / [PreferenceStore.resolvedDarkOrNull]。
 *
 * 这两个字段是**界面算好深浅、小组件照着画**的接口。它存在的理由是一个真机上
 * 复现过的 bug：小组件自己读 `resources.configuration.uiMode` 判断系统深不深，
 * 在后台渲染路径上读到旧值 —— 「跟随系统 + 系统深色」时桌面卡片一直是白的，
 * 而显式选「深色」又正常。
 *
 * 所以这里测两件事：
 *
 * 1. 写进去什么就读出什么（不许像 `cardEverBound` 那样搬运时把类型改错）。
 * 2. 没写过时 `resolvedDarkOrNull` 必须是 `null`，不能是 `false` ——
 *    小组件要能区分「界面说过是浅色」和「界面还没说过」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ResolvedDarkTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun freshStore(): PreferenceStore {
        // 每个用例都从一个干净的偏好文件开始，避免互相污染
        context.getSharedPreferences("litkb", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
        return PreferenceStore(context)
    }

    @Test
    fun `没写过时 resolvedDarkOrNull 是 null 而不是 false`() {
        val store = freshStore()
        assertNull("没写过就必须是 null，否则小组件无法区分「没说过」和「说是浅色」", store.resolvedDarkOrNull)
    }

    @Test
    fun `没写过时 resolvedDark 回落到浅色`() {
        val store = freshStore()
        assertFalse("兜底应当是浅色，与界面默认值一致", store.resolvedDark)
    }

    @Test
    fun `写入深色后两个读取口一致`() {
        val store = freshStore()
        store.resolvedDark = true
        assertEquals("写入后必须有值", true, store.resolvedDarkOrNull)
        assertTrue(store.resolvedDark)
    }

    @Test
    fun `写入浅色后两个读取口一致`() {
        val store = freshStore()
        store.resolvedDark = true
        store.resolvedDark = false
        assertEquals("从深改浅也必须能读出来", false, store.resolvedDarkOrNull)
        assertFalse(store.resolvedDark)
    }

    /**
     * 值必须是可读的字符串，不能为了省事写 long。
     *
     * 这个项目踩过一次同类坑：`cardEverBound` 从 `putString("on"/"off")` 被改成
     * `putLong(1L/0L)`，读端还在 `num()`，`"on"` 被读成 `false` —— 不崩溃、不报错，
     * 只是登录状态判定静默错掉。偏好搬运最容易出这种事。
     */
    @Test
    fun `落盘的是可读字符串而不是数字`() {
        val store = freshStore()
        store.resolvedDark = true
        val raw = context.getSharedPreferences("litkb", android.content.Context.MODE_PRIVATE)
            .all["resolvedDark"]
        assertEquals("要存成 \"dark\" 这样的字符串", "dark", raw)
    }

    /** 存储层不做大小写与空白敏感判断，容错读回来。 */
    @Test
    fun `大小写和空白不影响读取`() {
        val store = freshStore()
        context.getSharedPreferences("litkb", android.content.Context.MODE_PRIVATE)
            .edit().putString("resolvedDark", "  DARK ").commit()
        assertEquals("容忍大小写与空白", true, store.resolvedDarkOrNull)
    }

    /** 写坏了的值按「没写过」处理，不能让小组件崩在桌面上。 */
    @Test
    fun `无法识别的值当作没写过`() {
        val store = freshStore()
        context.getSharedPreferences("litkb", android.content.Context.MODE_PRIVATE)
            .edit().putString("resolvedDark", "purple").commit()
        assertNull("认不出的值必须回 null，小组件会走自己的兜底", store.resolvedDarkOrNull)
    }
}