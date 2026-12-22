package com.luolit.app.notify

import com.luolit.app.data.EduWebSession
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepAliveDedupAndEduSessionTest {

    @Test
    fun shouldSkipRecentProbe_respectsFiveMinuteWindow() {
        val now = 1_700_000_000_000L
        assertFalse(KeepAliveProbeJob.shouldSkipRecentProbe(now, 0L))
        assertTrue(KeepAliveProbeJob.shouldSkipRecentProbe(now, now))
        assertTrue(KeepAliveProbeJob.shouldSkipRecentProbe(now, now - 4 * 60_000L - 59_000L))
        assertFalse(KeepAliveProbeJob.shouldSkipRecentProbe(now, now - KeepAliveProbeJob.MIN_PROBE_GAP_MS))
        assertFalse(KeepAliveProbeJob.shouldSkipRecentProbe(now, now + 60_000L))
    }

    @Test
    fun isLoggedInEduUrl_acceptsInnerEduPageOnly() {
        assertTrue(EduWebSession.isLoggedInEduUrl("https://lljw.lit.edu.cn/new/welcome.page"))
        assertTrue(EduWebSession.isLoggedInEduUrl("https://lljw.lit.edu.cn/new/index.html"))
        assertFalse(EduWebSession.isLoggedInEduUrl("https://lljw.lit.edu.cn/"))
        assertFalse(EduWebSession.isLoggedInEduUrl("https://lljw.lit.edu.cn/new/ssoLogin"))
        assertFalse(EduWebSession.isLoggedInEduUrl("https://lljw.lit.edu.cn/new/login"))
        assertFalse(EduWebSession.isLoggedInEduUrl("https://ids.lit.edu.cn/authserver/login"))
        assertFalse(EduWebSession.isLoggedInEduUrl(null))
    }
}
