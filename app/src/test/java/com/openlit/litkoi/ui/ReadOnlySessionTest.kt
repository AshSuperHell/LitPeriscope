package com.openlit.litkoi.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.openlit.litkoi.data.AppContainer
import com.openlit.litkoi.core.model.Exam
import com.openlit.litkoi.core.model.Lesson
import com.openlit.litkoi.core.model.Snapshot
import com.openlit.litkoi.core.model.Term
import com.openlit.litkoi.core.model.TimetableData
import com.openlit.litkoi.core.model.User
import com.openlit.litkoi.core.model.Week
import com.openlit.litkoi.core.data.jw.DataService
import com.openlit.litkoi.core.data.net.ApiException
import com.openlit.litkoi.core.data.sync.TimetableSync
import com.openlit.litkoi.data.Store
import com.openlit.litkoi.data.edu.EduController
import com.openlit.litkoi.model.Phase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

//登录态失效后的兜底：能看，不能改。
//登录失效保留只读快照，写操作拦截并引导重新登录，不能直接清缓存跳登录门。
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@OptIn(ExperimentalCoroutinesApi::class)
class ReadOnlySessionTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val store by lazy { Store(context) }

    private val container by lazy { AppContainer(store) }

    @Before
    fun clearPrefs() {
        context.getSharedPreferences("litkb", Context.MODE_PRIVATE).edit().clear().commit()
        store.clearAll()
    }

    private fun expiredWithCache(): TaskViewModel {
        store.writeSnapshot(
            Snapshot(
                data = TimetableData(term = Term("202602", "2025-2026 学年第二学期")),
                user = User("李小明", "B24000001"),
            ),
        )
        store.session.clearCookie()
        store.session.sessionExpired = true
        return TaskViewModel(container)
    }

    @Test
    fun `登录态失效但有缓存时进只读而不是登录门`() {
        val vm = expiredWithCache()
        val state = container.edu.ui.value
        assertEquals(Phase.Ready, state.phase)
        assertTrue("有缓存就该只读浏览", state.readOnly)
        assertNotNull("缓存必须留着", state.snapshot)
        assertTrue("结算时间要能显示给用户", state.lastSyncAt > 0L)
    }

    @Test
    fun `从没登录过也没有缓存时仍然回登录门`() {
        val vm = TaskViewModel(container)
        assertEquals(Phase.NeedLogin, container.edu.ui.value.phase)
        assertFalse(container.edu.ui.value.readOnly)
    }

    @Test
    fun `只读态下允许本地增删手动考试并持久化`() {
        val vm = expiredWithCache()
        val exams = container.exams
        exams.save(
            Exam(
                date = "2026-11-20",
                startTime = "09:00",
                endTime = "11:00",
                course = "编译原理",
                place = "A101",
                manual = true,
            ),
        )
        assertEquals(1, exams.manual.value.size)
        assertEquals(1, store.readManualExams().size)
    }

    @Test
    fun `两个账户都失效时点刷新转为警告状态而不是直接拉登录`() {
        //转圈动画，不能点完瞬间从 ⟳ 跳到 ⚠，那样像按钮没反应。
        val vm = expiredWithCache()
        container.edu.refresh()
        //刷新只是换数据，不能顺手把用户推到登录门。
        assertTrue("点击后应该先转圈", container.edu.ui.value.refreshing)
        assertTrue(container.edu.ui.value.readOnly)
        assertTrue("刷新不该改变只读态", container.edu.ui.value.readOnly)
    }

    @Test
    fun `退出登录只清账号 保留缓存并留在只读浏览`() {
        val vm = expiredWithCache()
        vm.logoutEdu()
        vm.logoutSso()
        assertTrue("退出后仍可浏览本地数据", container.edu.ui.value.readOnly)
        assertFalse(store.session.sessionExpired)
        assertTrue(store.session.cookie.isBlank())
        assertNotNull(store.readSnapshot())
    }

    @Test
    fun `只读标记跟着缓存走 没有缓存就不算只读`() {
        store.session.sessionExpired = true
        store.clearData()
        val vm = TaskViewModel(container)
        assertEquals(Phase.NeedLogin, container.edu.ui.value.phase)
        assertFalse(container.edu.ui.value.readOnly)
    }

    @Test
    fun `WebDAV 课表在登录后首刷失败和重启时仍可阅读`() = runTest {
        val table = syncedTimetable()
        store.writeSyncedTimetable(table)
        val before = store.dataAt
        val edu = controller(this) { throw ApiException(false, "教务请求超时") }
        edu.restore()
        edu.onLoginResult("JSESSIONID=pad")

        assertEquals(Phase.Ready, edu.ui.value.phase)
        assertEquals(table.weeks, edu.ui.value.snapshot?.data?.weeks)
        advanceUntilIdle()
        assertEquals(Phase.Ready, edu.ui.value.phase)
        assertTrue(edu.ui.value.readOnly)
        assertEquals("教务请求超时", edu.ui.value.error)
        assertEquals(before, store.dataAt)
        assertEquals(table.weeks, Store(context).readSnapshot()?.data?.weeks)

        val reopened = controller(this) { throw ApiException(false, "教务请求超时") }
        reopened.restore()
        assertTrue(reopened.ui.value.readOnly)
        assertEquals(table.weeks, reopened.ui.value.snapshot?.data?.weeks)
        advanceUntilIdle()
    }

    @Test
    fun `没有快照且首刷失败时导入课表会恢复可读状态`() = runTest {
        val edu = controller(this) { throw ApiException(false, "教务请求超时") }
        edu.onLoginResult("JSESSIONID=pad")
        advanceUntilIdle()
        assertEquals(Phase.Failed, edu.ui.value.phase)

        val table = syncedTimetable()
        store.writeSyncedTimetable(table)
        edu.onDavImported()

        assertEquals(Phase.Ready, edu.ui.value.phase)
        assertTrue(edu.ui.value.readOnly)
        assertNull(edu.ui.value.error)
        assertEquals(table.weeks, edu.ui.value.snapshot?.data?.weeks)
    }

    @Test
    fun `旧教务请求未返回时新登录仍会刷新且旧请求失效不会清掉新会话`() = runTest {
        store.session.cookie = "JSESSIONID=old"
        val oldRequest = CompletableDeferred<Unit>()
        val requests = mutableListOf<String>()
        val edu = controller(this) { cookie ->
            requests += cookie
            if (cookie == "JSESSIONID=old") {
                oldRequest.await()
                throw ApiException(true, "旧登录已失效")
            }
            throw ApiException(false, "教务请求超时")
        }
        edu.refresh(withCard = false)
        runCurrent()
        edu.onLoginResult("JSESSIONID=new")
        runCurrent()
        oldRequest.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("JSESSIONID=old", "JSESSIONID=new"), requests)
        assertEquals("JSESSIONID=new", store.session.cookie)
        assertEquals(Phase.Failed, edu.ui.value.phase)
        assertFalse(edu.ui.value.refreshing)
    }

    private fun controller(
        scope: CoroutineScope,
        fetch: suspend (String) -> DataService.RefreshResult,
    ) = EduController(
        store, container.events, container.gate, scope, container.card, container.power,
        container.dav, container.sso, container.notify, container.eduAuth, fetch,
    )

    private fun syncedTimetable(): TimetableSync {
        val lesson = Lesson("2026-06-29", 1, "08:00", "09:40", 1, 2, 2, "高等数学", "李老师", "A101", 19)
        return TimetableSync(
            at = 1L,
            from = "pad",
            term = Term("202602", "2025-2026 学年第二学期"),
            currentWeek = 19,
            weeks = listOf(Week(19, "2026-06-29", "2026-07-05", emptyList(), listOf(lesson))),
            user = User("李小明", "B24000001"),
        )
    }
}
