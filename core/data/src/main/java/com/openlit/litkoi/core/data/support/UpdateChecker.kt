package com.openlit.litkoi.core.data.support

import com.openlit.litkoi.core.data.net.LitHttp
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * GitHub Releases 决定版本、说明和摘要；Gitee 只提供同版本的备用下载。
 *
 * 仓库地址：
 * - GitHub：https://github.com/open-lit/lit-koi
 * - Gitee 镜像：https://gitee.com/open-lit/lit-koi
 * 直接拉 release 列表，按 tag 里的版本号选出最大的那条：
 * - GET https://gitee.com/api/v5/repos/{owner}/{repo}/releases?page=1&per_page=100
 * - GET https://api.github.com/repos/{owner}/{repo}/releases?per_page=100
 *
 * 只做「检查 + 提供下载链接」，不做静默安装——APK 下载完成后由用户确认交给系统安装器。
 */

/** 一次版本检查的结果。 */
data class UpdateInfo(
    /** release 的 tag，例如 v1.1.1 */
    val version: String,
    val name: String,
    val notes: String,
    /** 首选 APK 直链；找不到 apk 资源时为 null（仍可跳 release 页面） */
    val apkUrl: String?,
    val pageUrl: String,
    val publishedAt: String,
    /** 备用 APK 直链（例如主源为 Gitee 时附带 GitHub 原链）。 */
    val fallbackApkUrls: List<String> = emptyList(),
    val apkSha256: String? = null,
) {
    /** 按优先级去重后的全部可尝试下载直链。 */
    val downloadUrls: List<String>
        get() = (listOfNotNull(apkUrl) + fallbackApkUrls)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
}

object UpdateChecker {

    private const val GITHUB_OWNER = "open-lit"
    private const val GITHUB_REPO = "lit-koi"
    private const val GITEE_OWNER = "open-lit"
    private const val GITEE_REPO = "lit-koi"

    // per_page 取上限 100：只看前 10 条的话，历史 release 攒多了以后
    // 真正最大的那个 tag 可能压根不在第一页里，于是「按 tag 最大」直接失效。
    private const val GITHUB_API =
        "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases?per_page=100"
    private const val GITEE_API =
        "https://gitee.com/api/v5/repos/$GITEE_OWNER/$GITEE_REPO/releases?page=1&per_page=100"

    const val RELEASES_PAGE = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases"
    const val GITEE_RELEASES_PAGE = "https://gitee.com/$GITEE_OWNER/$GITEE_REPO/releases"
    private const val LATEST_REDIRECT_URL = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
    /** 仓库主页：关于页点「洛鲤」跳这里。 */
    const val REPOSITORY = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO"

    /** 官方结果返回后，镜像地址最多等这么久。 */
    private const val SECONDARY_GRACE_MS = 3_000L

    // 短超时并跟随重定向：国内无代理时 GitHub 偶发阻断，不让用户干等。
    private val client by lazy {
        LitHttp.newClient {
            connectTimeout(8, TimeUnit.SECONDS)
            readTimeout(10, TimeUnit.SECONDS)
            followRedirects(true)
            followSslRedirects(false)
        }
    }

    /** 官方直连失败后可以从这些地址下载同一份 APK，仍使用官方摘要校验。 */
    private val MIRROR_PREFIXES = listOf(
        "https://gh-proxy.com/",
        "https://cdn.gh-proxy.com/",
        "https://gh.ddlc.top/",
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 官方元数据来自固定端点；正式版页面的跳转地址由调用方核对。 */
    private val checkClient by lazy {
        LitHttp.newClient {
            connectTimeout(5, TimeUnit.SECONDS)
            readTimeout(8, TimeUnit.SECONDS)
            followRedirects(false)
            followSslRedirects(false)
        }
    }

    fun downloadCandidates(url: String): List<String> {
        val clean = url.trim()
        if (clean.isEmpty()) return emptyList()
        if (!clean.startsWith("$RELEASES_PAGE/download/")) return listOf(clean)
        return listOf(clean) + MIRROR_PREFIXES.map { it + clean }
    }

    /** 展开官方直连和备用下载地址并去重。 */
    fun expandDownloadCandidates(urls: List<String>): List<String> =
        urls.flatMap { downloadCandidates(it) }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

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
                "User-Agent" to "Litkoi-update-checker",
                "Referer" to RELEASES_PAGE,
            ),
        )
        LitHttp.execute(checkClient, request).use { response ->
            if (!response.isRedirect) return@use null
            val location = response.header("Location").orEmpty()
            val officialTagUrl = runCatching { java.net.URI(LATEST_REDIRECT_URL).resolve(location) }.getOrNull()
            if (officialTagUrl?.scheme != "https" || officialTagUrl.host != "github.com" ||
                !officialTagUrl.path.startsWith("/$GITHUB_OWNER/$GITHUB_REPO/releases/tag/")
            ) return@use null
            extractTagFromLocation(officialTagUrl.toString())?.takeIf { strictTagVersion(it) != null }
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

    /** API 不可用但官方页面确认版本时，只提供发布页。 */
    fun fallbackInfoForTag(tag: String): UpdateInfo {
        val cleanTag = tag.trim()
        return UpdateInfo(
            version = cleanTag,
            name = cleanTag,
            notes = "发现新版本 $cleanTag，暂时无法从 GitHub 获取安装包校验信息，可前往官方发布页。",
            apkUrl = null,
            pageUrl = "$RELEASES_PAGE/tag/$cleanTag",
            publishedAt = "",
        )
    }

    /** 仅查询 Gitee 国内直连源。 */
    private suspend fun latestFromGitee(includePrerelease: Boolean): UpdateInfo? = withContext(Dispatchers.IO) {
        val body = get(GITEE_API, GITEE_RELEASES_PAGE, "Gitee")
        if (runCatching { json.parseToJsonElement(body) as JsonArray }.getOrNull() == null) {
            throw IllegalStateException("Gitee 接口返回了无效 JSON")
        }
        parseReleases(body = body, releasesPage = GITEE_RELEASES_PAGE, includePrerelease = includePrerelease)
    }

    /** 正式版本与 APK 摘要只取自官方 GitHub API。 */
    private suspend fun latestFromGithub(includePrerelease: Boolean): UpdateInfo? = withContext(Dispatchers.IO) {
        val body = get(GITHUB_API, RELEASES_PAGE, "GitHub", httpClient = checkClient)
        if (runCatching { json.parseToJsonElement(body) as JsonArray }.getOrNull() == null) {
            throw IllegalStateException("GitHub 接口返回了无效 JSON")
        }
        val release = parseReleases(body = body, releasesPage = RELEASES_PAGE, includePrerelease = includePrerelease)
            ?: return@withContext null
        val validUrl = release.apkUrl?.takeIf {
            release.apkSha256 != null &&
                it.startsWith("$RELEASES_PAGE/download/${release.version}/") &&
                it.substringAfterLast('/') == "app-release.apk"
        }
        release.copy(apkUrl = validUrl)
    }

    /**
     * 拉取最新正式 release，官方已确认该安装包时才读取备用下载地址。
     *
     * 「最新」的判定：**tag 里版本号最大的那条**（规则见 [parseReleases]）。
     * 正式渠道忽略预发布；测试版渠道（[includePrerelease] = true）把 beta/rc 也纳入比较，
     * 但仍按 SemVer 选择最高版本，正式版发布后会自动盖过同系列 beta/rc。
     *
     * 返回 null 表示官方没有可用 release；官方失败时抛异常。
     */
    suspend fun latest(includePrerelease: Boolean = false): UpdateInfo? = withContext(Dispatchers.IO) {
        resolveLatest(
            fetchGitee = { latestFromGitee(includePrerelease) },
            fetchGithub = { latestFromGithub(includePrerelease) },
        )
    }

    /** 同版本镜像只补充下载地址，摘要和版本仍来自 GitHub。 */
    internal suspend fun resolveLatest(
        fetchGitee: suspend () -> UpdateInfo?,
        fetchGithub: suspend () -> UpdateInfo?,
        secondaryGraceMs: Long = SECONDARY_GRACE_MS,
    ): UpdateInfo? {
        val official = fetchGithub() ?: return null
        if (official.apkUrl == null || official.apkSha256 == null) return official
        val mirror = withTimeoutOrNull(secondaryGraceMs) {
            try {
                fetchGitee()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        val mirrorUrl = mirror?.apkUrl?.takeIf {
            compareVersions(mirror.version, official.version) == 0 &&
                it.startsWith("$GITEE_RELEASES_PAGE/download/") &&
                it.substringAfterLast('/') == official.apkUrl.substringAfterLast('/')
        }
        return official.copy(fallbackApkUrls = listOfNotNull(mirrorUrl))
    }

    /**
     * 把 tag 归一到规范版本：`v1.2.3` → `1.2.3`，`v2.7.0-beta.1` → `2.7.0-beta.1`；
     * 不合规的（`1.0-20261107`、`luo-lit-v0.6-20261106`、`1.2`、`v1.1-beta`）→ null。
     *
     * 历史 tag 混着日期、前缀、项目名，版本高低只认 docs/ARCHITECTURE 的版本规范。
     */
    internal fun strictTagVersion(tag: String): String? =
        parseSemver(tag)?.let { version ->
            buildString {
                append(version.major).append('.').append(version.minor).append('.').append(version.patch)
                when (version.channel) {
                    VersionChannel.BETA -> append("-beta.").append(version.preNumber)
                    VersionChannel.RC -> append("-rc.").append(version.preNumber)
                    VersionChannel.STABLE -> Unit
                }
            }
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
    internal fun parseReleases(
        body: String,
        releasesPage: String = RELEASES_PAGE,
        includePrerelease: Boolean = false,
    ): UpdateInfo? {
        val arr = runCatching { json.parseToJsonElement(body) as JsonArray }.getOrNull()
            ?: return null

        val rawItems = arr.mapNotNull { it as? JsonObject }
            .filter { it.flag("draft") != true }
        if (rawItems.isEmpty()) return null

        fun tagOf(obj: JsonObject): String =
            runCatching {
                obj["tag_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    .ifBlank { obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty() }
            }.getOrDefault("")

        val items = rawItems.filter { obj ->
            if (includePrerelease) {
                true
            } else {
                // 正式用户不接收 prerelease 标记，也不接收带 -beta/-rc 的 tag（双保险）
                obj.flag("prerelease") != true && parseSemver(tagOf(obj))?.isPrerelease != true
            }
        }
        if (items.isEmpty()) return null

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

        fun apkAsset(obj: JsonObject): JsonObject? =
            (obj["assets"] as? JsonArray)?.mapNotNull { it as? JsonObject }
                ?.firstOrNull {
                    (it["name"]?.jsonPrimitive?.contentOrNull ?: "")
                        .endsWith(".apk", ignoreCase = true)
                }
        fun apkOf(obj: JsonObject): String? = apkAsset(obj)?.get("browser_download_url")
            ?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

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
            pageUrl = releasesPage,
            publishedAt = s("published_at").ifBlank { s("created_at") },
            apkSha256 = apkAsset(newest)?.get("digest")?.jsonPrimitive?.contentOrNull
                ?.let { Regex("sha256:([a-fA-F0-9]{64})").matchEntire(it)?.groupValues?.get(1) },
        )
    }

    private fun JsonObject.flag(key: String): Boolean? =
        runCatching { this[key]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() }
            .getOrNull()


    private suspend fun get(
        url: String,
        referer: String,
        providerName: String,
        accept: String = "application/json",
        httpClient: okhttp3.OkHttpClient = client,
    ): String {
        val request = LitHttp.request(
            url = url,
            method = "GET",
            headers = mapOf(
                "Accept" to accept,
                "User-Agent" to "Litkoi-update-checker",
                "Referer" to referer,
            ),
        )
        // 走短超时、跟随重定向的协程客户端：取消或超时会立刻断开底层连接。
        return LitHttp.execute(httpClient, request).use { response ->
            val code = response.code
            if (code !in 200..299) {
                // 匿名 API 偶有频率限制，给可操作的提示，而不是把 HTTP 码直接甩给用户
                val hint = when (code) {
                    403, 429 -> "$providerName 暂时限制访问，请稍后再试"
                    in 500..599 -> "$providerName 服务异常，请稍后再试"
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

enum class VersionChannel { BETA, RC, STABLE }

data class ParsedVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val channel: VersionChannel = VersionChannel.STABLE,
    val preNumber: Int = 0,
) {
    val isPrerelease: Boolean get() = channel != VersionChannel.STABLE

    /** base 为稳定版预留 100 个号，beta 用 1..49，rc 用 51..99。 */
    val versionCode: Long
        get() {
            val base = (major.toLong() * 10_000L + minor.toLong() * 100L + patch.toLong()) * 100L
            return when (channel) {
                VersionChannel.STABLE -> base
                VersionChannel.BETA -> base - 100L + preNumber
                VersionChannel.RC -> base - 50L + preNumber
            }
        }

    fun compareTo(other: ParsedVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        val rank = { c: VersionChannel ->
            when (c) {
                VersionChannel.BETA -> 0
                VersionChannel.RC -> 1
                VersionChannel.STABLE -> 2
            }
        }
        val byChannel = rank(channel).compareTo(rank(other.channel))
        if (byChannel != 0) return byChannel
        if (channel == VersionChannel.STABLE) return 0
        return preNumber.compareTo(other.preNumber)
    }
}

private val PARSED_VERSION_TAG = Regex(
    "^[vV]?(\\d+)\\.(\\d+)\\.(\\d+)(?:-(beta|rc)\\.(\\d+))?$",
    RegexOption.IGNORE_CASE,
)

fun parseSemver(value: String): ParsedVersion? {
    val m = PARSED_VERSION_TAG.matchEntire(value.trim()) ?: return null
    val major = m.groupValues[1].toIntOrNull() ?: return null
    val minor = m.groupValues[2].toIntOrNull() ?: return null
    val patch = m.groupValues[3].toIntOrNull() ?: return null
    if (major < 0 || minor !in 0..99 || patch !in 0..99) return null
    val channelRaw = m.groupValues[4].lowercase()
    val preText = m.groupValues[5]
    val channel = when (channelRaw) {
        "beta" -> VersionChannel.BETA
        "rc" -> VersionChannel.RC
        else -> VersionChannel.STABLE
    }
    val pre = if (preText.isEmpty()) 0 else (preText.toIntOrNull() ?: return null)
    if (channel != VersionChannel.STABLE && pre !in 1..49) return null
    return ParsedVersion(major, minor, patch, channel, pre)
}

/** 版本名对应的 versionCode；非规范格式返回 null。 */
fun versionCodeOf(version: String): Long? = parseSemver(version)?.versionCode

/** 当前安装版本是否走测试版更新渠道。 */
fun isPrereleaseVersion(version: String): Boolean = parseSemver(version)?.isPrerelease == true

/**
 * 比较两个版本号，返回 >0 表示 [a] 比 [b] 新。
 *
 * 规范版本按 SemVer 比较：`2.7.0-beta.1 < 2.7.0-beta.2 < 2.7.0-rc.1 < 2.7.0`。
 * 同时兼容历史遗留的 `1.0-20261107`（主版本 + 日期）这类写法：解析失败时退回旧的按段比较。
 */
fun compareVersions(a: String, b: String): Int {
    val pa = parseSemver(a)
    val pb = parseSemver(b)
    if (pa != null && pb != null) return pa.compareTo(pb)

    fun parts(v: String): List<String> =
        v.trim()
            .removePrefix("v")
            .removePrefix("V")
            .split('.', '-', '_')
            .filter { it.isNotEmpty() }

    val xa = parts(a)
    val xb = parts(b)
    for (i in 0 until maxOf(xa.size, xb.size)) {
        val x = xa.getOrNull(i) ?: return -1
        val y = xb.getOrNull(i) ?: return 1
        val nx = x.toLongOrNull()
        val ny = y.toLongOrNull()
        val cmp = if (nx != null && ny != null) nx.compareTo(ny) else x.compareTo(y)
        if (cmp != 0) return cmp
    }
    return 0
}
