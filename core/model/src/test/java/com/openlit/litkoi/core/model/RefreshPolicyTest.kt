package com.openlit.litkoi.core.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

//开关拨了不生效，比没有开关更糟。
class RefreshPolicyTest {

    @Test
    fun `没登录就什么都不刷`() {
        assertFalse(
            shouldAutoRefreshOnStart(
                loggedIn = false,
                hasSnapshot = false,
                autoRefreshOn = true,
                ageSeconds = null,
            ),
        )
    }

    @Test
    fun `没有缓存时即使开关关着也要刷`() {
        //界面是空的，不刷只能一直显示「加载中」，这不是自动刷新，是首次加载
        assertTrue(
            shouldAutoRefreshOnStart(
                loggedIn = true,
                hasSnapshot = false,
                autoRefreshOn = false,
                ageSeconds = null,
            ),
        )
    }

    @Test
    fun `有缓存且开关关着时一个字都不许自己拉`() {
        assertFalse(
            "用户关掉了自动刷新，缓存再旧也不该偷偷请求",
            shouldAutoRefreshOnStart(
                loggedIn = true,
                hasSnapshot = true,
                autoRefreshOn = false,
                ageSeconds = 60L * 60 * 24,
            ),
        )
    }

    @Test
    fun `开关开着但缓存还新 不刷`() {
        assertFalse(
            shouldAutoRefreshOnStart(
                loggedIn = true,
                hasSnapshot = true,
                autoRefreshOn = true,
                ageSeconds = 60L,
            ),
        )
    }

    @Test
    fun `开关开着且缓存过期才刷`() {
        assertTrue(
            shouldAutoRefreshOnStart(
                loggedIn = true,
                hasSnapshot = true,
                autoRefreshOn = true,
                ageSeconds = 301L,
            ),
        )
    }

    @Test
    fun `正好等于阈值时不算过期`() {
        assertFalse(
            shouldAutoRefreshOnStart(
                loggedIn = true,
                hasSnapshot = true,
                autoRefreshOn = true,
                ageSeconds = 300L,
            ),
        )
    }

    @Test
    fun `没有缓存时不看年龄`() {
        //这里守的是「不因此崩溃、按过期处理」
        assertTrue(
            shouldAutoRefreshOnStart(
                loggedIn = true,
                hasSnapshot = true,
                autoRefreshOn = true,
                ageSeconds = null,
            ),
        )
    }
}
