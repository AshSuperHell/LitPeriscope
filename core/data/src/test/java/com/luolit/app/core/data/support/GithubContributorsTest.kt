package com.luolit.app.core.data.support

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubContributorsTest {

    @Test
    fun `解析 login 头像与提交数`() {
        val json = """
            [
              {"login":"AshSuperHell","avatar_url":"https://avatars.githubusercontent.com/u/1?v=4","contributions":75},
              {"login":"sakura-zsh","avatar_url":"https://avatars.githubusercontent.com/u/2?v=4","contributions":7}
            ]
        """.trimIndent()

        val list = GithubContributors.parse(json)

        assertEquals(2, list.size)
        assertEquals("AshSuperHell", list[0].login)
        assertEquals(75, list[0].contributions)
        assertEquals("https://avatars.githubusercontent.com/u/1?v=4", list[0].avatarUrl)
    }

    @Test
    fun `缺字段或坏 JSON 不会崩`() {
        assertTrue(GithubContributors.parse("not json").isEmpty())
        assertTrue(
            GithubContributors.parse("""[{"login":""},{"avatar_url":"x"}]""").isEmpty(),
        )
    }
}
