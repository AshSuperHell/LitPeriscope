package com.luolit.app.core.data.core

import com.luolit.app.core.model.Exam
import com.luolit.app.core.model.Snapshot
import com.luolit.app.core.model.Term
import com.luolit.app.core.model.TimetableData
import com.luolit.app.core.model.Week
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.sync.WebDav
import com.luolit.app.core.data.sync.DavConfig
import com.luolit.app.core.data.sync.DavResponse
import com.luolit.app.core.data.sync.WebDavClient
import com.luolit.app.core.data.campus.PowerSample
import com.luolit.app.core.data.campus.ZhydService
import com.luolit.app.core.data.sync.SyncBath
import com.luolit.app.core.data.sync.SyncBundle
import com.luolit.app.core.data.sync.SyncCard
import com.luolit.app.core.data.sync.SyncCheckin
import com.luolit.app.core.data.sync.SyncPower
import com.luolit.app.core.data.sync.SyncPrefs
import com.luolit.app.core.data.sync.SyncMerge
import com.luolit.app.core.data.sync.SyncItem
import com.luolit.app.core.data.sync.SyncScope
import com.luolit.app.core.data.sync.DavTransport
import com.luolit.app.core.data.sync.DavRequest
import com.luolit.app.core.data.sync.OkHttpDavTransport
import mockwebserver3.MockResponse
import okhttp3.Headers.Companion.headersOf
import mockwebserver3.MockWebServer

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
        // 否则一条写错的值会把「同步」变成往本地任意路径写文件
        assertNull(WebDav.parseServer("file:///data/local/tmp/x.json"))
        assertNull(WebDav.parseServer("ftp://example.com/dav"))
        assertNull(WebDav.parseServer(""))
        assertNull(WebDav.parseServer("dav.jianguoyun.com/dav"))
    }

    @Test
    fun `非默认端口要保留`() {
        val url = WebDav.parseServer("http://192.168.1.5:8080/dav/")!!
        assertEquals("http://192.168.1.5:8080", url.origin)
    }

    @Test
    fun `远端路径的三种目录写法`() {
        assertEquals("/luolit/luolit-sync.json", WebDav.remotePath("/luolit", "luolit-sync.json"))
        assertEquals("/luolit/luolit-sync.json", WebDav.remotePath("luolit", "luolit-sync.json"))
        assertEquals("/luolit/luolit-sync.json", WebDav.remotePath("luolit/", "luolit-sync.json"))
        assertEquals("/sync.json", WebDav.remotePath("", "sync.json"))
        // 文件名带前导斜杠（从别处复制的完整路径）也要认
        assertEquals("/luolit/sync.json", WebDav.remotePath("/luolit", "/sync.json"))
    }

    @Test
    fun `服务器地址里的 dav 前缀不能被远程目录覆盖`() {
        // 回归：坚果云地址是 https://dav.jianguoyun.com/dav/，那个 /dav 属于服务端点。
        // 早先把它当成「目录」，又被用户填的 /luolit 覆盖，请求变成
        // https://dav.jianguoyun.com/luolit —— 服务器回 410 Gone（真机实测，
        // 界面上表现为「核桃云拒绝了这次请求」，完全误导）。
        val url = WebDav.parseServer("https://dav.jianguoyun.com/dav/")!!
        assertEquals("https://dav.jianguoyun.com", url.origin)
        assertEquals("/dav/", url.basePath)
        val withDir = url.copy(directory = "/luolit")
        assertEquals("/dav/luolit", withDir.root)
    }

    @Test
    fun `根地址与空目录的组合`() {
        val url = WebDav.parseServer("https://example.com")!!
        assertEquals("/luolit", url.copy(directory = "luolit").root)
        assertEquals("", url.copy(directory = "").root)
        assertEquals("", url.copy(directory = "/").root)
    }

    @Test
    fun `目录写法容错`() {
        val url = WebDav.parseServer("https://dav.jianguoyun.com/dav/")!!
        assertEquals("/dav/luolit", url.copy(directory = "luolit/").root)
        assertEquals("/dav/a/b", url.copy(directory = "/a/b/").root)
    }    @Test
    fun `Basic 认证只编码一次`() {
        val header = WebDav.basicAuth("user@mail.com", "abcd1234")
        val decoded = String(
            java.util.Base64.getDecoder().decode(header.removePrefix("Basic ")),
            Charsets.UTF_8,
        )
        assertEquals("user@mail.com:abcd1234", decoded)
        assertTrue(header.startsWith("Basic "))
    }

    // -- 配置校验 ------------------------------------------------------------ //

    @Test
    fun `缺少必填项时给出具体原因`() {
        assertTrue(config(user = "").problem()!!.contains("用户名"))
        assertTrue(config(password = "").problem()!!.contains("应用密码"))
        assertTrue(config(server = "not-a-url").problem()!!.contains("服务器地址"))
        assertNull(config().problem())
    }

    // -- 状态码语义 ---------------------------------------------------------- //

    @Test
    fun `401 判为账号问题并提示应用密码`() {
        val e = runCatching {
            runBlocking { client(DavTransport { DavResponse(401, emptyMap(), ByteArray(0)) }).download() }
        }.exceptionOrNull() as ApiException
        assertTrue("401 必须标成 auth，界面才好引导去生成应用密码", e.auth)
        assertTrue(e.message!!.contains("应用密码"))
    }

    @Test
    fun `403 也按账号处理`() {
        val e = runCatching {
            runBlocking { client(DavTransport { DavResponse(403, emptyMap(), ByteArray(0)) }).download() }
        }.exceptionOrNull() as ApiException
        assertTrue(e.auth)
        assertTrue(e.message!!.contains("WebDAV"))
    }

    @Test
    fun `410 也按账号问题处理`() {
        // 实测：用户名不存在时坚果云回的是 410 而不是 401。对用户来说下一步一样，
        // 都是「去检查用户名与应用密码」，所以同归 auth，而不是「同步失败：HTTP 410」
        val e = runCatching {
            runBlocking { client(DavTransport { DavResponse(410, emptyMap(), ByteArray(0)) }).download() }
        }.exceptionOrNull() as ApiException
        assertTrue(e.auth)
        assertTrue(e.message!!.contains("坚果云"))
    }

    @Test
    fun `404 表示云端还没有文件 不是错误`() {
        val file = runBlocking { client(DavTransport { DavResponse(404, emptyMap(), ByteArray(0)) }).download() }
        assertNull(file)
    }

    @Test
    fun `服务器错误报成可重试`() {
        val e = runCatching {
            runBlocking { client(DavTransport { DavResponse(503, emptyMap(), ByteArray(0)) }).download() }
        }.exceptionOrNull() as ApiException
        assertFalse(e.auth)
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
        runBlocking { client(transport).upload("{}") }
        assertEquals(listOf("MKCOL", "PUT"), seen)
    }

    @Test
    fun `下载返回正文与修改时间`() {
        val transport = DavTransport {
            DavResponse(200, mapOf("Last-Modified" to "Wed, 12 Nov 2026 09:00:00 GMT"), "{\"v\":1}".toByteArray())
        }
        val file = runBlocking { client(transport).download() }!!
        assertEquals("{\"v\":1}", file.body)
        assertEquals("Wed, 12 Nov 2026 09:00:00 GMT", file.lastModified)
    }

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
        val meta = runBlocking { client(transport).meta() }
        assertFalse("文件在不在只由 PROPFIND 决定", meta.exists)
        assertFalse("绝不能为了判断存在性去 GET", getCalled)
    }

    @Test
    fun `目录的 PROPFIND 不能当成同步文件存在`() {
        // 坚果云对目录返回 207，正文里是 collection 且 getcontentlength=0；
        // 它的 href 是目录路径，不该被认成 luolit-sync.json
        val dirXml = """
            <d:multistatus xmlns:d="DAV:"><d:response><d:href>/dav/luolit/</d:href>
            <d:propstat><d:prop><d:getcontentlength>0</d:getcontentlength>
            <d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat>
            </d:response></d:multistatus>
        """.trimIndent()
        val meta = runBlocking {
            client(DavTransport { DavResponse(207, emptyMap(), dirXml.toByteArray()) }).meta()
        }
        assertFalse("目录不是同步文件", meta.exists)
    }

    @Test
    fun `文件的 PROPFIND 能读出长度与时间`() {
        val fileXml = """
            <d:multistatus xmlns:d="DAV:"><d:response>
            <d:href>/dav/luolit/luolit-sync.json</d:href><d:propstat><d:prop>
            <d:getcontentlength>2048</d:getcontentlength>
            <d:getlastmodified>Thu, 12 Nov 2026 11:21:01 GMT</d:getlastmodified>
            </d:prop></d:propstat></d:response></d:multistatus>
        """.trimIndent()
        val meta = runBlocking {
            client(DavTransport { DavResponse(207, emptyMap(), fileXml.toByteArray()) }).meta()
        }
        assertTrue(meta.exists)
        assertEquals(2048L, meta.length)
        assertTrue(meta.lastModified.contains("2026"))
    }

    @Test
    fun `MKCOL 这类非标准方法必须真的发得出去`() {
        // 回归：HttpURLConnection 的方法白名单里没有 MKCOL/PROPFIND，设上去直接抛
        // ProtocolException。真机上「测试连接」一直失败就是这个原因，与账号无关。
        // 这里用真实 transport 打一个不可达地址：只要不是「方法不被允许」的报错，
        // 就说明请求构造那一层是通的。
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
    }    @Test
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
        // 只在 href 指向同步文件时才认为文件在：坚果云对目录也回 207，
        // 光看 getcontentlength 会把目录误判成文件（长度为 0）
        val xml = """
            <d:multistatus><d:response><d:propstat><d:prop>
            <d:getcontentlength>2048</d:getcontentlength>
            </d:prop></d:propstat></d:response></d:multistatus>
        """.trimIndent()
        val meta = runBlocking { client(DavTransport { DavResponse(207, emptyMap(), xml.toByteArray()) }).meta() }
        assertFalse(meta.exists)
    }

    @Test
    fun `PROPFIND 401 不能伪装成文件不存在`() {
        val e = runCatching {
            runBlocking { client(DavTransport { DavResponse(401, emptyMap(), ByteArray(0)) }).meta() }
        }.exceptionOrNull() as ApiException
        assertTrue(e.auth)
    }
}

/**
 * 同步包与冲突判定。
 *
 * 最要紧的一条：**包里不能有任何登录凭据**。这条用「序列化后的字符串里不含
 * JSESSIONID」来锁——万一以后有人图省事把 cookie 加回字段里，这个测试会红。
 */
class SyncBundleTest {


    private fun bundle(
        prefAt: Long = 1_000L,
        manual: List<Exam> = emptyList(),
        prefs: SyncPrefs = SyncPrefs(themeMode = "Dark", overviewOrder = "Semester,Timeline"),
    ) = SyncBundle(at = 2_000L, from = "Pad", prefAt = prefAt, manualExams = manual, prefs = prefs)

    private fun exam(course: String, date: String = "2026-12-20", start: String = "09:00") = Exam(
        date = date, startTime = start, endTime = "11:00", course = course, place = "A101",
    )

    @Test
    fun `编码解码往返`() {
        val original = bundle(
            manual = listOf(exam("数据结构")),
            prefs = SyncPrefs(
                themeMode = "Dark",
                overviewOrder = "Semester,Timeline",
                themeSeed = 0xFF6750A4,
                glassEffect = "on",
                scheduleViewMode = "week",
                classReminderOn = "on",
                keepAliveOn = "on",
                autoEduRefreshOn = "on",
                autoEduRefreshMinutes = 120,
            ),
        )
        val text = SyncBundle.encode(original)
        val back = SyncBundle.decode(text)!!
        assertEquals(original.prefAt, back.prefAt)
        assertEquals(original.prefs, back.prefs)
        assertEquals(1, back.manualExams.size)
        assertEquals("数据结构", back.manualExams.single().course)
        assertFalse("包里不允许混入 cookie", text.contains("cookie", ignoreCase = true))
    }

    @Test
    fun `同步包里没有登录凭据`() {
        val text = SyncBundle.encode(bundle(manual = listOf(exam("数据结构"))))
        assertFalse("cookie 不能出现在同步包里", text.contains("JSESSIONID", ignoreCase = true))
        assertFalse(text.contains("cookie", ignoreCase = true))
        assertFalse("网盘密码更不能进去", text.contains("app-pass"))
    }

    @Test
    fun `包里不再装官网能拉到的缓存`() {
        val text = SyncBundle.encode(bundle(manual = listOf(exam("数据结构"))))
        // 课表、成绩、余额、电费、澡堂、查寝都不该出现在包里
        listOf("snapshot", "weeks", "grades", "balance", "kwh", "activeOrderNo", "lastStatus")
            .forEach { key ->
                assertFalse("$key 是官网数据，不该进同步包", text.contains("\"$key\"", ignoreCase = true))
            }
    }

    @Test
    fun `不是同步包时解析返回 null`() {
        assertNull(SyncBundle.decode("<html>404</html>"))
        assertNull(SyncBundle.decode(""))
    }

    @Test
    fun `缺字段的旧包按缺省值解析`() {
        // 老版本的包带 snapshot / card 等字段，新版本直接忽略，不能因此解析失败
        val back = SyncBundle.decode("""{"v":1,"dataAt":500,"snapshot":{"x":1},"card":{"balance":"1"}}""")!!
        assertTrue(back.manualExams.isEmpty())
        assertTrue(back.prefs.isEmpty)
    }

    // -- 冲突判定 ------------------------------------------------------------ //

    @Test
    fun `两边都没有考试且偏好相同时不算冲突`() {
        val prefs = bundle().prefs
        val plan = SyncMerge.plan(bundle(), localPrefAt = 0L, localExams = emptyList(), localPrefs = prefs)
        assertFalse(plan.conflicts)
    }

    @Test
    fun `云端带着不同偏好时也算覆盖`() {
        // 新装机本地没有任何东西，但云端有主题与页面排布：导入会改掉当前的外观设置，
        // 用户有权在这之前知道
        val plan = SyncMerge.plan(
            bundle(),
            localPrefAt = 0L,
            localExams = emptyList(),
            localPrefs = SyncPrefs(themeMode = "Light"),
        )
        assertTrue(plan.overwritesPrefs)
        assertTrue(plan.conflicts)
    }

    @Test
    fun `两边都有考试时提示一句`() {
        val plan = SyncMerge.plan(
            bundle(manual = listOf(exam("数据结构"))),
            localPrefAt = 0L,
            localExams = listOf(exam("操作系统", date = "2026-12-22")),
            localPrefs = SyncPrefs(),
        )
        assertTrue(plan.overwritesData)
        assertTrue(plan.conflicts)
    }

    @Test
    fun `两边考试一模一样时不算冲突`() {
        // 同一批考试（顺序、manual 标记都不该影响判断）：合并结果与本机完全相同，
        // 没有「用哪一份」这回事，弹框只会让用户每次同步都点一次「继续」。
        val plan = SyncMerge.plan(
            bundle(manual = listOf(exam("数据结构"), exam("操作系统", start = "14:00"))),
            localPrefAt = 0L,
            localExams = listOf(exam("操作系统", start = "14:00"), exam("数据结构")),
            localPrefs = bundle().prefs,
        )
        assertFalse(plan.overwritesData)
        assertFalse(plan.conflicts)
    }

    @Test
    fun `内容一致时 sameContent 为真`() {
        val local = bundle(manual = listOf(exam("数据结构")))
        assertTrue(SyncMerge.sameContent(local, local.copy(at = 9_999L, from = "Phone")))
        // 打包时间、设备名不参与比较；数据不一致才算不同
        assertFalse(SyncMerge.sameContent(local, local.copy(prefs = SyncPrefs(themeMode = "Light"))))
        assertFalse(SyncMerge.sameContent(local, local.copy(manualExams = emptyList())))
    }

    @Test
    fun `设置只比值 不比携带标记`() {
        // 本机清空昵称后 hasNickname=true、昵称空串；旧包是 hasNickname=false、昵称空串。
        // 两者语义相同，不能因为一个序列化旁注就判「云端设置不一样」。
        val local = SyncPrefs(themeMode = "Dark", nickname = "", hasNickname = true)
        assertTrue(SyncMerge.samePrefs(local, SyncPrefs(themeMode = "Dark")))
        assertFalse(SyncMerge.samePrefs(local, SyncPrefs(themeMode = "Light")))
    }

    @Test
    fun `没勾选的项不参与一致性比较`() {
        val local = bundle(manual = listOf(exam("数据结构")))
        val remote = local.copy(prefs = SyncPrefs(themeMode = "Light"))
        // 只同步考试时，设置不同不影响「有没有东西要导入」
        assertTrue(
            SyncMerge.sameContent(local, remote, scope = setOf(SyncItem.EXAMS)),
        )
        assertFalse(
            SyncMerge.sameContent(local, remote, scope = SyncScope.ALL),
        )
    }

    @Test
    fun `本机一场考试都没有时不算覆盖 那是白捡`() {
        val plan = SyncMerge.plan(
            bundle(manual = listOf(exam("数据结构"))),
            localPrefAt = 0L,
            localExams = emptyList(),
            localPrefs = SyncPrefs(),
        )
        assertFalse("本机空着时谈不上覆盖", plan.overwritesData)
    }

    @Test
    fun `偏好与本机不同才算覆盖`() {
        val prefs = SyncPrefs(themeMode = "Dark", overviewOrder = "Semester,Timeline")
        val same = SyncMerge.plan(bundle(), 0L, emptyList(), prefs)
        assertFalse("一模一样时不该弹确认", same.overwritesPrefs)

        val different = SyncMerge.plan(bundle(), 0L, emptyList(), SyncPrefs(themeMode = "Light"))
        assertTrue(different.overwritesPrefs)
    }

    @Test
    fun `新旧描述说清云端设置是本机的哪一边`() {
        assertTrue(SyncMerge.freshnessLabel(2_000L, 1_000L).contains("比本机新"))
        assertTrue(SyncMerge.freshnessLabel(1_000L, 2_000L).contains("比本机旧"))
        assertTrue(SyncMerge.freshnessLabel(1_000L, 1_000L).contains("相同"))
        assertTrue(SyncMerge.freshnessLabel(1_000L, 0L).contains("云端设置"))
    }

    // -- 合并 ---------------------------------------------------------------- //

    @Test
    fun `合并默认方向只看设置 考试永远两边都留`() {
        val remote = bundle(prefAt = 500L)
        val defaults = SyncMerge.defaultRemoteItems(remote, localPrefAt = 900L)
        assertFalse("云端设置更旧，留本机", SyncItem.PREFS in defaults)
        assertFalse("考试不在二选一里，它是并集", SyncItem.EXAMS in defaults)

        val newer = SyncMerge.defaultRemoteItems(remote.copy(prefAt = 5_000L), localPrefAt = 900L)
        assertTrue("云端设置更新才用云端", SyncItem.PREFS in newer)
    }

    @Test
    fun `合并时手动考试取并集 不互相覆盖`() {
        val local = bundle(manual = listOf(exam("数据结构")))
        val remote = bundle(manual = listOf(exam("操作系统", date = "2026-12-22")))

        val merged = SyncMerge.merge(local, remote, emptySet())
        assertEquals("两台设备各敲的考试都要在", 2, merged.manualExams.size)
        assertEquals("按日期排好", "数据结构", merged.manualExams.first().course)
        assertTrue(merged.manualExams.all { it.manual })
    }

    @Test
    fun `合并时同一场考试不会因为两边都有就变成两条`() {
        val merged = SyncMerge.merge(
            bundle(manual = listOf(exam("数据结构"))),
            bundle(manual = listOf(exam("数据结构"))),
            emptySet(),
        )
        assertEquals(1, merged.manualExams.size)
    }

    @Test
    fun `只有偏好没有考试也要能同步`() {
        val prefsOnly = bundle()
        assertFalse("偏好本身就是可同步的内容", prefsOnly.isEmpty)
        assertFalse(prefsOnly.hasData)
    }

    @Test
    fun `完全空的包才算空`() {
        assertTrue(SyncBundle().isEmpty)
        assertFalse(SyncBundle(prefs = SyncPrefs(themeMode = "Dark")).isEmpty)
        assertFalse(SyncBundle(manualExams = listOf(exam("数据结构"))).isEmpty)
    }

    @Test
    fun `OkHttp 传输层能发 PROPFIND 并读回 207`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse(
                code = 207,
                headers = headersOf("Content-Type", "application/xml"),
                body = "<d:multistatus/>",
            ),
        )
        server.start()
        try {
            val response = OkHttpDavTransport.execute(
                DavRequest(method = "PROPFIND", url = server.url("/dav/x.json").toString()),
            )
            assertEquals(207, response.code)
            assertEquals("<d:multistatus/>", response.text())
            val recorded = server.takeRequest()
            assertEquals("PROPFIND", recorded.method)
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
                .chunkedBody("hello world", 5)
                .build(),
        )
        server.start()
        try {
            val response = OkHttpDavTransport.execute(
                DavRequest(method = "GET", url = server.url("/dav/x.json").toString()),
            )
            assertEquals("hello world", response.text())
        } finally {
            server.close()
        }
    }
}
