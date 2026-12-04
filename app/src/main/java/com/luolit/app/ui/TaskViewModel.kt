package com.luolit.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.data.CasSso
import com.luolit.app.data.AppContainer
import com.luolit.app.data.SessionGate
import com.luolit.app.data.Store
import com.luolit.app.core.data.sync.SyncBundle
import com.luolit.app.core.data.sync.WebDav
import com.luolit.app.login.WebSession
import com.luolit.app.notify.CheckinReminderScheduler
import com.luolit.app.notify.ClassReminderScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 定时刷新的一组设置：开关、间隔（分钟）、上次触发时间。
 *
 * [at] 不叫 lastAt：它记的是**上一次真正到点并触发刷新**的时刻，不是数据更新时间。
 * 进程被杀期间不会刷新，重新启动时拿系统时间和它比一次，补上错过的那次。
 */
data class AutoRefreshUi(
    val enabled: Boolean = false,
    val minutes: Int = 60,
    val at: Long = 0L,
) {
    /** 距上次触发是否已经超过一个间隔。 */
    fun due(now: Long = System.currentTimeMillis()): Boolean =
        enabled && at > 0L && now - at >= minutes * 60_000L
}

data class UiState(
    /** 外部拉起指定页面（例如小组件点击跳转到 "schedule"）。 */
    val routeHint: String? = null,
    /** 教务数据的定时刷新（只影响课表/考试/成绩）。 */
    val eduRefresh: AutoRefreshUi = AutoRefreshUi(),
    /** 统一身份账户（校园卡）的定时刷新。 */
    val cardRefresh: AutoRefreshUi = AutoRefreshUi(),
    /**
     * 导航的排布（顺序 + 显隐）。
     *
     * 放进 [UiState] 而不是自己单开一条流：它变化时 dock、侧栏、分页三处要同时换，
     * 一处读新值、另一处读旧值就会错位（点了「考试」翻到别页）。放在同一个状态对象里，
     * 一次重组全线一致。
     */
    val nav: NavLayout = NavLayout.Default,
    /**
     * 概览页卡片的排布（顺序 + 显隐）。
     *
     * 单独一份、不并进 [nav]：两者语义不同，一个是「有哪些页」，一个是「首页先看什么」；
     * 合在一起会让「恢复默认」一次改掉两处，用户想只重置卡片时无从下手。
     */
    val overview: OverviewLayout = OverviewLayout.Default,
    val toast: String? = null,
    /** 「成绩」页当前选中的学期键，空串 = 全部学期（默认）。 */
    val gradeTerm: String = "",
    val gradeQuery: String = "",
    /**
     * 「该登录了」的计数器。
     *
     * 只读态下点了刷新、加了考试这类需要账号的操作，就把它 +1；外壳监听这个值拉起
     * 登录页。用一个只增不减的计数而不是布尔值，是因为「连续两次点刷新」也要能触发
     * 两次——布尔值第二次不会变化，界面收不到事件。
     */
    val loginRequest: Long = 0L,
)

enum class Route(val label: String) {
    Overview("概览"),
    Week("课表"),
    Exam("考试"),
    Grades("成绩"),
    Settings("设置"),
}

/**
 * 外壳 ViewModel：导航、排布、定时刷新与各块的入口转发。
 *
 * M2 拆分后它只剩「跨页面共享的界面状态」与「退出登录这类要同时动所有块的
 * 生命周期动作」；教务数据在 `data/edu/EduController`，校园卡 / 电费 / 澡堂 /
 * 统一身份在 `data/campus`，网盘在 `data/dav`，外观 / 通知 / 更新在 `data/settings`。
 * 等每个页面有了自己的 ViewModel（M3-M6），这个类会整个消失。
 */
open class TaskViewModel(
    private val container: AppContainer,
) : ViewModel() {

    private val store: Store = container.store

    /** 账号代际在容器里，和所有 Controller 共用同一个数。 */
    private val gate: SessionGate = container.gate

    private val _state = MutableStateFlow(
        UiState(
            eduRefresh = AutoRefreshUi(
                enabled = store.preference.autoEduRefreshOn,
                minutes = store.preference.autoEduRefreshMinutes,
                at = store.preference.autoEduRefreshAt,
            ),
            cardRefresh = AutoRefreshUi(
                enabled = store.preference.autoCardRefreshOn,
                minutes = store.preference.autoCardRefreshMinutes,
                at = store.preference.autoCardRefreshAt,
            ),
            nav = NavLayout.parse(store.preference.navOrder, store.preference.navHidden),
            overview = OverviewLayout.parse(store.preference.overviewOrder, store.preference.overviewHidden),
        ),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    /**
     * 当前页面。**刻意不放进 [UiState]**。
     *
     * 翻页是高频操作：路由一旦混进 UiState，每翻一页都会产生一个新状态对象，
     * 页面拿到的 `state` 因此都不相等，可见页面（含左右预组合的两页）整块重组 ——
     * 手指还在拖的时候就是明显掉帧。拆出来之后，翻页只影响 dock 那一小块。
     */
    private val _route = MutableStateFlow(Route.Overview)
    val route: StateFlow<Route> = _route.asStateFlow()

    private val autoRefreshScheduler = AutoRefreshScheduler(
        store = store,
        scope = viewModelScope,
        state = _state,
        onTouchPrefs = ::touchPrefs,
        onRefreshEdu = { container.edu.refresh(silent = true, withCard = false) },
        onRefreshCard = { container.card.refresh() },
        onRefreshPower = {
            if (store.session.zhydBound || CasSso.hasTgc(CasSso.readIdsCookie())) {
                container.power.fetch()
            }
        },
    )

    init {
        // 被隐藏的页面不能当启动页：上次若把「概览」藏了，这里落到第一个可见页
        val nav = _state.value.nav
        if (!nav.isVisible(_route.value)) nav.visible.firstOrNull()?.let { _route.value = it }
        container.exams.onChanged = ::onExamDataChanged
        // 网盘导入 / 兜底把磁盘数据换掉了：教务、考试、校园卡、外观、排布全部重读
        container.dav.onImported = ::reloadAfterDavImport
        container.dav.onFallbackLoaded = ::reloadAfterDavFallback
        // 教务恢复：定登录阶段 + 顺手补一次错过的刷新（校园卡 / 电费 / 网盘由容器回调接线）
        container.edu.restore()
        // 提醒的定时任务都排一遍；`refreshHealth()` 内部会同步保活任务并重读系统权限。
        // 定时刷新只在进程活着时跑（没有 WorkManager），所以开机这次要手动排。
        runCatching { ClassReminderScheduler.sync(store.appContext, store) }
        runCatching { CheckinReminderScheduler.sync(store.appContext, store) }
        container.notify.refreshHealth()
        autoRefreshScheduler.start()
    }

    // ------------------------------------------------------------------ 生命周期：登录与退出

    /** 拉起登录页：只转一次计数，界面监听 [UiState.loginRequest] 去开登录页。 */
    open fun requestLogin() = _state.update { it.copy(loginRequest = it.loginRequest + 1) }

    /**
     * 界面消费完 [UiState.loginRequest] 后**必须调用**：把计数归零。
     *
     * 计数器只增不减的话，进程重启 / Activity 重建后 `LaunchedEffect(loginRequest)`
     * 重新执行，`> 0` 仍成立 → 登录页自己弹出来，看起来就像「点刷新自动登录」。
     */
    open fun consumeLoginRequest() = _state.update { it.copy(loginRequest = 0L) }

    /** 登录页把 Cookie 交回来：教务块换账号重刷。 */
    open fun onLoginResult(cookie: String?) = container.edu.onLoginResult(cookie)

    /**
     * 「退出登录」：**只退账号**，不回初始登录页。
     *
     * 教务 / 一卡通的登录态清掉，但**本地缓存与 WebDAV 配置都留着** —— 用户说过
     * 「有 webdav 还是能用的」：退出账号后依然可以浏览缓存、手动上传/下载、
     * 刷新时走 WebDAV 兜底。强制回登录门等于把还能用的数据挡在门外。
     *
     * 要连本地数据一起清空、回到初始登录页，用 [fullLogout]。
     */
    open fun logout() {
        AuthLog.record("Lifecycle", "logout")
        // **两个账号一起退**：教务 + 智慧洛理。用户点的是「退出登录」，不是「退出教务」——
        // 留着另一个账号的 cookie 与余额，等于把上一个人的一卡通留在设备上。
        //
        // 清的是「登录信息」，不是「数据」：快照、手动考试、WebDAV 配置、设备偏好全留，
        // 退出后仍能浏览缓存、手动上传下载。
        store.session.clearCookie()
        // 校园卡与电费清一整份（含余额、房间号与电量缓存）：只清 cookie 而把数字
        // 留在盘上的话，换个人登录仍能看到上一个人的消费余额与宿舍房号 —— [Store.clearAll]
        // 的注释与 README 都写明了这条。
        store.clearCard()
        store.clearPower()
        store.clearCheckin()
        container.checkin.reset()
        container.exams.reload()
        // 主动退出登录 = 不再自动登录：两套密码一起清，否则下次开屏又静默登回去了
        store.session.secrets.forgetAll()
        // 姓名/学号也是账号信息：留着就还能在盘上看到「上一个登录的人是谁」
        store.session.userName = ""
        store.session.userId = ""
        store.session.sessionExpired = false
        // 账号都退了，定时刷新也一并停掉；凭证已清，不会再有静默登录
        store.preference.autoEduRefreshOn = false
        store.preference.autoCardRefreshOn = false
        // **WebView 的 cookie 罐是另外一份会话**：不清它，下次点「登录」WebView 会带着
        // 旧 JSESSIONID 直接跳回内网，用户根本没机会输密码，看起来像「退出没生效」。
        WebSession.clear()
        // 正在飞的刷新结果一律作废（见 [SessionGate]）
        gate.bump()
        // 校园卡 / 电费 / 澡堂 / 统一身份四块有自己的 StateFlow，得单独清
        container.card.reset()
        container.power.reset()
        container.bath.reset()
        container.sso.reset()
        container.eduAuth.reset()
        // 阶段与只读态由教务块收尾（有缓存就留在只读浏览）
        container.edu.onLoggedOut()
        _state.update {
            it.copy(
                eduRefresh = it.eduRefresh.copy(enabled = false),
                cardRefresh = it.cardRefresh.copy(enabled = false),
            )
        }
    }

    /**
     * 「完全退出」：清登录信息 + 本地数据 + WebDAV 配置，回到初始登录页。
     *
     * 与 [logout] 的区别：这个会把网盘配置一并抹掉（含 Keystore 加密的应用密码），
     * 并丢弃缓存，让 App 回到刚安装时的状态。设备偏好（主题、字号、页面排布）仍保留
     * —— 那是设备设置，不是账号数据。
     */
    open fun fullLogout() {
        AuthLog.record("Lifecycle", "fullLogout")
        val nav = _state.value.nav
        val overview = _state.value.overview
        store.clearAll()
        store.clearDav()
        container.checkin.reset()
        container.exams.reload()
        // 这几块的状态在自己手里，`store.clearAll()` 只清磁盘，不清内存里的 StateFlow；
        // 不重置的话「完全退出」之后旧余额还挂在进程里
        container.card.reset()
        container.power.reset()
        container.bath.reset()
        container.sso.reset()
        container.eduAuth.reset()
        // 连 WebView 的会话一起清：完全退出之后点「登录」必须重新输密码
        WebSession.clear()
        runCatching { ClassReminderScheduler.sync(store.appContext, store) }
        runCatching { CheckinReminderScheduler.sync(store.appContext, store) }
        container.notify.refreshHealth()
        gate.bump()
        _route.value = nav.visible.firstOrNull() ?: Route.Overview
        container.edu.resetToLogin()
        _state.update {
            UiState(
                nav = nav,
                overview = overview,
                toast = "已完全退出，本地数据与网盘配置已清除",
            )
        }
    }

    // ------------------------------------------------------------------ 教务入口转发

    /** 成绩 Repository 等其他数据源写入快照后，重新同步只读状态。 */
    open fun reloadSnapshotFromStore() = container.edu.reloadFromStore()

    /** 课表页切周。 */
    open fun onWeek(index: Int) = container.edu.setWeek(index)

    /** 回到今天所在的那一周。 */
    open fun jumpToWeekOfToday() = container.edu.jumpToToday()

    /** 未登录时进「从网盘恢复」配置页。 */
    fun requestDavImport() {
        container.dav.dismissMessage()
        container.edu.enterDavSetup()
    }

    /** 从「从网盘恢复」退回首屏。 */
    fun cancelDavImport() = container.edu.leaveDavSetup()

    /** 测试入口：直接放入一份「已下载、待确认」的同步包。 */
    internal var pendingImportForTest: SyncBundle?
        get() = container.dav.ui.value.pendingImport?.bundle
        set(value) = container.dav.setPendingImportForTest(value)

    // ------------------------------------------------------------------ WebDAV 转发

    /** 一键套用网盘预设（目前只有坚果云）。 */
    fun applyDavPreset(preset: com.luolit.app.model.DavPreset) = container.dav.applyPreset(preset)

    /** 改服务器地址。只改存储、不立即联网；下次「测试连接」才验证。 */
    open fun setDavServer(value: String) = container.dav.setServer(value)

    /** 远程目录。允许 `dav/luolit` 这种少前导斜杠的写法，拼接时由 [WebDav.remotePath] 补。 */
    open fun setDavDirectory(value: String) = container.dav.setDirectory(value)

    open fun setDavUser(value: String) = container.dav.setUser(value)

    open fun setDavFile(value: String) = container.dav.setFile(value)

    /** 写应用密码。传空串 = 清除。密码只以「有没有」的形式进状态，从不回显明文。 */
    fun setDavPassword(value: String) = container.dav.setPassword(value)

    open fun setDavAutoUpload(on: Boolean) = container.dav.setAutoUpload(on)

    open fun setDavAutoDownload(on: Boolean) = container.dav.setAutoDownload(on)

    /** 用当前填的配置探活。 */
    fun testDav() = container.dav.test()

    /** 把本机数据打包上传（不含任何登录凭据）。 */
    fun davUpload() = container.dav.upload()

    /** 从网盘下载，并先放进待确认状态。 */
    fun davDownload() = container.dav.download()

    open fun davConfirmImport() = container.dav.confirmImport()

    open fun davCancelImport() = container.dav.cancelPendingImport()

    open fun dismissDavMessage() = container.dav.dismissMessage()

    // ------------------------------------------------------------------ 校园卡 & 寝室电费转发

    open fun requestCardBind() = container.card.requestBind()

    open fun onCardCookie(cookie: String?) = container.campus.onCookie(cookie)

    /** 概览卡片上的刷新角标 / 设置页的「刷新余额」。 */
    open fun refreshCard() = container.card.refresh()

    open fun rechargeCard(amount: Int) = container.card.recharge(amount)

    open fun consumeCardPayRequest() = container.card.consumePayRequest()

    open fun onCardPayReturned() = container.card.onPayReturned()

    open fun refreshPower() = container.power.fetch()

    open fun rechargePower(amount: String, roomId: String) = container.power.recharge(amount, roomId)

    open fun consumePowerPayRequest() = container.power.consumePayRequest()

    open fun onPowerPayReturned() = container.power.onPayReturned()

    open fun consumeCardBindRequest() = container.card.consumeBindRequest()

    /**
     * 解绑：容器负责校园卡 / 电费 / 澡堂 / 统一身份 / 查寝，这里补上「卡片自动刷新」开关。
     */
    open fun unbindCard() {
        container.campus.unbind()
        _state.update { it.copy(cardRefresh = it.cardRefresh.copy(enabled = false)) }
    }

    // ------------------------------------------------------------------ 自动登录凭证转发

    open fun saveEduAuto(account: String, password: String) = container.eduAuth.saveAuto(account, password)

    open fun saveEduLocal(account: String, password: String) = container.eduAuth.saveLocalOnly(account, password)

    open fun disableEduAuto() = container.eduAuth.disableAuto()

    open fun saveSsoAuto(account: String, password: String) = container.sso.save(account, password)

    open fun setSsoAutoLogin(on: Boolean) = container.sso.setAutoLogin(on)

    open fun simulateSsoOffline() = container.campus.simulateOffline()

    open fun testSsoAutoLogin() = container.campus.testAutoLogin()

    open fun disableSsoAuto() = container.sso.clearCredentials()

    // ------------------------------------------------------------------ 定时刷新

    /** 定时刷新开关。scope 只有 `edu` / `card` 两种，两套账户各一套。 */
    open fun setAutoRefresh(scope: String, on: Boolean) = autoRefreshScheduler.setEnabled(scope, on)

    /** 改间隔。改完重新计时，避免刚改完就立刻触发一次。 */
    open fun setAutoRefreshMinutes(scope: String, minutes: Int) = autoRefreshScheduler.setMinutes(scope, minutes)

    /**
     * 记录「设备偏好变过」。
     *
     * 每次改排布 / 定时刷新都调一次，给同步包标 `prefAt`。它不参与自动合并
     * （偏好没有可靠的合并规则），只让界面能说清「云端那份设置是什么时候的」。
     */
    private fun touchPrefs() {
        store.preference.prefAt = System.currentTimeMillis()
    }

    // ------------------------------------------------------------------ 路由与页面排布

    open fun setRoute(route: Route) {
        // 隐藏的页面不能成为当前页：页面内跳转的目标可能刚被用户藏起来
        if (!_state.value.nav.isVisible(route)) return
        if (_route.value == route) return
        _route.value = route
        // 唯一需要连带改教务状态的情况：还没定位到本周时进课表，补一次周次。
        // 其余切页不碰任何状态，避免把「翻页」变成「整页重组」。
        if (route == Route.Week && container.edu.ui.value.weekIndex == 0) {
            container.edu.jumpToToday()
        }
    }

    open fun onRoute(route: Route) = setRoute(route)

    open fun onGradeQuery(query: String) = _state.update { it.copy(gradeQuery = query) }

    /** 「成绩」页切换学期；空串表示回到「全部学期」。 */
    open fun onGradeTerm(code: String) = _state.update { it.copy(gradeTerm = code) }

    /** 外部拉起指定页面（小组件点击、通知点击）。 */
    open fun setRouteHint(routeId: String?) {
        val clean = routeId?.trim()?.takeIf { it.isNotEmpty() } ?: return
        _state.update { it.copy(routeHint = clean) }
    }

    /** 外壳跳完页之后把提示清掉，避免重建时又跳一次。 */
    open fun consumeRouteHint() {
        if (_state.value.routeHint != null) {
            _state.update { it.copy(routeHint = null) }
        }
    }

    /* ---- 导航排布 ---------------------------------------------------- */

    /** 把某一页上移 / 下移一格。越界时什么也不做。 */
    open fun moveRoute(route: Route, up: Boolean) = updateNav { it.moved(route, up) }

    /** 显示 / 隐藏某一页。设置页不参与隐藏，调用会被 [NavLayout.withVisible] 挡回。 */
    open fun setRouteVisible(route: Route, visible: Boolean) = updateNav { it.withVisible(route, visible) }

    /** 恢复默认顺序，并把藏起来的页面全部放出来。 */
    open fun resetNav() = updateNav { NavLayout.Default }

    /**
     * 排布变更的统一出口：先落盘、再改状态、最后把当前页挪出被隐藏的那一页。
     *
     * 三步的顺序不能换：若先改状态，[setRoute] 里那句「不可见就返回」会把跳转吃掉，
     * 界面就停在刚被藏起来的那一页上，而 dock 里已经没有它的入口了 —— 只能靠侧滑找回。
     */
    private fun updateNav(block: (NavLayout) -> NavLayout) {
        val next = block(_state.value.nav)
        if (next == _state.value.nav) return
        store.preference.navOrder = next.encodeOrder()
        touchPrefs()
        store.preference.navHidden = next.encodeHidden()
        _state.update { it.copy(nav = next) }
        if (!next.isVisible(_route.value)) {
            next.visible.firstOrNull()?.let { _route.value = it }
        }
    }

    /* ---- 概览卡片排布 ------------------------------------------------ */

    /** 把某张卡上移 / 下移一格。 */
    open fun moveOverviewSection(section: OverviewSection, up: Boolean) =
        updateOverview { it.moved(section, up) }

    /** 显示 / 隐藏某张卡。最后一张关不掉，调用会被 [OverviewLayout.withVisible] 挡回。 */
    open fun setOverviewSectionVisible(section: OverviewSection, visible: Boolean) =
        updateOverview { it.withVisible(section, visible) }

    /** 恢复默认顺序，并把藏起来的卡全部放出来。 */
    open fun resetOverview() = updateOverview { OverviewLayout.Default }

    /**
     * 卡片排布变更的统一出口：先落盘再改状态。
     *
     * 与 [updateNav] 不同，这里不用管当前页 —— 卡片排布不影响路由，
     * 概览页就地重组，用户拖上去的那张卡立刻出现在新位置。
     */
    private fun updateOverview(block: (OverviewLayout) -> OverviewLayout) {
        val next = block(_state.value.overview)
        if (next == _state.value.overview) return
        store.preference.overviewOrder = next.encodeOrder()
        touchPrefs()
        store.preference.overviewHidden = next.encodeHidden()
        _state.update { it.copy(overview = next) }
    }

    open fun consumeToast() = _state.update { it.copy(toast = null) }

    open fun dismissToast(message: String?) =
        _state.update { if (it.toast == message) it.copy(toast = null) else it }

    // ------------------------------------------------------------------ 网盘导入后的界面重读

    /** 手动考试改了要立刻按开关推一次同步包（别等下一次刷新）。 */
    private fun onExamDataChanged() = container.dav.uploadIfConfigured()

    /**
     * 网盘导入完成：磁盘上的快照、手动考试、校园卡、偏好全换了，整份重读。
     */
    private fun reloadAfterDavImport() {
        container.edu.onDavImported()
        container.exams.reload()
        container.card.reload()
        container.appearance.reload()
        applyStoredLayout()
        // 导进来的页面排布可能把当前页藏了，落到第一个可见页
        if (!_state.value.nav.isVisible(_route.value)) {
            _state.value.nav.visible.firstOrNull()?.let { _route.value = it }
        }
    }

    /** 静默兜底补回了数据：只重读内容，登录阶段与只读态不动（用户没做过任何操作）。 */
    private fun reloadAfterDavFallback() {
        container.edu.onDavFallback()
        container.exams.reload()
        container.card.reload()
        container.appearance.reload()
        applyStoredLayout()
    }

    /**
     * 从磁盘把**排布**还原进 [UiState]，WebDAV 导入/兜底复用同一份逻辑。
     *
     * 只剩导航与概览卡片两件：外观与称呼在 `AppearanceController` 里，那边有自己的
     * `reload()`；教务内容在 `EduController` 里，走 `onDavImported` / `onDavFallback`。
     */
    private fun applyStoredLayout() = _state.update {
        it.copy(
            nav = NavLayout.parse(store.preference.navOrder, store.preference.navHidden),
            overview = OverviewLayout.parse(store.preference.overviewOrder, store.preference.overviewHidden),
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
