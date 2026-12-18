package com.luolit.app.core.data.support

import com.luolit.app.core.data.net.ApiException
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GithubContributorsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        GithubContributors.resetMemoryCacheForTest()
    }

    private val sampleJson = """
        [
          {"login":"AshSuperHell","avatar_url":"https://avatars.githubusercontent.com/u/1?v=4","contributions":75},
          {"login":"sakura-zsh","avatar_url":"https://avatars.githubusercontent.com/u/2?v=4","contributions":7}
        ]
    """.trimIndent()

    @Test
    fun `解析 login 头像与提交数`() {
        val list = GithubContributors.parse(sampleJson)

        assertEquals(2, list.size)
        assertEquals("AshSuperHell", list[0].login)
        assertEquals(75, list[0].contributions)
        assertEquals("https://avatars.githubusercontent.com/u/1?v=4", list[0].avatarUrl)
    }

    @Test
    fun `缺字段或坏 JSON 不会崩`() {
        assertTrue(GithubContributors.parse("not json").isEmpty())
        assertTrue(
            GithubContributors.parse("""[{"login":""},{"avatar_url":"x"}]""").isEmpty(),
        )
    }

    @Test
    fun `有效期内命中缓存且清空内存后可从磁盘恢复`() = runBlocking {
        val dir = tempFolder.newFolder("cache")
        var calls = 0
        val t0 = 1_700_000_000_000L

        val first = GithubContributors.load(cacheDir = dir, nowProvider = { t0 }) {
            calls++
            sampleJson
        }
        assertFalse(first.fromCache)
        assertNull(first.staleReason)
        assertEquals(2, first.items.size)
        assertEquals(1, calls)

        // 1 小时内再次读取：命中内存缓存，不打网络
        val second = GithubContributors.load(cacheDir = dir, nowProvider = { t0 + 3_600_000L }) {
            calls++
            error("should not fetch")
        }
        assertTrue(second.fromCache)
        assertNull(second.staleReason)
        assertEquals(1, calls)

        // 模拟杀进程重启（清空内存缓存）：从磁盘缓存恢复，依然不打网络
        GithubContributors.resetMemoryCacheForTest()
        val third = GithubContributors.load(cacheDir = dir, nowProvider = { t0 + 2 * 3_600_000L }) {
            calls++
            error("should not fetch")
        }
        assertTrue(third.fromCache)
        assertNull(third.staleReason)
        assertEquals(2, third.items.size)
        assertEquals(1, calls)
    }

    @Test
    fun `缓存过期或强刷时若网络失败则回退旧缓存`() = runBlocking {
        val dir = tempFolder.newFolder("fallback")
        val t0 = 1_700_000_000_000L
        GithubContributors.load(cacheDir = dir, nowProvider = { t0 }) { sampleJson }

        // 超过 6 小时且清空内存，联网失败时回退磁盘旧缓存
        GithubContributors.resetMemoryCacheForTest()
        var attempts = 0
        val stale = GithubContributors.load(
            cacheDir = dir,
            nowProvider = { t0 + GithubContributors.CACHE_MS + 1_000L },
        ) {
            attempts++
            throw ApiException(false, "timeout")
        }
        assertTrue(stale.fromCache)
        assertNotNull(stale.staleReason)
        assertEquals(2, stale.items.size)
        assertEquals("网络抖动应自动重试 1 次（共 2 次尝试）", 2, attempts)

        // 强刷失败也回退旧缓存
        val forced = GithubContributors.load(
            force = true,
            cacheDir = dir,
            nowProvider = { t0 + 1_000L },
        ) {
            throw ApiException(false, "timeout")
        }
        assertTrue(forced.fromCache)
        assertNotNull(forced.staleReason)
        assertEquals(2, forced.items.size)
    }

    @Test
    fun `偶发网络抖动重试 1 次后成功`() = runBlocking {
        val dir = tempFolder.newFolder("retry")
        var attempts = 0
        val res = GithubContributors.load(cacheDir = dir) {
            attempts++
            if (attempts == 1) throw ApiException(false, "connection reset")
            sampleJson
        }
        assertFalse(res.fromCache)
        assertEquals(2, res.items.size)
        assertEquals(2, attempts)
    }

    @Test
    fun `无任何缓存且网络失败时抛出清晰错误`() = runBlocking {
        val dir: File = tempFolder.newFolder("empty")
        var thrown: Throwable? = null
        try {
            GithubContributors.load(cacheDir = dir) {
                throw ApiException(false, "timeout")
            }
        } catch (e: Throwable) {
            thrown = e
        }
        assertNotNull(thrown)
        assertTrue(thrown!!.message.orEmpty().contains("GitHub"))
    }
}
