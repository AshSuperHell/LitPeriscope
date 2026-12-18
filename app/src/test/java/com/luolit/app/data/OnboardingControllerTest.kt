package com.luolit.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luolit.app.core.model.Snapshot
import com.luolit.app.core.model.Term
import com.luolit.app.core.model.TimetableData
import com.luolit.app.data.onboarding.OnboardingController
import com.luolit.app.data.settings.AppearanceController
import com.luolit.app.feature.onboarding.OnboardingCloudStatus
import com.luolit.app.feature.onboarding.OnboardingStep
import com.luolit.app.feature.onboarding.OnboardingUiState
import com.luolit.app.ui.TaskViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 首次使用引导进度、旧版升级跳过、断电续接与登出免疫验证。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OnboardingControllerTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val prefs get() = context.getSharedPreferences("litkb", Context.MODE_PRIVATE)
    private val secretPrefs get() = context.getSharedPreferences("litkb-secret", Context.MODE_PRIVATE)

    @Before
    fun clearAll() {
        prefs.edit().clear().commit()
        secretPrefs.edit().clear().commit()
        Store(context).clearAll()
        prefs.edit().clear().commit()
    }

    @Test
    fun `全新安装先初始化外观控制器后仍从欢迎页开始引导`() {
        val store = Store(context)
        // MainActivity 启动会先访问 appearance 决定状态栏图标明暗
        AppearanceController(store, systemDark = false)

        val controller = OnboardingController(store)
        assertFalse("全新安装必须进入引导", controller.ui.value.completed)
        assertEquals(0, controller.ui.value.step)
        assertEquals(OnboardingController.STATE_ACTIVE, store.preference.onboardingState)
    }

    @Test
    fun `中途退出重进从上一步继续 即使中途已经登了学校账号也不会误判跳过`() {
        val store = Store(context)
        val first = OnboardingController(store)
        first.next() // -> 1 (隐私)
        first.next() // -> 2 (连接账号)
        first.skipCloud()
        // 模拟用户在第 3 页登完教务账号后把 App 划掉
        store.session.cookie = "JSESSIONID=EDU_NEW"
        store.writeSnapshot(Snapshot(TimetableData(term = Term("202601", "2026春"))))

        // 模拟冷启动重建控制器
        val resumed = OnboardingController(Store(context))
        assertFalse("未点开始使用不能标完成", resumed.ui.value.completed)
        assertEquals("应停在第 3 页连接账号继续", 2, resumed.ui.value.step)
        assertTrue("已跳过的坚果云状态应保留", resumed.ui.value.cloudSkipped)
    }

    @Test
    fun `点开始使用完成后 账号过期退出登录和完全退出都不会重弹引导`() {
        val store = Store(context)
        val container = AppContainer(store)
        val vm = TaskViewModel(container)

        container.onboarding.next() // -> 1 (隐私)
        container.onboarding.next() // -> 2 (账号)
        container.onboarding.next() // -> 3 (后台保活)
        assertEquals(3, container.onboarding.ui.value.step)
        container.onboarding.next() // -> 4 (外观)
        assertEquals(4, container.onboarding.ui.value.step)
        container.onboarding.complete()
        assertTrue(container.onboarding.ui.value.completed)

        // 模拟账号过期、分账号退出、完全退出
        store.session.sessionExpired = true
        vm.logoutEdu()
        vm.logoutSso()
        vm.fullLogout()

        val relaunched = OnboardingController(Store(context))
        assertTrue("完成后无论怎么退出或过期都不能重弹引导", relaunched.ui.value.completed)
    }

    @Test
    fun `旧版本已有使用记录覆盖升级后直接进首页`() {
        val store = Store(context)
        // 模拟老版本升级：没有 onboardingState 键，但有历史快照或会话或网盘或偏好修改记录
        store.writeSnapshot(Snapshot(TimetableData(term = Term("202601", "2026春"))))

        val upgraded = OnboardingController(store)
        assertTrue("老用户覆盖升级应直接跳过引导进首页", upgraded.ui.value.completed)
        assertEquals(OnboardingController.STATE_DONE, store.preference.onboardingState)
    }

    @Test
    fun `旧版本仅存有本地自动登录凭证或失效会话也会直接跳过引导`() {
        val store = Store(context)
        store.session.sessionExpired = true

        val upgraded = OnboardingController(store)
        assertTrue("曾登录过但已过期的老用户升级不应重看引导", upgraded.ui.value.completed)
    }

    @Test
    fun `连接账号页必须登录教务与统一认证才能继续 坚果云可选`() {
        val base = OnboardingUiState(completed = false, step = OnboardingStep.Accounts)
        assertFalse("未登录任何账号不能继续", base.canProceed)
        assertFalse("只登教务不能继续", base.copy(eduLoggedIn = true).canProceed)
        assertFalse("只登统一认证不能继续", base.copy(ssoLoggedIn = true).canProceed)
        assertFalse(
            "只连坚果云不能继续",
            base.copy(cloudStatus = OnboardingCloudStatus.Connected).canProceed,
        )
        assertTrue(
            "教务与统一认证都登录后 即使未连坚果云也应允许继续",
            base.copy(eduLoggedIn = true, ssoLoggedIn = true).canProceed,
        )
        assertTrue(
            "后台保活页未开启也允许继续",
            OnboardingUiState(completed = false, step = OnboardingStep.KeepAlive).canProceed,
        )
    }
}
