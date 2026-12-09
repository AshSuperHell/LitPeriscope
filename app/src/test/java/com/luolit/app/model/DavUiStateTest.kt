package com.luolit.app.model

import com.luolit.app.core.data.sync.ImportPlan
import com.luolit.app.core.data.sync.SyncBundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 三选弹层的标题与正文。
 *
 * 这段文案是用户点按钮前唯一的信息来源：说少了（不写会覆盖什么）等于骗人，
 * 说错了会让人拿不该用的那份盖掉本机数据。所以逐条断言。
 */
class DavUiStateTest {

    private fun plan(
        remotePrefAt: Long = 0L,
        localPrefAt: Long = 0L,
        overwritesData: Boolean = false,
        overwritesPrefs: Boolean = false,
    ) = ImportPlan(
        bundle = SyncBundle(prefAt = remotePrefAt),
        remotePrefAt = remotePrefAt,
        localPrefAt = localPrefAt,
        overwritesData = overwritesData,
        overwritesPrefs = overwritesPrefs,
    )

    private fun choice(
        plan: ImportPlan,
        reason: SyncChoice.Reason = SyncChoice.Reason.Download,
    ) = SyncChoice(plan, reason)

    @Test
    fun `两边都动时说清考试是合并 设置才被覆盖`() {
        val text = choice(
            plan(
                remotePrefAt = 2_000L,
                localPrefAt = 1_000L,
                overwritesData = true,
                overwritesPrefs = true,
            ),
        ).message

        assertTrue("要写清比本机新：$text", text.contains("比本机新"))
        assertTrue("考试要说明会合并保留：$text", text.contains("合并保留"))
        assertTrue("设置要说明会被覆盖：$text", text.contains("外观与提醒设置"))
    }

    @Test
    fun `只有考试冲突时不提设置被覆盖`() {
        val text = choice(plan(overwritesData = true)).message

        assertTrue("要说考试不会丢：$text", text.contains("不会丢"))
        assertTrue("设置没动就别吓人：$text", !text.contains("会覆盖本机的外观"))
    }

    @Test
    fun `只有设置冲突时只提设置`() {
        val text = choice(plan(overwritesPrefs = true)).message

        assertTrue(text.contains("外观与提醒设置"))
        assertTrue("考试没动就别提：$text", !text.contains("手动考试"))
    }

    @Test
    fun `本机空着时说直接写入而不是覆盖`() {
        val text = choice(plan()).message

        assertTrue("这时候谈不上覆盖：$text", text.contains("直接写入"))
        assertTrue("不该说会覆盖：$text", !text.contains("会覆盖"))
    }

    @Test
    fun `云端设置更旧时要说出来`() {
        val text = choice(
            plan(remotePrefAt = 1_000L, localPrefAt = 2_000L, overwritesPrefs = true),
        ).message

        assertTrue("拿旧设置盖新设置，必须先说：$text", text.contains("比本机旧"))
    }

    @Test
    fun `三种来由的标题各自说清为什么现在问`() {
        assertEquals("从网盘取回？", choice(plan(), SyncChoice.Reason.Download).title)
        assertEquals("云端那份变了", choice(plan(), SyncChoice.Reason.Conflict).title)
        assertEquals("云端已有同步数据", choice(plan(), SyncChoice.Reason.FirstSetup).title)
    }

    @Test
    fun `上传被拦时正文要说清「和上次不一样」`() {
        val text = choice(plan(), SyncChoice.Reason.Conflict).message
        assertTrue("冲突这一路要让用户知道云端变过：$text", text.contains("和上次同步时不一样"))
    }

    @Test
    fun `三种来由都要说清这一下会做什么`() {
        val p = plan(overwritesData = true, overwritesPrefs = true)
        SyncChoice.Reason.entries.forEach { reason ->
            val text = choice(p, reason).message
            assertTrue("$reason 这一路漏了后果，用户只能闭眼点：$text", text.contains("合并保留"))
        }
    }
}
