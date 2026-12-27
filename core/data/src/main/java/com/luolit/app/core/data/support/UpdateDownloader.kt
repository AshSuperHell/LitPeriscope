package com.luolit.app.core.data.support

import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.net.LitHttp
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

/**
 * 应用内下载更新包。
 *
 * 更新检查拿到的是 GitHub Release 里的 APK 直链（会 302 到 objects.githubusercontent.com），
 * 所以这里必须用会跟随重定向的客户端 —— 和教务那条「302 = 掉登录」的语义正好相反。
 *
 * 下载到 `cacheDir`：系统可以在空间不足时清掉，也不占用户可见存储。装完即弃。
 */
object UpdateDownloader {

    /** APK 至少这么大；更小的包一定是错误页或半截文件，不该交给安装器。 */
    private const val MinApkBytes = 512 * 1024L
    private const val MaxApkBytes = 256 * 1024 * 1024L

    /** 下载专用的短连接超时客户端：某个镜像失效或连不上时 5 秒内快速切下一个，最后直连 GitHub 兜底。 */
    private val downloadClient by lazy {
        LitHttp.newClient {
            connectTimeout(5, TimeUnit.SECONDS)
            readTimeout(20, TimeUnit.SECONDS)
            followRedirects(true)
            followSslRedirects(false)
        }
    }

    /** 下载进度：已经写了多少、总长多少（服务器没给长度时 [total] 为 -1）。 */
    data class Progress(val downloaded: Long, val total: Long) {
        /** 0..100；长度未知时为 null，界面该显示不确定进度。 */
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

    /**
     * 按顺序尝试多个下载直链。
     *
     * 用户主动取消（[CancellationException]）时立刻中止，不会继续尝试备用源。
     */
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

    /**
     * 下载单个 [url] 到 [target]；GitHub 直连失败后可尝试备用地址。
     *
     * 回调在 IO 线程上，界面侧只管写状态。协程被取消时：
     *  - `invokeOnCancellation` 会立刻 `call.cancel()`，断开正在阻塞的连接/读流；
     *  - 再配合循环里的 `ensureActive()`，半截文件在取消路径上会被删除；
     *  - 取消异常会直接抛出，不再尝试下一个镜像。
     *
     * 只接受 https：更新地址来自 Gitee / GitHub API 或内置 HTTPS 镜像前缀，
     * 宁可失败也不要明文下载一个安装包。
     */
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
        // 先回调一次「0 / 未知」：界面立刻从「确认」切到「正在连接」，
        // 而不是等第一个数据块到了才有反应（弱网下要等好几秒）。
        onProgress(Progress(0L, -1L))

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "LuolitLite")
            .header("Accept", "application/octet-stream")
            .build()
        val call = downloadClient.newCall(request)
        // 阻塞的 execute()/read() 不响应协程取消；取消时主动取消 OkHttp Call 断掉 socket
        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw ApiException(false, "下载失败：HTTP ${response.code}")
                }
                val body = response.body
                // 有些 CDN 不给长度；给的话立刻让界面知道总大小，进度才有分母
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
            // 取消 Call 会让阻塞读抛 IOException；此时协程已取消，要还原成 CancellationException
            coroutineContext.ensureActive()
            throw ApiException(false, "下载失败：${e.message ?: "连接中断"}")
        } catch (e: Exception) {
            target.delete()
            throw e
        } finally {
            cancelHandle?.dispose()
        }
    }

    /**
     * 确认下下来的确实是 APK。
     *
     * 少了这一步，GitHub 限流页 / 登录页 / 代理错误页会被原样存成 `.apk`，
     * 用户点「安装」只得到一句系统级的「解析包时出现问题」，完全看不出原因。
     */
    private fun verifyApk(file: File) {
        if (!file.isFile || file.length() < MinApkBytes) {
            file.delete()
            throw ApiException(false, "下载的安装包不完整，请重试")
        }
        val magic = ByteArray(4)
        val ok = runCatching {
            file.inputStream().use { it.read(magic) }
            // ZIP 本地文件头：APK 一定以它开头
            magic[0] == 0x50.toByte() && magic[1] == 0x4B.toByte()
        }.getOrDefault(false)
        if (!ok) {
            file.delete()
            throw ApiException(false, "下载到的不是安装包（可能是网络拦截页），请重试")
        }
    }
}
