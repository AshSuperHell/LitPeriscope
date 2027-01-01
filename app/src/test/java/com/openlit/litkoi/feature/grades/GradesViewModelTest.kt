package com.openlit.litkoi.feature.grades

import com.openlit.litkoi.core.data.GradesRepository
import com.openlit.litkoi.core.data.GradesRepositoryState
import com.openlit.litkoi.core.model.GradeItem
import com.openlit.litkoi.core.model.GradeStat
import com.openlit.litkoi.core.model.GradeTerm
import com.openlit.litkoi.core.model.Grades
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GradesViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `查询与学期选择由独立状态管理`() = runTest(dispatcher) {
        val repository = FakeGradesRepository(GradesRepositoryState(grades = sampleGrades()))
        val vm = GradesViewModel(repository)
        backgroundScope.launch(dispatcher) { vm.state.collect {} }
        runCurrent()

        vm.onQueryChange("数学")
        vm.onTermSelected("2025-2026-S1")
        runCurrent()

        assertEquals("数学", vm.state.value.query)
        assertEquals("2025-2026-S1", vm.state.value.selectedTerm)
    }

    @Test
    fun `Repository 发射新成绩后页面自动更新`() = runTest(dispatcher) {
        val repository = FakeGradesRepository()
        val vm = GradesViewModel(repository)
        backgroundScope.launch(dispatcher) { vm.state.collect {} }

        repository.emit(GradesRepositoryState(grades = sampleGrades()))
        runCurrent()

        assertEquals(1, vm.state.value.stats?.courses)
        assertEquals("高等数学", vm.state.value.terms.single().courses.single().course)
    }

    @Test
    fun `可刷新状态调用 Repository`() = runTest(dispatcher) {
        val repository = FakeGradesRepository(GradesRepositoryState(grades = sampleGrades()))
        val vm = GradesViewModel(repository)
        backgroundScope.launch(dispatcher) { vm.state.collect {} }

        vm.refresh()

        assertEquals(1, repository.refreshCount)
        assertEquals(0L, vm.loginRequest.value)
    }

    @Test
    fun `只读缓存刷新转为登录请求且不访问网络`() = runTest(dispatcher) {
        val repository = FakeGradesRepository(
            GradesRepositoryState(grades = sampleGrades(), readOnly = true),
        )
        val vm = GradesViewModel(repository)
        backgroundScope.launch(dispatcher) { vm.state.collect {} }

        vm.refresh()

        assertEquals(0, repository.refreshCount)
        assertEquals(1L, vm.loginRequest.value)
        vm.consumeLoginRequest()
        assertEquals(0L, vm.loginRequest.value)
    }

    @Test
    fun `无数据未登录时去登录`() = runTest(dispatcher) {
        val repository = FakeGradesRepository(GradesRepositoryState(requiresLogin = true))
        val vm = GradesViewModel(repository)
        backgroundScope.launch(dispatcher) { vm.state.collect {} }

        vm.refresh()

        assertTrue(vm.state.value.requiresLogin)
        assertEquals(1L, vm.loginRequest.value)
    }

    private fun sampleGrades() = Grades(
        terms = listOf(
            GradeTerm(
                name = "2025-2026-1",
                label = "第一学期",
                items = listOf(GradeItem("高等数学", 4.0, score = 92.0, gp = 4.2)),
                stat = GradeStat(courses = 1, credit = 4.0, avg = 92.0, gpa = 4.2),
            ),
        ),
        stat = GradeStat(courses = 1, credit = 4.0, avg = 92.0, gpa = 4.2),
    )

    private class FakeGradesRepository(
        initial: GradesRepositoryState = GradesRepositoryState(),
    ) : GradesRepository {
        private val mutableState = MutableStateFlow(initial)
        override val state: StateFlow<GradesRepositoryState> = mutableState
        var refreshCount = 0

        fun emit(value: GradesRepositoryState) {
            mutableState.value = value
        }

        override suspend fun refresh() {
            refreshCount++
        }

        override suspend fun reloadFromStore(isLoading: Boolean) = Unit
    }
}
