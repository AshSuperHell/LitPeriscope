package com.luolit.app.core.data.sync

import com.luolit.app.core.model.User
import java.io.IOException
import java.net.URI
import java.net.URL
import java.util.Base64
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.net.LitHttp
import okhttp3.RequestBody.Companion.toRequestBody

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
 * 一条实现上的取舍：
 *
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

    /** 同步文件落在网盘上的名字前缀。带前缀是为了不和用户自己的文件混在一起。 */
    const val FILE_PREFIX = "luolit-"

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
) {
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
    val etag: String = "",
) {
    val hasStrongEtag: Boolean get() = etag.startsWith('"') && etag.endsWith('"') && etag.length >= 2
}

/** 远端文件元数据。字段缺失时为空。 */
data class DavMeta(
    val exists: Boolean,
    val length: Long,
    val lastModified: String,
)

/** 网络层的最小抽象，单测里换成假的实现。 */
fun interface DavTransport {
    suspend fun execute(request: DavRequest): DavResponse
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
 * 真正的网络实现：走 [LitHttp]（OkHttp）。
 *
 * 这一层以前是三百行手写 socket。原因写在旧注释里：`HttpURLConnection` 的方法白名单里
 * 没有 MKCOL / PROPFIND，`java.net.http.HttpClient` 又要 API 30（本项目 minSdk 26），
 * 于是自己拼请求行、自己解 chunked、自己校验证书主机名。
 *
 * OkHttp 允许任意方法名，这些代码全部不需要了；顺带拿到连接池、透明 gzip 与协程取消。
 */
object OkHttpDavTransport : DavTransport {

    /** 这些方法必须带请求体（哪怕是空体），否则 OkHttp 直接拒绝。 */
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
            headers = request.headers + ("User-Agent" to "luolit-android"),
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

/**
 * 同步协议封装。
 *
 * 所有失败都抛 [ApiException]；`auth = true` 只留给「账号密码不对」（401/403）—— 与教务、校园卡
 * 同一套语义：界面据此提示「去生成应用密码」，而不是当成网络故障。
 */
class WebDavClient(
    private val config: DavConfig,
    private val transport: DavTransport = OkHttpDavTransport,
) {

    private val parsed: WebDav.ServerUrl =
        (WebDav.parseServer(config.server) ?: throw ApiException(false, "服务器地址不是合法的 http(s) 链接"))
            // 目录来自配置，不来自地址：地址里的 /dav 是服务端点（basePath），
            // /luolit 才是用户能改的那一层
            .copy(directory = config.directory)

    private val auth: String = WebDav.basicAuth(config.user, config.password)

    /** 某个通道的文件地址：主机 + (地址自带路径 + 用户目录) + 文件名。 */
    private fun fileUrl(name: String): String = parsed.origin + parsed.root + "/" + name.trimStart('/')

    /** 只接受当前目录下符合通道约定的文件名，忽略服务器返回的目录本身。 */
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
                "账号或应用密码错误。请使用坚果云「安全选项 → 添加应用 → 生成应用密码」，不是登录密码",
            )
            // 403：没开 WebDAV / 超额；410：账号没验证邮箱或应用被禁用。
            // 实测坚果云对「用户名不存在」的请求回的是 410 而不是 401，两者对用户
            // 的意义完全一样（去检查账号），所以并入 auth。
            response.code == 403 || response.code == 410 -> throw ApiException(
                true,
                "网盘拒绝了请求。请确认用户名为登录邮箱、已生成应用密码并开启 WebDAV，且本月流量未超额",
            )
            response.code == 404 && method != "PUT" -> Unit
            response.code in 400..499 -> throw ApiException(false, "同步失败：HTTP ${response.code}")
            response.code >= 500 -> throw ApiException(false, "网盘服务异常（HTTP ${response.code}），稍后再试")
        }
    }

    /** 连得上即可：写一个探活文件，再确认元数据读得到。 */
    suspend fun test(): DavMeta = probe()

    /** 某个通道文件的元数据。PROPFIND 不被支持时按「文件不存在」处理。 */
    suspend fun meta(name: String): DavMeta {
        val response = try {
            send("PROPFIND", fileUrl(name), extra = mapOf("Depth" to "0"))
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
        // 我们要回答的是「这个文件在不在」，所以在响应的 href 里认一下文件名：
        // 坚果云的 href 是完整路径（`/dav/luolit/luolit-exams.json`），最可靠。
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

    /** 建目录；2xx 与 405（已存在）都算成功。 */
    private suspend fun createDirectory() {
        if (!ensureDirectory()) throw ApiException(false, "目录建不出来，检查远程目录名是否有写权限")
    }

    /** 按文件名下载一个通道；不存在时返回 null。 */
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

    /** 按文件名上传一个通道。 */
    suspend fun upload(name: String, body: String) {
        put(name, body, emptyMap())
    }

    /** 只更新刚读取过的版本。并发写入时由调用方重新读取并合并。 */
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
        // 顺便回答「云端到底有没有同步数据」：以考试那一路为准（三路同时存在才是常态）
        return meta(SyncChannel.Exams.recordsFile).takeIf { it.exists } ?: meta(SyncChannel.Exams.file)
    }

    private companion object {
        /** 探活文件名：以点开头，避免在网盘里显得扎眼。 */
        const val PROBE_FILE = ".luolit-probe"
        val Href = Regex("""<(?:[\w.-]+:)?href\b[^>]*>\s*([^<]+?)\s*</(?:[\w.-]+:)?href\s*>""", RegexOption.IGNORE_CASE)
    }
}
