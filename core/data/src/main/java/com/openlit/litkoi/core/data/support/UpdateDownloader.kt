package com.openlit.litkoi.core.data.support

import com.openlit.litkoi.core.data.net.ApiException
import com.openlit.litkoi.core.data.net.LitHttp
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request

//更新检查拿到的是 GitHub Release 里的 APK 直链（会 302 到 objects.githubusercontent.com），所以这里必须用会跟随重定向的客户端，和教务那条「302 = 掉登录」的语义正好相反。
object UpdateDownloader {

    //APK 至少这么大；更小的包一定是错误页或半截文件，不该交给安装器。
    private const val MinApkBytes = 512 * 1024L
    private const val MaxApkBytes = 256 * 1024 * 1024L

    private val downloadClient by lazy {
        LitHttp.newClient {
            connectTimeout(5, TimeUnit.SECONDS)
            readTimeout(20, TimeUnit.SECONDS)
            followRedirects(true)
            followSslRedirects(false)
        }
    }

    data class Progress(val downloaded: Long, val total: Long) {
        val percent: Int? get() = if (total > 0) ((downloaded * 100) / total).toInt().coerceIn(0, 100) else null
    }

    suspend fun downloadVerified(
        urls: List<String>,
        target: File,
        expectedSha256: String,
        onProgress: (Progress) -> Unit,
    ): File = download(UpdateChecker.expandDownloadCandidates(urls), target, onProgress) { url, file, progress ->
        downloadSingle(url, file, progress).also { verifySha256(it, expectedSha256) }
    }

    suspend fun verifySha256(file: File, expected: String) = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                coroutineContext.ensureActive()
                val size = input.read(buffer)
                if (size < 0) break
                digest.update(buffer, 0, size)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (!actual.equals(expected, ignoreCase = true)) {
            throw ApiException(false, "安装包 SHA-256 与官方发布不一致")
        }
    }

    suspend fun download(
        urls: List<String>,
        target: File,
        onProgress: (Progress) -> Unit = {},
    ): File = download(UpdateChecker.expandDownloadCandidates(urls), target, onProgress) { url, file, progress ->
        downloadSingle(url, file, progress)
    }

    internal suspend fun download(
        urls: List<String>,
        target: File,
        onProgress: (Progress) -> Unit = {},
        fetcher: suspend (String, File, (Progress) -> Unit) -> File,
    ): File {
        val candidates = urls.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (candidates.isEmpty()) {
            throw ApiException(false, "没有可用的安装包下载地址")
        }
        var lastError: Exception? = null
        candidates.forEachIndexed { index, url ->
            if (index > 0) {
                target.delete()
                onProgress(Progress(0L, -1L))
            }
            try {
                return fetcher(url, target, onProgress)
            } catch (e: CancellationException) {
                target.delete()
                throw e
            } catch (e: Exception) {
                target.delete()
                lastError = e
            }
        }
        throw lastError ?: ApiException(false, "下载失败，请重试")
    }

    suspend fun download(
        url: String,
        target: File,
        onProgress: (Progress) -> Unit = {},
    ): File = withContext(Dispatchers.IO) {
        if (!url.startsWith("https://", ignoreCase = true)) {
            throw ApiException(false, "更新地址不是 https，拒绝下载")
        }
        download(listOf(url), target, onProgress)
    }

    private suspend fun downloadSingle(
        url: String,
        target: File,
        onProgress: (Progress) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        if (!url.startsWith("https://", ignoreCase = true)) {
            throw ApiException(false, "更新地址不是 https，拒绝下载")
        }
        target.parentFile?.mkdirs()
        if (target.exists()) target.delete()
        onProgress(Progress(0L, -1L))

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Litkoi")
            .header("Accept", "application/octet-stream")
            .build()
        val call = downloadClient.newCall(request)
        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw ApiException(false, "下载失败：HTTP ${response.code}")
                }
                val body = response.body
                val total = body.contentLength()
                if (total > MaxApkBytes) throw ApiException(false, "安装包超过大小限制")
                onProgress(Progress(0L, total))
                var done = 0L
                body.byteStream().use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (done + read > MaxApkBytes) throw ApiException(false, "安装包超过大小限制")
                            output.write(buffer, 0, read)
                            done += read
                            onProgress(Progress(done, total))
                        }
                    }
                }
            }
            verifyApk(target)
            target
        } catch (e: CancellationException) {
            target.delete()
            throw e
        } catch (e: IOException) {
            target.delete()
            coroutineContext.ensureActive()
            throw ApiException(false, "下载失败：${e.message ?: "连接中断"}")
        } catch (e: Exception) {
            target.delete()
            throw e
        } finally {
            cancelHandle?.dispose()
        }
    }

    //少了这一步，GitHub 限流页 / 登录页 / 代理错误页会被原样存成 .apk，用户点「安装」只得到一句系统级的「解析包时出现问题」，完全看不出原因。
    private fun verifyApk(file: File) {
        if (!file.isFile || file.length() < MinApkBytes) {
            file.delete()
            throw ApiException(false, "下载的安装包不完整，请重试")
        }
        val magic = ByteArray(4)
        val ok = runCatching {
            file.inputStream().use { it.read(magic) }
            magic[0] == 0x50.toByte() && magic[1] == 0x4B.toByte()
        }.getOrDefault(false)
        if (!ok) {
            file.delete()
            throw ApiException(false, "下载到的不是安装包（可能是网络拦截页），请重试")
        }
    }
}
