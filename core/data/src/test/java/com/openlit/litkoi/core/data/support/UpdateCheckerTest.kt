package com.openlit.litkoi.core.data.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.openlit.litkoi.core.data.support.UpdateChecker
import com.openlit.litkoi.core.data.support.UpdateInfo
import com.openlit.litkoi.core.data.support.compareVersions
import com.openlit.litkoi.core.data.support.isPrereleaseVersion
import com.openlit.litkoi.core.data.support.versionCodeOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

class UpdateCheckerTest {


    @Test
    fun `v0_6 比 v0_5 新`() {
        assertTrue(compareVersions("0.6-20261106", "0.5-20261106") > 0)
    }

    @Test
    fun `带 v 前缀与不带的版本能正确比较`() {
        assertEquals(0, compareVersions("v0.6-20261106", "0.6-20261106"))
        assertTrue(compareVersions("v0.6-20261106", "0.5-20261106") > 0)
        assertTrue(compareVersions("v0.7-20261106", "v0.6-20261106") > 0)
    }

    @Test
    fun `旧版本不会误判为新版本`() {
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
        assertTrue(compareVersions("1.10.0", "1.9.0") > 0)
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


    @Test
    fun `三段式按 大-次-修订 逐段比较`() {
        assertTrue("修订号变大要能识别", compareVersions("1.1.2", "1.1.1") > 0)
        assertTrue("次版本优先于修订号", compareVersions("1.2.0", "1.1.9") > 0)
        assertTrue("大版本优先于次版本", compareVersions("2.0.0", "1.9.9") > 0)
        assertEquals(0, compareVersions("1.1.1", "1.1.1"))
    }

    @Test
    fun `tag 带 v 与包内不带 v 视为同一版本`() {
        assertEquals(0, compareVersions("v1.1.1", "1.1.1"))
        assertTrue(compareVersions("v1.1.2", "1.1.1") > 0)
    }

    @Test
    fun `老用户带着日期版本升级上来要能判定新版更新`() {
        assertTrue(compareVersions("1.1.1", "1.0-20261107") > 0)
        assertTrue(compareVersions("v1.1.1", "1.2-20261110") < 0)
    }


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
        val info = pick(
            release("0.1-20261105", "2026-11-06T00:03:32+08:00", prerelease = true),
            release("0.8-20261106", "2026-11-06T18:44:34+08:00"),
            release("1.0-20261107", "2026-11-07T16:00:27+08:00"),
        )
        assertEquals("1.0-20261107", info?.version)
    }

    @Test
    fun `预发布不会推荐给正式用户`() {
        //1 的 created_at 若意外比正式版还新，也不能推给用户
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
        //这条断言就是 checkVersionTag 存在的理由：发布时 tag 必须等于 versionName。
        assertTrue(compareVersions("1.0-20261107", "1.0-20261106") > 0)
    }

    @Test
    fun `本地 1_1 面对线上最新 1_0 不提示更新`() {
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


    @Test
    fun `按 tag 版本号最大选最新 与发行时间和数组顺序无关`() {
        val info = pick(
            release("v1.0.0", "2026-11-01T10:00:00+08:00"),
            release("v1.2.0", "2026-11-08T10:00:00+08:00"),
            release("v1.1.1", "2026-11-12T10:00:00+08:00"),
        )
        assertEquals("v1.2.0", info?.version)
    }

    @Test
    fun `tag 版本号按数值比较而不是字符串`() {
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
        apkSha256 = "a".repeat(64),
    )

    @Test
    fun `同版本保留 GitHub 的发布信息并附加镜像下载地址`() = runBlocking {
        val gitee = updateInfo(
            version = "v2.5.7",
            apkUrl = "https://gitee.com/open-lit/lit-koi/releases/download/v2.5.7/app-release.apk",
            pageUrl = UpdateChecker.GITEE_RELEASES_PAGE,
            notes = "",
        )
        val github = updateInfo(
            version = "v2.5.7",
            apkUrl = "https://github.com/open-lit/lit-koi/releases/download/v2.5.7/app-release.apk",
            pageUrl = UpdateChecker.RELEASES_PAGE,
            notes = "GitHub 说明",
        )

        val merged = UpdateChecker.resolveLatest(
            fetchGitee = { gitee },
            fetchGithub = { github },
        )

        assertEquals("v2.5.7", merged?.version)
        assertEquals(github.apkUrl, merged?.apkUrl)
        assertEquals(UpdateChecker.RELEASES_PAGE, merged?.pageUrl)
        assertEquals("GitHub 说明", merged?.notes)
        assertEquals(listOf(github.apkUrl!!, gitee.apkUrl!!), merged?.downloadUrls)
    }

    @Test
    fun `Gitee 版本落后于 GitHub 时返回 GitHub 新版且不挂旧包`() = runBlocking {
        val gitee = updateInfo(
            version = "v2.2.3",
            apkUrl = "https://gitee.com/open-lit/lit-koi/releases/download/v2.2.3/app-release.apk",
            pageUrl = UpdateChecker.GITEE_RELEASES_PAGE,
        )
        val github = updateInfo(
            version = "v2.5.7",
            apkUrl = "https://github.com/open-lit/lit-koi/releases/download/v2.5.7/app-release.apk",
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
    fun `GitHub 成功后 Gitee 超时会取消镜像查询`() = runBlocking {
        val github = updateInfo(
            version = "v2.5.7",
            apkUrl = "https://github.com/x/v2.5.7.apk",
            pageUrl = UpdateChecker.RELEASES_PAGE,
        )
        var mirrorCancelled = false

        val merged = UpdateChecker.resolveLatest(
            fetchGithub = { github },
            fetchGitee = {
                try {
                    delay(5_000)
                    updateInfo("v2.5.8", "https://gitee.com/x/v2.5.8.apk", UpdateChecker.GITEE_RELEASES_PAGE)
                } catch (e: CancellationException) {
                    mirrorCancelled = true
                    throw e
                }
            },
            secondaryGraceMs = 80L,
        )

        assertEquals("v2.5.7", merged?.version)
        assertEquals(github.apkUrl, merged?.apkUrl)
        assertTrue("超时后应取消镜像协程", mirrorCancelled)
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

    @Test(expected = IllegalStateException::class)
    fun `GitHub 失败时不能采信镜像`() { runBlocking {
        val gitee = updateInfo(
            version = "v2.5.7",
            apkUrl = "https://gitee.com/x/v2.5.7.apk",
            pageUrl = UpdateChecker.GITEE_RELEASES_PAGE,
        )

        UpdateChecker.resolveLatest(
            fetchGitee = { gitee },
            fetchGithub = { throw IllegalStateException("GitHub 超时") },
        )

    } }

    @Test(expected = IllegalStateException::class)
    fun `双源都失败时抛出异常`() {
        runBlocking {
            UpdateChecker.resolveLatest(
                fetchGitee = { throw IllegalStateException("Gitee 失败") },
                fetchGithub = { throw IllegalStateException("GitHub 失败") },
            )
        }
    }


    @Test
    fun `github 下载链接由官方直连优先`() {
        val raw = "https://github.com/open-lit/lit-koi/releases/download/v2.5.6/app-release.apk"
        val candidates = UpdateChecker.downloadCandidates(raw)
        assertTrue(candidates.size >= 2)
        assertEquals(raw, candidates.first())
        assertTrue(candidates.drop(1).all { it.startsWith("https://") && it.endsWith(raw) })
    }

    @Test
    fun `下载候选保留 GitHub 直链优先并包含镜像`() {
        val gitee = "https://gitee.com/open-lit/lit-koi/releases/download/v2.5.8/app-release.apk"
        val github = "https://github.com/open-lit/lit-koi/releases/download/v2.5.8/app-release.apk"
        val expanded = UpdateChecker.expandDownloadCandidates(listOf(github, gitee))
        assertEquals(github, expanded.first())
        assertEquals(gitee, expanded.last())
        assertTrue(expanded.size >= 3)
        assertTrue(expanded.subList(1, expanded.lastIndex).all { it.endsWith(github) && it != github })
    }

    @Test
    fun `非 github 下载链接不拼接镜像前缀`() {
        val raw = "https://gitee.com/x/releases/download/v1.0.0/app-release.apk"
        assertEquals(listOf(raw), UpdateChecker.downloadCandidates(raw))
    }

    @Test
    fun `从 releases latest 跳转头提取 tag`() {
        assertEquals(
            "v2.5.6",
            UpdateChecker.extractTagFromLocation("https://github.com/open-lit/lit-koi/releases/tag/v2.5.6"),
        )
        assertEquals(
            "v2.5.6",
            UpdateChecker.extractTagFromLocation("https://github.com/open-lit/lit-koi/releases/tag/v2.5.6?ref=latest"),
        )
        assertNull(UpdateChecker.extractTagFromLocation("https://github.com/open-lit/lit-koi/releases"))
    }

    @Test
    fun `只有 tag 而无摘要时仅提供官方发布页`() {
        val info = UpdateChecker.fallbackInfoForTag("v2.5.6")
        assertEquals("v2.5.6", info.version)
        assertNull(info.apkUrl)
        assertTrue(info.pageUrl.endsWith("/releases/tag/v2.5.6"))
    }

    @Test
    fun `beta 与 rc 版本按 SemVer 排序`() {
        assertTrue(compareVersions("2.7.0-beta.1", "2.6.2") > 0)
        assertTrue(compareVersions("2.7.0-beta.2", "2.7.0-beta.1") > 0)
        assertTrue(compareVersions("2.7.0-rc.1", "2.7.0-beta.9") > 0)
        assertTrue(compareVersions("2.7.0", "2.7.0-rc.9") > 0)
        assertTrue(compareVersions("2.7.0", "2.7.0-beta.1") > 0)
        assertEquals(0, compareVersions("v2.7.0-beta.1", "2.7.0-beta.1"))
    }

    @Test
    fun `beta 与 rc 的 versionCode 落在稳定版之前`() {
        assertEquals(2_069_901L, versionCodeOf("2.7.0-beta.1"))
        assertEquals(2_069_949L, versionCodeOf("2.7.0-beta.49"))
        assertEquals(2_069_951L, versionCodeOf("2.7.0-rc.1"))
        assertEquals(2_069_999L, versionCodeOf("2.7.0-rc.49"))
        assertEquals(2_070_000L, versionCodeOf("2.7.0"))
        assertEquals(2_060_300L, versionCodeOf("2.6.3"))
        assertNull(versionCodeOf("2.7.0-beta.50"))
        assertNull(versionCodeOf("2.7.0-beta"))
        assertNull(versionCodeOf("2.100.0"))
    }

    @Test
    fun `测试版渠道开关只影响预发布检查`() {
        assertTrue(isPrereleaseVersion("2.7.0-beta.1"))
        assertTrue(isPrereleaseVersion("v2.7.0-rc.1"))
        assertFalse(isPrereleaseVersion("2.7.0"))
        assertEquals("2.7.0-beta.1", UpdateChecker.strictTagVersion("v2.7.0-beta.1"))
        assertEquals("2.7.0-rc.1", UpdateChecker.strictTagVersion("V2.7.0-rc.1"))
    }

    @Test
    fun `正式渠道过滤 beta tag 测试渠道可以拿到 beta`() {
        val body = "[" + release("v2.6.2", "2026-12-01T10:00:00+08:00") + "," +
            release("v2.7.0-beta.1", "2026-12-20T10:00:00+08:00", prerelease = true) + "]"
        assertEquals("v2.6.2", UpdateChecker.parseReleases(body)?.version)
        assertEquals(
            "v2.7.0-beta.1",
            UpdateChecker.parseReleases(body, includePrerelease = true)?.version,
        )
        val unflaggedBeta = "[" + release("v2.6.2", "2026-12-01T10:00:00+08:00") + "," +
            release("v2.7.0-beta.1", "2026-12-20T10:00:00+08:00") + "]"
        assertEquals("v2.6.2", UpdateChecker.parseReleases(unflaggedBeta)?.version)
    }

    @Test
    fun `测试渠道正式版会覆盖同系列 beta`() {
        val beta = pick(
            release("v2.7.0-beta.2", "2026-12-20T10:00:00+08:00", prerelease = true),
            release("v2.7.0", "2026-12-21T10:00:00+08:00"),
        )
        assertEquals("v2.7.0", beta?.version)
        val body = "[" + release("v2.7.0-beta.2", "2026-12-20T10:00:00+08:00", prerelease = true) + "," +
            release("v2.7.0", "2026-12-21T10:00:00+08:00") + "]"
        assertEquals(
            "v2.7.0",
            UpdateChecker.parseReleases(body, includePrerelease = true)?.version,
        )
    }
}
