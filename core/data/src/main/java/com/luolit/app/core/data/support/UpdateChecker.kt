package com.luolit.app.core.data.support

import com.luolit.app.core.data.net.LitHttp
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive


data class UpdateInfo(
    val version: String,
    val name: String,
    val notes: String,
    val apkUrl: String?,
    val pageUrl: String,
    val publishedAt: String,
    val fallbackApkUrls: List<String> = emptyList(),
) {
    val downloadUrls: List<String>
        get() = (listOfNotNull(apkUrl) + fallbackApkUrls)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
}

object UpdateChecker {

    private const val GITHUB_OWNER = "AshSuperHell"
    private const val GITHUB_REPO = "LitPeriscope"
    private const val GITEE_OWNER = "ashsuperhell"
    private const val GITEE_REPO = "lit_-periscope"

    private const val GITHUB_API =
        "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases?per_page=100"
    private const val GITEE_API =
        "https://gitee.com/api/v5/repos/$GITEE_OWNER/$GITEE_REPO/releases?page=1&per_page=100"

    const val RELEASES_PAGE = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases"
    const val GITEE_RELEASES_PAGE = "https://gitee.com/$GITEE_OWNER/$GITEE_REPO/releases"
    private const val LATEST_REDIRECT_URL = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
    private const val RELEASES_ATOM_URL = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases.atom"
    const val REPOSITORY = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO"

    //Gitee 已经返回后，最多再等 GitHub 这么久，避免海外域名黑洞拖慢检查。
    private const val SECONDARY_GRACE_MS = 3_000L

    private val client by lazy {
        LitHttp.newClient {
            connectTimeout(8, TimeUnit.SECONDS)
            readTimeout(10, TimeUnit.SECONDS)
            followRedirects(true)
            followSslRedirects(true)
        }
    }

    val MIRROR_PREFIXES: List<String> = listOf(
        "https://gh-proxy.com/",
        "https://cdn.gh-proxy.com/",
        "https://gh.ddlc.top/",
    )

    val API_MIRROR_PREFIXES: List<String> = listOf(
        "https://gh-proxy.com/",
        "https://cdn.gh-proxy.com/",
        "https://edgeone.gh-proxy.com/",
    )

    private val SEMVER_TAG = Regex("^[vV]?(\\d+)\\.(\\d+)\\.(\\d+)$")

    private val ATOM_TAG_LINK = Regex("""/releases/tag/([^"/?#\s]+)""")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    //更新检查专用短超时客户端：某个镜像跑路或无响应时 5 秒内快速切下一个，避免干等。
    private val checkClient by lazy {
        LitHttp.newClient {
            connectTimeout(5, TimeUnit.SECONDS)
            readTimeout(8, TimeUnit.SECONDS)
            followRedirects(true)
            followSslRedirects(true)
        }
    }

    fun downloadCandidates(url: String): List<String> =
        mirrorFirstCandidates(url, MIRROR_PREFIXES, allowedPrefix = "https://github.com/")

    fun expandDownloadCandidates(urls: List<String>): List<String> =
        urls.flatMap { downloadCandidates(it) }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    internal fun apiCandidates(url: String = GITHUB_API): List<String> =
        mirrorFirstCandidates(url, API_MIRROR_PREFIXES, allowedPrefix = "https://api.github.com/")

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

    suspend fun latestTagViaAtom(): String? = withContext(Dispatchers.IO) {
        val candidates = atomCandidates()
        var lastError: Exception? = null
        for (candidate in candidates) {
            try {
                val body = get(
                    url = candidate,
                    referer = RELEASES_PAGE,
                    providerName = "GitHub",
                    accept = "application/atom+xml, application/xml, text/xml",
                    httpClient = checkClient,
                )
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

    suspend fun latestTagViaRedirect(): String? = withContext(Dispatchers.IO) {
        val request = LitHttp.request(
            url = LATEST_REDIRECT_URL,
            method = "GET",
            headers = mapOf(
                "User-Agent" to "Luo-lit-update-checker",
                "Referer" to RELEASES_PAGE,
            ),
        )
        LitHttp.execute(checkClient, request).use { response ->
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

    fun fallbackInfoForTag(tag: String): UpdateInfo {
        val cleanTag = tag.trim()
        return UpdateInfo(
            version = cleanTag,
            name = cleanTag,
            notes = "发现新版本 $cleanTag（更新说明暂时无法从 GitHub API 获取，可点击下载直接安装，或前往发布页查看详情）。",
            apkUrl = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases/download/$cleanTag/app-release.apk",
            pageUrl = "$RELEASES_PAGE/tag/$cleanTag",
            publishedAt = "",
        )
    }

    suspend fun latestFromGitee(): UpdateInfo? = withContext(Dispatchers.IO) {
        val body = get(GITEE_API, GITEE_RELEASES_PAGE, "Gitee")
        if (runCatching { json.parseToJsonElement(body) as JsonArray }.getOrNull() == null) {
            throw IllegalStateException("Gitee 接口返回了无效 JSON")
        }
        parseReleases(body = body, releasesPage = GITEE_RELEASES_PAGE)
    }

    suspend fun latestFromGithub(): UpdateInfo? = withContext(Dispatchers.IO) {
        val candidates = apiCandidates()
        var lastError: Exception? = null
        for (candidate in candidates) {
            try {
                val body = get(candidate, RELEASES_PAGE, "GitHub", httpClient = checkClient)
                //先校验必须是合法 JSON 数组，防止失效镜像返回 HTTP 200 的 HTML 页被误判为「无版本」
                if (runCatching { json.parseToJsonElement(body) as JsonArray }.getOrNull() == null) {
                    throw IllegalStateException("镜像或接口返回了无效 JSON")
                }
                return@withContext parseReleases(body = body, releasesPage = RELEASES_PAGE)
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("检查更新失败")
    }

    //预发布（prerelease=true）不参与，避免把测试包推给正式用户。
    suspend fun latest(): UpdateInfo? = withContext(Dispatchers.IO) {
        resolveLatest(
            fetchGitee = { latestFromGitee() },
            fetchGithub = { latestFromGithub() },
        )
    }

    //如果 Gitee 镜像落后于 GitHub，返回版本更高的 GitHub 结果，避免静默漏更新。
    internal suspend fun resolveLatest(
        fetchGitee: suspend () -> UpdateInfo?,
        fetchGithub: suspend () -> UpdateInfo?,
        secondaryGraceMs: Long = SECONDARY_GRACE_MS,
    ): UpdateInfo? = coroutineScope {
        val giteeJob = async { runCatching { fetchGitee() } }
        val githubJob = async { runCatching { fetchGithub() } }
        try {
            val giteeResult = giteeJob.await()
            val githubResult: Result<UpdateInfo?>? = if (giteeResult.getOrNull() != null) {
                val waited = withTimeoutOrNull(secondaryGraceMs) { githubJob.await() }
                if (waited == null) githubJob.cancel()
                waited
            } else {
                githubJob.await()
            }

            val gitee = giteeResult.getOrNull()
            val github = githubResult?.getOrNull()
            when {
                gitee != null && github != null -> {
                    val cmp = compareVersions(gitee.version, github.version)
                    when {
                        cmp > 0 -> gitee
                        cmp < 0 -> github
                        else -> {
                            val primaryApk = gitee.apkUrl ?: github.apkUrl
                            val fallbackApks = listOfNotNull(github.apkUrl)
                                .filter { it.isNotBlank() && it != primaryApk }
                            gitee.copy(
                                apkUrl = primaryApk,
                                pageUrl = gitee.pageUrl,
                                notes = gitee.notes.ifBlank { github.notes },
                                publishedAt = gitee.publishedAt.ifBlank { github.publishedAt },
                                fallbackApkUrls = fallbackApks,
                            )
                        }
                    }
                }
                gitee != null -> gitee
                github != null -> github
                giteeResult.isSuccess && (githubResult == null || githubResult.isSuccess) -> null
                giteeResult.isSuccess && githubResult?.isFailure == true ->
                    throw githubResult.exceptionOrNull()!!
                else -> throw (giteeResult.exceptionOrNull()
                    ?: githubResult?.exceptionOrNull()
                    ?: IllegalStateException("检查更新失败"))
            }
        } finally {
            if (githubJob.isActive) githubJob.cancel()
        }
    }

    internal fun strictTagVersion(tag: String): String? {
        val m = SEMVER_TAG.matchEntire(tag.trim()) ?: return null
        return "${m.groupValues[1]}.${m.groupValues[2]}.${m.groupValues[3]}"
    }

    internal fun parseReleases(body: String, releasesPage: String = RELEASES_PAGE): UpdateInfo? {
        val arr = runCatching { json.parseToJsonElement(body) as JsonArray }.getOrNull()
            ?: return null

        val items = arr.mapNotNull { it as? JsonObject }
            .filter { it.flag("prerelease") != true }
        if (items.isEmpty()) return null

        fun tagOf(obj: JsonObject): String =
            runCatching {
                obj["tag_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    .ifBlank { obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty() }
            }.getOrDefault("")

        fun createdAtOf(obj: JsonObject): Long = runCatching {
            val raw = listOf("published_at", "created_at")
                .firstNotNullOfOrNull {
                    obj[it]?.jsonPrimitive?.contentOrNull?.takeIf { s -> s.isNotBlank() }
                }
                .orEmpty()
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

        val newest = items.maxWithOrNull { a, b ->
            val va = strictTagVersion(tagOf(a))
            val vb = strictTagVersion(tagOf(b))
            when {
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
                "User-Agent" to "Luo-lit-update-checker",
                "Referer" to referer,
            ),
        )
        return LitHttp.execute(httpClient, request).use { response ->
            val code = response.code
            if (code !in 200..299) {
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


//当前版本形如 1.1.1（见 gradle.properties 的语义化约定：主.次.修订），同时兼容历史遗留的 1.0-20261107（主版本 + 日期）与 release-1.0 这类写法，老用户装的是带日期的包，升级上来必须能正确判定「谁更新」。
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
