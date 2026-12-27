package com.luolit.app.data.edu

import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.jw.DataService
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.core.data.security.SecretStore
import com.luolit.app.core.data.sync.SyncCard
import com.luolit.app.core.data.sync.SyncChannel
import com.luolit.app.core.model.shouldAutoRefreshOnStart
import com.luolit.app.core.model.Snapshot
import com.luolit.app.data.AppEvents
import com.luolit.app.data.CasAutoAuth
import com.luolit.app.data.CasSso
import com.luolit.app.data.SessionGate
import com.luolit.app.data.Store
import com.luolit.app.data.campus.CardController
import com.luolit.app.data.campus.PowerController
import com.luolit.app.data.campus.SsoController
import com.luolit.app.data.checkin.CheckinController
import com.luolit.app.data.dav.DavController
import com.luolit.app.data.hasCampusIdentity
import com.luolit.app.data.settings.NotifyController
import com.luolit.app.model.EduUiState
import com.luolit.app.model.Phase
import com.luolit.app.model.RefreshMark
import com.luolit.app.notify.ClassReminderScheduler
import com.luolit.app.notify.KeepAliveScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

//拉到之后顺手推到 WebDAV（如果用户开了自动上传），保证云端永远是最新一份。
class EduController(
    private val store: Store,
    private val events: AppEvents,
    private val gate: SessionGate,
    private val scope: CoroutineScope,
    private val card: CardController,
    private val power: PowerController,
    private val dav: DavController,
    private val sso: SsoController,
    private val notify: NotifyController,
    private val auth: EduAuthController,
    private val fetchEdu: suspend (String) -> DataService.RefreshResult = { cookie ->
        withContext(Dispatchers.IO) { DataService.build(cookie) }
    },
) {

    private val _ui = MutableStateFlow(EduUiState())
    val ui: StateFlow<EduUiState> = _ui.asStateFlow()

    var onCardStale: () -> Unit = {}

    var onPowerStale: () -> Unit = {}

    var onCheckinStale: () -> Unit = {}

    private val refreshingGeneration = AtomicInteger(-1)

    private val hasEduSession: Boolean get() = store.session.loggedIn

    fun canRefreshEdu(): Boolean = hasEduSession || auth.canAutoLogin()

    private var clearMarkJob: Job? = null


    //restore 只读缓存，不能挡住首帧。
    fun restore() {
        val snapshot = store.readSnapshot()
        val loggedIn = store.session.loggedIn
        val now = System.currentTimeMillis()
        val cardAgeMin = if (store.cardAt > 0L) (now - store.cardAt) / 60_000 else -1L
        val powerAgeMin = if (store.powerAt > 0L) (now - store.powerAt) / 60_000 else -1L
        val idsCookie = CasSso.readIdsCookie()
        val idsKeys = AuthLog.cookieKeys(idsCookie)
        AuthLog.record(
            "Restore",
            "cardBound=${store.session.cardBound} cardEver=${store.session.cardEverBound} zhydBound=${store.session.zhydBound} " +
                "cardAgeMin=$cardAgeMin powerAgeMin=$powerAgeMin ids=$idsKeys " +
                "ecard=${AuthLog.cookieKeys(store.session.cardCookie)} zhyd=${AuthLog.cookieKeys(store.session.zhydCookie)}",
        )
        val expired = store.session.sessionExpired && snapshot != null
        //唯一的例外是根本没有缓存：那种情况界面是空的，不刷就只能显示 「加载中」，用户会以为坏了。
        val ageSeconds = if (snapshot != null) (System.currentTimeMillis() - store.dataAt) / 1000 else null
        val willRefresh = (loggedIn && store.session.eduCachePending) || shouldAutoRefreshOnStart(
            loggedIn = loggedIn,
            hasSnapshot = snapshot != null,
            autoRefreshOn = store.preference.autoEduRefreshOn,
            ageSeconds = ageSeconds,
        )
        _ui.update {
            when {
                loggedIn && snapshot != null -> it.copy(
                    phase = Phase.Ready,
                    snapshot = snapshot,
                    readOnly = store.session.eduCachePending,
                    everExpired = false,
                    lastSyncAt = store.dataAt,
                    weekIndex = weekIndexOfToday(snapshot),
                )
                loggedIn -> it.copy(phase = Phase.Loading)
                snapshot != null -> it.copy(
                    phase = Phase.Ready,
                    snapshot = snapshot,
                    readOnly = true,
                    everExpired = expired,
                    lastSyncAt = store.dataAt,
                    weekIndex = weekIndexOfToday(snapshot),
                )
                else -> it.copy(phase = Phase.NeedLogin, readOnly = false)
            }
        }
        if (willRefresh) {
            refresh(
                silent = true,
                onFinished = { changed ->
                    if (changed) dav.autoSync(setOf(SyncChannel.Timetable))
                },
            )
        }
        if (!willRefresh && !loggedIn && auth.canAutoLogin()) auth.retryWithAuto()
        //已经在 refresh 里一起刷过时不要再来一次：两个请求打的是同一个页面。
        val cardCanRenew = store.session.cardEverBound &&
            (CasSso.hasTgc(idsCookie) || CasAutoAuth.canAttempt(store, bypassCooldown = true))
        if (!willRefresh &&
            (
                (store.session.cardBound && System.currentTimeMillis() - store.cardAt > CARD_STALE_MS) ||
                    (!store.session.cardBound && cardCanRenew)
                )
        ) {
            onCardStale()
        }
        if (!willRefresh &&
            System.currentTimeMillis() - store.powerAt > CARD_STALE_MS &&
            (store.session.zhydBound || store.session.cardEverBound)
        ) {
            onPowerStale()
        }
        //避免首页停在昨天的「非考勤日 / 已签到」或一直空白。
        val today = LocalDate.now()
        val checkinStale = !CheckinController.isTodayCache(store.checkinLastDate, store.checkinLastAt, today) ||
            (System.currentTimeMillis() - store.checkinLastAt > CHECKIN_STALE_MS)
        if (store.hasCampusIdentity() && checkinStale) {
            onCheckinStale()
        }

        val missing = buildSet {
            if (snapshot?.data?.weeks.isNullOrEmpty()) add(SyncChannel.Timetable)
            if (store.readManualExams().isEmpty()) add(SyncChannel.Exams)
        }
        if (missing.isNotEmpty()) dav.autoSync(missing)
    }


    fun refresh(
        silent: Boolean = false,
        withCard: Boolean = true,
        onFinished: ((changed: Boolean) -> Unit)? = null,
    ) {
        //连点两下就并发跑两遍，不会更快，只会更容易被学校当成爬虫。
        val gen = gate.current()
        val activeGeneration = refreshingGeneration.getAndUpdate { maxOf(it, gen) }
        if (activeGeneration >= gen) {
            if (activeGeneration == gen && !silent) _ui.update { it.copy(refreshing = true) }
            return
        }
        if (!gate.isCurrent(gen)) {
            refreshingGeneration.compareAndSet(gen, -1)
            return
        }

        if (!silent) {
            _ui.update {
                it.copy(
                    refreshing = true,
                    error = null,
                    refreshMark = RefreshMark.None,
                    refreshReason = null,
                )
            }
        }

        scope.launch {
            try {
                if (!gate.isCurrent(gen)) return@launch
                auth.autoLoginMissing()
                if (!gate.isCurrent(gen)) return@launch

                val cookie = store.session.cookie
                //定时刷新可以只刷教务：这时不要把校园卡的 cookie 带进来，也不要它参与成败判定
                val cardCookie = if (withCard) store.session.cardCookie else ""
                val idsCookie = if (withCard) CasSso.readIdsCookie() else ""
                val hasJw = cookie.isNotBlank()
                val hasCard = withCard && (
                    cardCookie.isNotBlank() ||
                        (store.session.cardEverBound && (CasSso.hasTgc(idsCookie) || CasAutoAuth.canAttempt(store, bypassCooldown = true)))
                    )

                if (!hasJw && !hasCard) {
                    //否则点击后瞬间从 ⟳，Idle，用户以为按钮没反应。
                    //「没有登录态」有两种，用词必须分开（用户明确要求过，别含糊）
                    delay(800)
                    if (!gate.isCurrent(gen)) return@launch
                    val expired = store.session.sessionExpired || store.session.cardEverBound
                    _ui.update {
                        val hasCache = it.snapshot != null
                        it.copy(
                            refreshing = false,
                            readOnly = hasCache,
                            everExpired = expired && hasCache,
                            refreshMark = when {
                                silent -> it.refreshMark
                                expired -> RefreshMark.Warn
                                else -> RefreshMark.Notice
                            },
                            refreshReason = when {
                                silent -> it.refreshReason
                                expired -> "登录已失效"
                                else -> "未登录"
                            },
                        )
                    }
                    if (!silent) clearMarkLater()
                    onFinished?.invoke(false)
                    return@launch
                }

                var jwResult = if (hasJw) {
                    runCatching { fetchEdu(cookie) }
                } else {
                    Result.failure(ApiException(true, "教务未登录"))
                }
                val jwAuthFailed = (jwResult.exceptionOrNull() as? ApiException)?.auth == true
                if (!gate.isCurrent(gen) || (hasJw && store.session.cookie != cookie)) return@launch
                if (hasJw) jwResult.exceptionOrNull()?.let {
                    if (it is CancellationException) throw it
                    AuthLog.record("Refresh", "jwError auth=$jwAuthFailed msg=${it.message}")
                    if (jwAuthFailed && store.session.cookie == cookie) {
                        store.session.expireEduSession()
                    }
                }
                //这两种情况必须分开说，否则「登录过期了，请重新绑定」会被写成「校园卡未绑定」
                val cardEverBound = store.session.cardEverBound
                val cardExpected = withCard && (hasCard || cardEverBound)
                val cardResult = when {
                    hasCard -> runCatching { card.fetchOrRenew(cardCookie, idsCookie) }
                    cardExpected -> Result.failure(ApiException(true, "统一身份登录已失效，请重新登录"))
                    else -> Result.failure(ApiException(false, "校园卡未绑定"))
                }
                val cardOk = cardResult.isSuccess
                //只有真的绑过、且请求返回 auth 错误，才算「登录失效」。
                //不能因为「没发出请求」就把这件事漏掉。
                val cardAuthFailed = cardExpected && (cardResult.exceptionOrNull() as? ApiException)?.auth == true
                //否则「退出登录」与「刷新」撞车时，刚被 clearCard 清掉的余额会在这里被写回去。
                if (!gate.isCurrent(gen)) return@launch
                cardResult.getOrNull()?.let { info ->
                    store.importCard(
                        SyncCard(info.balance, info.name, info.cardNo, info.department, info.validUntil, System.currentTimeMillis()),
                    )
                }
                if (cardAuthFailed) {
                    val idsKeys = AuthLog.cookieKeys(CasSso.readIdsCookie())
                    AuthLog.record("Refresh", "cardAuthFailed ids=$idsKeys")
                    store.session.cardCookie = ""
                } else if (hasCard && !cardOk) {
                    AuthLog.record("Refresh", "cardError=${cardResult.exceptionOrNull()?.message}")
                }

                val snapshot = jwResult.getOrNull()?.let { fetched ->
                    try {
                        fetched.validate()
                        val saved = withContext(Dispatchers.IO) {
                            store.updateSnapshot { cached ->
                                if (!gate.isCurrent(gen) || store.session.cookie != cookie) {
                                    throw CancellationException()
                                }
                                fetched.withCachedExams(cached)
                            }
                        }
                        if (!gate.isCurrent(gen) || store.session.cookie != cookie) return@launch
                        store.session.eduCachePending = false
                        store.session.sessionExpired = false
                        runCatching { ClassReminderScheduler.sync(store.appContext, store) }
                        saved
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        jwResult = Result.failure(e)
                        null
                    }
                }
                val jwExpected = hasJw || store.session.sessionExpired
                val jwFailed = jwExpected && snapshot == null
                val cardFailed = cardExpected && !cardOk
                val anyFailure = jwFailed || cardFailed
                val anySuccess = (hasJw && snapshot != null) || cardOk

                //错误页整句展示，不要把整句塞进胶囊。
                val reason = refreshReasonLabel(
                    jwFailed = jwFailed,
                    cardFailed = cardFailed,
                    jwAuthFailed = jwAuthFailed,
                    cardAuthFailed = cardAuthFailed,
                )
                val detail = buildList {
                    if (jwFailed) jwResult.exceptionOrNull()?.message?.let { add(it) }
                    if (cardFailed) cardResult.exceptionOrNull()?.message?.let { add(it) }
                }.joinToString("；")

                val cached = store.readSnapshot()
                _ui.update {
                    val hasCache = cached != null
                    it.copy(
                        //这时该给错误页（可重试），而不是把登录门再推到他脸上。
                        phase = when {
                            anySuccess || hasCache -> Phase.Ready
                            jwAuthFailed || !store.session.loggedIn -> Phase.NeedLogin
                            else -> Phase.Failed
                        },
                        snapshot = cached,
                        refreshing = false,
                        error = if (anyFailure) detail.ifBlank { reason } else null,
                        readOnly = hasCache && (jwFailed || !hasEduSession || store.session.eduCachePending),
                        everExpired = when {
                            anySuccess -> false
                            jwAuthFailed -> true
                            else -> it.everExpired
                        },
                        lastSyncAt = store.dataAt,
                        weekIndex = if (cached != it.snapshot) weekIndexOfToday(cached) else it.weekIndex,
                        refreshMark = when {
                            silent -> it.refreshMark
                            anyFailure && anySuccess -> RefreshMark.Partial
                            anyFailure -> RefreshMark.Warn
                            else -> RefreshMark.Ok
                        },
                        refreshReason = if (silent) it.refreshReason else reason.ifBlank { null },
                    )
                }
                when {
                    cardAuthFailed -> card.onRefreshAuthFailed(cardResult.exceptionOrNull()?.message)
                    cardOk -> card.reload()
                }
                sso.reload()
                if (jwAuthFailed) auth.retryWithAuto(report = !silent)
                if (withCard && (store.session.zhydBound || store.session.cardEverBound)) power.fetch()
                if (!silent) clearMarkLater()
                if (anySuccess) notify.refreshHealth()
                onFinished?.invoke(snapshot != null)
            } finally {
                if (refreshingGeneration.compareAndSet(gen, -1) && gate.isCurrent(gen)) {
                    _ui.update { it.copy(refreshing = false) }
                }
            }
        }
    }

    private fun clearMarkLater() {
        clearMarkJob?.cancel()
        clearMarkJob = scope.launch {
            val hold = when (_ui.value.refreshMark) {
                RefreshMark.Warn, RefreshMark.Notice, RefreshMark.Partial -> 4_000L
                else -> 1_800L
            }
            delay(hold)
            _ui.update {
                it.copy(refreshMark = RefreshMark.None, refreshReason = null)
            }
        }
    }


    var onSessionChanged: () -> Unit = {}

    fun onLoginResult(cookie: String?) {
        if (cookie.isNullOrBlank() || !cookie.contains("JSESSIONID")) {
            if (hasEduSession) return
            //只剩只读数据的人点「重新登录」又取消了：不要把已有数据一起收走
            val hasCache = _ui.value.snapshot != null
            _ui.update {
                if (hasCache) {
                    it.copy(phase = Phase.Ready, readOnly = true)
                } else {
                    it.copy(phase = Phase.NeedLogin)
                }
            }
            events.toast(if (hasCache) "登录没有完成，仍在只读浏览" else "没有拿到登录态，请重试")
            return
        }
        AuthLog.record("EduLogin", "onLoginResult keys=${AuthLog.cookieKeys(cookie)}")
        //换了账号：上一个账号还在飞的刷新结果不能再落到这个账号上
        gate.bump()
        try {
            store.session.startEduSession(cookie)
        } catch (e: java.io.IOException) {
            onSessionChanged()
            _ui.update { it.copy(refreshing = false, error = e.message) }
            events.toast("无法保存教务会话，请重试")
            return
        }
        EduAutoLogin.clear(store)
        onSessionChanged()
        runCatching { KeepAliveScheduler.sync(store.appContext, store) }
        events.toast("登录成功")
        refreshAfterLogin(silent = false)
    }

    fun onLoggedOut() {
        onSessionChanged()
        val hasCache = _ui.value.snapshot != null
        _ui.update {
            it.copy(
                //没有缓存可看时不要硬撑在 Ready：那会停在一张空页面，而且再也没有数据来源
                phase = if (hasCache) Phase.Ready else Phase.NeedLogin,
                readOnly = hasCache,
                everExpired = false,
                refreshing = false,
                refreshMark = RefreshMark.None,
                refreshReason = null,
            )
        }
        events.toast(if (hasCache) "已退出登录，仍可浏览本地数据" else "已退出登录")
    }

    fun resetBusy() {
        clearMarkJob?.cancel()
        _ui.update { it.copy(refreshing = false, refreshMark = RefreshMark.None, refreshReason = null) }
    }

    fun resetToLogin() {
        _ui.value = EduUiState(phase = Phase.NeedLogin)
    }

    fun onAutoLoginSucceeded() {
        onSessionChanged()
        refreshAfterLogin(silent = true)
    }

    private fun refreshAfterLogin(silent: Boolean) {
        clearMarkJob?.cancel()
        val cached = store.readSnapshot()
        _ui.update {
            it.copy(
                phase = if (cached != null) Phase.Ready else Phase.Loading,
                snapshot = cached,
                readOnly = cached != null,
                lastSyncAt = store.dataAt,
                weekIndex = if (cached != it.snapshot) weekIndexOfToday(cached) else it.weekIndex,
                everExpired = false,
                refreshing = false,
                error = null,
                refreshMark = RefreshMark.None,
                refreshReason = null,
            )
        }
        refresh(silent = silent)
    }

    fun reloadFromStore() {
        val snapshot = store.readSnapshot()
        _ui.update {
            it.copy(
                phase = when {
                    snapshot != null -> Phase.Ready
                    store.session.loggedIn -> Phase.Loading
                    else -> Phase.NeedLogin
                },
                snapshot = snapshot,
                readOnly = snapshot != null && (!hasEduSession || store.session.eduCachePending),
                lastSyncAt = store.dataAt,
                weekIndex = snapshot?.let(::weekIndexOfToday) ?: it.weekIndex,
            )
        }
    }


    fun onDavImported() {
        val restored = store.readSnapshot() ?: return
        _ui.update { current ->
            val recovered = current.snapshot == null
            current.copy(
                snapshot = restored,
                weekIndex = if (restored != current.snapshot) weekIndexOfToday(restored) else current.weekIndex,
                phase = Phase.Ready,
                readOnly = !hasEduSession || store.session.eduCachePending || current.readOnly || recovered,
                everExpired = store.session.sessionExpired,
                error = if (recovered) null else current.error,
                refreshMark = if (recovered) RefreshMark.None else current.refreshMark,
                refreshReason = if (recovered) null else current.refreshReason,
                lastSyncAt = store.dataAt,
            )
        }
    }


    fun setWeek(index: Int) = _ui.update {
        val size = it.snapshot?.data?.weeks?.size ?: 0
        if (size == 0) it else it.copy(weekIndex = index.coerceIn(0, size - 1))
    }

    fun jumpToToday() = _ui.update { it.copy(weekIndex = weekIndexOfToday(it.snapshot)) }

    companion object {

        private const val CARD_STALE_MS = 3 * 60 * 60 * 1000L

        private const val CHECKIN_STALE_MS = 30 * 60 * 1000L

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
