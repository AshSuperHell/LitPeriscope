package com.luolit.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.HttpURLConnection
import java.net.URL

/**
 * 通过 Gitee Releases 检查更新。
 *
 * 仓库地址：https://gitee.com/ashsuperhell/lit_-periscope
 * 直接用 Gitee 公开 API 拉 release 列表，取最新一条：
 *   GET https://gitee.com/api/v5/repos/{owner}/{repo}/releases?page=1&per_page=10
 *
 * 只做「检查 + 提供下载链接」，不做静默安装——APK 由系统浏览器/下载器下载，
 * 由用户手动点击安装。这样不需要申请安装未知来源应用的权限。
 */

/** 一次版本检查的结果。 */
data class UpdateInfo(
    /** release 的 tag，例如 0.1-20261105 */
    val version: String,
    val name: String,
    val notes: String,
    /** APK 直链；找不到 apk 资源时为 null（仍可跳 release 页面） */
    val apkUrl: String?,
    val pageUrl: String,
    val publishedAt: String,
)

object UpdateChecker {

    private const val OWNER = "ashsuperhell"
    private const val REPO = "lit_-periscope"
    private const val API =
        "https://gitee.com/api/v5/repos/$OWNER/$REPO/releases?page=1&per_page=10"
    const val RELEASES_PAGE = "https://gitee.com/$OWNER/$REPO/releases"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * 拉取最新 release。
     *
     * 返回 null 表示「没有发布过任何 release」；网络/解析失败抛异常由调用方提示。
     */
    suspend fun latest(): UpdateInfo? = withContext(Dispatchers.IO) {
        val body = get(API)
        val arr = runCatching { json.parseToJsonElement(body) as JsonArray }.getOrNull()
            ?: return@withContext null
        val first = arr.firstOrNull() as? JsonObject ?: return@withContext null

        fun s(key: String): String =
            runCatching { first[key]?.jsonPrimitive?.contentOrNull.orEmpty() }.getOrDefault("")

        val tag = s("tag_name").ifBlank { s("name") }
        val assets = first["assets"] as? JsonArray
        val apk = assets?.mapNotNull { it as? JsonObject }
            ?.firstOrNull { (it["name"]?.jsonPrimitive?.contentOrNull ?: "").endsWith(".apk") }
            ?.let { it["browser_download_url"]?.jsonPrimitive?.contentOrNull }

        UpdateInfo(
            version = tag,
            name = s("name").ifBlank { tag },
            notes = s("body"),
            apkUrl = apk,
            pageUrl = RELEASES_PAGE,
            publishedAt = s("created_at"),
        )
    }

    private fun get(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "Luo-lit-update-checker")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("检查更新失败：HTTP $code")
            }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}

// ---------------------------------------------------------------------------
// 版本号比较
// ---------------------------------------------------------------------------

/**
 * 比较两个版本号，返回 >0 表示 [a] 比 [b] 新。
 *
 * 本项目版本形如 `0.1-20261105`（主版本 + 日期），也兼容 `1.2.3` 这种点分写法。
 * 规则：先按 `.` 和 `-` 切成若干段，逐段比较；
 * 纯数字段按数值比，非数字段按字符串比。
 */
fun compareVersions(a: String, b: String): Int {
    fun parts(v: String): List<String> =
        v.trim().split('.', '-', '_').filter { it.isNotEmpty() }

    val pa = parts(a)
    val pb = parts(b)
    for (i in 0 until maxOf(pa.size, pb.size)) {
        val x = pa.getOrNull(i) ?: return -1
        val y = pb.getOrNull(i) ?: return 1
        val nx = x.toLongOrNull()
        val ny = y.toLongOrNull()
        val cmp = if (nx != null && ny != null) nx.compareTo(ny) else x.compareTo(y)
        if (cmp != 0) return cmp
    }
    return 0
}
