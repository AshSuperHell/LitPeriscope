package com.luolit.app.core.data.core

import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.sync.DavConfig
import com.luolit.app.core.data.sync.DavRequest
import com.luolit.app.core.data.sync.DavResponse
import com.luolit.app.core.data.sync.DavTransport
import com.luolit.app.core.data.sync.OkHttpDavTransport
import com.luolit.app.core.data.sync.SyncChannel
import com.luolit.app.core.data.sync.WebDav
import com.luolit.app.core.data.sync.WebDavClient
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WebDAV 同步的协议层测试。
 *
 * 全在 JVM 上跑：用假的 [DavTransport] 喂状态码，验证「哪种失败该报什么」。
 * 这些分支在真机上很难造（坚果云的 401/403/404 要分别去改密码、超额、删文件），
 * 而一旦判错，用户看到的就是「同步失败」四个字，猜不出下一步该做什么。
 */
class WebDavTest {

    private fun config(
        server: String = "https://dav.jianguoyun.com/dav/",
        directory: String = "/luolit",
        user: String = "a@b.com",
        password: String = "app-pass",
    ) = DavConfig(server = server, directory = directory, user = user, password = password)

    private fun client(transport: DavTransport, cfg: DavConfig = config()) = WebDavClient(cfg, transport)

    private fun ok(body: String = "", headers: Map<String, String> = emptyMap()) =
        DavResponse(200, headers, body.toByteArray())

    /** 随便一个通道文件名；协议层不关心是哪一路。 */
    private val anyFile = SyncChannel.Exams.file

    // -- 地址解析 ------------------------------------------------------------ //

    @Test
    fun `拆出主机与地址自带路径`() {
        val url = WebDav.parseServer("https://dav.jianguoyun.com/dav/")
        assertNotNull(url)
        assertEquals("https://dav.jianguoyun.com", url!!.origin)
        // 地址里的路径属于服务端点（basePath），不是用户目录
        assertEquals("/dav/", url.basePath)
        assertEquals("", url.directory)
    }

    @Test
    fun `非 http 协议一律拒绝`() {
        assertNull(WebDav.parseServer("file:///data/local/tmp/x"))
        assertNull(WebDav.parseServer("ftp://example.com/dav"))
        assertNull(WebDav.parseServer("随便写点什么"))
        assertNull(WebDav.parseServer(""))
    }

    @Test
    fun `非默认端口要带上`() {
        assertEquals("https://example.com:8443", WebDav.parseServer("https://example.com:8443/dav")!!.origin)
    }

    @Test
    fun `远程路径拼接认三种目录写法`() {
        assertEquals("/luolit/luolit-sync.json", WebDav.remotePath("/luolit", "luolit-sync.json"))
        assertEquals("/luolit/luolit-sync.json", WebDav.remotePath("luolit", "luolit-sync.json"))
        assertEquals("/luolit/luolit-sync.json", WebDav.remotePath("luolit/", "luolit-sync.json"))
        assertEquals("/sync.json", WebDav.remotePath("", "sync.json"))
        // 文件名带前导斜杠（从别处复制来的完整路径）也要能认
        assertEquals("/luolit/sync.json", WebDav.remotePath("/luolit", "/sync.json"))
    }

    @Test
    fun `地址里的 dav 前缀不会被用户目录吃掉`() {
        // 回归：早先把整个 /dav/ 当目录、又被 /luolit 覆盖，请求变成
        // https://dav.jianguoyun.com/luolit —— 坚果云回 410 Gone（真机实测）
        val parsed = WebDav.parseServer("https://dav.jianguoyun.com/dav/")!!.copy(directory = "/luolit")
        assertEquals("/dav/luolit", parsed.root)
    }

    @Test
    fun `缺配置时给出原因`() {
        assertNull(config().problem())
        assertTrue(config(server = "").problem()!!.contains("服务器"))
        assertTrue(config(user = "").problem()!!.contains("用户名"))
        assertTrue(config(password = "").problem()!!.contains("密码"))
    }

    // -- 状态码分类 ---------------------------------------------------------- //

    @Test
    fun `401 归为账号问题并提示应用密码`() {
        val e = runCatching {
            runBlocking { client(DavTransport { DavResponse(401, emptyMap(), ByteArray(0)) }).download(anyFile) }
        }.exceptionOrNull() as ApiException
        assertTrue("401 必须归为 auth，界面据此让用户去生成应用密码", e.auth)
        assertTrue(e.message!!.contains("应用密码"))
    }

    @Test
    fun `403 也算账号问题`() {
        val e = runCatching {
            runBlocking { client(DavTransport { DavResponse(403, emptyMap(), ByteArray(0)) }).download(anyFile) }
        }.exceptionOrNull() as ApiException
        assertTrue(e.auth)
        assertTrue(e.message!!.contains("WebDAV"))
    }

    @Test
    fun `410 也按账号问题处理`() {
        // 实测：用户名不存在时坚果云回 410 而不是 401，对用户的意义一样
        val e = runCatching {
            runBlocking { client(DavTransport { DavResponse(410, emptyMap(), ByteArray(0)) }).download(anyFile) }
        }.exceptionOrNull() as ApiException
        assertTrue(e.auth)
        assertTrue(e.message!!.contains("应用密码"))
    }

    @Test
    fun `404 表示云端还没有这个文件 不是错误`() {
        val file = runBlocking { client(DavTransport { DavResponse(404, emptyMap(), ByteArray(0)) }).download(anyFile) }
        assertNull(file)
    }

    @Test
    fun `5xx 报成服务异常`() {
        val e = runCatching {
            runBlocking { client(DavTransport { DavResponse(503, emptyMap(), ByteArray(0)) }).download(anyFile) }
        }.exceptionOrNull() as ApiException
        assertFalse(e.auth)
        assertTrue(e.message!!.contains("503"))
    }

    // -- 上传 / 下载 --------------------------------------------------------- //

    @Test
    fun `上传先建目录再 PUT`() {
        val seen = mutableListOf<String>()
        val transport = DavTransport { req ->
            seen.add(req.method)
            when (req.method) {
                "MKCOL" -> DavResponse(201, emptyMap(), ByteArray(0)) // 坚果云对已存在目录也回 201
                else -> ok()
            }
        }
        runBlocking { client(transport).upload(anyFile, "{}") }
        assertEquals(listOf("MKCOL", "PUT"), seen)
    }

    @Test
    fun `下载返回正文与修改时间`() {
        val transport = DavTransport {
            DavResponse(200, mapOf("Last-Modified" to "Wed, 12 Nov 2026 09:00:00 GMT"), "{\"v\":1}".toByteArray())
        }
        val file = runBlocking { client(transport).download(anyFile) }!!
        assertEquals("{\"v\":1}", file.body)
        assertEquals("Wed, 12 Nov 2026 09:00:00 GMT", file.lastModified)
    }

    @Test
    fun `每个通道打到各自的文件名`() {
        // 三个通道分开存的核心约定：文件名不能撞，否则考试和设置会互相覆盖
        val urls = mutableListOf<String>()
        val transport = DavTransport { req ->
            urls.add(req.url)
            ok()
        }
        runBlocking {
            SyncChannel.entries.forEach { client(transport).upload(it.file, "{}") }
        }
        val files = urls.filter { it.contains("luolit-") }.map { it.substringAfterLast('/') }.toSet()
        assertEquals(SyncChannel.entries.map { it.file }.toSet(), files)
    }

    // -- 元数据 -------------------------------------------------------------- //

    @Test
    fun `PROPFIND 失败时不再回退 GET`() {
        // 回归：曾经在 PROPFIND 拿不到正文时回退成 GET，而坚果云对目录本身
        // （/dav/）的 GET 返回 403 OperationNotAllowed，于是「路径不许 GET」
        // 被误报成「账号被拒」，用户看到的是一句完全误导的提示。
        // 现在只信 PROPFIND：它失败就当文件不存在。
        var getCalled = false
        val transport = DavTransport { req ->
            if (req.method == "GET") getCalled = true
            when (req.method) {
                "PROPFIND" -> DavResponse(501, emptyMap(), ByteArray(0))
                else -> DavResponse(200, emptyMap(), "{\"v\":1}".toByteArray())
            }
        }
        val meta = runBlocking { client(transport).meta(anyFile) }
        assertFalse("文件在不在只由 PROPFIND 决定", meta.exists)
        assertFalse("绝不能为了判断存在性去 GET", getCalled)
    }

    @Test
    fun `目录的 PROPFIND 不能当成同步文件存在`() {
        // 坚果云对目录返回 207，正文里是 collection 且 getcontentlength=0；
        // 它的 href 是目录路径，不该被认成某个通道文件
        val dirXml = """
            <d:multistatus xmlns:d="DAV:"><d:response><d:href>/dav/luolit/</d:href>
            <d:propstat><d:prop><d:getcontentlength>0</d:getcontentlength>
            <d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat>
            </d:response></d:multistatus>
        """.trimIndent()
        val meta = runBlocking {
            client(DavTransport { DavResponse(207, emptyMap(), dirXml.toByteArray()) }).meta(anyFile)
        }
        assertFalse("目录不是同步文件", meta.exists)
    }

    @Test
    fun `文件的 PROPFIND 能读出长度与时间`() {
        val fileXml = """
            <d:multistatus xmlns:d="DAV:"><d:response>
            <d:href>/dav/luolit/luolit-exams.json</d:href><d:propstat><d:prop>
            <d:getcontentlength>2048</d:getcontentlength>
            <d:getlastmodified>Thu, 12 Nov 2026 11:21:01 GMT</d:getlastmodified>
            </d:prop></d:propstat></d:response></d:multistatus>
        """.trimIndent()
        val meta = runBlocking {
            client(DavTransport { DavResponse(207, emptyMap(), fileXml.toByteArray()) }).meta(anyFile)
        }
        assertTrue(meta.exists)
        assertEquals(2048L, meta.length)
        assertTrue(meta.lastModified.contains("2026"))
    }

    @Test
    fun `MKCOL 这类非标准方法必须真的发得出去`() {
        // 回归：HttpURLConnection 的方法白名单里没有 MKCOL/PROPFIND，设上去直接抛
        // ProtocolException。真机上「测试连接」一直失败就是这个原因，与账号无关。
        val error = runCatching {
            runBlocking {
                val client = WebDavClient(config(server = "https://127.0.0.1:9/dav/"))
                client.ensureDirectory()
            }
        }.exceptionOrNull()
        val message = error?.message.orEmpty()
        assertFalse(
            "方法名被拒绝说明还在用 HttpURLConnection：$message",
            message.contains("Expected one of"),
        )
    }

    @Test
    fun `更新记录文件时带版本条件 遇到冲突后可重新读取`() = runBlocking {
        val seen = mutableListOf<DavRequest>()
        val dav = client(DavTransport { request ->
            seen += request
            when (request.method) {
                "GET" -> ok("{}", mapOf("ETag" to "\"rev-2\""))
                "PUT" -> DavResponse(if ("If-Match" in request.headers) 412 else 201, emptyMap(), ByteArray(0))
                else -> DavResponse(201, emptyMap(), ByteArray(0))
            }
        })
        val downloaded = requireNotNull(dav.download(anyFile))
        assertFalse(dav.uploadIfUnchanged(anyFile, "{}", downloaded))
        assertEquals("\"rev-2\"", seen.last().headers["If-Match"])
        assertTrue(dav.uploadIfUnchanged(anyFile, "{}", null))
        assertEquals("*", seen.last().headers["If-None-Match"])
    }

    @Test
    fun `没有可比较的版本时拒绝覆盖已有记录文件`() {
        val seen = mutableListOf<String>()
        val dav = client(DavTransport { request ->
            seen += request.method
            ok("{}")
        })
        val error = runCatching {
            runBlocking { dav.uploadIfUnchanged(anyFile, "{}", dav.download(anyFile)) }
        }.exceptionOrNull()
        assertTrue(error is ApiException)
        assertEquals(listOf("GET"), seen)
    }

    @Test
    fun `连接测试走探活文件而不是 GET 目录`() {
        // 探活 = 建目录 + PUT 一个探活文件 + 读元数据；不能出现对目录的 GET
        val seen = mutableListOf<String>()
        val transport = DavTransport { req ->
            seen.add(req.method)
            when (req.method) {
                "MKCOL" -> DavResponse(201, emptyMap(), ByteArray(0))
                "PROPFIND" -> DavResponse(404, emptyMap(), ByteArray(0))
                else -> DavResponse(201, emptyMap(), ByteArray(0))
            }
        }
        runBlocking { client(transport).probe() }
        assertTrue("要先建目录", seen.first() == "MKCOL")
        assertTrue("要 PUT 探活文件", seen.contains("PUT"))
        assertFalse("绝不能 GET（目录 GET 在坚果云上是 403）", seen.contains("GET"))
    }

    @Test
    fun `PROPFIND 没有 href 时不认成文件存在`() {
        val xml = """
            <d:multistatus><d:response><d:propstat><d:prop>
            <d:getcontentlength>2048</d:getcontentlength>
            </d:prop></d:propstat></d:response></d:multistatus>
        """.trimIndent()
        val meta = runBlocking { client(DavTransport { DavResponse(207, emptyMap(), xml.toByteArray()) }).meta(anyFile) }
        assertFalse(meta.exists)
    }

    @Test
    fun `PROPFIND 401 不能伪装成文件不存在`() {
        val e = runCatching {
            runBlocking { client(DavTransport { DavResponse(401, emptyMap(), ByteArray(0)) }).meta(anyFile) }
        }.exceptionOrNull() as ApiException
        assertTrue(e.auth)
    }

    // -- OkHttp 传输层 ------------------------------------------------------- //

    @Test
    fun `OkHttp 传输层能发 PROPFIND 并读回 207`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse.Builder()
                .code(207)
                .body("<d:multistatus/>")
                .build(),
        )
        server.start()
        try {
            val request = DavRequest(
                method = "PROPFIND",
                url = server.url("/dav/luolit/luolit-exams.json").toString(),
                headers = mapOf("Depth" to "0"),
            )
            val response = OkHttpDavTransport.execute(request)
            assertEquals(207, response.code)
            assertTrue(response.text().contains("multistatus"))
            assertEquals("PROPFIND", server.takeRequest().method)
        } finally {
            server.close()
        }
    }

    @Test
    fun `OkHttp 传输层能把 chunked 响应拼成完整正文`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .chunkedBody("{\"v\":1,\"exams\":[]}", 5)
                .build(),
        )
        server.start()
        try {
            val response = OkHttpDavTransport.execute(
                DavRequest(method = "GET", url = server.url("/dav/luolit/luolit-exams.json").toString()),
            )
            assertEquals("{\"v\":1,\"exams\":[]}", response.text())
        } finally {
            server.close()
        }
    }
}
