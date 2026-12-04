package com.luolit.app.core.data.support

import android.content.Context
import com.luolit.app.core.model.User
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.luolit.app.core.data.net.LitApi

/**
 * 帮助文档：**托管在 Gitee，应用只负责取回与渲染**。
 *
 * 为什么不在安装包里塞一份静态文本：手册是「会变的」——功能改了、WebDAV 的坑多踩出
 * 一个，都要让用户读到最新版，而发版的节奏不该被一句文案绑住。放在仓库里还有个好处：
 * 文档的修改记录与代码提交在同一个地方，谁改的、为什么改，都查得到。
 *
 * 取回策略（**先缓存、后网络**）：
 *  1. 进页面先读本地缓存 —— 没网、机场、地铁里也能立刻看到内容；
 *  2. 同时后台拉一次最新版，成功就覆盖缓存并刷新界面；
 *  3. 拉取失败但本地有缓存 → 继续显示缓存，只在顶部标一句「离线」；
 *  4. 拉取失败且没有缓存 → 显示错误与「重试」。
 *
 * 拉到的内容**原样缓存**，不做二次加工：渲染层解析失败只影响显示，不会污染缓存。
 */
object HelpDoc {

    /**
     * 手册的原始地址。
     *
     * 用 `/raw/` 而不是仓库页面：后者返回的是带侧栏的 HTML，取回来没法渲染成文档。
     * 分支写 `master`：手册随仓库主线走，不额外维护发布分支。
     */
    const val REMOTE_URL = "https://gitee.com/ashsuperhell/lit_-periscope/raw/master/docs/HELP.md"

    /** 文档在仓库里的位置，界面上要说清「这份东西从哪来的」。 */
    const val SOURCE_LABEL = "Gitee · docs/HELP.md"

    private const val CACHE_NAME = "help.md"

    private fun cacheFile(context: Context): File = File(context.filesDir, CACHE_NAME)

    /** 本地缓存；没有或读失败时返回 null。 */
    fun readCache(context: Context): String? = runCatching {
        cacheFile(context).takeIf { it.isFile && it.length() > 0 }?.readText()
    }.getOrNull()

    /** 缓存文件的最后修改时间（毫秒）；没有缓存时为 0。 */
    fun cacheTime(context: Context): Long =
        runCatching { cacheFile(context).takeIf { it.isFile }?.lastModified() }.getOrNull() ?: 0L

    /**
     * 拉取最新版。成功则同时写缓存。
     *
     * 抛出的异常交给界面显示成一句人话，所以这里只做「是不是文档」的粗筛：
     * Gitee 在仓库设为私有时会返回登录页 HTML，那种内容写进缓存会让下次启动也坏掉。
     */
    suspend fun fetch(context: Context): String = withContext(Dispatchers.IO) {
        val text = download()
        require(text.isNotBlank()) { "服务器返回了空内容" }
        require(!text.trimStart().startsWith("<")) { "服务器返回了网页而不是文档（仓库可能已设为私有）" }
        runCatching { cacheFile(context).writeText(text) }
        text
    }

    private fun download(): String {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(REMOTE_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 12_000
                readTimeout = 20_000
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("User-Agent", LitApi.UA)
                setRequestProperty("Accept", "text/plain, text/markdown, */*")
            }
            val code = conn.responseCode
            if (code in 300..399) throw IllegalStateException("文档地址发生了跳转（HTTP $code），请稍后重试")
            if (code >= 400) throw IllegalStateException("拉取文档失败：HTTP $code")
            return conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            conn?.disconnect()
        }
    }
}
