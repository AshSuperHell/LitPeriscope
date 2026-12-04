package com.luolit.app.core.data.sync

import com.luolit.app.core.model.User
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URL
import java.util.Base64
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.luolit.app.core.data.net.ApiException

/**
 * WebDAV 同步客户端（默认按坚果云的规矩来）。
 *
 * 只用标准 WebDAV 的四个动词，任何网盘都能接：
 *
 * | 动词 | 用途 |
 * |---|---|
 * | `MKCOL` | 建目录（已存在返回 405，视为成功） |
 * | `PUT` | 上传整份快照 |
 * | `GET` | 下载快照；404 = 云端还没有 |
 * | `PROPFIND` | 只看元数据（长度 / 修改时间），下载前比对用 |
 *
 * 两条实现上的取舍：
 *
 *  - **不用 OkHttp / WebDAV 库**：只要四个动词、一个 `Authorization: Basic`，引入一个
 *    网络库换不来什么，反而多一份依赖和一份混淆规则。`HttpURLConnection` 就够。
 *  - **PROPFIND 的结果不可作为「有没有文件」的唯一依据**：个别服务端会返回 207 但正文
 *    为空，或者不认 `Depth: 0`。判断依据一律是「GET 拿到 200 且正文非空」。
 */
object WebDav {

    /**
     * 坚果云的应用密码地址。
     *
     * **不是登录密码**：坚果云要求第三方应用使用「安全选项 → 添加应用 → 生成应用密码」，
     * 拿到的才是这串。界面上必须说清楚，否则用户填了登录密码，服务器只会给 401。
     */
    const val JIANGUOYUN_PASSWORD_URL = "https://www.jianguoyun.com/#/safety"

    /** 坚果云 WebDAV 的服务地址，用作新建配置时的默认值。 */
    const val JIANGUOYUN_URL = "https://dav.jianguoyun.com/dav/"

    /** 同步文件落在网盘上的名字。带前缀是为了不和用户自己的文件混在一起。 */
    const val DEFAULT_REMOTE_FILE = "luolit-sync.json"

    /** 单份快照的上限。成绩与课表全量也就几百 KB，超过这个数基本是打到了别人的文件。 */
    const val MAX_BYTES = 8L * 1024 * 1024

    /**
     * 解析用户填的「服务器地址」。
     *
     * 用户手里能看到的往往是浏览器里那种 `https://dav.jianguoyun.com/dav/我的坚果云/`，
     * 后面的目录名在中文输入法里很容易被转义或吞掉；甚至整段 URL 贴进「远程路径」框里。
     * 这里统一把它拆成「协议 + 主机」和「目录」，返回 null 表示地址本身不合法。
     *
     * 只允许 http / https：其他 scheme（`file:`、`ftp:`、甚至 `file:///data/...`）一律
     * 拒绝，免得配置一条奇怪的值之后，同步动作变成往本地任意路径写文件。
     */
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
        // 地址里的路径整段算 basePath（坚果云是 `/dav/`）；用户目录单独填，默认 /luolit
        return ServerUrl(origin = origin, basePath = url.path.orEmpty(), directory = "")
    }

    /**
     * 解析结果。
     *
     * [origin] 是「协议 + 主机」，[basePath] 是**服务器地址自带的路径前缀**，
     * [directory] 是用户填的「远程目录」。两者必须分开：坚果云的地址是
     * `https://dav.jianguoyun.com/dav/`，那个 `/dav` 属于服务端点，不是用户可以删掉的目录。
     * 早先把整个 `/dav/` 当成目录、又被用户填的 `/luolit` 覆盖，请求就变成
     * `https://dav.jianguoyun.com/luolit` —— 服务器回 410 Gone（真机实测）。
     */
    data class ServerUrl(val origin: String, val basePath: String, val directory: String) {
        /** 完整前缀：basePath + 用户目录，例 `/dav/luolit`。 */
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

    /**
     * 把「目录 + 文件名」拼成远端路径，并补上必要的斜杠。
     *
     * 目录有三种写法都要认：空串、`/dav/`、`dav`（少了前导斜杠）。文件名同样允许带
     * 前导斜杠（从别处复制来的完整路径）。
     */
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

    /**
     * Basic 认证头。
     *
     * 坚果云的用户名是登录邮箱（ASCII），密码是应用密码；两者按 `user:pass` 拼好整体做
     * **一次** Base64。不能先单独编码用户名再拼，那样服务端解出来是 `a%40b:c` 这种东西。
     */
    fun basicAuth(user: String, password: String): String =
        "Basic " + Base64.getEncoder().encodeToString("$user:$password".toByteArray(Charsets.UTF_8))
}

/**
 * 一次同步要用到的连接参数。
 *
 * 刻意做成普通数据类而不是直接读 [Store]：这样 [WebDavClient] 可以在 JVM 单测里
 * 拿一个假的 [DavTransport] 跑完整流程（状态码分支、404、认证失败），不需要网络也不需要 Android。
 */
data class DavConfig(
    val server: String,
    val directory: String,
    val user: String,
    val password: String,
    val file: String = WebDav.DEFAULT_REMOTE_FILE,
) {
    /** 补全后的远端路径，形如 `/dav/luolit-sync.json`。 */
    val remotePath: String get() = WebDav.remotePath(directory, file)

    /** 配置是否够用；返回 null 表示可以发起请求。 */
    fun problem(): String? {
        if (WebDav.parseServer(server) == null) {
            return if (server.isBlank()) "请填写服务器地址" else "服务器地址不是合法的 http(s) 链接"
        }
        if (user.isBlank()) return "请填写用户名（坚果云是登录邮箱）"
        if (password.isBlank()) return "请填写应用密码"
        return null
    }
}

/** 下载到的远端快照。 */
data class DavFile(
    val body: String,
    val length: Long,
    /** `Last-Modified` 原始字符串，可为空；只用于界面展示。 */
    val lastModified: String,
)

/** 远端文件元数据。字段缺失时为空。 */
data class DavMeta(
    val exists: Boolean,
    val length: Long,
    val lastModified: String,
)

/** 网络层的最小抽象，单测里换成假的实现。 */
fun interface DavTransport {
    fun execute(request: DavRequest): DavResponse
}

/** 一次 HTTP 请求。 */
data class DavRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray = ByteArray(0),
)

/** 一次 HTTP 响应。 */
data class DavResponse(val code: Int, val headers: Map<String, String>, val body: ByteArray) {
    fun text(): String = body.toString(Charsets.UTF_8)

    fun header(name: String): String =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value.orEmpty()
}

/**
 * 真正的网络实现。
 *
 * 每个请求独立建连接（`HttpURLConnection` 自带连接池，这里不额外复用）：同步是按「次」
 * 计的，一次三四个请求，没有长连接的价值。
 */
/**
 * 真正的网络实现。
 *
 * **必须用 `java.net.http.HttpClient`，不能用 `HttpURLConnection`。**
 * `HttpURLConnection` 的方法白名单只有 OPTIONS/GET/HEAD/POST/PUT/DELETE/TRACE/PATCH，
 * 设 `requestMethod = "MKCOL"` 会直接抛
 * `ProtocolException: Expected one of [...] but was MKCOL` —— 这是真机上
 * 「测试连接」一直失败的真正原因，与账号、密码、路径都无关。
 * `HttpClient` 允许任意方法名，WebDAV 的四个动词才能发出去。
 *
 * 超时与体积上限都在这里统一处理，免得每个调用点各写一遍。
 */
/**
 * 真正的网络实现：**直连 socket 的最小 HTTP/1.1 客户端**。
 *
 * 为什么不用现成的：
 *
 *  - `HttpURLConnection` 的方法白名单里没有 MKCOL / PROPFIND，设上去直接抛
 *    `ProtocolException: Expected one of [...] but was MKCOL`。这是真机上「测试连接」
 *    一直失败的真正原因 —— 与账号、密码、路径都无关。可以靠反射塞 `setRequestMethod`
 *    绕过，但那依赖私有实现，换 ROM 就可能失效。
 *  - `java.net.http.HttpClient` 要求 **API 30**，本项目的 minSdk 是 26，直接崩在旧机上。
 *  - OkHttp 能发任意方法，但要新增一个不小的依赖，且本仓的构建是离线的。
 *
 * 同步一次只有三四个请求、每个都是「发一个短请求收一个小响应」，手写这一层也就百来行：
 * 拼请求行与头、按 Content-Length 或 Transfer-Encoding: chunked 读响应体、TLS 交给 `SSLSocket`
 * 并开启 HTTPS 主机名校验。
 */
object HttpDavTransport : DavTransport {

    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000

    override fun execute(request: DavRequest): DavResponse {
        val uri = try {
            URI.create(request.url)
        } catch (e: Exception) {
            throw ApiException(false, "服务器地址不合法：${request.url}")
        }
        val https = uri.scheme.equals("https", ignoreCase = true)
        val host = uri.host ?: throw ApiException(false, "服务器地址里没有主机名")
        val port = if (uri.port > 0) uri.port else if (https) 443 else 80
        val path = (uri.rawPath.orEmpty().ifEmpty { "/" }) + (uri.rawQuery?.let { "?$it" } ?: "")

        var socket: Socket? = null
        try {
            val raw = Socket()
            socket = raw
            raw.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            raw.soTimeout = READ_TIMEOUT_MS
            val ssl = if (https) {
                (SSLSocketFactory.getDefault() as SSLSocketFactory)
                    .createSocket(raw, host, port, true)
                    .also { s ->
                        val sslSocket = s as SSLSocket
                        sslSocket.sslParameters = sslSocket.sslParameters.apply {
                            endpointIdentificationAlgorithm = "HTTPS"
                        }
                        sslSocket.startHandshake()
                        if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, sslSocket.session)) {
                            throw SSLPeerUnverifiedException("HTTPS 证书主机名与 $host 不匹配")
                        }
                    }
            } else {
                raw
            }
            ssl.soTimeout = READ_TIMEOUT_MS

            val head = buildString {
                append("${request.method} $path HTTP/1.1\r\n")
                append("Host: $host\r\n")
                append("User-Agent: luolit-android\r\n")
                append("Connection: close\r\n")
                // Content-Length 只由这里写一次：调用方再传一个就会发出重复头，
                // nginx 对重复的 Content-Length 直接 400 Bad Request（真机踩过）。
                // Host / Connection / Content-Length 同理，都不接受调用方覆盖。
                request.headers.forEach { (k, v) ->
                    if (k.equals("Content-Length", true) || k.equals("Host", true) || k.equals("Connection", true)) return@forEach
                    append("$k: $v\r\n")
                }
                append("Content-Length: ${request.body.size}\r\n")
                append("\r\n")
            }
            ssl.getOutputStream().run {
                write(head.toByteArray(Charsets.ISO_8859_1))
                write(request.body)
                flush()
            }

            val input = ssl.getInputStream().buffered()
            val statusLine = readLine(input) ?: throw ApiException(false, "服务器没有返回内容")
            // "HTTP/1.1 207 Multi-Status"
            val code = statusLine.split(' ').getOrNull(1)?.toIntOrNull()
                ?: throw ApiException(false, "无法解析响应：$statusLine")
            val headers = LinkedHashMap<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) headers[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
            }
            val body = readBody(input, headers)
            return DavResponse(code, headers, body)
        } catch (e: ApiException) {
            throw e
        } catch (e: IOException) {
            throw ApiException(false, "网络请求失败：${e.message ?: "连接中断"}")
        } catch (e: Exception) {
            throw ApiException(false, "网络请求失败：${e.message ?: e.javaClass.simpleName}")
        } finally {
            runCatching { socket?.close() }
        }
    }

    internal fun readBody(input: InputStream, headers: Map<String, String>): ByteArray {
        val transferEncoding = headers.entries
            .firstOrNull { it.key.equals("Transfer-Encoding", ignoreCase = true) }
            ?.value
            ?.lowercase()
            .orEmpty()
        if ("chunked" in transferEncoding) {
            return decodeChunked(input)
        }
        val length = headers.entries
            .firstOrNull { it.key.equals("Content-Length", ignoreCase = true) }
            ?.value?.toIntOrNull() ?: -1
        return if (length > 0) {
            if (length > WebDav.MAX_BYTES) {
                throw ApiException(false, "云端文件超过 ${WebDav.MAX_BYTES / 1024 / 1024} MB，不像同步快照")
            }
            val buf = ByteArray(length)
            var read = 0
            while (read < length) {
                val n = input.read(buf, read, length - read)
                if (n < 0) break
                read += n
            }
            if (read == length) buf else buf.copyOf(read)
        } else {
            ByteArray(0)
        }
    }

    private fun decodeChunked(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val sizeLine = readLine(input) ?: break
            val hex = sizeLine.substringBefore(';').trim()
            if (hex.isEmpty()) continue
            val chunkSize = hex.toIntOrNull(16)
                ?: throw ApiException(false, "无法解析 chunked 分块长度：$sizeLine")
            if (chunkSize == 0) {
                // 吞掉可选 trailer 行直至空行
                while (true) {
                    val trailer = readLine(input) ?: break
                    if (trailer.isEmpty()) break
                }
                break
            }
            if (out.size() + chunkSize > WebDav.MAX_BYTES) {
                throw ApiException(false, "云端文件超过 ${WebDav.MAX_BYTES / 1024 / 1024} MB，不像同步快照")
            }
            var remaining = chunkSize
            val buf = ByteArray(minOf(chunkSize, 8192))
            while (remaining > 0) {
                val n = input.read(buf, 0, minOf(buf.size, remaining))
                if (n < 0) throw ApiException(false, "chunked 响应体提前结束")
                out.write(buf, 0, n)
                remaining -= n
            }
            // 每块后面的 CRLF
            readLine(input)
        }
        return out.toByteArray()
    }

    /** 读一行（以 CRLF 结尾），超长直接放弃，避免被畸形响应拖死。 */
    private fun readLine(input: InputStream): String? {
        val out = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (out.isEmpty()) null else out.toString()
            if (b == '\n'.code) {
                if (out.endsWith("\r")) out.setLength(out.length - 1)
                return out.toString()
            }
            out.append(b.toChar())
            if (out.length > 8192) return out.toString()
        }
    }
}

/**
 * 同步协议封装。
 *
 * 所有失败都抛 [ApiException]；`auth = true` 只留给「账号密码不对」（401/403）—— 与教务、校园卡
 * 同一套语义：界面据此提示「去生成应用密码」，而不是当成网络故障。
 */
class WebDavClient(
    private val config: DavConfig,
    private val transport: DavTransport = HttpDavTransport,
) {

    private val parsed: WebDav.ServerUrl =
        (WebDav.parseServer(config.server) ?: throw ApiException(false, "服务器地址不是合法的 http(s) 链接"))
            // 目录来自配置，不来自地址：地址里的 /dav 是服务端点（basePath），
            // /luolit 才是用户能改的那一层
            .copy(directory = config.directory)

    private val auth: String = WebDav.basicAuth(config.user, config.password)

    /** 同步文件地址：主机 + (地址自带路径 + 用户目录) + 文件名。 */
    private fun fileUrl(): String = parsed.origin + parsed.root + "/" + config.file.trimStart('/')

    private suspend fun send(
        method: String,
        url: String,
        body: ByteArray = ByteArray(0),
        extra: Map<String, String> = emptyMap(),
    ): DavResponse = withContext(Dispatchers.IO) {
        transport.execute(
            DavRequest(
                method = method,
                url = url,
                headers = mapOf("Authorization" to auth) + extra,
                body = body,
            ),
        )
    }

    /**
     * 统一的状态码判读。
     *
     * 401 / 403 单独拎出来：坚果云在**应用密码错误**时给 401，在**没开 WebDAV 或超出
     * 流量限额**时给 403 —— 两者的下一步都是「去重新弄一下账号」，归到 auth 里让界面说
     * 同一句话，比把「HTTP 403」直接甩给用户有用。
     */
    private fun check(response: DavResponse, method: String) {
        when {
            response.code == 401 -> throw ApiException(
                true,
                "账号或应用密码不对：坚果云要用「安全选项 → 添加应用 → 生成应用密码」那串，不是登录密码",
            )
            // 403：没开 WebDAV / 超额；410：账号没验证邮箱或应用被禁用。
            // 实测坚果云对「用户名不存在」的请求回的是 410 而不是 401，两者对用户
            // 的意义完全一样（去检查账号），所以并入 auth。
            response.code == 403 || response.code == 410 -> throw ApiException(
                true,
                "坚果云拒绝了这次请求：确认用户名是登录邮箱、已生成应用密码并开启 WebDAV，且本月流量未超额",
            )
            response.code == 404 && method != "PUT" -> Unit
            response.code in 400..499 -> throw ApiException(false, "同步失败：HTTP ${response.code}")
            response.code >= 500 -> throw ApiException(false, "网盘服务异常（HTTP ${response.code}），稍后再试")
        }
    }

    /** 连得上即可：写一个探活文件，再确认元数据读得到。 */
    suspend fun test(): DavMeta = probe()

    /** 远端文件的元数据。PROPFIND 不被支持时回落成一次 GET。 */
    suspend fun meta(): DavMeta {
        val response = try {
            send("PROPFIND", fileUrl(), extra = mapOf("Depth" to "0"))
        } catch (e: ApiException) {
            // 401 / 403 是账号问题，必须原样抛给用户；其余（断连接、超时）才当作
            // 「服务端不支持 PROPFIND」
            if (e.auth) throw e
            return DavMeta(false, 0, "")
        }
        when {
            response.code == 401 || response.code == 403 -> check(response, "PROPFIND")
            // 404 = 文件不在（坚果云实测：目录在、文件没建好时就是 404）
            response.code == 404 -> return DavMeta(false, 0, "")
            // 其余非 2xx（501 不支持该方法等）：**不要再回退成 GET**。
            // 坚果云对 GET /dav/ 这类路径返回 403 OperationNotAllowed，
            // 回退会把这个「路径不许 GET」误判成「账号被拒」，用户看到的就是
            // 「坚果云拒绝了这次请求」，而账号其实完全正常。
            response.code !in 200..299 -> return DavMeta(false, 0, "")
        }
        val body = response.text()
        if (body.isBlank()) return DavMeta(false, 0, "")
        // 目录的 PROPFIND 也会返回 getcontentlength=0，但它带 resourcetype/collection。
        // 我们要回答的是「同步文件在不在」，所以在响应的 href 里认一下文件名：
        // 坚果云的 href 是完整路径（`/dav/luolit/luolit-sync.json`），最可靠。
        val href = Regex("""<d:href>\s*([^<]+)\s*</d:href>""", RegexOption.IGNORE_CASE)
            .find(body)?.groupValues?.get(1)?.trim().orEmpty()
        val exists = href.isNotBlank() && href.endsWith(config.file)
        if (!exists) return DavMeta(false, 0, "")
        val length = Regex("""getcontentlength[^>]*>\s*(\d+)""")
            .find(body)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val modified = Regex("""getlastmodified[^>]*>\s*([^<]+)""")
            .find(body)?.groupValues?.get(1)?.trim().orEmpty()
        return DavMeta(exists = true, length = length, lastModified = modified)
    }

    /**
     * 上传整份快照。
     *
     * 先 `ensureDirectory`：目录不存在时坚果云对 PUT 文件也会返回 2xx，但那是把
     * 「luolit」当成文件名建在根下，之后按 `/luolit/luolit-sync.json` 读就永远是 404。
     */
    suspend fun upload(body: String) {
        createDirectory()
        val bytes = body.toByteArray(Charsets.UTF_8)
        val response = send(
            method = "PUT",
            url = fileUrl(),
            body = bytes,
            extra = mapOf(
                "Content-Type" to "application/json; charset=utf-8",
            ),
        )
        check(response, "PUT")
        if (response.code !in 200..299) throw ApiException(false, "上传失败：HTTP ${response.code}")
    }

    /** 建目录；2xx 与 405（已存在）都算成功。 */
    private suspend fun createDirectory() {
        if (!ensureDirectory()) throw ApiException(false, "目录建不出来，检查远程目录名是否有写权限")
    }

    /** 下载整份快照；云端没有（404）或内容为空时返回 null。 */
    suspend fun download(): DavFile? {
        val response = send("GET", fileUrl())
        check(response, "GET")
        if (response.code == 404) return null
        val body = response.text()
        if (body.isBlank()) return null
        return DavFile(
            body = body,
            length = response.body.size.toLong(),
            lastModified = response.header("Last-Modified"),
        )
    }

    /**
     * 建目录。
     *
     * 三条实测结论，都写在这里：
     *  - 坚果云对**已存在**的目录返回 201 而不是 405，所以不能靠状态码判断「是不是新建的」；
     *    这里只关心「建完能不能用」，2xx / 405 都算成功。
     *  - **不能对服务端点本身（`/dav`）发 MKCOL**：那会返回 301 Moved Permanently。
     *    端点由坚果云自己维护，只有「端点 + 用户目录」才是我们该建的。
     *  - 用户目录为空 = 直接放在端点下，此时不需要建目录。
     */
    suspend fun ensureDirectory(): Boolean {
        // 没有用户目录就没什么可建的；对端点发 MKCOL 只会拿到 301
        val userDir = parsed.directory.trim().trimEnd('/')
        if (userDir.isEmpty() || userDir == "/") return true
        // 坚果云支持一次建出中间层级（`/dav/a/b` 一步 201），不用自己逐级 MKCOL
        val dir = parsed.root.trimEnd('/')
        val response = send("MKCOL", parsed.origin + dir)
        // 401 / 403 是账号问题，不能被「405 算成功」掩盖
        if (response.code in setOf(401, 403)) check(response, "MKCOL")
        return response.code in 200..299 || response.code == 405
    }

    /**
     * 传一个小文件探活：**不读目录、也不 GET 目录**。
     *
     * 实测坚果云只禁止对 `/dav/` 目录本身发 GET（403 OperationNotAllowed），
     * 但允许 PROPFIND 与 PUT/GET 文件。所以「连接测试」用 PUT 一个不可见的探活文件，
     * 这是唯一能同时证明「认证对、路径对、有写权限」的动作，比发一次 GET 目录稳。
     *
     * 探活文件用完即删；删不掉也不影响用户（它只是个空文件）。
     */
    suspend fun probe(): DavMeta {
        // 先建目录：目录不存在时直接 PUT 文件，坚果云会把目录名当文件名建在根下
        createDirectory()
        val probeUrl = parsed.origin + parsed.root + "/" + PROBE_FILE
        val response = send(
            method = "PUT",
            url = probeUrl,
            body = "probe".toByteArray(Charsets.UTF_8),
            extra = mapOf("Content-Type" to "text/plain; charset=utf-8"),
        )
        // 401/403/5xx 在 check 里已经分好了类；到这里还非 2xx 就是真的写不进去
        check(response, "PUT")
        if (response.code !in 200..299) throw ApiException(false, "写入失败：HTTP ${response.code}")
        // 探活文件用完即删；删不掉不影响结论
        runCatching { send("DELETE", probeUrl) }
        return meta()
    }

    private companion object {
        /** 探活文件名：以点开头，避免在网盘里显得扎眼。 */
        const val PROBE_FILE = ".luolit-probe"
    }
}
