package com.openlit.litkoi.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.openlit.litkoi.core.data.auth.CampusService
import com.openlit.litkoi.core.data.auth.CampusSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CampusSessionSaverTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val store by lazy { Store(context) }

    @Before
    fun reset() {
        context.getSharedPreferences("litkb", Context.MODE_PRIVATE).edit().clear().commit()
        store.clearAll()
    }

    @Test
    fun `手动登录一次性写入教务 校园卡 电费 查寝与签到会话`() {
        val session = CampusSession(
            linkedMapOf(
                CampusService.EDU to "JSESSIONID=edu",
                CampusService.CARD to "JSESSIONID=card",
                CampusService.POWER to "JSESSIONID=power",
                CampusService.CHECKIN to "JSESSIONID=xsfw; _WEU=weu",
            ),
        )
        store.applyCampusSession(session, manual = true)

        assertEquals("JSESSIONID=edu", store.session.cookie)
        assertTrue(store.session.eduEverLoggedIn)
        assertFalse(store.session.sessionExpired)
        assertEquals("JSESSIONID=card", store.session.cardCookie)
        assertTrue(store.session.cardEverBound)
        assertEquals("JSESSIONID=power", store.session.zhydCookie)
        assertEquals("JSESSIONID=xsfw; _WEU=weu", store.session.xsfwCookie)
        assertEquals("JSESSIONID=xsfw; _WEU=weu", store.session.attendanceCookie)
    }

    @Test
    fun `后台登录不会把主动退出的教务会话写回来`() {
        store.session.startEduSession("JSESSIONID=old")
        store.session.clearCookie()

        store.applyCampusSession(
            CampusSession(
                linkedMapOf(
                    CampusService.EDU to "JSESSIONID=edu-new",
                    CampusService.CARD to "JSESSIONID=card",
                ),
            ),
            manual = false,
        )

        assertTrue(store.session.cookie.isBlank())
        assertFalse(store.session.eduExpected)
        assertEquals("JSESSIONID=card", store.session.cardCookie)
    }
}
