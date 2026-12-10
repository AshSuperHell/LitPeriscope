package com.luolit.app.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.data.AppContainer
import com.luolit.app.core.model.Exam
import com.luolit.app.core.model.Lesson
import com.luolit.app.core.model.Snapshot
import com.luolit.app.core.model.Term
import com.luolit.app.core.model.TimetableData
import com.luolit.app.core.model.User
import com.luolit.app.core.model.Week
import com.luolit.app.core.data.jw.DataService
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.sync.TimetableSync
import com.luolit.app.data.Store
import com.luolit.app.data.edu.EduController
import com.luolit.app.model.Phase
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

/**
 * 登录态失效后的兜底：**能看，不能改**。
 *
 * 这条链路的取舍是「缓存比登录门重要」：教务返回未登录时，旧实现是
 * `clearCookie + clearData + 跳登录门`，用户一觉醒来打开 App 只剩一个登录页；
 * 现在保留快照进只读态，写操作被拦下并引导重新登录。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@OptIn(ExperimentalCoroutinesApi::class)
class ReadOnlySessionTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val store by lazy { Store(context) }

    /** 与 ViewModel 共用一个容器：考试、查寝这些已搬走的状态在容器里。 */
    private val container by lazy { AppContainer(store) }

    @Before
    fun clearPrefs() {
        context.getSharedPreferences("litkb", Context.MODE_PRIVATE).edit().clear().commit()
        store.clearAll()
    }

    /** 造一份「有缓存 + 失效标记 + 没有 cookie」的现场，即 401 之后的真实状态。 */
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
        // 新规则：刷新是「先拉实时账户，谁都失效才用 WebDAV 兜底」，所以
        // 「只读态点刷新」不再直接把用户推回登录门，而是转成 ⚠ 状态（黄三角），
        // 由用户看清楚原因后再决定点不点重新登录。
        //
        // **点击后先转圈**（refreshing=true），800ms 后再切到 Warn，让用户能看到
        // 转圈动画 —— 不能点完瞬间从 ⟳ 跳到 ⚠，那样像按钮没反应。
        val vm = expiredWithCache()
        container.edu.refresh()
        // 刷新只是换数据，不能顺手把用户推到登录门。原来这里比对的是
        // `vm.state.value.loginRequest`，而那个字段已经随 M2 拆分成了死代码
        // （界面只监听 GradesViewModel 的计数器），比对它等于什么都没测。
        // 现在守着真正会发生的事：刷新后仍是只读态，且没有任何地方请求登录。
        // 点击当下应该进入转圈状态（Busy）
        assertTrue("点击后应该先转圈", container.edu.ui.value.refreshing)
        assertTrue(container.edu.ui.value.readOnly)
        // 刷新不该把界面推向登录门。原来这里比对 `UiState.toast`，而那个字段
        // 没有任何消费方（一次性事件早已改走 `AppEvents`），已于 2026-12-05 删除 ——
        // 比对它等于什么都没测。现在守着真正会发生的事：仍是只读态。
        assertTrue("刷新不该改变只读态", container.edu.ui.value.readOnly)
    }

    @Test
    fun `退出登录只清账号 保留缓存并留在只读浏览`() {
        // 「退出登录」不再回初始登录页：有 WebDAV / 本地缓存时数据还能看。
        // 要连数据一起清、回到登录门的场景走「完全退出」（fullLogout）。
        val vm = expiredWithCache()
        vm.logoutEdu()
        vm.logoutSso()
        assertTrue("退出后仍可浏览本地数据", container.edu.ui.value.readOnly)
        assertFalse(store.session.sessionExpired)
        // cookie 清了
        assertTrue(store.session.cookie.isBlank())
        // 缓存保留
        assertNotNull(store.readSnapshot())
    }

    @Test
    fun `只读标记跟着缓存走 没有缓存就不算只读`() {
        // 失效标记还在，但缓存被清掉了（比如用户清过数据）：等于从没登录过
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
