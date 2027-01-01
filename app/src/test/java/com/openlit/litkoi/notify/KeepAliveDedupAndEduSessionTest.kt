package com.openlit.litkoi.notify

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

}
