package com.luolit.app.core.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncFingerprintTest {

    @Test
    fun `同一份内容哈希稳定，不同内容不同`() {
        val a = SyncFingerprint.of("""{"v":1}""")
        val b = SyncFingerprint.of("""{"v":1}""")
        val c = SyncFingerprint.of("""{"v":2}""")
        assertEquals(a, b)
        assertTrue(a != c)
        assertEquals(64, a.length)
    }

    @Test
    fun `空内容返回空哈希`() {
        assertEquals("", SyncFingerprint.of(""))
        assertEquals("", SyncFingerprint.of("   "))
    }

    @Test
    fun `只有云端被别处改过才算冲突`() {
        // 从没同步过：没有基线，不算冲突
        assertFalse(SyncFingerprint.conflicts("", "abc"))
        // 云端没有文件：不拦
        assertFalse(SyncFingerprint.conflicts("abc", ""))
        // 与上次一致：正常上传
        assertFalse(SyncFingerprint.conflicts("abc", "abc"))
        // 别处改过：暂停
        assertTrue(SyncFingerprint.conflicts("abc", "def"))
    }

    @Test
    fun `第一次同步时云端数据更新也要先问一句`() {
        // 新设备装好、本机刚拉到 1000 的数据，云端是 2000：直接上传会把云端那份冲掉
        assertTrue(SyncFingerprint.firstSyncNeedsConfirm("", remoteDataAt = 2_000L, localDataAt = 1_000L))
        // 本机更新：照常上传，不多弹一次
        assertFalse(SyncFingerprint.firstSyncNeedsConfirm("", remoteDataAt = 1_000L, localDataAt = 2_000L))
        // 本机没有任何数据：谈不上覆盖
        assertFalse(SyncFingerprint.firstSyncNeedsConfirm("", remoteDataAt = 2_000L, localDataAt = 0L))
        // 已有基线：交给 conflicts 判，不看 dataAt
        assertFalse(SyncFingerprint.firstSyncNeedsConfirm("abc", remoteDataAt = 2_000L, localDataAt = 1_000L))
    }
}
