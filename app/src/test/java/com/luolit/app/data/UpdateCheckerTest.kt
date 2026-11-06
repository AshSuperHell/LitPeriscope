package com.luolit.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 版本比较与更新检查逻辑的单元测试。
 *
 * 重点覆盖这两类真实踩过的坑：
 *  1. Gitee releases 列表顺序不可靠 —— 旧版排在新版前面，不能只取第一条
 *  2. tag 带 `v` 前缀、本地版本不带，首段会变成 "v0" vs "0"
 */
class UpdateCheckerTest {

    // -- 版本比较 ---------------------------------------------------------- //

    @Test
    fun `v0_6 比 v0_5 新`() {
        assertTrue(compareVersions("0.6-20261106", "0.5-20261106") > 0)
    }

    @Test
    fun `带 v 前缀与不带的版本能正确比较`() {
        // Gitee tag 常带 v，BuildConfig 不带
        assertEquals(0, compareVersions("v0.6-20261106", "0.6-20261106"))
        assertTrue(compareVersions("v0.6-20261106", "0.5-20261106") > 0)
        assertTrue(compareVersions("v0.7-20261106", "v0.6-20261106") > 0)
    }

    @Test
    fun `旧版本不会误判为新版本`() {
        // 真实场景：Gitee 列表里 0.1 排在 v0.6 前面
        assertTrue("0.1 必须被判为更旧", compareVersions("0.1-20261105", "0.6-20261106") < 0)
        assertTrue("v0.1 也必须被判为更旧", compareVersions("v0.1-20261105", "0.6-20261106") < 0)
    }

    @Test
    fun `相同版本返回零`() {
        assertEquals(0, compareVersions("0.6-20261106", "0.6-20261106"))
        assertEquals(0, compareVersions("v0.6-20261106", "v0.6-20261106"))
    }

    @Test
    fun `点分版本号按数值逐段比较`() {
        assertTrue(compareVersions("1.10.0", "1.9.0") > 0)   // 字符串比会错，数值比才对
        assertTrue(compareVersions("1.2.3", "1.2.10") < 0)
        assertTrue(compareVersions("2.0", "1.9.9") > 0)
    }

    @Test
    fun `段数不同时短的视为更旧`() {
        assertTrue(compareVersions("0.6.1", "0.6") > 0)
        assertTrue(compareVersions("0.6", "0.6.1") < 0)
    }

    @Test
    fun `日期段差异也能比较`() {
        assertTrue(compareVersions("0.6-20261107", "0.6-20261106") > 0)
        assertTrue(compareVersions("0.6-20261105", "0.6-20261106") < 0)
    }

    // -- 选最新 release：发行时间优先，版本号兜底 --------------------------- //

    /**
     * 复刻 Gitee 实际返回的顺序：旧版在前、新版在后。
     * 修复前取 firstOrNull 会选中 0.1，误报「已是最新」。
     */

    /** 模拟 ViewModel 的两步逻辑：① 按 created_at 选最新 release；② 按版本号判断是否更新。 */
    private fun pickLatest(
        releases: List<Pair<String, String>>, // (tag, created_at)
    ): Pair<String, Boolean> {
        fun ts(iso: String): Long = runCatching {
            java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli()
        }.getOrDefault(0L)

        val newest = releases.maxByOrNull { (_, iso) -> ts(iso) }!!.first
        val hasUpdate = compareVersions(newest, "0.6-20261106") > 0
        return newest to hasUpdate
    }

    private val T1 = "2026-11-06T00:03:32+08:00"
    private val T2 = "2026-11-06T18:44:34+08:00"
    private val T3 = "2026-11-07T10:00:00+08:00"

    @Test
    fun `接口顺序不可靠时按发行时间选中真正的最新`() {
        // Gitee 实测返回顺序：旧版在前
        val (tag, hasUpdate) = pickLatest(
            listOf("0.1-20261105" to T1, "v0.6-20261106" to T2),
        )
        assertEquals("v0.6-20261106", tag)
        assertTrue("本地是 0.6，发行时间更新但版本相同，不提示更新", !hasUpdate)
    }

    @Test
    fun `发行了更新的版本时提示更新`() {
        val (tag, hasUpdate) = pickLatest(
            listOf("0.1-20261105" to T1, "v0.6-20261106" to T2, "v0.7-20261106" to T3),
        )
        assertEquals("v0.7-20261106", tag)
        assertTrue("远端 0.7 比本地 0.6 新，应提示更新", hasUpdate)
    }

    @Test
    fun `热修复重发旧 release 时按时间选出的仍是最新那条`() {
        // 场景：删掉 v0.6 重发，created_at 会更新
        val (tag, _) = pickLatest(
            listOf("0.1-20261105" to T1, "v0.6-20261106" to T3),
        )
        assertEquals("v0.6-20261106", tag)
    }

    @Test
    fun `v前缀与无前缀的tag都能比较`() {
        assertEquals(0, compareVersions("v0.6-20261106", "0.6-20261106"))
        assertTrue(compareVersions("v0.7-20261106", "0.6-20261106") > 0)
        assertTrue(compareVersions("0.1-20261105", "0.6-20261106") < 0)
    }

    @Test
    fun `版本比较按数值逐段进行`() {
        assertTrue(compareVersions("1.10.0", "1.9.0") > 0)
        assertTrue(compareVersions("1.2.3", "1.2.10") < 0)
        assertTrue(compareVersions("0.6.1", "0.6") > 0)
        assertTrue(compareVersions("0.6-20261107", "0.6-20261106") > 0)
    }
}
