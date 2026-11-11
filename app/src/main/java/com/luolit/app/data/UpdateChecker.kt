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
    /** release 的 tag，例如 v1.1.1 */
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
     * 「最新」的判定：**优先按发行时间**，版本号只作兜底。
     *
     * 为什么时间优先：
     *  - `created_at` 是 Gitee 服务器的时间戳，格式统一、无歧义，
     *    不受 tag 写法影响（`v1.1.1` / `1.1.1` / 历史遗留的 `1.0-20261107` 都能比）。
     *  - 版本号是人手填的，格式五花八门；一旦哪天填错（漏了段、换了写法），
     *    按版本号比较就会出错，而时间戳不会。
     *
     * 为什么还要版本号兜底：
     *  用户实际用的版本比较（决定「是否提示更新」）仍然是版本号语义——
     *  热修复场景下，可能把旧 release 删了重发、或者调整时间，此时
     *  「发行时间最新」的那条未必是版本号最高的那条。所以：
     *    1. 先按 created_at 选出发行时间最新的 release（它的 APK 就是「最新版」）；
     *    2. 「是否提示更新」用它和本地版本的版本号比较来决定。
     *  两个角色分开，各自取长。
     *
     * 预发布（`prerelease=true`）不参与，避免把测试包推给正式用户。
     *
     * 返回 null 表示「没有发布过任何 release」；网络/解析失败抛异常由调用方提示。
     */
    suspend fun latest(): UpdateInfo? = withContext(Dispatchers.IO) {
        parseReleases(get(API))
    }

    /**
     * 解析 Gitee releases 响应，取最新一条。
     *
     * 抽成纯函数是为了能直接喂真实响应做单测——之前「选最新」的逻辑只存在于
     * 单测里自己写的一份副本，于是线上 tag 与 APK 版本号对不上时没人发现。
     */
    internal fun parseReleases(body: String): UpdateInfo? {
        val arr = runCatching { json.parseToJsonElement(body) as JsonArray }.getOrNull()
            ?: return null

        val items = arr.mapNotNull { it as? JsonObject }
            // 预发布（如 0.1-20261105 这种测试包）不推荐给正式用户
            .filter { it.flag("prerelease") != true }
        if (items.isEmpty()) return null

        fun tagOf(obj: JsonObject): String =
            runCatching {
                obj["tag_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    .ifBlank { obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty() }
            }.getOrDefault("")

        fun createdAtOf(obj: JsonObject): Long = runCatching {
            // Gitee 返回 ISO8601，如 2026-11-06T18:44:34+08:00
            java.time.OffsetDateTime.parse(
                obj["created_at"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            ).toInstant().toEpochMilli()
        }.getOrDefault(0L)

        // 1. 按发行时间选最新的 release
        val newest = items.maxWithOrNull { a, b -> createdAtOf(a).compareTo(createdAtOf(b)) }
            ?: items.first()

        fun s(key: String): String =
            runCatching { newest[key]?.jsonPrimitive?.contentOrNull.orEmpty() }.getOrDefault("")

        val tag = s("tag_name").ifBlank { s("name") }
        val assets = newest["assets"] as? JsonArray
        val apk = assets?.mapNotNull { it as? JsonObject }
            ?.firstOrNull { (it["name"]?.jsonPrimitive?.contentOrNull ?: "").endsWith(".apk") }
            ?.let { it["browser_download_url"]?.jsonPrimitive?.contentOrNull }

        return UpdateInfo(
            version = tag.ifBlank { tagOf(newest) },
            name = s("name").ifBlank { tag },
            notes = s("body"),
            apkUrl = apk,
            pageUrl = RELEASES_PAGE,
            publishedAt = s("created_at"),
        )
    }

    private fun JsonObject.flag(key: String): Boolean? =
        runCatching { this[key]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() }
            .getOrNull()


    private fun get(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "Luo-lit-update-checker")
            setRequestProperty("Referer", RELEASES_PAGE)
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                // Gitee 对匿名 API 有频率限制，403/429 时给出可操作的提示，
                // 而不是把 HTTP 码直接甩给用户
                val hint = when (code) {
                    403, 429 -> "Gitee 暂时限制访问，请稍后再试"
                    in 500..599 -> "Gitee 服务异常，请稍后再试"
                    else -> "检查更新失败：HTTP $code"
                }
                throw IllegalStateException(hint)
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
 * 当前版本形如 `1.1.1`（见 gradle.properties 的语义化约定：主.次.修订），
 * 同时兼容历史遗留的 `1.0-20261107`（主版本 + 日期）与 `release-1.0` 这类写法——
 * 老用户装的是带日期的包，升级上来必须能正确判定「谁更新」。
 *
 * 处理规则：
 *  1. 先剥掉开头的 `v` / `V` 前缀 —— tag 常写成 `v1.1.1`，
 *     而 BuildConfig 里是 `1.1.1`，不剥的话首段会拿 "v1" 和 "1" 做字符串比较。
 *  2. 按 `.` `-` `_` 切段，逐段比较：纯数字按数值比，非数字按字符串比。
 *  3. 段数不同时，短的一方视为更旧（`1.1` < `1.1.1`）。
 *
 * 之所以不改成「严格三段式解析」：一旦远端存在不合规的历史 tag，
 * 严格解析会直接抛错，用户就再也收不到更新提示了。宽容比较的代价只是
 * 极端命名下可能判错，那比彻底失效好。
 */
fun compareVersions(a: String, b: String): Int {
    fun parts(v: String): List<String> =
        v.trim()
            .removePrefix("v")
            .removePrefix("V")
            .split('.', '-', '_')
            .filter { it.isNotEmpty() }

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
