package com.luolit.app.ui

import com.luolit.app.data.Store
import com.luolit.app.data.hasCampusIdentity
import com.luolit.app.notify.CheckinReminderScheduler
import com.luolit.app.notify.KeepAliveScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 教务与统一身份定时刷新调度器（仅在 App 进程存活时执行）。
 *
 * ## 为什么直接读偏好
 *
 * 它曾经读 `UiState.eduRefresh` / `cardRefresh` —— 一份在 `TaskViewModel` 里构造、
 * 由本类 `setEnabled` 维护的内存副本。问题是**没有任何界面能拨开那份副本**：
 * 唯一的调用方是旧 Web 界面的 `WebBridge`，随 Web 界面一起删掉后没人补，
 * 于是 `enabled` 恒为 `false`，两个 `if (due(now))` 恒为假，定时刷新很多个版本没跑过
 * （见 `docs/DEFECTS.md` D1）。
 *
 * 现在偏好本身是唯一事实来源：界面（`RefreshController`）写偏好、本类读偏好，
 * 中间不再有第二份状态需要同步。代价是每 60 秒多读几个 `SharedPreferences` 键 ——
 * 那是内存里的 map，可以忽略。
 */
internal class AutoRefreshScheduler(
    private val store: Store,
    private val scope: CoroutineScope,
    private val onRefreshEdu: () -> Unit,
    private val onRefreshCard: () -> Unit,
    private val onRefreshPower: () -> Unit,
    private val onRefreshCheckin: () -> Unit = {},
    /**
     * 教务「会话失效了还能不能自己登回来」。
     *
     * 由外面传进来而不是在这里读 `secrets.has(...)`：这个判定要和
     * `EduAuthController.canAutoLogin()` 保持一致，散在两处各写一份的话迟早只在一处生效。
     */
    private val canAutoLoginEdu: () -> Boolean,
    /**
     * 每轮触发之后回调一次，让设置页把「上次刷新于…」也刷新出来。
     *
     * 本类改了偏好里的 `*RefreshAt`，而 `RefreshUiState` 不含时间戳（那是瞬时事实，
     * 不该进配置模型），所以只通知一声，具体要显示什么由外面决定。
     */
    private val onTick: () -> Unit = {},
) {

    fun start() {
        scope.launch {
            delay(5_000)
            while (true) {
                checkDue()
                delay(60_000)
            }
        }
    }

    /**
     * 判定是否到期并触发。
     *
     * 到期判定全部用偏好里那三个值（开关 / 间隔 / 上次时刻）**现场算**，
     * 不到期就什么也不做。
     *
     * `at == 0L` 视为「从未刷过」→ **不触发**：否则全新安装的第一次 tick
     * 会拿一堆空会话去撞教务和校园卡接口。开关打开时 `RefreshController` 会把
     * `at` 推到当前时刻，从此开始计时。
     */
    private fun checkDue() {
        runCatching { KeepAliveScheduler.sync(store.appContext, store) }
        runCatching { CheckinReminderScheduler.sync(store.appContext, store) }
        val now = System.currentTimeMillis()
        val prefs = store.preference

        if (prefs.autoEduRefreshOn && prefs.autoEduRefreshAt > 0L &&
            now - prefs.autoEduRefreshAt >= prefs.autoEduRefreshMinutes * 60_000L
        ) {
            prefs.autoEduRefreshAt = now
            // 有 cookie 说明现在就能读；没有的话只要存了凭证，`refresh` 里会先自己登一次
            if (store.session.cookie.isNotBlank() || canAutoLoginEdu()) onRefreshEdu()
            onTick()
        }

        if (prefs.autoCardRefreshOn && prefs.autoCardRefreshAt > 0L &&
            now - prefs.autoCardRefreshAt >= prefs.autoCardRefreshMinutes * 60_000L
        ) {
            prefs.autoCardRefreshAt = now
            if (store.session.cardBound || store.session.cardEverBound) onRefreshCard()
            if (store.session.zhydBound || store.session.cardEverBound) onRefreshPower()
            if (store.hasCampusIdentity()) onRefreshCheckin()
            onTick()
        }
    }
}