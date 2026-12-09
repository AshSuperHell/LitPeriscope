package com.luolit.app.core.data.support

import com.luolit.app.core.data.net.LitHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/** GitHub contributors 列表里的一项。 */
data class GithubContributor(
    val login: String,
    val avatarUrl: String,
    val contributions: Int,
)

/**
 * 从 GitHub 项目直接读取贡献者（头像 + login + 提交数）。
 *
 * 注意：只有**提交邮箱关联了 GitHub 账号**的人才会出现在这里。
 * 本仓库里 Rhys / ShuaiDeZhuoJi 的历史提交用的是 Gitee 邮箱，GitHub 不会把他们算进 contributors。
 *
 * 10 分钟内存缓存：设置页可能反复打开，GitHub 匿名 API 限 60 次/小时。
 */
object GithubContributors {

    private const val API =
        "https://api.github.com/repos/AshSuperHell/LitPeriscope/contributors?per_page=100"
    private const val CACHE_MS = 10 * 60 * 1000L

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private var cachedAt = 0L
    private var cached: List<GithubContributor> = emptyList()

    suspend fun list(force: Boolean = false): List<GithubContributor> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!force && cached.isNotEmpty() && now - cachedAt < CACHE_MS) {
            return@withContext cached
        }
        val parsed = parse(fetch())
        cached = parsed
        cachedAt = now
        parsed
    }

    internal fun parse(body: String): List<GithubContributor> {
        val array = runCatching { json.parseToJsonElement(body) as JsonArray }.getOrNull()
            ?: return emptyList()
        return array.mapNotNull { element ->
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
    }

    private fun fetch(): String {
        val request = LitHttp.request(
            url = API,
            method = "GET",
            headers = mapOf(
                "Accept" to "application/vnd.github+json",
                "User-Agent" to "Luo-lit-app",
            ),
        )
        return LitHttp.blocking(LitHttp.redirecting, request).use { response ->
            if (response.code !in 200..299) {
                val hint = when (response.code) {
                    403, 429 -> "GitHub 暂时限制访问，请稍后再试"
                    in 500..599 -> "GitHub 服务异常，请稍后再试"
                    else -> "读取开发者失败：HTTP ${response.code}"
                }
                throw IllegalStateException(hint)
            }
            response.body.string()
        }
    }
}
