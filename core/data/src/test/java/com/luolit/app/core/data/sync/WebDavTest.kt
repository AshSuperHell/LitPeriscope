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
        dataAt: Long = 1_000L,
        snapshot: Snapshot? = Snapshot(TimetableData(term = Term("202601", "x"))),
        manual: List<Exam> = emptyList(),
        prefs: SyncPrefs = SyncPrefs(themeMode = "Dark", overviewOrder = "Semester,Timeline"),
        card: SyncCard? = SyncCard(balance = "10.62", name = "李小明"),
    ) = SyncBundle(at = 2_000L, from = "Pad", dataAt = dataAt, snapshot = snapshot, manualExams = manual, prefs = prefs, card = card)

    @Test
    fun `编码解码往返`() {
        val original = bundle().copy(
            power = SyncPower(
                building = "西苑 3 号楼",
                room = "3-402",
                kwh = "28.50",
                money = "15.10",
                subsidy = "2.00",
                subsidyMoney = "1.06",
                at = 10_000L,
                dailyAt = 9_000L,
                dailyRoom = "3-402",
                daily = listOf(ZhydService.DailyUsage("2026-12-06", 3.4)),
                history = listOf(PowerSample(at = 10_000L, kwh = 28.5, money = 15.1, room = "3-402")),
                devices = listOf(ZhydService.PowerDevice(roomId = "R1", buildName = "西苑 3 号楼", room = "3-402")),
            ),
            bath = SyncBath(
                defaultCode = "B01",
                lastCode = "B01",
                activeCode = "654321",
                activeRoom = "一食堂浴室",
                activeRoomCode = "B01",
                activeSlot = "18:00 - 18:30",
                activeDate = "2026-12-07",
                activeOrderNo = "ORD-1",
                lastAt = 11_000L,
            ),
            checkin = SyncCheckin(
                lastDate = "2026-12-07",
                lastStatus = "已签到",
                lastAt = 12_000L,
            ),
            prefs = SyncPrefs(
                themeMode = "Dark",
                overviewOrder = "Semester,Timeline",
                overviewHidden = "",
                hasOverviewHidden = true,
                glassEffect = "off",
                scheduleViewMode = "day",
                classReminderOn = "on",
                powerLowAlertOn = "on",
                checkinReminderOn = "off",
                keepAliveOn = "on",
                autoEduRefreshOn = "on",
                autoEduRefreshMinutes = 120,
                autoCardRefreshOn = "off",
                autoCardRefreshMinutes = 180,
            ),
        )
        val text = SyncBundle.encode(original)
        val back = SyncBundle.decode(text)!!
        assertEquals(original.dataAt, back.dataAt)
        assertEquals(original.prefs, back.prefs)
        assertEquals("10.62", back.card!!.balance)
        assertEquals(original.power, back.power)
        assertEquals(original.bath, back.bath)
        assertEquals(original.checkin, back.checkin)
        assertFalse("新增业务缓存也不允许混入 cookie", text.contains("cookie", ignoreCase = true))
    }

    @Test
    fun `同步包里没有登录凭据`() {
        val text = SyncBundle.encode(bundle())
        assertFalse("cookie 不能出现在同步包里", text.contains("JSESSIONID", ignoreCase = true))
        assertFalse(text.contains("cookie", ignoreCase = true))
        assertFalse("网盘密码更不能进去", text.contains("app-pass"))
    }

    @Test
    fun `不是同步包时解析返回 null`() {
        assertNull(SyncBundle.decode("<html>404</html>"))
        assertNull(SyncBundle.decode(""))
    }

    @Test
    fun `缺字段的旧包按缺省值解析`() {
        val back = SyncBundle.decode("""{"v":1,"dataAt":500}""")!!
        assertNull(back.snapshot)
        assertTrue(back.manualExams.isEmpty())
        assertTrue(back.prefs.isEmpty)
    }

    // -- 冲突判定 ------------------------------------------------------------ //

    @Test
    fun `本机没有数据且偏好相同时直接导入 不算冲突`() {
        val prefs = bundle().prefs
        val plan = SyncMerge.plan(bundle(), localDataAt = 0L, localHasSnapshot = false, localPrefs = prefs)
        assertFalse(plan.conflicts)
    }

    @Test
    fun `云端带着不同偏好时也算覆盖`() {
        // 新装机本地没有任何东西，但云端有主题与页面排布：导入会改掉当前的外观设置，
        // 用户有权在这之前知道
        val plan = SyncMerge.plan(
            bundle(),
            localDataAt = 0L,
            localHasSnapshot = false,
            localPrefs = SyncPrefs(themeMode = "Light"),
        )
        assertTrue(plan.overwritesPrefs)
        assertTrue(plan.conflicts)
    }

    @Test
    fun `本机已有数据时导入需要确认`() {
        val plan = SyncMerge.plan(bundle(), localDataAt = 5_000L, localHasSnapshot = true, localPrefs = SyncPrefs())
        assertTrue(plan.overwritesData)
        assertTrue(plan.conflicts)
    }

    @Test
    fun `偏好与本机不同才算覆盖`() {
        val prefs = SyncPrefs(themeMode = "Dark", overviewOrder = "Semester,Timeline")
        val same = SyncMerge.plan(bundle(), 0L, false, prefs)
        assertFalse("一模一样时不该弹确认", same.overwritesPrefs)

        val different = SyncMerge.plan(bundle(), 0L, false, SyncPrefs(themeMode = "Light"))
        assertTrue(different.overwritesPrefs)
    }

    @Test
    fun `新旧描述说清云端是本机的哪一边`() {
        assertTrue(SyncMerge.freshnessLabel(2_000L, 1_000L).contains("比本机新"))
        assertTrue(SyncMerge.freshnessLabel(1_000L, 2_000L).contains("比本机旧"))
        assertTrue(SyncMerge.freshnessLabel(1_000L, 1_000L).contains("相同"))
        assertTrue(SyncMerge.freshnessLabel(1_000L, 0L).contains("云端数据"))
    }

    // -- 冲突合并 ------------------------------------------------------------ //

    @Test
    fun `合并默认方向只看偏好 考试永远两边都留`() {
        val remote = bundle(dataAt = 2_000L).copy(prefAt = 500L)
        val defaults = SyncMerge.defaultRemoteItems(remote, localPrefAt = 900L)
        // 偏好更旧：留本机
        assertFalse(SyncItem.PREFS in defaults)
        // 考试不在「二选一」里，它是并集
        assertFalse(SyncItem.EXAMS in defaults)
        assertTrue("只该让用户选不可再生的东西", SyncMerge.MERGE_ITEMS.size == 2)

        val newer = SyncMerge.defaultRemoteItems(remote.copy(prefAt = 5_000L), localPrefAt = 900L)
        assertTrue("云端偏好更新才用云端", SyncItem.PREFS in newer)
    }

    @Test
    fun `合并时手动考试取并集 不互相覆盖`() {
        fun exam(course: String, date: String = "2026-12-20", start: String = "09:00", id: String = "") = Exam(
            date = date, startTime = start, endTime = "11:00", course = course, place = "A101", id = id,
        )
        val local = bundle().copy(manualExams = listOf(exam("数据结构")))
        val remote = bundle().copy(manualExams = listOf(exam("操作系统", date = "2026-12-22")))

        val merged = SyncMerge.merge(local, remote, emptySet())
        assertEquals("两台设备各敲的考试都要在", 2, merged.manualExams.size)
        assertEquals("按日期排好", "数据结构", merged.manualExams.first().course)
        assertTrue(merged.manualExams.all { it.manual })
    }

    @Test
    fun `合并时同一场考试不会因为两边都有就变成两条`() {
        fun exam(course: String) = Exam(
            date = "2026-12-20", startTime = "09:00", endTime = "11:00", course = course, place = "A101",
        )
        val merged = SyncMerge.merge(
            bundle().copy(manualExams = listOf(exam("数据结构"))),
            bundle().copy(manualExams = listOf(exam("数据结构"))),
            emptySet(),
        )
        assertEquals(1, merged.manualExams.size)
    }

    @Test
    fun `合并不会拿云端缓存盖掉本机课表`() {
        val local = bundle(dataAt = 1_000L)
        val remote = bundle(dataAt = 9_000L).copy(card = SyncCard(balance = "99.99", name = "云端"))
        val merged = SyncMerge.merge(local, remote, setOf(SyncItem.EXAMS, SyncItem.PREFS))

        assertEquals("课表用本机：刷新一次就能重拉，不该被云端覆盖", local.snapshot, merged.snapshot)
        assertEquals("余额同理", local.card, merged.card)
        assertEquals(1_000L, merged.dataAt)
    }

    @Test
    fun `只有偏好没有数据的包也要能同步`() {
        val prefsOnly = bundle(snapshot = null, card = null)
        assertFalse("偏好本身就是可同步的内容", prefsOnly.isEmpty)
        assertFalse(prefsOnly.hasData)
    }

    @Test
    fun `完全空的包才算空`() {
        assertTrue(SyncBundle().isEmpty)
        assertFalse(SyncBundle(prefs = SyncPrefs(themeMode = "Dark")).isEmpty)
    }

    @Test
    fun `空包判定`() {
        val empty = SyncBundle()
        assertTrue(empty.isEmpty)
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
