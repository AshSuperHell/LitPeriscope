package com.luolit.app.ui

import com.luolit.app.ui.theme.FontScale
import com.luolit.app.ui.theme.ThemeId
import com.luolit.app.ui.theme.ThemeMode
import com.luolit.app.ui.theme.ThemeSpec
import com.luolit.app.ui.theme.legacyThemeSpec

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.luolit.app.data.ApiException
import com.luolit.app.data.CardApi
import com.luolit.app.data.CardService
import com.luolit.app.data.DataService
import com.luolit.app.data.Exam
import com.luolit.app.data.ManualExam
import com.luolit.app.data.Snapshot
import com.luolit.app.data.Store
import com.luolit.app.data.SyncCodec
import com.luolit.app.data.SyncPayload
import com.luolit.app.data.UpdateChecker
import com.luolit.app.data.UpdateInfo
import com.luolit.app.data.compareVersions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

enum class Phase { Boot, NeedLogin, Loading, Ready, Failed }

/** 刷新按钮的瞬时反馈：空闲 / 成功 / 失败。 */
enum class RefreshMark { None, Success, Failure }

data class UiState(
    val phase: Phase = Phase.Boot,
    val snapshot: Snapshot? = null,
    val error: String? = null,
    val refreshing: Boolean = false,
    /** 主题：模式 + 跟随系统时分别使用的亮色/暗色主题。 */
    val theme: ThemeSpec = ThemeSpec(),
    val fontScale: FontScale = FontScale.Large,
    /** 竖屏 dock 的外观：经典通栏 / 悬浮胶囊。 */
    val dockStyle: DockStyle = DockStyle.Classic,
    /** 触感反馈开关，默认开。关掉后所有点击、长按都不震。 */
    val haptics: Boolean = true,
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
    val weekIndex: Int = 0,
    /** 「考试」页当前选中的学期代码，空串 = 全部学期。 */
    val examTerm: String = "",
    /** 「成绩」页当前选中的学期键，空串 = 全部学期（默认）。 */
    val gradeTerm: String = "",
    val gradeQuery: String = "",
    val lastSyncAt: Long = 0L,
    /**
     * 手动添加的期末考试（专业课）。
     *
     * 教务只发布公共课考试，这份列表是补足它的；显示时与 [snapshot] 里的考次合并。
     * 单独存、单独增删，刷新课表不会把它带走。
     */
    val manualExams: List<Exam> = emptyList(),
    /** 待展示的同步二维码；非空时弹窗。 */
    val syncPayload: SyncPayload? = null,
    /** 扫码导入的结果提示。 */
    val scanMessage: String? = null,
    val scanning: Boolean = false,
    /** 刷新按钮上的成功/失败标记。 */
    val refreshMark: RefreshMark = RefreshMark.None,
    /** 检查更新的状态。 */
    val updateState: UpdateState = UpdateState.Idle,
    /**
     * 登录态已失效，但本地还有缓存：**照常显示数据，只是不能改、不能刷新**。
     *
     * 只有「确实有东西可看」时才进这个状态；一份缓存都没有时仍然只能去登录。
     */
    val readOnly: Boolean = false,
    /**
     * 「该登录了」的计数器。
     *
     * 只读态下点了刷新、加了考试这类需要账号的操作，就把它 +1；外壳监听这个值拉起
     * 登录页。用一个只增不减的计数而不是布尔值，是因为「连续两次点刷新」也要能触发
     * 两次——布尔值第二次不会变化，界面收不到事件。
     */
    val loginRequest: Long = 0L,
    /**
     * 校园卡余额（一校通）。
     *
     * 和教务是两套登录态：这里失效不会影响课表，课表失效也不影响余额 ——
     * 所以它是独立的一块状态，不复用 [readOnly]。
     */
    val card: CardUi = CardUi(),
)

/**
 * 校园卡余额的界面状态。
 *
 * [bound] 指「本机有卡片登录态」；[balance] 为空表示已绑定但还没读到数字。
 * [error] 只在绑定/刷新失败时短暂存在，界面上据此给出「重新绑定」而不是一片空白。
 */
data class CardUi(
    val bound: Boolean = false,
    val balance: String = "",
    val name: String = "",
    val cardNo: String = "",
    val department: String = "",
    val validUntil: String = "",
    val at: Long = 0L,
    val busy: Boolean = false,
    val error: String? = null,
    /** 「该打开绑定页了」的计数器，用法同 [UiState.loginRequest]。 */
    val bindRequest: Long = 0L,
) {
    /** 有数字可显示。 */
    val hasBalance: Boolean get() = balance.isNotBlank()
}

/** 检查更新的四种状态。 */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    /** 已是最新版本。 */
    data object UpToDate : UpdateState
    /** 发现新版本。 */
    data class Available(val info: UpdateInfo) : UpdateState
    data class Failed(val message: String) : UpdateState
}

enum class Route(val label: String) {
    Overview("概览"),
    Week("课表"),
    Exam("考试"),
    Grades("成绩"),
    Settings("设置"),
}

/**
 * 单一状态源：页面只读 [state]，所有动作走这个 ViewModel。
 *
 * 和旧版相比，登录状态不再是「Java 静态变量 + JS 轮询 /api/login/status」，
 * 而是登录页直接把 Cookie 交回来，拿不到就带上原因返回。
 */
open class TaskViewModel(private val store: Store) : ViewModel() {

    private val _state = MutableStateFlow(
        UiState(
            theme = loadTheme(),
            fontScale = FontScale.of(store.fontScale),
            dockStyle = DockStyle.of(store.dockStyle),
            haptics = store.haptics,
            nav = NavLayout.parse(store.navOrder, store.navHidden),
            overview = OverviewLayout.parse(store.overviewOrder, store.overviewHidden),
            manualExams = store.readManualExams(),
            card = loadCard(),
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

    init {
        // 被隐藏的页面不能当启动页：上次若把「概览」藏了，这里落到第一个可见页
        val nav = _state.value.nav
        if (!nav.isVisible(_route.value)) nav.visible.firstOrNull()?.let { _route.value = it }
        restore()
    }

    fun restore() {
        val snapshot = store.readSnapshot()
        val loggedIn = store.loggedIn
        // 失效标记与缓存一起判断：失效过但没缓存（比如清过数据）等于从没登录过
        val expired = store.sessionExpired && snapshot != null
        _state.update {
            when {
                !loggedIn && !expired -> it.copy(phase = Phase.NeedLogin)
                // 登录态失效但缓存还在：进只读，不把人挡在登录门上
                !loggedIn -> it.copy(
                    phase = Phase.Ready,
                    snapshot = snapshot,
                    readOnly = true,
                    lastSyncAt = store.dataAt,
                    weekIndex = weekIndexOfToday(snapshot),
                )
                snapshot != null -> it.copy(
                    phase = Phase.Ready,
                    snapshot = snapshot,
                    lastSyncAt = store.dataAt,
                    weekIndex = weekIndexOfToday(snapshot),
                )
                else -> it.copy(phase = Phase.Loading)
            }
        }
        if (loggedIn && snapshot == null) refresh(silent = true)
        // 只读态不自动重试：cookie 已经清掉了，试也只会再失败一次，白费一次往返
        else if (loggedIn) {
            val age = (System.currentTimeMillis() - store.dataAt) / 1000
            if (age > 300) refresh(silent = true)
        }
        // 校园卡：绑过就顺手更新一次，但只在放了大半天没更新时才拉 ——
        // 每次启动都请求一次，就为了看一眼余额，没必要
        if (store.cardBound && System.currentTimeMillis() - store.cardAt > CARD_STALE_MS) refreshCard()
    }

    open fun setRoute(route: Route) {
        // 隐藏的页面不能成为当前页：页面内跳转的目标可能刚被用户藏起来
        if (!_state.value.nav.isVisible(route)) return
        if (_route.value == route) return
        _route.value = route
        // 唯一需要连带改全局状态的情况：还没定位到本周时进课表，补一次周次。
        // 其余切页不碰 _state，避免把「翻页」变成「整页重组」。
        if (route == Route.Week && _state.value.weekIndex == 0) {
            _state.update { it.copy(weekIndex = weekIndexOfToday(it.snapshot)) }
        }
    }

    open fun onRoute(route: Route) = setRoute(route)

    open fun onGradeQuery(query: String) = _state.update { it.copy(gradeQuery = query) }

    /** 「成绩」页切换学期；空串表示回到「全部学期」。 */
    open fun onGradeTerm(code: String) = _state.update { it.copy(gradeTerm = code) }

    /** 「考试」页切换学期：code 为空串表示全部学期。 */
    open fun onExamTerm(code: String) = _state.update { it.copy(examTerm = code) }

    /**
     * 新增或修改一条手动考试。id 为空视为新增。
     *
     * 直接落盘：这类记录是用户手敲的，丢一次就要重敲一遍，不能等「退出时统一保存」。
     */
    open fun saveManualExam(exam: Exam) {
        if (blockedByReadOnly()) return
        // 用「列表里有没有这个 id」判断新增/修改：id 可能在界面层就已经生成，
        // 拿 exam.id 是否为空当判据会把新增说成「已保存修改」。
        val isNew = _state.value.manualExams.none { it.id == exam.id }
        val entry = exam.copy(id = exam.id.ifBlank { ManualExam.newId() }, manual = true)
        val list = (_state.value.manualExams.filterNot { it.id == entry.id } + entry)
            .sortedWith(compareBy({ it.date }, { it.startMinute }, { it.course }))
        store.writeManualExams(list)
        _state.update {
            it.copy(manualExams = list, toast = if (isNew) "已添加考试" else "已保存修改")
        }
    }

    open fun deleteManualExam(id: String) {
        if (id.isBlank()) return
        if (blockedByReadOnly()) return
        val list = _state.value.manualExams.filterNot { it.id == id }
        store.writeManualExams(list)
        _state.update { it.copy(manualExams = list, toast = "已删除这场考试") }
    }

    /**
     * 只读态下拦下写操作。
     *
     * 只读的边界画在「会改数据」的动作上：新增/删除考试、生成同步码、刷新。
     * 拦下来不是为了刁难，而是这些动作要么改本地数据、要么要账号，做了会让人以为
     * 登录态还好着。**看数据一律不拦**——那正是缓存留着的目的。
     */
    private fun blockedByReadOnly(): Boolean {
        if (!_state.value.readOnly) return false
        _state.update { it.copy(toast = "只读浏览中，重新登录后才能修改") }
        return true
    }

    /** 拉起登录页：只转一次计数，界面监听 [UiState.loginRequest] 去开登录页。 */
    open fun requestLogin() = _state.update { it.copy(loginRequest = it.loginRequest + 1) }

    open fun onWeek(index: Int) = _state.update {
        val size = it.snapshot?.data?.weeks?.size ?: 0
        if (size == 0) it else it.copy(weekIndex = index.coerceIn(0, size - 1))
    }

    open fun jumpToWeekOfToday() = _state.update {
        it.copy(weekIndex = weekIndexOfToday(it.snapshot))
    }

    /** 生成同步二维码。 */
    open fun requestSyncQr() {
        if (blockedByReadOnly()) return
        val cookie = store.cookie
        if (cookie.isBlank()) {
            _state.update { it.copy(toast = "还没有登录，无法生成同步码") }
            return
        }
        val payload = SyncPayload(
            cookie = cookie,
            name = store.userName,
            id = store.userId,
            at = System.currentTimeMillis(),
        )
        _state.update { it.copy(syncPayload = payload) }
    }

    open fun dismissSyncQr() = _state.update { it.copy(syncPayload = null) }

    /** 扫码返回后导入登录态。 */
    open fun onScanResult(text: String?) {
        _state.update { it.copy(scanning = false) }
        if (text.isNullOrBlank()) {
            _state.update { it.copy(scanMessage = "已取消扫码") }
            return
        }
        val payload = SyncCodec.decode(text)
        if (payload == null) {
            _state.update { it.copy(scanMessage = "不是有效的洛理Lite同步码") }
            return
        }
        if (payload.isExpired()) {
            _state.update { it.copy(scanMessage = "同步码已过期，请在原设备上重新生成") }
            return
        }
        store.cookie = payload.cookie
        store.sessionExpired = false
        store.clearData()
        _state.update {
            it.copy(
                phase = Phase.Loading,
                snapshot = null,
                readOnly = false,
                scanMessage = "已导入登录态，正在读取…",
                toast = "同步成功",
            )
        }
        refresh(silent = true)
    }

    open fun setScanning(value: Boolean) = _state.update { it.copy(scanning = value) }

    // ------------------------------------------------------------------ 校园卡

    /** 从存储里恢复卡片状态；余额数字和 cookie 的生命周期不一致，各读各的。 */
    private fun loadCard(): CardUi = CardUi(
        bound = store.cardBound,
        // 登录态失效后 cookie 会被清掉，但**上次读到的余额留着**：
        // 一个明确标了「上次更新于…」的旧数字，比一片空白有用
        balance = store.cardBalance,
        name = store.cardName,
        cardNo = store.cardNo,
        department = store.cardDept,
        validUntil = store.cardValid,
        at = store.cardAt,
    )

    /**
     * 请求绑定：只把计数器 +1，由外壳去拉起 [com.luolit.app.login.CardLoginActivity]。
     *
     * 页面不该自己持有 ActivityResultLauncher —— 概览和设置两处入口都要绑定，
     * 各写一份就会有两套结果处理。
     */
    open fun requestCardBind() = _state.update {
        it.copy(card = it.card.copy(error = null, bindRequest = it.card.bindRequest + 1))
    }

    /** 绑定页回来了。null = 用户取消，什么都不做。 */
    open fun onCardCookie(cookie: String?) {
        if (!CardApi.hasSession(cookie)) return
        store.cardCookie = cookie!!
        _state.update { it.copy(card = it.card.copy(bound = true, busy = true, error = null)) }
        fetchCard()
    }

    /** 概览卡片上的刷新角标 / 设置页的「刷新余额」。 */
    open fun refreshCard() {
        // 没绑定时这个动作等价于「去绑定」，而不是弹一句「请先绑定」让用户再点一次
        if (!store.cardBound) {
            requestCardBind()
            return
        }
        if (_state.value.card.busy) return
        _state.update { it.copy(card = it.card.copy(busy = true, error = null)) }
        fetchCard()
    }

    private fun fetchCard() {
        val cookie = store.cardCookie
        viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) { CardService.fetch(cookie) }
                withContext(Dispatchers.IO) {
                    store.cardBalance = info.balance
                    store.cardName = info.name
                    store.cardNo = info.cardNo
                    store.cardDept = info.department
                    store.cardValid = info.validUntil
                    store.cardAt = System.currentTimeMillis()
                }
                _state.update {
                    it.copy(
                        card = it.card.copy(
                            bound = true,
                            balance = info.balance,
                            name = info.name,
                            cardNo = info.cardNo,
                            department = info.department,
                            validUntil = info.validUntil,
                            at = store.cardAt,
                            busy = false,
                            error = null,
                        ),
                    )
                }
            } catch (e: ApiException) {
                if (e.auth) {
                    // 卡片登录态失效：清 cookie、**留数字**，界面上给「重新绑定」
                    store.cardCookie = ""
                    _state.update {
                        it.copy(
                            card = it.card.copy(
                                bound = false,
                                busy = false,
                                error = e.message ?: "校园卡登录已失效，请重新绑定",
                            ),
                        )
                    }
                } else {
                    _state.update {
                        it.copy(card = it.card.copy(busy = false, error = e.message ?: "读取余额失败"))
                    }
                }
            }
        }
    }

    /** 解绑：cookie 和余额一起清掉。 */
    open fun unbindCard() {
        store.clearCard()
        // bindRequest 要原样带出来：清零后下次再绑定会重新回到 1，
        // 而外壳的 LaunchedEffect 认的是「值变了」，同一个值不会再触发一次
        _state.update { it.copy(card = CardUi(bindRequest = it.card.bindRequest), toast = "已解绑校园卡") }
    }

    /**
     * 读取主题配置。旧版本只存了一个 `theme` 字符串，第一次启动时翻译成新结构并落盘，
     * 之后不再走迁移分支。
     */
    private fun loadTheme(): ThemeSpec {
        if (store.themeMode.isBlank()) {
            val migrated = legacyThemeSpec(store.legacyTheme)
            store.themeMode = migrated.mode.name
            store.themeLight = migrated.light.name
            store.themeDark = migrated.dark.name
            store.clearLegacyTheme()
            return migrated
        }
        return ThemeSpec(
            mode = ThemeMode.of(store.themeMode),
            light = ThemeId.ofLight(store.themeLight),
            dark = ThemeId.ofDark(store.themeDark),
        )
    }

    open fun setThemeMode(mode: ThemeMode) {
        store.themeMode = mode.name
        _state.update { it.copy(theme = it.theme.copy(mode = mode)) }
    }

    /**
     * 选中某套配色。
     *
     * 固定模式下顺手把模式切到与所选配色一致的深浅——否则点了亮色主题却毫无变化，
     * 用户会以为点坏了。跟随系统模式下只改「该深浅时用哪套」，不影响当前显示。
     */
    open fun pickTheme(id: ThemeId) {
        val current = _state.value.theme
        val mode = when {
            current.mode == ThemeMode.System -> current.mode
            else -> if (id.dark) ThemeMode.Dark else ThemeMode.Light
        }
        val next = if (id.dark) {
            current.copy(mode = mode, dark = id)
        } else {
            current.copy(mode = mode, light = id)
        }
        store.themeMode = next.mode.name
        if (id.dark) store.themeDark = id.name else store.themeLight = id.name
        _state.update { it.copy(theme = next) }
    }

    open fun setFontScale(value: FontScale) {
        store.fontScale = value.name
        _state.update { it.copy(fontScale = value) }
    }

    /** dock 外观是设备偏好，切换后立即落盘，不必等退出。 */
    open fun setDockStyle(style: DockStyle) {
        store.dockStyle = style.name
        _state.update { it.copy(dockStyle = style) }
    }

    /** 触感反馈同样是设备偏好：开关一拨，下一次点击就生效。 */
    open fun setHaptics(on: Boolean) {
        store.haptics = on
        _state.update { it.copy(haptics = on) }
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
        store.navOrder = next.encodeOrder()
        store.navHidden = next.encodeHidden()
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
        store.overviewOrder = next.encodeOrder()
        store.overviewHidden = next.encodeHidden()
        _state.update { it.copy(overview = next) }
    }

    open fun consumeToast() = _state.update { it.copy(toast = null) }

    /** 手动检查更新：拉 Gitee Releases，与当前版本比较。 */
    open fun checkUpdate(currentVersion: String) {
        _state.update { it.copy(updateState = UpdateState.Checking) }
        viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) { UpdateChecker.latest() }
                if (info == null) {
                    _state.update {
                        it.copy(updateState = UpdateState.Failed("还没有发布过版本"))
                    }
                    return@launch
                }
                _state.update {
                    it.copy(
                        updateState = if (compareVersions(info.version, currentVersion) > 0) {
                            UpdateState.Available(info)
                        } else {
                            UpdateState.UpToDate
                        },
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(updateState = UpdateState.Failed(e.message ?: "检查更新失败"))
                }
            }
        }
    }

    open fun dismissUpdateState() = _state.update { it.copy(updateState = UpdateState.Idle) }

    open fun onLoginResult(cookie: String?) {
        if (cookie.isNullOrBlank() || !cookie.contains("JSESSIONID")) {
            // 只剩只读数据的人点「重新登录」又取消了：不要把已有数据一起收走
            _state.update {
                if (it.snapshot != null) {
                    it.copy(
                        phase = Phase.Ready,
                        readOnly = true,
                        toast = "登录没有完成，仍在只读浏览",
                    )
                } else {
                    it.copy(phase = Phase.NeedLogin, toast = "没有拿到登录态，请重试")
                }
            }
            return
        }
        store.cookie = cookie
        store.sessionExpired = false
        store.clearData()
        _state.update {
            it.copy(phase = Phase.Loading, snapshot = null, readOnly = false, toast = "登录成功")
        }
        refresh(silent = true)
    }

    open fun logout() {
        val theme = _state.value.theme
        val fontScale = _state.value.fontScale
        val dockStyle = _state.value.dockStyle
        val nav = _state.value.nav
        val overview = _state.value.overview
        val haptics = _state.value.haptics
        store.clearAll()
        // 页面排布也是设备偏好，不跟着账号走；被藏起来的概览不能当退出后的落脚点
        _route.value = nav.visible.firstOrNull() ?: Route.Overview
        // 主题、字号、dock 样式、触感、页面与卡片排布都是设备偏好，不该跟着账号一起被清掉
        _state.update {
            UiState(
                phase = Phase.NeedLogin,
                theme = theme,
                fontScale = fontScale,
                dockStyle = dockStyle,
                haptics = haptics,
                nav = nav,
                overview = overview,
                toast = "已退出登录",
            )
        }
    }

    open fun refresh(silent: Boolean = false) {
        val cookie = store.cookie
        if (cookie.isBlank()) {
            // 没有 cookie 但还有缓存 = 登录态失效后的只读态：刷不了，直接给登录入口。
            // 一份缓存都没有才是真的从没登录过，回登录门。
            if (_state.value.snapshot != null) {
                _state.update { it.copy(readOnly = true, refreshing = false) }
                requestLogin()
            } else {
                _state.update { it.copy(phase = Phase.NeedLogin, refreshing = false) }
            }
            return
        }
        _state.update { it.copy(refreshing = true, error = null, refreshMark = RefreshMark.None) }
        viewModelScope.launch {
            try {
                val snapshot = withContext(Dispatchers.IO) { DataService.build(cookie) }
                withContext(Dispatchers.IO) { store.writeSnapshot(snapshot) }
                store.sessionExpired = false
                _state.update {
                    it.copy(
                        phase = Phase.Ready,
                        snapshot = snapshot,
                        refreshing = false,
                        error = null,
                        readOnly = false,
                        lastSyncAt = System.currentTimeMillis(),
                        weekIndex = weekIndexOfToday(snapshot),
                        // 成功不再弹 snackbar，按钮自己变对号
                        refreshMark = RefreshMark.Success,
                    )
                }
                clearMarkLater()
            } catch (e: ApiException) {
                if (e.auth) {
                    // 登录态失效：**不动数据**。
                    //
                    // 这里原本是 clearCookie + clearData + 跳登录门，代价是用户一觉醒来
                    // 打开 App 只剩一个登录页，连昨天的课表都看不到。现在保留快照，
                    // 转成只读浏览：能看、不能改，点刷新就引导重新登录。
                    store.clearCookie()
                    store.sessionExpired = true
                    val hasData = _state.value.snapshot != null
                    _state.update {
                        it.copy(
                            phase = if (hasData) Phase.Ready else Phase.NeedLogin,
                            readOnly = hasData,
                            refreshing = false,
                            error = null,
                            refreshMark = RefreshMark.Failure,
                            toast = if (hasData) {
                                "登录态已失效，已切换到只读浏览"
                            } else {
                                e.message ?: "登录态已失效，请重新登录"
                            },
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            phase = if (it.snapshot != null) Phase.Ready else Phase.Failed,
                            refreshing = false,
                            error = e.message,
                            refreshMark = RefreshMark.Failure,
                        )
                    }
                }
                clearMarkLater()
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        phase = if (it.snapshot != null) Phase.Ready else Phase.Failed,
                        refreshing = false,
                        error = e.message ?: "未知错误",
                        refreshMark = RefreshMark.Failure,
                    )
                }
                clearMarkLater()
            }
        }
    }

    /** 成功/失败标记停留 2 秒后自动回到普通图标。 */
    private fun clearMarkLater() {
        viewModelScope.launch {
            delay(2000)
            _state.update { it.copy(refreshMark = RefreshMark.None) }
        }
    }

    open fun dismissToast(message: String?) =
        _state.update { if (it.toast == message) it.copy(toast = null) else it }

    companion object {
        /** 卡片余额多久算「旧」：超过就顺手在启动时拉一次。 */
        private const val CARD_STALE_MS = 3 * 60 * 60 * 1000L

        fun factory(store: Store) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = TaskViewModel(store) as T
        }

        fun weekIndexOfToday(snapshot: Snapshot?): Int {
            val data = snapshot?.data ?: return 0
            if (data.weeks.isEmpty()) return 0
            val byCurrent = data.weeks.indexOfFirst { it.no == data.currentWeek }
            if (byCurrent >= 0) return byCurrent
            val today = LocalDate.now().toString()
            val byDate = data.weeks.indexOfFirst { week -> week.days.any { it.date == today } }
            return if (byDate >= 0) byDate else 0
        }
    }
}
