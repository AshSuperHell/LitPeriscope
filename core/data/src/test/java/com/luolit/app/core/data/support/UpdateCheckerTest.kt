package com.luolit.app.core.data.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.luolit.app.core.data.support.UpdateChecker
import com.luolit.app.core.data.support.UpdateInfo
import com.luolit.app.core.data.support.compareVersions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

/**
 * 版本比较与更新检查逻辑的单元测试。
 *
 * 重点覆盖这两类真实踩过的坑：
 *  1. Gitee releases 列表顺序不可靠 —— 旧版排在新版前面，不能只取第一条
 *  2. tag 带 `v` 前缀、本地版本不带，首段会变成 "v0" vs "0"
 */
class UpdateCheckerTest {

    // -- 版本比较 ---------------------------------------------------------- //

    @Test
    fun `v0_6 比 v0_5 新`() {
        assertTrue(compareVersions("0.6-20261106", "0.5-20261106") > 0)
    }

    @Test
    fun `带 v 前缀与不带的版本能正确比较`() {
        // Gitee tag 常带 v，BuildConfig 不带
        assertEquals(0, compareVersions("v0.6-20261106", "0.6-20261106"))
        assertTrue(compareVersions("v0.6-20261106", "0.5-20261106") > 0)
        assertTrue(compareVersions("v0.7-20261106", "v0.6-20261106") > 0)
    }

    @Test
    fun `旧版本不会误判为新版本`() {
        // 真实场景：Gitee 列表里 0.1 排在 v0.6 前面
        assertTrue("0.1 必须被判为更旧", compareVersions("0.1-20261105", "0.6-20261106") < 0)
        assertTrue("v0.1 也必须被判为更旧", compareVersions("v0.1-20261105", "0.6-20261106") < 0)
    }

    @Test
    fun `相同版本返回零`() {
        assertEquals(0, compareVersions("0.6-20261106", "0.6-20261106"))
        assertEquals(0, compareVersions("v0.6-20261106", "v0.6-20261106"))
    }

    @Test
    fun `点分版本号按数值逐段比较`() {
        assertTrue(compareVersions("1.10.0", "1.9.0") > 0)   // 字符串比会错，数值比才对
        assertTrue(compareVersions("1.2.3", "1.2.10") < 0)
        assertTrue(compareVersions("2.0", "1.9.9") > 0)
    }

    @Test
    fun `段数不同时短的视为更旧`() {
        assertTrue(compareVersions("0.6.1", "0.6") > 0)
        assertTrue(compareVersions("0.6", "0.6.1") < 0)
    }

    @Test
    fun `日期段差异也能比较`() {
        assertTrue(compareVersions("0.6-20261107", "0.6-20261106") > 0)
        assertTrue(compareVersions("0.6-20261105", "0.6-20261106") < 0)
    }

    // -- 语义化三段式（v1.1.1 起的版本规范） -------------------------------- //

    @Test
    fun `三段式按 大-次-修订 逐段比较`() {
        assertTrue("修订号变大要能识别", compareVersions("1.1.2", "1.1.1") > 0)
        assertTrue("次版本优先于修订号", compareVersions("1.2.0", "1.1.9") > 0)
        assertTrue("大版本优先于次版本", compareVersions("2.0.0", "1.9.9") > 0)
        assertEquals(0, compareVersions("1.1.1", "1.1.1"))
    }

    @Test
    fun `tag 带 v 与包内不带 v 视为同一版本`() {
        // 发布时 tag 写 v1.1.1，BuildConfig 里是 1.1.1；不剥前缀就会永远提示更新
        assertEquals(0, compareVersions("v1.1.1", "1.1.1"))
        assertTrue(compareVersions("v1.1.2", "1.1.1") > 0)
    }

    @Test
    fun `老用户带着日期版本升级上来要能判定新版更新`() {
        // 1.0-20261107 是历史 tag；新版 1.1.1 必须被判为更新，否则老包永远收不到提示
        assertTrue(compareVersions("1.1.1", "1.0-20261107") > 0)
        assertTrue(compareVersions("v1.1.1", "1.2-20261110") < 0)
    }

    // -- 选最新 release：直接测真实解析逻辑 --------------------------------- //

    /**
     * 之前的测试是自己复刻了一份「选最新」的逻辑，等于测了个副本，
     * 于线上 tag 与包内 versionName 不一致时没人发现。这里改成直接喂 JSON
     * 给 [UpdateChecker.parseReleases]。
     */
    private fun release(
        tag: String,
        createdAt: String,
        prerelease: Boolean = false,
        apk: String? = null,
    ): String {
        val assets = if (apk == null) {
            "[]"
        } else {
            """[{"name":"$apk","browser_download_url":"https://gitee.com/x/releases/download/$tag/$apk"}]"""
        }
        return """{"tag_name":"$tag","name":"$tag","body":"说明","prerelease":$prerelease,
            "created_at":"$createdAt","assets":$assets}"""
    }

    private fun pick(vararg items: String) =
        UpdateChecker.parseReleases(items.joinToString(",", "[", "]"))

    @Test
    fun `按发行时间选最新而不是数组顺序`() {
        // Gitee 实测顺序：旧版在前
        val info = pick(
            release("0.1-20261105", "2026-11-06T00:03:32+08:00", prerelease = true),
            release("0.8-20261106", "2026-11-06T18:44:34+08:00"),
            release("1.0-20261107", "2026-11-07T16:00:27+08:00"),
        )
        assertEquals("1.0-20261107", info?.version)
    }

    @Test
    fun `预发布不会推荐给正式用户`() {
        // 0.1 的 created_at 若意外比正式版还新，也不能推给用户
        val info = pick(
            release("1.0-20261107", "2026-11-07T16:00:27+08:00"),
            release("1.1-beta", "2026-11-09T10:00:00+08:00", prerelease = true),
        )
        assertEquals("1.0-20261107", info?.version)
    }

    @Test
    fun `全是预发布时没有可推荐版本`() {
        assertNull(pick(release("0.1-20261105", "2026-11-06T00:03:32+08:00", prerelease = true)))
    }

    @Test
    fun `取出 apk 直链而不是源码包`() {
        val json = """[{"tag_name":"1.0-20261107","name":"1.0-20261107","prerelease":false,
            "created_at":"2026-11-07T16:00:27+08:00","assets":[
              {"name":"1.0-20261107.zip","browser_download_url":"https://gitee.com/x.zip"},
              {"name":"luo-lit-v1.0-20261106.apk","browser_download_url":"https://gitee.com/x.apk"}
            ]}]"""
        assertEquals("https://gitee.com/x.apk", UpdateChecker.parseReleases(json)?.apkUrl)
    }

    @Test
    fun `响应不是数组时返回空而不是崩溃`() {
        assertNull(UpdateChecker.parseReleases("""{"code":-401,"message":"尚未登录"}"""))
        assertNull(UpdateChecker.parseReleases("[]"))
        assertNull(UpdateChecker.parseReleases("not json"))
    }

    @Test
    fun `tag 与包内版本差一天会误报更新`() {
        // v1.0 线上真实情况：release tag 是 1.0-20261107，包内 versionName 是 1.0-20261106，
        // 于是已装 1.0 的用户永远被告知有新版本，下载的还是同一个包。
        // 这条断言就是 checkVersionTag 存在的理由：发布时 tag 必须等于 versionName。
        assertTrue(compareVersions("1.0-20261107", "1.0-20261106") > 0)
    }

    @Test
    fun `本地 1_1 面对线上最新 1_0 不提示更新`() {
        // 线上 v1.0 的真实快照：tag 1.0-20261107，资源里的 APK 名却写着 20261106
        val info = pick(
            release("0.1-20261105", "2026-11-06T00:03:32+08:00", prerelease = true),
            release("0.8-20261106", "2026-11-06T18:44:34+08:00"),
            release("0.9-20261106", "2026-11-06T22:07:48+08:00"),
            release("1.0-20261107", "2026-11-07T16:00:27+08:00", apk = "luo-lit-v1.0-20261106.apk"),
        )
        assertEquals("1.0-20261107", info?.version)
        assertTrue(
            "1.1-20261110 应判定为已是最新",
            compareVersions(info!!.version, "1.1-20261110") < 0,
        )
    }

    // -- 选最新 release：按 tag 版本号最大 ---------------------------------- //

    @Test
    fun `按 tag 版本号最大选最新 与发行时间和数组顺序无关`() {
        // v1.2.0 虽然发行时间更早、还排在数组中间，但它就是最新版；
        // 之前「按 created_at 选」会选中时间更晚的 v1.1.1
        val info = pick(
            release("v1.0.0", "2026-11-01T10:00:00+08:00"),
            release("v1.2.0", "2026-11-08T10:00:00+08:00"),
            release("v1.1.1", "2026-11-12T10:00:00+08:00"),
        )
        assertEquals("v1.2.0", info?.version)
    }

    @Test
    fun `tag 版本号按数值比较而不是字符串`() {
        // 字符串比 "v1.9.0" > "v1.10.0"，会把用户领回旧包
        val info = pick(
            release("v1.9.0", "2026-11-12T10:00:00+08:00"),
            release("v1.10.0", "2026-11-10T10:00:00+08:00"),
        )
        assertEquals("v1.10.0", info?.version)
    }

    @Test
    fun `不带 v 与大写 V 的合规 tag 同样参与比较`() {
        assertEquals("1.2.3", UpdateChecker.strictTagVersion("1.2.3"))
        assertEquals("1.2.3", UpdateChecker.strictTagVersion("v1.2.3"))
        assertEquals("1.2.3", UpdateChecker.strictTagVersion("V1.2.3"))
        assertEquals("1.2.3", UpdateChecker.strictTagVersion(" v1.2.3 "))
        // 非三段式一律不参赛
        assertNull(UpdateChecker.strictTagVersion("1.0-20261107"))
        assertNull(UpdateChecker.strictTagVersion("luo-lit-v0.6-20261106"))
        assertNull(UpdateChecker.strictTagVersion("v1.2"))
        assertNull(UpdateChecker.strictTagVersion("v1.1-beta"))

        val info = pick(
            release("1.2.3", "2026-11-10T10:00:00+08:00"),
            release("v1.2.2", "2026-11-12T10:00:00+08:00"),
        )
        assertEquals("1.2.3", info?.version)
    }

    @Test
    fun `历史遗留的非三段式 tag 不参与最大版本竞争`() {
        // 1.2-20261110 是废弃写法（版本+日期），它比 v1.1.0 的号大，
        // 但不能拿它当「最新版」：版本高低只认三段式
        val info = pick(
            release("v1.1.0", "2026-11-12T00:42:13+08:00"),
            release("1.2-20261110", "2026-11-10T10:00:00+08:00"),
        )
        assertEquals("v1.1.0", info?.version)
    }

    @Test
    fun `一个合规 tag 都没有时退回按时间兜底`() {
        val info = pick(
            release("0.8-20261106", "2026-11-06T18:44:34+08:00"),
            release("1.0-20261107", "2026-11-07T16:00:27+08:00"),
        )
        assertEquals("1.0-20261107", info?.version)
    }

    @Test
    fun `预发布的高版本不会顶掉正式版`() {
        // 线上真实情况：v1.2.0 是 preview（prerelease=true），正式用户仍应看到 v1.1.0
        val info = pick(
            release("v1.1.0", "2026-11-12T00:42:13+08:00", apk = "app-release.apk"),
            release("v1.2.0", "2026-11-13T17:00:13+08:00", prerelease = true, apk = "app-debug.apk"),
        )
        assertEquals("v1.1.0", info?.version)
        assertEquals("https://gitee.com/x/releases/download/v1.1.0/app-release.apk", info?.apkUrl)
    }

    @Test
    fun `同版本重复发布时取带 APK 且时间更新的那条`() {
        val info = pick(
            release("v1.1.0", "2026-11-12T00:42:13+08:00"),
            release("v1.1.0", "2026-11-12T08:00:00+08:00", apk = "app-release.apk"),
        )
        assertEquals("v1.1.0", info?.version)
        assertEquals("https://gitee.com/x/releases/download/v1.1.0/app-release.apk", info?.apkUrl)
    }

    @Test
    fun `最新 tag 的下载链接指向它自己的 APK`() {
        val info = pick(
            release("v1.1.0", "2026-11-12T10:00:00+08:00", apk = "old.apk"),
            release("v1.3.0", "2026-11-01T10:00:00+08:00", apk = "new.apk"),
        )
        assertEquals("v1.3.0", info?.version)
        assertEquals("https://gitee.com/x/releases/download/v1.3.0/new.apk", info?.apkUrl)
    }

    // -- 双源合并：Gitee 优先，GitHub 核对与回退 -------------------------- //

    private fun updateInfo(
        version: String,
        apkUrl: String?,
        pageUrl: String,
        notes: String = "更新说明",
        publishedAt: String = "2026-12-20T00:00:00Z",
    ) = UpdateInfo(
        version = version,
        name = version,
        notes = notes,
        apkUrl = apkUrl,
        pageUrl = pageUrl,
        publishedAt = publishedAt,
    )

    @Test
    fun `双源同版本时优先 Gitee 并附加 GitHub 备用直链`() = runBlocking {
        val gitee = updateInfo(
            version = "v2.5.7",
            apkUrl = "https://gitee.com/ashsuperhell/lit_-periscope/releases/download/v2.5.7/app-release.apk",
            pageUrl = UpdateChecker.GITEE_RELEASES_PAGE,
            notes = "",
        )
        val github = updateInfo(
            version = "v2.5.7",
            apkUrl = "https://github.com/AshSuperHell/LitPeriscope/releases/download/v2.5.7/app-release.apk",
            pageUrl = UpdateChecker.RELEASES_PAGE,
            notes = "GitHub 说明",
        )

        val merged = UpdateChecker.resolveLatest(
            fetchGitee = { gitee },
            fetchGithub = { github },
        )

        assertEquals("v2.5.7", merged?.version)
        assertEquals(gitee.apkUrl, merged?.apkUrl)
        assertEquals(UpdateChecker.GITEE_RELEASES_PAGE, merged?.pageUrl)
        assertEquals("GitHub 说明", merged?.notes)
        assertEquals(listOf(gitee.apkUrl!!, github.apkUrl!!), merged?.downloadUrls)
    }

    @Test
    fun `Gitee 版本落后于 GitHub 时返回 GitHub 新版且不挂旧包`() = runBlocking {
        val gitee = updateInfo(
            version = "v2.2.3",
            apkUrl = "https://gitee.com/ashsuperhell/lit_-periscope/releases/download/v2.2.3/app-release.apk",
            pageUrl = UpdateChecker.GITEE_RELEASES_PAGE,
        )
        val github = updateInfo(
            version = "v2.5.7",
            apkUrl = "https://github.com/AshSuperHell/LitPeriscope/releases/download/v2.5.7/app-release.apk",
            pageUrl = UpdateChecker.RELEASES_PAGE,
        )

        val merged = UpdateChecker.resolveLatest(
            fetchGitee = { gitee },
            fetchGithub = { github },
        )

        assertEquals("v2.5.7", merged?.version)
        assertEquals(listOf(github.apkUrl!!), merged?.downloadUrls)
        assertEquals(UpdateChecker.RELEASES_PAGE, merged?.pageUrl)
    }

    @Test
    fun `Gitee 成功后 GitHub 超时会取消核对并直接返回 Gitee`() = runBlocking {
        val gitee = updateInfo(
            version = "v2.5.7",
            apkUrl = "https://gitee.com/x/v2.5.7.apk",
            pageUrl = UpdateChecker.GITEE_RELEASES_PAGE,
        )
        var githubCancelled = false

        val merged = UpdateChecker.resolveLatest(
            fetchGitee = { gitee },
            fetchGithub = {
                try {
                    delay(5_000)
                    updateInfo("v2.5.8", "https://github.com/x/v2.5.8.apk", UpdateChecker.RELEASES_PAGE)
                } catch (e: CancellationException) {
                    githubCancelled = true
                    throw e
                }
            },
            secondaryGraceMs = 80L,
        )

        assertEquals("v2.5.7", merged?.version)
        assertEquals(gitee.apkUrl, merged?.apkUrl)
        assertTrue("超时后应取消 GitHub 协程", githubCancelled)
    }

    @Test
    fun `Gitee 失败时自动回退 GitHub`() = runBlocking {
        val github = updateInfo(
            version = "v2.5.7",
            apkUrl = "https://github.com/x/v2.5.7.apk",
            pageUrl = UpdateChecker.RELEASES_PAGE,
        )

        val merged = UpdateChecker.resolveLatest(
            fetchGitee = { throw IllegalStateException("Gitee 暂时限制访问") },
            fetchGithub = { github },
        )

        assertEquals(github, merged)
    }

    @Test
    fun `GitHub 失败时保留 Gitee 结果`() = runBlocking {
        val gitee = updateInfo(
            version = "v2.5.7",
            apkUrl = "https://gitee.com/x/v2.5.7.apk",
            pageUrl = UpdateChecker.GITEE_RELEASES_PAGE,
        )

        val merged = UpdateChecker.resolveLatest(
            fetchGitee = { gitee },
            fetchGithub = { throw IllegalStateException("GitHub 超时") },
        )

        assertEquals(gitee, merged)
    }

    @Test(expected = IllegalStateException::class)
    fun `双源都失败时抛出异常`() {
        runBlocking {
            UpdateChecker.resolveLatest(
                fetchGitee = { throw IllegalStateException("Gitee 失败") },
                fetchGithub = { throw IllegalStateException("GitHub 失败") },
            )
        }
    }

    // -- 镜像候选与轻量重定向探测 ------------------------------------------- //

    @Test
    fun `github 下载链接镜像优先并由直连兜底`() {
        val raw = "https://github.com/AshSuperHell/LitPeriscope/releases/download/v2.5.6/app-release.apk"
        val candidates = UpdateChecker.downloadCandidates(raw)
        assertTrue(candidates.size >= 2)
        assertEquals(raw, candidates.last())
        assertTrue(candidates.dropLast(1).all { it.startsWith("https://") && it.endsWith(raw) })
    }

    @Test
    fun `下载候选展开顺序为 Gitee 直链然后镜像最后 GitHub 直连`() {
        val gitee = "https://gitee.com/ashsuperhell/lit_-periscope/releases/download/v2.5.8/app-release.apk"
        val github = "https://github.com/AshSuperHell/LitPeriscope/releases/download/v2.5.8/app-release.apk"
        val expanded = UpdateChecker.expandDownloadCandidates(listOf(gitee, github))
        assertEquals(gitee, expanded.first())
        assertEquals(github, expanded.last())
        assertTrue(expanded.size >= 3)
        assertTrue(expanded.subList(1, expanded.lastIndex).all { it.endsWith(github) && it != github })
    }

    @Test
    fun `非 github 下载链接不拼接镜像前缀`() {
        val raw = "https://gitee.com/x/releases/download/v1.0.0/app-release.apk"
        assertEquals(listOf(raw), UpdateChecker.downloadCandidates(raw))
    }

    @Test
    fun `更新检查 API 与 atom 候选均为镜像优先并由直连兜底`() {
        val apiList = UpdateChecker.apiCandidates()
        assertTrue(apiList.size >= 2)
        assertTrue(apiList.last().startsWith("https://api.github.com/"))
        assertTrue(apiList.dropLast(1).all { it.startsWith("https://") && it.endsWith(apiList.last()) })
        assertTrue(apiList.none { it.contains("gh.ddlc.top") })

        val atomList = UpdateChecker.atomCandidates()
        assertTrue(atomList.size >= 2)
        assertTrue(atomList.last().startsWith("https://github.com/"))
        assertTrue(atomList.dropLast(1).all { it.startsWith("https://") && it.endsWith(atomList.last()) })
        assertTrue(atomList.none { it.contains("gh.ddlc.top") })
    }

    @Test
    fun `从 releases atom 提取最大合规三段式 tag 且拒绝非 xml 错误页`() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry><link rel="alternate" href="https://github.com/AshSuperHell/LitPeriscope/releases/tag/v2.5.6"/></entry>
              <entry><link rel="alternate" href="https://github.com/AshSuperHell/LitPeriscope/releases/tag/1.2-20261110"/></entry>
              <entry><link rel="alternate" href="https://github.com/AshSuperHell/LitPeriscope/releases/tag/v2.5.10"/></entry>
              <entry><link rel="alternate" href="https://github.com/AshSuperHell/LitPeriscope/releases/tag/v2.5.7?ref=atom"/></entry>
            </feed>
        """.trimIndent()
        assertEquals("v2.5.10", UpdateChecker.extractLatestTagFromAtom(xml))
        assertNull(UpdateChecker.extractLatestTagFromAtom("<html><body>mirror down</body></html>"))
    }

    @Test
    fun `从 releases latest 跳转头提取 tag`() {
        assertEquals(
            "v2.5.6",
            UpdateChecker.extractTagFromLocation("https://github.com/AshSuperHell/LitPeriscope/releases/tag/v2.5.6"),
        )
        assertEquals(
            "v2.5.6",
            UpdateChecker.extractTagFromLocation("https://github.com/AshSuperHell/LitPeriscope/releases/tag/v2.5.6?ref=latest"),
        )
        assertNull(UpdateChecker.extractTagFromLocation("https://github.com/AshSuperHell/LitPeriscope/releases"))
    }

    @Test
    fun `fallbackInfoForTag 构造可用的下载与跳转地址`() {
        val info = UpdateChecker.fallbackInfoForTag("v2.5.6")
        assertEquals("v2.5.6", info.version)
        assertEquals(
            "https://github.com/AshSuperHell/LitPeriscope/releases/download/v2.5.6/app-release.apk",
            info.apkUrl,
        )
        assertTrue(info.pageUrl.endsWith("/releases/tag/v2.5.6"))
    }
}
