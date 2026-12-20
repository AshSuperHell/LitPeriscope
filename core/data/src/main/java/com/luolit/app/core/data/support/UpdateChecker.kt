package com.luolit.app.core.data.support

import com.luolit.app.core.data.net.LitHttp
import com.luolit.app.core.model.User
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 通过 GitHub Releases 检查更新。
 *
 * 仓库地址：https://github.com/AshSuperHell/LitPeriscope
 * 直接用 GitHub 公开 API 拉 release 列表，按 tag 里的版本号选出最大的那条：
 *   GET https://api.github.com/repos/{owner}/{repo}/releases?per_page=100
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

    private const val OWNER = "AshSuperHell"
    private const val REPO = "LitPeriscope"
    // per_page 取上限 100：只看前 10 条的话，历史 release 攒多了以后
    // 真正最大的那个 tag 可能压根不在第一页里，于是「按 tag 最大」直接失效。
    private const val API =
        "https://api.github.com/repos/$OWNER/$REPO/releases?per_page=100"
    const val RELEASES_PAGE = "https://github.com/$OWNER/$REPO/releases"
    private const val LATEST_REDIRECT_URL = "https://github.com/$OWNER/$REPO/releases/latest"
    private const val RELEASES_ATOM_URL = "https://github.com/$OWNER/$REPO/releases.atom"
    /** 仓库主页：关于页点「洛理Lite」跳这里。 */
    const val REPOSITORY = "https://github.com/$OWNER/$REPO"

    /**
     * 实测可用的 GitHub Release APK 下载加速镜像前缀（不携带任何账号凭证）。
     * 按「国内镜像优先 → GitHub 直连兜底」回退：镜像失效、跑路或返回非 APK 时自动切换，
     * 最后由 GitHub 官方直连兜底；安装包另由系统校验签名证书。
     */
    val MIRROR_PREFIXES: List<String> = listOf(
        "https://gh-proxy.com/",
        "https://cdn.gh-proxy.com/",
        "https://gh.ddlc.top/",
    )

    /**
     * 实测可代理 `api.github.com` 与 `releases.atom` 的镜像前缀（`gh.ddlc.top` 对这两类接口返回 429）。
     * 同样按「国内镜像优先 → GitHub 直连兜底」回退。
     */
    val API_MIRROR_PREFIXES: List<String> = listOf(
        "https://gh-proxy.com/",
        "https://cdn.gh-proxy.com/",
        "https://edgeone.gh-proxy.com/",
    )

    /** 规范版本 tag：`v1.2.3` / `1.2.3`（`v` 可省、可大写）。只有它参与「谁是最新版」。 */
    private val SEMVER_TAG = Regex("^[vV]?(\\d+)\\.(\\d+)\\.(\\d+)$")

    /** 从 `releases.atom` 的 `<link ... href=".../releases/tag/vX.Y.Z"/>` 提取 tag。 */
    private val ATOM_TAG_LINK = Regex("""/releases/tag/([^"/?#\s]+)""")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 更新检查专用短超时客户端：某个镜像跑路或无响应时 5 秒内快速切下一个，避免干等。 */
    private val checkClient by lazy {
        LitHttp.newClient {
            connectTimeout(5, TimeUnit.SECONDS)
            readTimeout(8, TimeUnit.SECONDS)
            followRedirects(true)
            followSslRedirects(true)
        }
    }

    /**
     * 生成 APK 下载候选地址：**国内镜像优先，GitHub 直连兜底**。
     * 只为 `https://github.com/` 的公开资源地址拼接前缀，避免误把其他站点或非 https 链接交给镜像。
     */
    fun downloadCandidates(url: String): List<String> =
        mirrorFirstCandidates(url, MIRROR_PREFIXES, allowedPrefix = "https://github.com/")

    /** 生成更新检查 API 候选地址：国内镜像优先，GitHub API 直连兜底。 */
    internal fun apiCandidates(url: String = API): List<String> =
        mirrorFirstCandidates(url, API_MIRROR_PREFIXES, allowedPrefix = "https://api.github.com/")

    /** 生成 `releases.atom` 候选地址：国内镜像优先，GitHub 直连兜底。 */
    internal fun atomCandidates(url: String = RELEASES_ATOM_URL): List<String> =
        mirrorFirstCandidates(url, API_MIRROR_PREFIXES, allowedPrefix = "https://github.com/")

    private fun mirrorFirstCandidates(
        url: String,
        prefixes: List<String>,
        allowedPrefix: String,
    ): List<String> {
        val clean = url.trim()
        if (clean.isEmpty()) return emptyList()
        if (!clean.startsWith(allowedPrefix, ignoreCase = true)) {
            return listOf(clean)
        }
        return buildList {
            prefixes.forEach { prefix -> add(prefix + clean) }
            add(clean)
        }.distinct()
    }

    /**
     * 通过 `releases.atom` 轻量探测最新三段式 tag（**国内镜像优先，GitHub 直连兜底**）。
     *
     * 不走 `api.github.com`，因此不消耗未认证 API 的 60 次/小时/IP 配额。
     * 注意 atom 不区分 `prerelease`，因此调用方检测到「比本机新」的 tag 后应再调 [latest] 确认正式版。
     */
    suspend fun latestTagViaAtom(): String? = withContext(Dispatchers.IO) {
        val candidates = atomCandidates()
        var lastError: Exception? = null
        for (candidate in candidates) {
            try {
                val body = getText(candidate, accept = "application/atom+xml, application/xml, text/xml")
                val tag = extractLatestTagFromAtom(body)
                if (!tag.isNullOrBlank()) return@withContext tag
                lastError = IllegalStateException("公告源未返回有效版本信息")
            } catch (e: Exception) {
                lastError = e
            }
        }
        if (lastError != null) throw lastError
        null
    }

    internal fun extractLatestTagFromAtom(xml: String): String? {
        if (!xml.contains("<feed", ignoreCase = true)) return null
        val tags = ATOM_TAG_LINK.findAll(xml)
            .mapNotNull { match ->
                val raw = match.groupValues[1].trim()
                raw.takeIf { strictTagVersion(it) != null }
            }
            .distinct()
            .toList()
        return tags.maxWithOrNull { a, b ->
            val va = strictTagVersion(a) ?: return@maxWithOrNull -1
            val vb = strictTagVersion(b) ?: return@maxWithOrNull 1
            compareVersions(va, vb)
        }
    }

    /**
     * 通过 GitHub 网页端 `/releases/latest` 的 302 `Location` 头轻量探测最新正式版 tag。
     *
     * 不走 `api.github.com`，因此不消耗未认证 API 的 60 次/小时/IP 配额，响应仅数百字节。
     * 返回 null 表示跳转地址里不含 tag；网络失败时抛异常由调用方走失败退避。
     */
    suspend fun latestTagViaRedirect(): String? = withContext(Dispatchers.IO) {
        val request = LitHttp.request(
            url = LATEST_REDIRECT_URL,
            method = "GET",
            headers = mapOf(
                "User-Agent" to "Luo-lit-update-checker",
                "Referer" to RELEASES_PAGE,
            ),
        )
        LitHttp.blocking(request).use { response ->
            val location = response.header("Location").orEmpty()
            extractTagFromLocation(location)
        }
    }

    internal fun extractTagFromLocation(location: String): String? {
        val marker = "/releases/tag/"
        val idx = location.indexOf(marker)
        if (idx < 0) return null
        val tail = location.substring(idx + marker.length)
            .substringBefore('?')
            .substringBefore('#')
            .substringBefore('/')
            .trim()
        return tail.takeIf { it.isNotEmpty() }
    }

    /** 当轻量探测确认有新版但 `api.github.com` 被限流/失败时，构造可弹窗和可下载的兜底信息。 */
    fun fallbackInfoForTag(tag: String): UpdateInfo {
        val cleanTag = tag.trim()
        return UpdateInfo(
            version = cleanTag,
            name = cleanTag,
            notes = "发现新版本 $cleanTag（更新说明暂时无法从 GitHub API 获取，可点击下载直接安装，或前往发布页查看详情）。",
            apkUrl = "https://github.com/$OWNER/$REPO/releases/download/$cleanTag/app-release.apk",
            pageUrl = "$RELEASES_PAGE/tag/$cleanTag",
            publishedAt = "",
        )
    }

    /**
     * 拉取最新 release（**国内镜像优先，GitHub API 直连兜底**）。
     *
     * 「最新」的判定：**tag 里版本号最大的那条**（规则见 [parseReleases]）。
     * 预发布（`prerelease=true`）不参与，避免把测试包推给正式用户。
     *
     * 返回 null 表示「确实没有发布过正式 release」；所有线路均失败或返回非 JSON 数组
     * （例如镜像跑路返回 HTML 错误页）时抛异常，避免误判为「没有版本」。
     */
    suspend fun latest(): UpdateInfo? = withContext(Dispatchers.IO) {
        val candidates = apiCandidates()
        var lastError: Exception? = null
        for (candidate in candidates) {
            try {
                val body = getText(candidate, accept = "application/json")
                // 先校验必须是合法 JSON 数组，防止失效镜像返回 HTTP 200 的 HTML 页被误判为「无版本」
                if (runCatching { json.parseToJsonElement(body) as JsonArray }.getOrNull() == null) {
                    throw IllegalStateException("镜像或接口返回了无效 JSON")
                }
                return@withContext parseReleases(body)
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("检查更新失败")
    }

    /**
     * 把 tag 归一到裸三段式：`v1.2.3` / `V1.2.3` → `1.2.3`；
     * 不合规的（`1.0-20261107`、`luo-lit-v0.6-20261106`、`1.2`、`v1.1-beta`）→ null。
     *
     * 之所以要「合规才参与」：历史 tag 混着日期、前缀、项目名，拿它们比大小只会比出笑话
     * （`1.2-20261110` 在字符串上大于 `1.10.0`）。版本高低只认三段式，别的写法一律不参赛。
     */
    internal fun strictTagVersion(tag: String): String? {
        val m = SEMVER_TAG.matchEntire(tag.trim()) ?: return null
        return "${m.groupValues[1]}.${m.groupValues[2]}.${m.groupValues[3]}"
    }

    /**
     * 解析 GitHub releases 响应，选出「最新版」。
     *
     * 规则（按优先级）：
     *  1. 丢掉 `prerelease=true` 的测试包。
     *  2. 只看 tag 合规（`v a.b.c`）的 release，在其中取**版本号最大**的那条——
     *     与数组顺序无关，也与 `created_at` 无关。补发旧版本、调整发行时间都不会影响结果。
     *  3. 同版本（`v1.2.3` 与 `1.2.3`、或重复发布）时，取发行时间更新的；
     *     时间也相同，取带 APK 资源的那条。
     *  4. 一条合规 tag 都没有时（例如只有 v1.0 时代的历史 release），
     *     退回「发行时间最新」，保证老仓库不至于彻底查不到更新。
     *
     * 为什么不再按时间选：
     *  时间只说明「谁最后上传」，不说明「谁更新」。发一版 v1.2.0 后又补传 v1.1.1 的修复包，
     *  时间会把用户领到更旧的版本；tag 才是版本语义的唯一来源。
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
            // GitHub 的 release 同时给 published_at 与 created_at，优先发布时刻
            val raw = listOf("published_at", "created_at")
                .firstNotNullOfOrNull {
                    obj[it]?.jsonPrimitive?.contentOrNull?.takeIf { s -> s.isNotBlank() }
                }
                .orEmpty()
            // 形如 2026-11-06T18:44:34Z
            java.time.OffsetDateTime.parse(raw).toInstant().toEpochMilli()
        }.getOrDefault(0L)

        fun apkOf(obj: JsonObject): String? =
            (obj["assets"] as? JsonArray)?.mapNotNull { it as? JsonObject }
                ?.firstOrNull {
                    (it["name"]?.jsonPrimitive?.contentOrNull ?: "")
                        .endsWith(".apk", ignoreCase = true)
                }
                ?.let { it["browser_download_url"]?.jsonPrimitive?.contentOrNull }
                ?.takeIf { it.isNotBlank() }

        // 1. 按「tag 里的版本号」选最新，时间只做同版本的次序，不合规 tag 只在兜底时用
        val newest = items.maxWithOrNull { a, b ->
            val va = strictTagVersion(tagOf(a))
            val vb = strictTagVersion(tagOf(b))
            when {
                // 合规 tag 一律排在非合规前面：只要有一个 v a.b.c，历史写法就不参赛
                (va != null) != (vb != null) -> if (va != null) 1 else -1
                va != null && vb != null -> {
                    val byVersion = compareVersions(va, vb)
                    if (byVersion != 0) byVersion
                    else {
                        val byTime = createdAtOf(a).compareTo(createdAtOf(b))
                        if (byTime != 0) byTime
                        else (if (apkOf(a) != null) 1 else 0) - (if (apkOf(b) != null) 1 else 0)
                    }
                }
                // 一个合规 tag 都没有：退回按发行时间兜底
                else -> createdAtOf(a).compareTo(createdAtOf(b))
            }
        } ?: items.first()

        fun s(key: String): String =
            runCatching { newest[key]?.jsonPrimitive?.contentOrNull.orEmpty() }.getOrDefault("")

        val tag = s("tag_name").ifBlank { s("name") }

        return UpdateInfo(
            version = tag.ifBlank { tagOf(newest) },
            name = s("name").ifBlank { tag },
            notes = s("body"),
            apkUrl = apkOf(newest),
            pageUrl = RELEASES_PAGE,
            publishedAt = s("published_at").ifBlank { s("created_at") },
        )
    }

    private fun JsonObject.flag(key: String): Boolean? =
        runCatching { this[key]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() }
            .getOrNull()


    private fun getText(url: String, accept: String): String {
        val request = LitHttp.request(
            url = url,
            method = "GET",
            headers = mapOf(
                "Accept" to accept,
                "User-Agent" to "Luo-lit-update-checker",
                "Referer" to RELEASES_PAGE,
            ),
        )
        // 用短超时且跟随重定向的 client：镜像失效时快速回退，最终直连 GitHub 兜底
        return LitHttp.blocking(checkClient, request).use { response ->
            val code = response.code
            if (code !in 200..299) {
                // GitHub 对匿名 API 限 60 次/小时/IP，超了给可操作的提示，
                // 而不是把 HTTP 码直接甩给用户
                val hint = when (code) {
                    403, 429 -> "GitHub 暂时限制访问，请稍后再试"
                    in 500..599 -> "GitHub 服务异常，请稍后再试"
                    else -> "检查更新失败：HTTP $code"
                }
                throw IllegalStateException(hint)
            }
            response.body.string()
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
