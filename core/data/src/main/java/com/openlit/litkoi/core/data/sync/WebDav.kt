package com.openlit.litkoi.core.data.sync

import com.openlit.litkoi.core.model.User
import java.io.IOException
import java.net.URI
import java.net.URL
import java.util.Base64
import com.openlit.litkoi.core.data.net.ApiException
import com.openlit.litkoi.core.data.net.LitHttp
import okhttp3.RequestBody.Companion.toRequestBody

//PROPFIND 的结果不可作为「有没有文件」的唯一依据：个别服务端会返回 207 但正文为空，或者不认 Depth: 0。
object WebDav {

    //界面上必须说清楚，否则用户填了登录密码，服务器只会给 401。
    const val JIANGUOYUN_PASSWORD_URL = "https://www.jianguoyun.com/#/safety"

    const val JIANGUOYUN_URL = "https://dav.jianguoyun.com/dav/"

    const val FILE_PREFIX = "luolit-"

    const val MAX_BYTES = 8L * 1024 * 1024

    fun parseServer(input: String): ServerUrl? {
        val text = input.trim()
        if (text.isEmpty()) return null
        val url = try {
            URL(text)
        } catch (e: Exception) {
            return null
        }
        val scheme = url.protocol.lowercase()
        if (scheme != "http" && scheme != "https") return null
        val host = url.host
        if (host.isBlank()) return null
        val origin = "$scheme://$host" + if (url.port > 0 && url.port != url.defaultPort) ":${url.port}" else ""
        return ServerUrl(origin = origin, basePath = url.path.orEmpty(), directory = "")
    }

    data class ServerUrl(val origin: String, val basePath: String, val directory: String) {
        val root: String
            get() {
                val base = basePath.trimEnd('/')
                val dir = directory.trim().trimEnd('/')
                val dirPart = when {
                    dir.isEmpty() || dir == "/" -> ""
                    dir.startsWith("/") -> dir
                    else -> "/$dir"
                }
                return base + dirPart
            }
    }

    fun remotePath(directory: String, file: String): String {
        val dirText = directory.trim().trimEnd('/')
        val fileText = file.trim().trimStart('/')
        val dir = if (dirText.isEmpty() || dirText == "/") {
            ""
        } else if (dirText.startsWith("/")) {
            dirText
        } else {
            "/$dirText"
        }
        return "$dir/$fileText"
    }

    fun basicAuth(user: String, password: String): String =
        "Basic " + Base64.getEncoder().encodeToString("$user:$password".toByteArray(Charsets.UTF_8))
}

data class DavConfig(
    val server: String,
    val directory: String,
    val user: String,
    val password: String,
) {
    fun problem(): String? {
        if (WebDav.parseServer(server) == null) {
            return if (server.isBlank()) "请填写服务器地址" else "服务器地址不是合法的 http(s) 链接"
        }
        if (user.isBlank()) return "请填写用户名（坚果云是登录邮箱）"
        if (password.isBlank()) return "请填写应用密码"
        return null
    }
}

data class DavFile(
    val body: String,
    val length: Long,
    val lastModified: String,
    val etag: String = "",
) {
    val hasStrongEtag: Boolean get() = etag.startsWith('"') && etag.endsWith('"') && etag.length >= 2
}

data class DavMeta(
    val exists: Boolean,
    val length: Long,
    val lastModified: String,
)

fun interface DavTransport {
    suspend fun execute(request: DavRequest): DavResponse
}

data class DavRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray = ByteArray(0),
)

data class DavResponse(val code: Int, val headers: Map<String, String>, val body: ByteArray) {
    fun text(): String = body.toString(Charsets.UTF_8)

    fun header(name: String): String =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value.orEmpty()
}

object OkHttpDavTransport : DavTransport {

    //这些方法必须带请求体（哪怕是空体），否则 OkHttp 直接拒绝。
    private val BodyRequired = setOf("POST", "PUT", "PATCH", "PROPFIND", "PROPPATCH", "REPORT")

    override suspend fun execute(request: DavRequest): DavResponse {
        val body = when {
            request.body.isNotEmpty() -> request.body.toRequestBody(null)
            request.method.uppercase() in BodyRequired -> ByteArray(0).toRequestBody(null)
            else -> null
        }
        val call = LitHttp.request(
            url = request.url,
            method = request.method,
            body = body,
            headers = request.headers + ("User-Agent" to "litkoi-android"),
        )
        return LitHttp.execute(call).use { response ->
            val declared = response.body.contentLength()
            if (declared > WebDav.MAX_BYTES) throw tooLarge()
            val bytes = response.body.bytes()
            if (bytes.size > WebDav.MAX_BYTES) throw tooLarge()
            DavResponse(
                code = response.code,
                headers = buildMap {
                    for (i in 0 until response.headers.size) {
                        put(response.headers.name(i), response.headers.value(i))
                    }
                },
                body = bytes,
            )
        }
    }

    private fun tooLarge() = ApiException(
        false,
        "云端文件超过 ${WebDav.MAX_BYTES / 1024 / 1024} MB，不像同步快照",
    )
}

class WebDavClient(
    private val config: DavConfig,
    private val transport: DavTransport = OkHttpDavTransport,
) {

    private val parsed: WebDav.ServerUrl =
        (WebDav.parseServer(config.server) ?: throw ApiException(false, "服务器地址不是合法的 http(s) 链接"))
            .copy(directory = config.directory)

    private val auth: String = WebDav.basicAuth(config.user, config.password)

    private fun fileUrl(name: String): String = parsed.origin + parsed.root + "/" + name.trimStart('/')

    suspend fun listWriterFiles(channel: SyncChannel): List<String> {
        val response = send("PROPFIND", fileUrl(""), extra = mapOf("Depth" to "1"))
        check(response, "PROPFIND")
        if (response.code == 404) return emptyList()
        if (response.code !in 200..299) throw ApiException(false, "网盘无法列出同步目录（HTTP ${response.code}）")
        val hrefs = Href.findAll(response.text()).map { it.groupValues[1].trim() }.toList()
        if (hrefs.isEmpty()) throw ApiException(false, "网盘返回的同步目录无法读取")
        return hrefs.asSequence().filterNot { it.endsWith('/') }
            .map { it.substringAfterLast('/') }.filter(channel::isWriterFile).distinct().sorted().toList()
    }

    private suspend fun send(
        method: String,
        url: String,
        body: ByteArray = ByteArray(0),
        extra: Map<String, String> = emptyMap(),
    ): DavResponse = transport.execute(
        DavRequest(
            method = method,
            url = url,
            headers = mapOf("Authorization" to auth) + extra,
            body = body,
        ),
    )

    //在没开 WebDAV 或超出流量限额时给 403
    private fun check(response: DavResponse, method: String) {
        when {
            response.code == 401 -> throw ApiException(
                true,
                "账号或应用密码错误。请使用坚果云「安全选项 → 添加应用 → 生成应用密码」，不是登录密码",
            )
            response.code == 403 || response.code == 410 -> throw ApiException(
                true,
                "网盘拒绝了请求。请确认用户名为登录邮箱、已生成应用密码并开启 WebDAV，且本月流量未超额",
            )
            response.code == 404 && method != "PUT" -> Unit
            response.code in 400..499 -> throw ApiException(false, "同步失败：HTTP ${response.code}")
            response.code >= 500 -> throw ApiException(false, "网盘服务异常（HTTP ${response.code}），稍后再试")
        }
    }

    suspend fun test(): DavMeta = probe()

    suspend fun meta(name: String): DavMeta {
        val response = try {
            send("PROPFIND", fileUrl(name), extra = mapOf("Depth" to "0"))
        } catch (e: ApiException) {
            //401 / 403 是账号问题，必须原样抛给用户；其余（断连接、超时）才当作
            if (e.auth) throw e
            return DavMeta(false, 0, "")
        }
        when {
            response.code == 401 || response.code == 403 -> check(response, "PROPFIND")
            response.code == 404 -> return DavMeta(false, 0, "")
            //其余非 2xx（501 不支持该方法等）：不要再回退成 GET。
            //「坚果云拒绝了这次请求」，而账号其实完全正常。
            response.code !in 200..299 -> return DavMeta(false, 0, "")
        }
        val body = response.text()
        if (body.isBlank()) return DavMeta(false, 0, "")
        val href = Regex("""<d:href>\s*([^<]+)\s*</d:href>""", RegexOption.IGNORE_CASE)
            .find(body)?.groupValues?.get(1)?.trim().orEmpty()
        val exists = href.isNotBlank() && href.endsWith(name)
        if (!exists) return DavMeta(false, 0, "")
        val length = Regex("""getcontentlength[^>]*>\s*(\d+)""")
            .find(body)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val modified = Regex("""getlastmodified[^>]*>\s*([^<]+)""")
            .find(body)?.groupValues?.get(1)?.trim().orEmpty()
        return DavMeta(exists = true, length = length, lastModified = modified)
    }

    private suspend fun createDirectory() {
        if (!ensureDirectory()) throw ApiException(false, "目录建不出来，检查远程目录名是否有写权限")
    }

    suspend fun download(name: String): DavFile? {
        val response = send("GET", fileUrl(name))
        check(response, "GET")
        if (response.code == 404) return null
        val body = response.text()
        if (body.isBlank()) return null
        return DavFile(
            body = body,
            length = response.body.size.toLong(),
            lastModified = response.header("Last-Modified"),
            etag = response.header("ETag"),
        )
    }

    suspend fun upload(name: String, body: String) {
        put(name, body, emptyMap())
    }

    suspend fun uploadIfUnchanged(name: String, body: String, previous: DavFile?): Boolean {
        val condition = when {
            previous == null -> "If-None-Match" to "*"
            previous.hasStrongEtag -> "If-Match" to previous.etag
            else -> throw ApiException(false, "网盘未提供可校验的文件版本，已保留本机修改")
        }
        return put(name, body, mapOf(condition))
    }

    private suspend fun put(name: String, body: String, condition: Map<String, String>): Boolean {
        createDirectory()
        val response = send(
            method = "PUT",
            url = fileUrl(name),
            body = body.toByteArray(Charsets.UTF_8),
            extra = mapOf("Content-Type" to "application/json; charset=utf-8") + condition,
        )
        if (condition.isNotEmpty() && response.code in listOf(409, 412)) return false
        check(response, "PUT")
        if (response.code !in 200..299) throw ApiException(false, "上传失败：HTTP ${response.code}")
        return true
    }

    //坚果云对已存在的目录返回 201 而不是 405，所以不能靠状态码判断「是不是新建的」； 这里只关心「建完能不能用」，2xx / 405 都算成功。
    //不能对服务端点本身（/dav）发 MKCOL：那会返回 301 Moved Permanently。
    suspend fun ensureDirectory(): Boolean {
        val userDir = parsed.directory.trim().trimEnd('/')
        if (userDir.isEmpty() || userDir == "/") return true
        val dir = parsed.root.trimEnd('/')
        val response = send("MKCOL", parsed.origin + dir)
        //401 / 403 是账号问题，不能被「405 算成功」掩盖
        if (response.code in setOf(401, 403)) check(response, "MKCOL")
        return response.code in 200..299 || response.code == 405
    }

    //实测坚果云只禁止对 /dav/ 目录本身发 GET（403 OperationNotAllowed），但允许 PROPFIND 与 PUT/GET 文件。
    suspend fun probe(): DavMeta {
        createDirectory()
        val probeUrl = parsed.origin + parsed.root + "/" + PROBE_FILE
        val response = send(
            method = "PUT",
            url = probeUrl,
            body = "probe".toByteArray(Charsets.UTF_8),
            extra = mapOf("Content-Type" to "text/plain; charset=utf-8"),
        )
        check(response, "PUT")
        if (response.code !in 200..299) throw ApiException(false, "写入失败：HTTP ${response.code}")
        runCatching { send("DELETE", probeUrl) }
        return meta(SyncChannel.Exams.recordsFile).takeIf { it.exists } ?: meta(SyncChannel.Exams.file)
    }

    private companion object {
        //探活文件名：以点开头，避免在网盘里显得扎眼。
        const val PROBE_FILE = ".luolit-probe"
        val Href = Regex("""<(?:[\w.-]+:)?href\b[^>]*>\s*([^<]+?)\s*</(?:[\w.-]+:)?href\s*>""", RegexOption.IGNORE_CASE)
    }
}
