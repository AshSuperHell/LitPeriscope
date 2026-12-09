package com.luolit.app.core.data.support

import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.net.LitHttp
import java.io.File
import kotlinx.coroutines.Dispatchers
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

    /**
     * 下载 [url] 到 [target]，边下边回调百分比（服务器没给 Content-Length 时回调 null）。
     *
     * 只接受 https：更新地址来自 GitHub API，但万一被改成 http 或别的协议，
     * 宁可失败也不要明文下载一个安装包。
     */
    suspend fun download(
        url: String,
        target: File,
        onProgress: (Int?) -> Unit = {},
    ): File = withContext(Dispatchers.IO) {
        if (!url.startsWith("https://", ignoreCase = true)) {
            throw ApiException(false, "更新地址不是 https，拒绝下载")
        }
        target.parentFile?.mkdirs()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "LuolitLite")
            .header("Accept", "application/octet-stream")
            .build()
        LitHttp.redirecting.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw ApiException(false, "下载失败：HTTP ${response.code}")
            }
            val body = response.body ?: throw ApiException(false, "下载失败：响应为空")
            val total = body.contentLength()
            var done = 0L
            body.byteStream().use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        onProgress(if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else null)
                    }
                }
            }
        }
        target
    }
}
