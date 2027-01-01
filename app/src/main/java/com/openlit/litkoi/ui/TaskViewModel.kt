package com.openlit.litkoi.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.openlit.litkoi.core.data.jw.AuthLog
import com.openlit.litkoi.core.data.security.SecretStore
import com.openlit.litkoi.data.CasSso
import com.openlit.litkoi.core.data.sync.SyncChannel
import com.openlit.litkoi.data.AppContainer
import com.openlit.litkoi.data.SessionGate
import com.openlit.litkoi.data.Store
import com.openlit.litkoi.feature.overview.OverviewLayout
import com.openlit.litkoi.feature.overview.OverviewSection
import com.openlit.litkoi.feature.settings.OverviewLayoutWriter
import com.openlit.litkoi.feature.settings.PageLayout
import com.openlit.litkoi.feature.settings.PageLayoutWriter
import com.openlit.litkoi.login.WebSession
import com.openlit.litkoi.model.NavPage
import com.openlit.litkoi.notify.CheckinReminderScheduler
import com.openlit.litkoi.notify.ClassReminderScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

data class UiState(
    val routeHint: String? = null,
    val overview: OverviewLayout = OverviewLayout.Default,
    //概览与课表不可关。
    val pages: PageLayout = PageLayout.Default,
)

//新功能不要再往这里加转发层。
open class TaskViewModel(
    private val container: AppContainer,
) : ViewModel(), OverviewLayoutWriter, PageLayoutWriter {

    private val store: Store = container.store

    private val gate: SessionGate = container.gate

    private val _state = MutableStateFlow(
        UiState(
            overview = OverviewLayout.parse(store.preference.overviewOrder, store.preference.overviewHidden),
            pages = PageLayout.parse(store.preference.navHidden),
        ),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    //概览卡片排布的唯一状态流，由首页与设置页共用，避免 Activity 重建重复起流。
    val overviewLayout: StateFlow<OverviewLayout> = _state
        .map { it.overview }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = _state.value.overview,
        )

    val pageLayout: StateFlow<PageLayout> = _state
        .map { it.pages }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = _state.value.pages,
        )

    private val autoRefreshScheduler = AutoRefreshScheduler(
        store = store,
        scope = viewModelScope,
        onRefreshEdu = {
            container.edu.refresh(
                silent = true,
                withCard = false,
                onFinished = { changed ->
                    if (changed) container.dav.autoSync(setOf(SyncChannel.Timetable))
                },
            )
        },
        onRefreshCard = { container.card.refresh() },
        onRefreshPower = {
            if (store.session.zhydBound || store.session.cardEverBound || CasSso.hasTgc(CasSso.readIdsCookie())) {
                container.power.fetch()
            }
        },
        onRefreshCheckin = {
            container.checkin.refreshStatus()
            container.attendance.refreshStatus()
        },
        canAutoLoginEdu = container.eduAuth::canAutoLogin,
        onTick = container.refresh::refresh,
    )

    init {
        container.dav.onImported = ::reloadAfterDavImport
        container.edu.restore()
        runCatching { ClassReminderScheduler.sync(store.appContext, store) }
        runCatching { CheckinReminderScheduler.sync(store.appContext, store) }
        container.notify.refreshHealth()
        autoRefreshScheduler.start()
    }


    //要新增入口，就往 GradesViewModel.requestLogin() 上接，不要另起一个。

    open fun onLoginResult(cookie: String?) = container.edu.onLoginResult(cookie)

    //统一登录成功后各子系统都已写入新会话，这里把对应页面一起唤醒，避免只刷新其中一块。
    open fun onUnifiedLoginResult() {
        val cookie = store.session.cookie
        if (cookie.isNotBlank()) {
            container.edu.onLoginResult(cookie)
        } else {
            container.edu.reloadFromStore()
            container.edu.refresh(silent = true)
        }
        val cardCookie = store.session.cardCookie
        if (cardCookie.isNotBlank()) {
            container.campus.onCookie(cardCookie)
        } else {
            container.card.reload()
            container.power.reload()
        }
        container.checkin.refreshStatus()
        container.attendance.refreshStatus()
        container.homework.loadIfDue(force = true)
        container.sso.reload()
        container.eduAuth.reset()
        container.refresh.refresh()
    }

    //只清教务凭据，保留本地课表和各项提醒。
    open fun logoutEdu() {
        AuthLog.record("Lifecycle", "logoutEdu")
        gate.bump()
        try {
            store.session.clearCookie()
            store.session.userName = ""
            store.session.userId = ""
        } catch (e: java.io.IOException) {
            container.resetSessionBusy()
            container.edu.reloadFromStore()
            container.events.toast(e.message ?: "无法清除教务会话")
            return
        }
        runCatching { ClassReminderScheduler.sync(store.appContext, store) }
        container.notify.refreshHealth()
        //旧 JSESSIONID 直接跳回内网，用户根本没机会输密码，看起来像「退出没生效」。
        WebSession.clear()
        container.edu.onLoggedOut()
        container.refresh.refresh()
    }

    open fun logoutSso() {
        AuthLog.record("Lifecycle", "logoutSso")
        gate.bump()
        try {
            container.campus.unbind("已退出统一身份账户")
        } catch (e: java.io.IOException) {
            container.events.toast(e.message ?: "无法清除统一身份会话")
            return
        } finally {
            container.resetSessionBusy()
        }
        container.checkin.reset()
        container.attendance.reset()
        store.preference.checkinReminderOn = false
        store.preference.checkinReminderNextAt = 0L
        runCatching { CheckinReminderScheduler.sync(store.appContext, store) }
        container.homework.reset()
        container.refresh.refresh()
    }

    open fun fullLogout() {
        AuthLog.record("Lifecycle", "fullLogout")
        gate.bump()
        val overview = _state.value.overview
        try {
            store.clearAll()
            store.clearDav()
        } catch (e: java.io.IOException) {
            container.resetSessionBusy()
            container.events.toast(e.message ?: "无法清除本地数据")
            return
        }
        container.checkin.reset()
        container.attendance.reset()
        container.exams.reload()
        container.card.reset()
        container.power.reset()
        container.bath.reset()
        container.homework.reset()
        container.sso.reset()
        container.eduAuth.reset()
        //连 WebView 的会话一起清：完全退出之后点「登录」必须重新输密码
        WebSession.clear()
        runCatching { ClassReminderScheduler.sync(store.appContext, store) }
        runCatching { CheckinReminderScheduler.sync(store.appContext, store) }
        container.notify.refreshHealth()
        container.edu.resetToLogin()
        container.events.toast("已完全退出，本地数据与网盘配置已清除")
        _state.update { UiState(overview = overview) }
    }


    open fun reloadSnapshotFromStore() = container.edu.reloadFromStore()






    //不要再加回来：配置唯一事实来源是偏好，不需要中间层。


    open fun setRouteHint(routeId: String?) {
        val clean = routeId?.trim()?.takeIf { it.isNotEmpty() } ?: return
        _state.update { it.copy(routeHint = clean) }
    }

    //外壳跳完页之后把提示清掉，避免重建时又跳一次。
    open fun consumeRouteHint() {
        if (_state.value.routeHint != null) {
            _state.update { it.copy(routeHint = null) }
        }
    }


    override fun moveOverviewSection(section: OverviewSection, up: Boolean) =
        updateOverview { it.moved(section, up) }

    override fun setOverviewSectionVisible(section: OverviewSection, visible: Boolean) =
        updateOverview { it.withVisible(section, visible) }

    override fun resetOverview() = updateOverview { OverviewLayout.Default }

    private fun updateOverview(block: (OverviewLayout) -> OverviewLayout) {
        val next = block(_state.value.overview)
        if (next == _state.value.overview) return
        store.preference.saveOverviewLayout(
            order = next.encodeOrder(),
            hidden = next.encodeHidden(),
            at = System.currentTimeMillis(),
        )
        _state.update { it.copy(overview = next) }
        container.dav.autoSync(setOf(SyncChannel.Prefs))
    }


    override fun setPageVisible(page: NavPage, visible: Boolean) = updatePages { it.withVisible(page, visible) }

    override fun resetPages() = updatePages { PageLayout.Default }

    private fun updatePages(block: (PageLayout) -> PageLayout) {
        val next = block(_state.value.pages)
        if (next == _state.value.pages) return
        store.preference.navHidden = next.encode()
        _state.update { it.copy(pages = next) }
        container.dav.autoSync(setOf(SyncChannel.Prefs))
    }

    private fun reloadAfterDavImport() {
        container.edu.onDavImported()
        container.exams.reload()
        container.card.reload()
        container.power.reload()
        container.bath.reload()
        container.checkin.reload()
        container.attendance.reload()
        container.appearance.reload()
        container.refresh.refresh()
        container.notify.reload()
        applyStoredLayout()
    }

    private fun applyStoredLayout() = _state.update {
        it.copy(
            overview = OverviewLayout.parse(store.preference.overviewOrder, store.preference.overviewHidden),
            pages = PageLayout.parse(store.preference.navHidden),
        )
    }

    companion object {

        fun factory(container: AppContainer) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                TaskViewModel(container) as T
        }
    }
}
