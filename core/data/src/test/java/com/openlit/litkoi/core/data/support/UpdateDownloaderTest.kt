package com.openlit.litkoi.core.data.support

import com.openlit.litkoi.core.data.net.ApiException
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateDownloaderTest {
    @Test
    fun `内容改动后官方 SHA256 校验失败`() = runBlocking {
        val target = tempTarget()
        try {
            val digest = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
            target.writeText("abc")
            UpdateDownloader.verifySha256(target, digest)
            target.appendText("!")
            val failure = runCatching { UpdateDownloader.verifySha256(target, digest) }.exceptionOrNull()
            assertTrue(failure is ApiException)
        } finally {
            target.parentFile?.deleteRecursively()
        }
    }

    private fun tempTarget(): File {
        val dir = Files.createTempDirectory("update-downloader-test").toFile()
        return File(dir, "app.apk")
    }

    @Test
    fun `主源成功时不请求备用源`() = runBlocking {
        val target = tempTarget()
        val tried = mutableListOf<String>()
        try {
            val result = UpdateDownloader.download(
                urls = listOf("https://gitee.com/a.apk", "https://github.com/a.apk"),
                target = target,
                fetcher = { url, file, progress ->
                    tried += url
                    file.writeText("ok")
                    progress(UpdateDownloader.Progress(2L, 2L))
                    file
                },
            )
            assertEquals(target, result)
            assertEquals(listOf("https://gitee.com/a.apk"), tried)
        } finally {
            target.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun `主源失败时清理半截文件并重置进度后切备用源`() = runBlocking {
        val target = tempTarget()
        val tried = mutableListOf<String>()
        val progressEvents = mutableListOf<UpdateDownloader.Progress>()
        try {
            val result = UpdateDownloader.download(
                urls = listOf("https://gitee.com/a.apk", "https://github.com/a.apk"),
                target = target,
                onProgress = { progressEvents += it },
                fetcher = { url, file, progress ->
                    tried += url
                    if (url.contains("gitee.com")) {
                        file.writeText("partial")
                        progress(UpdateDownloader.Progress(7L, 100L))
                        throw ApiException(false, "下载失败：HTTP 502")
                    }
                    assertFalse("切换备用源前应先清掉上一源残留文件", file.exists())
                    file.writeText("complete")
                    progress(UpdateDownloader.Progress(8L, 8L))
                    file
                },
            )
            assertEquals(target, result)
            assertEquals("complete", target.readText())
            assertEquals(listOf("https://gitee.com/a.apk", "https://github.com/a.apk"), tried)
            assertEquals(
                listOf(
                    UpdateDownloader.Progress(7L, 100L),
                    UpdateDownloader.Progress(0L, -1L),
                    UpdateDownloader.Progress(8L, 8L),
                ),
                progressEvents,
            )
        } finally {
            target.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun `用户取消时立刻抛 CancellationException 不再尝试备用源`() = runBlocking {
        val target = tempTarget()
        val tried = mutableListOf<String>()
        try {
            var caught = false
            try {
                UpdateDownloader.download(
                    urls = listOf("https://gitee.com/a.apk", "https://github.com/a.apk"),
                    target = target,
                    fetcher = { url, file, _ ->
                        tried += url
                        file.writeText("partial")
                        throw CancellationException("user cancelled")
                    },
                )
            } catch (_: CancellationException) {
                caught = true
            }
            assertTrue("应原样抛出 CancellationException", caught)
            assertFalse("取消后不应保留半截文件", target.exists())
            assertEquals(listOf("https://gitee.com/a.apk"), tried)
        } finally {
            target.parentFile?.deleteRecursively()
        }
    }

    @Test(expected = ApiException::class)
    fun `全部下载源失败时抛出异常`() {
        val target = tempTarget()
        try {
            runBlocking {
                UpdateDownloader.download(
                    urls = listOf("https://gitee.com/a.apk", "https://github.com/a.apk"),
                    target = target,
                    fetcher = { _, _, _ -> throw ApiException(false, "连接失败") },
                )
            }
        } finally {
            target.parentFile?.deleteRecursively()
        }
    }

    @Test(expected = ApiException::class)
    fun `没有可用地址时直接抛出 ApiException`() {
        val target = tempTarget()
        try {
            runBlocking {
                UpdateDownloader.download(
                    urls = listOf("", "   "),
                    target = target,
                    fetcher = { _, file, _ -> file },
                )
            }
        } finally {
            target.parentFile?.deleteRecursively()
        }
    }
}
