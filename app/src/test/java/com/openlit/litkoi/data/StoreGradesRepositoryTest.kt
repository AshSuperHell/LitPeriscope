package com.openlit.litkoi.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.openlit.litkoi.core.model.GradeItem
import com.openlit.litkoi.core.model.GradeStat
import com.openlit.litkoi.core.model.GradeTerm
import com.openlit.litkoi.core.model.Grades
import com.openlit.litkoi.core.model.Snapshot
import com.openlit.litkoi.core.model.TimetableData
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StoreGradesRepositoryTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val store by lazy { Store(context) }

    @Before
    fun clear() {
        context.getSharedPreferences("litkb", Context.MODE_PRIVATE).edit().clear().commit()
        store.clearAll()
    }

    @Test
    fun `无缓存无登录时要求登录`() = runTest {
        val repository = StoreGradesRepository(store)
        assertTrue(repository.state.value.requiresLogin)
        assertFalse(repository.state.value.readOnly)
    }

    @Test
    fun `有缓存无登录时保留成绩并进入只读`() {
        writeGrades()
        store.session.clearCookie()

        val repository = StoreGradesRepository(store)

        assertNotNull(repository.state.value.grades)
        assertTrue(repository.state.value.readOnly)
        assertFalse(repository.state.value.requiresLogin)
        assertEquals(1, repository.state.value.grades?.terms?.single()?.items?.size)
    }

    @Test
    fun `有缓存且有登录时可刷新`() {
        writeGrades()
        store.session.cookie = "JSESSIONID=test"

        val repository = StoreGradesRepository(store)

        assertFalse(repository.state.value.readOnly)
        assertFalse(repository.state.value.requiresLogin)
    }

    @Test
    fun `无登录刷新不发网络请求且保持只读`() = runTest {
        writeGrades()
        store.session.clearCookie()
        val repository = StoreGradesRepository(store)

        repository.refresh()

        assertTrue(repository.state.value.readOnly)
        assertFalse(repository.state.value.isRefreshing)
    }

    private fun writeGrades() {
        val item = GradeItem("高等数学", 4.0, score = 92.0, gp = 4.2)
        val grades = Grades(
            terms = listOf(GradeTerm("2025-2026-1", "第一学期", listOf(item), GradeStat())),
        )
        store.writeSnapshot(Snapshot(TimetableData(grades = grades)))
    }
}
