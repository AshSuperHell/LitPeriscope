package com.luolit.app.model

import com.luolit.app.core.data.sync.ImportPlan
import com.luolit.app.core.data.sync.SyncBundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 三选弹层的正文。
 *
 * 这段文案是用户点按钮前唯一的信息来源：说少了（不写会覆盖什么）等于骗人，
 * 说错了（云端更旧却说更新）会让人拿旧数据盖掉新数据。所以逐条断言。
 */
class DavUiStateTest {

    private fun plan(
        remoteDataAt: Long = 0L,
        localDataAt: Long = 0L,
        overwritesData: Boolean = false,
        overwritesPrefs: Boolean = false,
    ) = ImportPlan(
        bundle = SyncBundle(dataAt = remoteDataAt),
        remoteDataAt = remoteDataAt,
        localDataAt = localDataAt,
        overwritesData = overwritesData,
        overwritesPrefs = overwritesPrefs,
    )

    @Test
    fun `没有待选择的事时不弹`() {
        assertNull(DavUiState().pendingMessage)
    }

    @Test
    fun `两样都覆盖时说全四类数据`() {
        val text = DavUiState(
            pending = SyncChoice(
                plan(
                    remoteDataAt = 2_000L,
                    localDataAt = 1_000L,
                    overwritesData = true,
                    overwritesPrefs = true,
                ),
                SyncChoice.Reason.Download,
            ),
        ).pendingMessage!!

        assertTrue("要写清比本机新：$text", text.contains("比本机新"))
        assertTrue("课表要提到：$text", text.contains("课表"))
        assertTrue("手动考试要提到：$text", text.contains("手动考试"))
        assertTrue("校园卡余额要提到：$text", text.contains("校园卡余额"))
        assertTrue("设置也要提到：$text", text.contains("外观与提醒设置"))
    }

    @Test
    fun `只覆盖数据时不提设置`() {
        val text = DavUiState(
            pending = SyncChoice(plan(overwritesData = true), SyncChoice.Reason.Download),
        ).pendingMessage!!

        assertTrue(text.contains("课表"))
        assertTrue("没动设置就别吓人：$text", !text.contains("设置"))
    }

    @Test
    fun `只覆盖设置时不提课表`() {
        val text = DavUiState(
            pending = SyncChoice(plan(overwritesPrefs = true), SyncChoice.Reason.Download),
        ).pendingMessage!!

        assertTrue(text.contains("外观与提醒设置"))
        assertTrue("没动数据就别吓人：$text", !text.contains("课表"))
    }

    @Test
    fun `本机空着时说直接写入而不是覆盖`() {
        val text = DavUiState(
            pending = SyncChoice(plan(), SyncChoice.Reason.Download),
        ).pendingMessage!!

        assertTrue("这时候谈不上覆盖：$text", text.contains("直接写入"))
        assertTrue("不该说会覆盖：$text", !text.contains("会覆盖"))
    }

    @Test
    fun `云端更旧时要说出来`() {
        val text = DavUiState(
            pending = SyncChoice(
                plan(remoteDataAt = 1_000L, localDataAt = 2_000L, overwritesData = true),
                SyncChoice.Reason.Download,
            ),
        ).pendingMessage!!

        assertTrue("拿旧数据盖新数据，必须先说：$text", text.contains("比本机旧"))
    }

    @Test
    fun `三种来由的标题各自说清为什么现在问`() {
        assertEquals(
            "从网盘取回？",
            SyncChoice(plan(), SyncChoice.Reason.Download).title,
        )
        assertEquals(
            "云端那份变了",
            SyncChoice(plan(), SyncChoice.Reason.Conflict).title,
        )
        assertEquals(
            "云端已有同步数据",
            SyncChoice(plan(), SyncChoice.Reason.FirstSetup).title,
        )
    }

    @Test
    fun `上传被拦时正文要说清「和上次不一样」`() {
        val text = SyncChoice(plan(), SyncChoice.Reason.Conflict).message
        assertTrue("冲突这一路要让用户知道云端变过：$text", text.contains("和上次同步时不一样"))
    }
}
