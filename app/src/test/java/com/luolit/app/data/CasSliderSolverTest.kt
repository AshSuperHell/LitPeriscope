package com.luolit.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 统一身份滑块缺口匹配算法与自动重登熔断/冷却策略测试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CasSliderSolverTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val store by lazy { Store(context) }
    private val secretPrefs by lazy { context.getSharedPreferences("litkb-secret", Context.MODE_PRIVATE) }

    @Before
    fun reset() {
        context.getSharedPreferences("litkb", Context.MODE_PRIVATE).edit().clear().commit()
        secretPrefs.edit().clear().commit()
        store.clearAll()
    }

    @Test
    fun `能够在存在干扰暗孔的纹理背景中精确定位真实滑块缺口`() {
        val bgW = 600
        val bgH = 360
        val tplW = 110
        val tplH = 360
        val trueDx = 274
        val decoyDx = 110

        val bgPixels = IntArray(bgW * bgH)
        for (y in 0 until bgH) {
            for (x in 0 until bgW) {
                val r = ((x * 7 + y * 13 + (x xor y)) and 0xFF)
                val g = ((x * 11 + y * 5 + (x * y)) and 0xFF)
                val b = ((x * 3 + y * 17) and 0xFF)
                bgPixels[y * bgW + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        // 拼图主体放在 template[12..96, 80..164]，周围留 3px 半透明阴影
        val tplPixels = IntArray(tplW * tplH)
        val inShape = { tx: Int, ty: Int ->
            (tx in 12..96 && ty in 80..164) ||
                ((tx - 96) * (tx - 96) + (ty - 122) * (ty - 122) <= 12 * 12)
        }
        for (ty in 0 until tplH) {
            for (tx in 0 until tplW) {
                if (inShape(tx, ty)) {
                    tplPixels[ty * tplW + tx] = bgPixels[ty * bgW + (trueDx + tx)]
                } else if (
                    inShape(tx - 1, ty) || inShape(tx + 1, ty) ||
                    inShape(tx, ty - 1) || inShape(tx, ty + 1)
                ) {
                    // 半透明羽化边缘（alpha=120），应被 >=240 掩膜过滤
                    tplPixels[ty * tplW + tx] = (120 shl 24) or 0x202020
                }
            }
        }

        // 在 bg 的真实位置挖暗孔，并在干扰位置挖一个相同形状但纹理不同的暗孔
        fun darkenHole(dx: Int) {
            for (ty in 0 until tplH) {
                for (tx in 0 until tplW) {
                    if (!inShape(tx, ty)) continue
                    val idx = ty * bgW + dx + tx
                    val p = bgPixels[idx]
                    val r = (((p ushr 16) and 0xFF) * 0.45).toInt()
                    val g = (((p ushr 8) and 0xFF) * 0.45).toInt()
                    val b = ((p and 0xFF) * 0.45).toInt()
                    bgPixels[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }
        darkenHole(trueDx)
        darkenHole(decoyDx)

        val result = CasSliderSolver.solveOffsetPx(
            bgPixels = bgPixels,
            bgW = bgW,
            bgH = bgH,
            tplPixels = tplPixels,
            tplW = tplW,
            tplH = tplH,
            displayBgWidth = 300,
        )
        assertNotNull(result)
        assertTrue("expected dx near $trueDx but got ${result!!.naturalDx}", abs(result.naturalDx - trueDx) <= 1)
        assertTrue("expected moveX near 137 but got ${result.moveX}", abs(result.moveX - 137) <= 1)
    }

    @Test
    fun `有凭证就能自动重登，不需要开关`() {
        // 判据只有「本机有没有凭证」。曾经这里还有一个 ssoAutoLoginOn 开关、默认关，
        // 结果是用户存了密码却一次都不跑 —— 那个洞只有隔天重登时才看得见。
        assertFalse("没凭证时不能试", CasAutoAuth.canAttempt(store))

        secretPrefs.edit().putString("credentials.sso", "encrypted-blob").commit()
        assertTrue(
            "存了凭证就该能自动重登，不需要任何开关",
            CasAutoAuth.canAttempt(store, now = 1_000_000L),
        )

        // 即使旧版本曾误触关掉过偏好开关，前端开关移除后仍应按凭证是否存在生效
        context.getSharedPreferences("litkb", Context.MODE_PRIVATE).edit()
            .putString("ssoAutoLoginOn", "off").commit()
        assertTrue(
            "旧的开关偏好不应再拦截有凭证的自动重登",
            CasAutoAuth.canAttempt(store, now = 1_000_000L),
        )
    }

    @Test
    fun `遇动态码或密码错误会立刻熔断，重新绑定或清除凭证后恢复`() {
        secretPrefs.edit().putString("credentials.sso", "encrypted-blob").commit()
        assertTrue(CasAutoAuth.canAttempt(store, now = 1_000_000L))

        // 触发企业微信动态验证码后立刻停止自动尝试
        store.preference.ssoAutoBlockedReason = CasAutoAuth.BLOCKED_DYNAMIC_CODE
        assertFalse(CasAutoAuth.canAttempt(store, now = 1_000_000L))

        // 解绑 / 清除卡片态会清掉熔断标记与当日失败计数
        store.preference.ssoAutoLoginCount = CasAutoAuth.MAX_FAILED_LOGINS_PER_DAY
        store.preference.ssoAutoLastOkAt = 1_000_000L
        store.clearCard()
        assertEquals("", store.preference.ssoAutoBlockedReason)
        assertEquals(0, store.preference.ssoAutoLoginCount)
        assertEquals(0L, store.preference.ssoAutoLastOkAt)
        assertTrue(CasAutoAuth.canAttempt(store, now = 1_000_000L))

        // 人工恢复（手动重登/重存密码/立即重试）会清掉熔断、冷却与日上限
        store.preference.ssoAutoBlockedReason = CasAutoAuth.BLOCKED_BAD_CREDENTIALS
        store.preference.ssoAutoLastFailAt = 1_000_000L
        store.preference.ssoAutoLoginCount = CasAutoAuth.MAX_FAILED_LOGINS_PER_DAY
        CasAutoAuth.clearAutoBlockState(store)
        assertEquals("", store.preference.ssoAutoBlockedReason)
        assertEquals(0L, store.preference.ssoAutoLastFailAt)
        assertEquals(0, store.preference.ssoAutoLoginCount)
        assertTrue(CasAutoAuth.canAttempt(store, now = 1_000_000L + 1_000L))

        // 普通滑块/网络失败进入 5 分钟冷却期
        store.preference.ssoAutoLastFailAt = 1_000_000L
        assertFalse(CasAutoAuth.canAttempt(store, now = 1_000_000L + 60_000L))
        assertTrue(CasAutoAuth.canAttempt(store, now = 1_000_000L + 6 * 60_000L))

        // 前台主动刷新（bypassCooldown = true）只受 12 秒防抖约束，不被 5 分钟后台冷却拦死
        assertFalse(CasAutoAuth.canAttempt(store, now = 1_000_000L + 3_000L, bypassCooldown = true))
        assertTrue(CasAutoAuth.canAttempt(store, now = 1_000_000L + 60_000L, bypassCooldown = true))
        // 即使 bypassCooldown = true，风控熔断也绝不放行
        store.preference.ssoAutoBlockedReason = CasAutoAuth.BLOCKED_DYNAMIC_CODE
        assertFalse(CasAutoAuth.canAttempt(store, now = 1_000_000L + 60_000L, bypassCooldown = true))
        store.preference.ssoAutoBlockedReason = ""

        // 同一次刷新并发唤醒在 12 秒防抖窗口内不重复撞 CAS
        assertTrue(CasAutoAuth.shouldSkipBurst(now = 1_000_000L + 3_000L, lastFailAt = 1_000_000L))
        assertFalse(CasAutoAuth.shouldSkipBurst(now = 1_000_000L + 15_000L, lastFailAt = 1_000_000L))
    }

    @Test
    fun `全透明或纯色空白背景画布会被直接拦截，不会误判成 dx=0`() {
        val bgW = 300
        val bgH = 150
        val tplW = 110
        val tplH = 360

        val blankBg = IntArray(bgW * bgH) { 0x00000000 }
        val tplPixels = IntArray(tplW * tplH)
        for (y in 20..90) {
            for (x in 15..85) {
                tplPixels[y * tplW + x] = (0xFF shl 24) or ((x * 3) shl 16) or ((y * 2) shl 8) or 0x80
            }
        }

        val diag = CasSliderSolver.solveDiagnosticOffsetPx(
            bgPixels = blankBg,
            bgW = bgW,
            bgH = bgH,
            tplPixels = tplPixels,
            tplW = tplW,
            tplH = tplH,
            displayBgWidth = 300,
        )
        assertEquals("bg-blank(300x150)", diag.detail)
        assertEquals(null, diag.result)
    }
}
