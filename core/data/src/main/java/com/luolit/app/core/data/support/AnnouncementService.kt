package com.luolit.app.core.data.support

import com.luolit.app.core.data.net.LitHttp
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object AnnouncementService {

    private const val OWNER = "AshSuperHell"
    private const val REPO = "LitPeriscope"
    private const val FILE = "ANNOUNCEMENT.md"

    const val API_URL =
        "https://api.github.com/repos/$OWNER/$REPO/contents/$FILE"

    private val client by lazy {
        LitHttp.newClient {
            connectTimeout(8, TimeUnit.SECONDS)
            readTimeout(10, TimeUnit.SECONDS)
            followRedirects(true)
            followSslRedirects(true)
        }
    }

    suspend fun fetch(): String = fetch(fetcher = { fetchRaw() })

    internal suspend fun fetch(fetcher: suspend () -> String): String = withContext(Dispatchers.IO) {
        fetcher().replace("\r\n", "\n").trim()
    }

    private suspend fun fetchRaw(): String {
        val request = LitHttp.request(
            url = API_URL,
            method = "GET",
            headers = mapOf(
                "Accept" to "application/vnd.github.raw",
                "User-Agent" to "Luo-lit-announcement",
            ),
        )
        return LitHttp.execute(client, request).use { response ->
            val code = response.code
            if (code !in 200..299) {
                val hint = when (code) {
                    404 -> "公告文件不存在：仓库里还没有 $FILE"
                    403, 429 -> "GitHub 暂时限制访问，请稍后再试"
                    in 500..599 -> "GitHub 服务异常，请稍后再试"
                    else -> "读取公告失败：HTTP $code"
                }
                throw IllegalStateException(hint)
            }
            response.body.string()
        }
    }
}
