package com.luolit.app.core.data.support

import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.net.LitHttp
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** GitHub contributors 列表里的一项。 */
data class GithubContributor(
    val login: String,
    val avatarUrl: String,
    val contributions: Int,
)

/**
 * 一次加载开发者名单的结果。
 *
 * - [fromCache]：本次返回是否来自本地缓存（内存或磁盘）。
 * - [staleReason]：当需要联网刷新但失败、只能回退展示旧缓存时携带原因；
 *   为 `null` 表示刚从远端拿到最新数据，或仍处于有效缓存期内。
 */
data class GithubContributorsResult(
    val items: List<GithubContributor>,
    val fromCache: Boolean = false,
    val staleReason: String? = null,
)

/**
 * 从 GitHub 项目直接读取贡献者（头像 + login + 提交数）。
 *
 * 注意：只有**提交邮箱关联了 GitHub 账号**的人才会出现在这里。
 * 历史提交里的旧邮箱（如 Rhys 早期的 Gitee / QQ 邮箱）已直接改写为 GitHub noreply 邮箱。
 *
 * 6 小时内存 + 磁盘缓存：贡献者名单变化极低频，而校园网共用出口 IP 访问 GitHub
 * 匿名 API 只有 60 次/小时额度且偶发网络抖动；超期刷新失败时回退展示上次缓存。
 */
object GithubContributors {

    private const val API =
        "https://api.github.com/repos/AshSuperHell/LitPeriscope/contributors?per_page=100"
    private const val CACHE_FILE_NAME = "github-contributors.json"
    private const val AVATAR_DIR_NAME = "github-avatars"
    internal const val CACHE_MS = 6 * 60 * 60 * 1000L
    private const val AVATAR_CACHE_MS = 7 * 24 * 60 * 60 * 1000L
    private const val RETRY_DELAY_MS = 500L

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val cacheLock = Any()

    // 比全局客户端更短的超时：GitHub 偶发阻断时不要让用户干等 45 秒。
    private val githubClient by lazy {
        LitHttp.newClient {
            connectTimeout(8, TimeUnit.SECONDS)
            readTimeout(10, TimeUnit.SECONDS)
            followRedirects(true)
            followSslRedirects(true)
        }
    }

    private var cachedAt = 0L
    private var cached: List<GithubContributor> = emptyList()

    private class FetchException(
        override val message: String,
        val retryable: Boolean,
    ) : IllegalStateException(message)

    suspend fun load(
        force: Boolean = false,
        cacheDir: File? = null,
    ): GithubContributorsResult = load(
        force = force,
        cacheDir = cacheDir,
        nowProvider = System::currentTimeMillis,
        fetcher = { fetchOnce() },
    )

    internal suspend fun load(
        force: Boolean = false,
        cacheDir: File? = null,
        nowProvider: () -> Long = System::currentTimeMillis,
        fetcher: suspend () -> String,
    ): GithubContributorsResult = withContext(Dispatchers.IO) {
        val now = nowProvider()
        val cacheFile = cacheDir?.let { File(it, CACHE_FILE_NAME) }
        val (snapshot, snapshotAt) = readCache(cacheFile)

        if (!force && snapshot.isNotEmpty() && now - snapshotAt in 0 until CACHE_MS) {
            return@withContext GithubContributorsResult(items = snapshot, fromCache = true)
        }

        try {
            val raw = fetchWithRetry(fetcher)
            val parsed = parse(raw)
            if (parsed.isEmpty() && snapshot.isNotEmpty()) {
                return@withContext GithubContributorsResult(
                    items = snapshot,
                    fromCache = true,
                    staleReason = "未读到最新名单",
                )
            }
            if (parsed.isNotEmpty()) {
                writeCache(cacheFile, parsed, now)
            }
            GithubContributorsResult(items = parsed, fromCache = false)
        } catch (e: Exception) {
            val reason = e.message?.takeIf { it.isNotBlank() } ?: "暂时连不上 GitHub，请稍后再试"
            if (snapshot.isNotEmpty()) {
                GithubContributorsResult(
                    items = snapshot,
                    fromCache = true,
                    staleReason = reason,
                )
            } else {
                throw IllegalStateException(reason, e)
            }
        }
    }

    /**
     * 通过带超时的 [LitHttp] 加载头像并缓存到 [cacheDir]，避免裸 `URL.openStream()` 长期挂起。
     */
    suspend fun fetchAvatarBytes(
        url: String,
        cacheDir: File? = null,
        nowMillis: Long = System.currentTimeMillis(),
    ): ByteArray? = withContext(Dispatchers.IO) {
        if (url.isBlank()) return@withContext null
        val file = cacheDir?.let { dir ->
            File(File(dir, AVATAR_DIR_NAME), "${url.hashCode().toUInt().toString(16)}.img")
        }
        if (file != null && file.isFile && file.length() > 0L) {
            val age = nowMillis - file.lastModified()
            if (age in 0 until AVATAR_CACHE_MS) {
                try {
                    return@withContext file.readBytes()
                } catch (_: Exception) {
                    // 缓存损坏时忽略并重新拉取
                }
            }
        }
        val request = LitHttp.request(
            url = url,
            method = "GET",
            headers = mapOf("User-Agent" to "Luo-lit-app"),
        )
        try {
            LitHttp.execute(githubClient, request).use { response ->
                if (response.code !in 200..299) return@withContext null
                val bytes = response.body.bytes()
                if (bytes.isEmpty()) return@withContext null
                if (file != null) {
                    try {
                        file.parentFile?.mkdirs()
                        file.writeBytes(bytes)
                    } catch (_: Exception) {
                        // 落盘失败不影响本次展示
                    }
                }
                bytes
            }
        } catch (_: Exception) {
            // 联网失败但磁盘还有过期头像时继续兜底显示
            if (file != null && file.isFile && file.length() > 0L) {
                try {
                    file.readBytes()
                } catch (_: Exception) {
                    null
                }
            } else {
                null
            }
        }
    }

    internal fun parse(body: String): List<GithubContributor> {
        val array = runCatching { json.parseToJsonElement(body) as JsonArray }.getOrNull()
            ?: return emptyList()
        return parseArray(array)
    }

    internal fun resetMemoryCacheForTest() {
        synchronized(cacheLock) {
            cached = emptyList()
            cachedAt = 0L
        }
    }

    private fun parseArray(array: JsonArray): List<GithubContributor> =
        array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val login = obj["login"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val avatar = obj["avatar_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (login.isBlank() || avatar.isBlank()) return@mapNotNull null
            GithubContributor(
                login = login,
                avatarUrl = avatar,
                contributions = obj["contributions"]?.jsonPrimitive?.intOrNull ?: 0,
            )
        }

    private fun readCache(cacheFile: File?): Pair<List<GithubContributor>, Long> {
        synchronized(cacheLock) {
            if (cached.isNotEmpty()) return cached to cachedAt
        }
        if (cacheFile == null || !cacheFile.isFile) return emptyList<GithubContributor>() to 0L
        val loaded = try {
            val root = json.parseToJsonElement(cacheFile.readText()).jsonObject
            val savedAt = root["savedAt"]?.jsonPrimitive?.longOrNull ?: 0L
            val items = parseArray(root["items"]?.jsonArray ?: JsonArray(emptyList()))
            if (items.isNotEmpty() && savedAt > 0L) items to savedAt else null
        } catch (_: Exception) {
            null
        } ?: return emptyList<GithubContributor>() to 0L
        synchronized(cacheLock) {
            if (cached.isEmpty()) {
                cached = loaded.first
                cachedAt = loaded.second
            }
            return cached to cachedAt
        }
    }

    private fun writeCache(cacheFile: File?, items: List<GithubContributor>, now: Long) {
        synchronized(cacheLock) {
            cached = items
            cachedAt = now
        }
        if (cacheFile == null) return
        try {
            cacheFile.parentFile?.mkdirs()
            val payload = buildJsonObject {
                put("savedAt", now)
                put(
                    "items",
                    buildJsonArray {
                        for (item in items) {
                            add(
                                buildJsonObject {
                                    put("login", item.login)
                                    put("avatar_url", item.avatarUrl)
                                    put("contributions", item.contributions)
                                },
                            )
                        }
                    },
                )
            }
            cacheFile.writeText(json.encodeToString(payload))
        } catch (_: Exception) {
            // 磁盘写入失败时仍保留内存缓存
        }
    }

    private suspend fun fetchWithRetry(fetcher: suspend () -> String): String {
        var attempt = 0
        while (true) {
            try {
                return fetcher()
            } catch (e: FetchException) {
                if (!e.retryable || attempt >= 1) throw e
            } catch (e: ApiException) {
                if (attempt >= 1) throw IllegalStateException("暂时连不上 GitHub，请稍后再试", e)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (attempt >= 1) throw IllegalStateException("暂时连不上 GitHub，请稍后再试", e)
            }
            attempt++
            delay(RETRY_DELAY_MS)
        }
    }

    private suspend fun fetchOnce(): String {
        val request = LitHttp.request(
            url = API,
            method = "GET",
            headers = mapOf(
                "Accept" to "application/vnd.github+json",
                "User-Agent" to "Luo-lit-app",
            ),
        )
        return LitHttp.execute(githubClient, request).use { response ->
            val code = response.code
            if (code !in 200..299) {
                val (hint, retryable) = when (code) {
                    403, 429 -> "GitHub 暂时限制访问，请稍后再试" to false
                    in 500..599 -> "GitHub 服务异常，请稍后再试" to true
                    else -> "读取开发者失败：HTTP $code" to false
                }
                throw FetchException(hint, retryable)
            }
            response.body.string()
        }
    }
}
