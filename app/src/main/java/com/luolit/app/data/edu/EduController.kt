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

/**
 * 教务数据块：快照刷新、登录/退出后的阶段流转，其余所有块（校园卡、考试、查寝、
 * 网盘兜底）都建立在它写下的会话与数据之上。
 *
 * **刷新的顺序约定**：教务 + 一卡通都是「实时账户」，谁还活着就用谁拉最新数据；
 * 拉到之后顺手推到 WebDAV（如果用户开了自动上传），保证云端永远是最新一份。
 * 两个账户都失效/没登录时，才落到 WebDAV —— 那是兜底，不是默认路径。
 *
 * **越界处用回调交接**（与 `DavController.onImported` 同一套做法，可变字段而非
 * 构造参数，因为容器先于界面创建）：
 *  - 启动时校园卡 / 电费「放了半天没更新」要顺手刷一次 —— [onCardStale] / [onPowerStale]；
 *  - 启动时校园卡 / 电费放久了没更新，要顺手刷一次 —— [onCardStale] / [onPowerStale]。
 */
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

    /** 启动时校园卡放了半天没更新：顺手刷一次余额。 */
    var onCardStale: () -> Unit = {}

    /** 启动时电费放了半天没更新：顺手拉一次读数。 */
    var onPowerStale: () -> Unit = {}

    /** 启动时查寝缓存跨天或放久了没更新：顺手拉一次今日查寝状态。 */
    var onCheckinStale: () -> Unit = {}

    /** 同一会话只跑一次刷新。登录换代后可以立即开始首次刷新。 */
    private val refreshingGeneration = AtomicInteger(-1)

    private val hasEduSession: Boolean get() = store.session.loggedIn

    fun canRefreshEdu(): Boolean = hasEduSession || auth.canAutoLogin()

    /** 上一次「几秒后收回刷新标记」的协程，新的标记出现时要把旧的取消掉。 */
    private var clearMarkJob: Job? = null

    // ------------------------------------------------------------------ 启动恢复

    /**
     * 启动恢复：读盘决定进哪个阶段，顺手补一次错过刷新的数据。
     *
     * **顺序敏感**：先定阶段（让首屏立刻有东西画），再决定补刷 —— 补刷是异步的，
     * 不能挡住首帧。
     */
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
        // 失效标记与缓存一起判断：失效过但没缓存（比如清过数据）等于从没登录过
        val expired = store.session.sessionExpired && snapshot != null
        /*
         * 这次启动会不会自动刷一次。
         *
         * **必须由「自动刷新」开关决定**：那是设置里用户自己拨的开关，默认关。
         * 以前这里只看「缓存超过 5 分钟」，等于每次打开 App 都会悄悄打一遍教务，
         * 用户明明关掉了自动刷新也照刷 —— 开关形同虚设。
         *
         * 唯一的例外是**根本没有缓存**：那种情况界面是空的，不刷就只能显示
         * 「加载中」，用户会以为坏了。这不是「自动刷新」，是首次加载。
         *
         * 判据在 [shouldAutoRefreshOnStart] 里，单测钉住。
         */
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
                // **有缓存、没登录态 = 只读浏览**，不管这个「没登录」是教务判失效，
                // 还是用户自己点的退出。旧实现只在「失效过」时认这条，于是同一个
                // 状态在退出后能看、重启后又被打回登录门，缓存等于白留。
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
        /*
         * 启动刷新（只在「自动刷新」开着时才走到这里，见上面的 [willRefresh]）。
         *
         * 刷完把课表那一路同步上去：这是**定时/自动刷新**，用户没有主动下拉，
         * 所以只处理课表 —— 考试与设置不会因为一次后台刷新而改变。
         */
        if (willRefresh) {
            refresh(
                silent = true,
                onFinished = { changed ->
                    if (changed) dav.autoSync(setOf(SyncChannel.Timetable))
                },
            )
        }
        // 会话丢失但本机仍存有教务凭证（未主动退出）：启动时静默补登一次。
        if (!willRefresh && !loggedIn && auth.canAutoLogin()) auth.retryWithAuto()
        // 校园卡：绑过且数据陈旧或会话已清空时顺手更新/静默续登一次，
        // 已经在 refresh 里一起刷过时不要再来一次：两个请求打的是同一个页面。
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
        // 电费同理：有电费会话就刷新它；从没取过但绑过统一身份时也试一次
        // （第一次拿不到会话会写回错误，不会把校园卡判失效）
        if (!willRefresh &&
            System.currentTimeMillis() - store.powerAt > CARD_STALE_MS &&
            (store.session.zhydBound || store.session.cardEverBound)
        ) {
            onPowerStale()
        }
        // 查寝：有统一身份时，只要还没拉过今天的查寝状态或距上次已超 30 分钟就顺手补刷，
        // 避免首页停在昨天的「非考勤日 / 已签到」或一直空白。
        val today = LocalDate.now()
        val checkinStale = !CheckinController.isTodayCache(store.checkinLastDate, store.checkinLastAt, today) ||
            (System.currentTimeMillis() - store.checkinLastAt > CHECKIN_STALE_MS)
        if (store.hasCampusIdentity() && checkinStale) {
            onCheckinStale()
        }

        // 统一身份不做开机静默重登：失效后由用户去设置里手动登录。
        //
        // **本机缺数据时就该从网盘补一次。**
        //
        // 一台没登录教务的设备（平板、备用机）拿不到任何官网数据，网盘是它唯一的来源。
        // 以前这里只同步课表，于是考试永远是空的 —— 云端 4 场，页面上一场都没有，
        // 而用户完全看不出是「少同步了一路」。
        //
        // 分别检查快照里的课表和独立存放的手动考试。
        // 设置不在这里补：它需要用户二选一，开机就弹框太打扰。
        val missing = buildSet {
            if (snapshot?.data?.weeks.isNullOrEmpty()) add(SyncChannel.Timetable)
            if (store.readManualExams().isEmpty()) add(SyncChannel.Exams)
        }
        if (missing.isNotEmpty()) dav.autoSync(missing)
    }

    // ------------------------------------------------------------------ 刷新

    /**
     * 刷新。
     *
     * **状态机**（[RefreshMark]）：
     *  - 任一账户能刷成功 → [RefreshMark.Ok]（对号）
     *  - **登录过但失效**（异常）→ [RefreshMark.Warn]（黄三角 + 展开原因）
     *  - 从没登录过、也没缓存 → 不算异常，回登录门
     *
     * [onFinished] 在刷新**真正跑完之后**调用，参数是这次有没有刷到新内容。
     * 需要「刷完再同步网盘」的调用方传它，而不是先调 [refresh] 再立刻 `autoSync`
     * —— 后者只有 1.5 秒防抖，教务那边还没回来，同步会把**旧课表**传上去。
     */
    fun refresh(
        silent: Boolean = false,
        withCard: Boolean = true,
        onFinished: ((changed: Boolean) -> Unit)? = null,
    ) {
        // **互斥**：一次刷新要串行打几十个接口（枚举学期 + 每学期一次日历 + 成绩），
        // 连点两下就并发跑两遍，不会更快，只会更容易被学校当成爬虫。
        //
        // 被挡下的若是手动点击，至少要把转圈点亮 —— 启动时那次静默刷新可能正在跑，
        // 用户这时点刷新，如果一点反馈都没有，看上去就是「按钮坏了」。收尾由正在
        // 跑的那次负责（它结束时会写 refreshing = false）。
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

        // silent = 启动 / 登录后的自动刷新：**不点亮按钮、不弹黄三角**。
        // 不区分的话，每次冷启动都会先闪一圈「更新中」，再闪一条「登录态已失效」，
        // 而用户既没点刷新、也没做错什么。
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
                // 刷新时先给「该登录但会话已失效」的账户一次静默登录机会。
                // 用户主动退出后凭证已被清掉，因此这里不会把账户又登回去。
                auth.autoLoginMissing()
                if (!gate.isCurrent(gen)) return@launch

                val cookie = store.session.cookie
                // 定时刷新可以只刷教务：这时不要把校园卡的 cookie 带进来，也不要它参与成败判定
                val cardCookie = if (withCard) store.session.cardCookie else ""
                val idsCookie = if (withCard) CasSso.readIdsCookie() else ""
                val hasJw = cookie.isNotBlank()
                val hasCard = withCard && (
                    cardCookie.isNotBlank() ||
                        (store.session.cardEverBound && (CasSso.hasTgc(idsCookie) || CasAutoAuth.canAttempt(store, bypassCooldown = true)))
                    )

                if (!hasJw && !hasCard) {
                    // 两个账户都没有：**故意延迟 800ms 再切状态** —— 让「转圈」至少可见一下。
                    // 否则点击后瞬间从 ⟳ → Idle，用户以为按钮没反应。
                    //
                    // 「没有登录态」有两种，用词必须分开（用户明确要求过，别含糊）：
                    //  - **登录已失效**：服务端把 cookie 判掉了（sessionExpired / 绑过卡却读不到余额）；
                    //  - **未登录**：本机根本没有登录数据 —— 主动退出、从没登录、刚解绑。
                    delay(800)
                    // 这 800ms 里用户可能已经登录成功：那就别再按「没登录」写状态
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
                            // **手动刷新一定要给一句原因**：主动退出后下拉，旧实现转一圈
                            // 就没了，用户完全不知道「为什么没更新」。
                            refreshReason = when {
                                silent -> it.refreshReason
                                expired -> "登录已失效"
                                else -> "未登录"
                            },
                        )
                    }
                    // 教务失效时不再读云端兜底：课表本来就是官网数据，本地那份仍在；
                    // 同步包里也不再装快照，读了也补不回课表。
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
                // 拉数据这段时间里用户退出了：这次结果已经作废，别往盘上写
                if (!gate.isCurrent(gen) || (hasJw && store.session.cookie != cookie)) return@launch
                if (hasJw) jwResult.exceptionOrNull()?.let {
                    if (it is CancellationException) throw it
                    AuthLog.record("Refresh", "jwError auth=$jwAuthFailed msg=${it.message}")
                    if (jwAuthFailed && store.session.cookie == cookie) {
                        store.session.expireEduSession()
                    }
                }
                // 一卡通单独刷余额（不管教务成败）。先走 fetchOrRenew 尝试 CAS 静默续签；
                // 若仍提示 auth = true，**保留异常**，让界面能如实检测到「登录失效」。
                //
                // 「这台设备绑过卡」和「现在还有能用的会话」是两件事：cookie 被服务端判掉、
                // TGC 也没了之后，`hasCard` 就是 false —— 但用户明明绑过、余额还挂在首页上。
                // 这两种情况必须分开说，否则「登录过期了，请重新绑定」会被写成「校园卡未绑定」，
                // 用户以为自己的卡被解绑了。
                val cardEverBound = store.session.cardEverBound
                val cardExpected = withCard && (hasCard || cardEverBound)
                val cardResult = when {
                    hasCard -> runCatching { card.fetchOrRenew(cardCookie, idsCookie) }
                    // 绑过但会话没了：这是**登录失效**，标 auth=true 让 `refreshReasonLabel`
                    // 说出「统一身份需登录」，而不是含糊的「刷新失败」。
                    cardExpected -> Result.failure(ApiException(true, "统一身份登录已失效，请重新登录"))
                    // 「从未绑定」不是「登录失效」，用 auth=false 免得被算进 cardAuthFailed
                    else -> Result.failure(ApiException(false, "校园卡未绑定"))
                }
                val cardOk = cardResult.isSuccess
                // 只有真的绑过、且请求返回 auth 错误，才算「登录失效」。
                // `cardExpected` 也算：绑过卡的设备连 cookie 都没了，同样是登录失效，
                // 不能因为「没发出请求」就把这件事漏掉。
                val cardAuthFailed = cardExpected && (cardResult.exceptionOrNull() as? ApiException)?.auth == true
                // 卡片也请求完了，再确认一次代际。**落盘统一放到这道检查之后**：
                // 否则「退出登录」与「刷新」撞车时，刚被 clearCard 清掉的余额会在这里被写回去。
                if (!gate.isCurrent(gen)) return@launch
                cardResult.getOrNull()?.let { info ->
                    store.importCard(
                        SyncCard(info.balance, info.name, info.cardNo, info.department, info.validUntil, System.currentTimeMillis()),
                    )
                }
                if (cardAuthFailed) {
                    val idsKeys = AuthLog.cookieKeys(CasSso.readIdsCookie())
                    AuthLog.record("Refresh", "cardAuthFailed ids=$idsKeys")
                    // 和 fetchCard() 保持一致：清 cookie、留余额数字、界面给「重新绑定」
                    store.session.cardCookie = ""
                } else if (hasCard && !cardOk) {
                    AuthLog.record("Refresh", "cardError=${cardResult.exceptionOrNull()?.message}")
                }

                // **状态判定：只看「期望登录」的账户，它们这次全刷成功才对号；
                // 只要有一个期望登录的账户刷失败，就 ⚠ 黄三角 + 原因。**
                //
                // 「期望登录」≠「当前有 cookie」：账户失效后 cookie 当场被清掉，
                // 如果只看 cookie，失效的账户会被当成「从未登录」排除在判定外，
                // 剩下那个账户的成功就把失效的事盖成对勾了。所以：
                //  - 教务：有 cookie 或 sessionExpired=true（失效标记还在）都算期望登录；
                //  - 一卡通：有 cookie 或 cardEverBound=true（这台设备绑过）都算期望登录。
                // 用户主动退出/解绑会把标记清掉，那时才算「真的没登录」。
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
                // cardExpected 已在上面算过（判 cardResult 时就要用），这里不再重复
                val jwFailed = jwExpected && snapshot == null
                val cardFailed = cardExpected && !cardOk
                val anyFailure = jwFailed || cardFailed
                val anySuccess = (hasJw && snapshot != null) || cardOk

                // 刷新胶囊是「从图标左边长出来的一句话」，宽度有限：这里只放结论
                // （映射见 [refreshReasonLabel]）。具体异常（HTTP 码、超时页面）留在 [detail]，
                // 由错误页整句摊开 —— 旧实现把「教务登录已失效，请重新登录」直接塞进胶囊，
                // 在平板上会一路顶到屏幕左边，还夹着不该出现的动作提示。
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
                        // **登录成功 ≠ 这次一定拉到了数据**。教务刚登录完就赶上网络抖动时，
                        // 旧写法 `anySuccess || hasSnapshot` 会把人送回登录门 —— 用户刚从
                        // 登录页回来，又要再输一次密码。cookie 还在就说明登录是成功的，
                        // 这时该给错误页（可重试），而不是把登录门再推到他脸上。
                        phase = when {
                            anySuccess || hasCache -> Phase.Ready
                            jwAuthFailed || !store.session.loggedIn -> Phase.NeedLogin
                            else -> Phase.Failed
                        },
                        snapshot = cached,
                        refreshing = false,
                        error = if (anyFailure) detail.ifBlank { reason } else null,
                        // 只读 = 「没有可用登录态」或「这次没刷到，数据不是实时」；
                        // 有缓存才有得看，没缓存时只读没有意义。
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
                            // 一半成功、一半失败：既不是对号也不是「刷新失败」。
                            // 先说「更新了一部分」，具体哪个账户没成放到副标题里。
                            anyFailure && anySuccess -> RefreshMark.Partial
                            anyFailure -> RefreshMark.Warn
                            else -> RefreshMark.Ok
                        },
                        refreshReason = if (silent) it.refreshReason else reason.ifBlank { null },
                    )
                }
                // 一卡通失效/成功状态**当场落地**，不用等用户进设置再点一次刷新
                when {
                    cardAuthFailed -> card.onRefreshAuthFailed(cardResult.exceptionOrNull()?.message)
                    cardOk -> card.reload()
                }
                sso.reload()
                // 教务 cookie 被服务端判掉：允许自动重登就静默重登一次，
                // 成功后会自己再跑一遍刷新，把这次该拿的数据补回来。
                if (jwAuthFailed) auth.retryWithAuto(report = !silent)
                // 电费与校园卡同源（统一身份认证）：这次带上了卡这一侧，就顺手把电费也续上
                if (withCard && (store.session.zhydBound || store.session.cardEverBound)) power.fetch()
                // 校园卡会话失效不自动重登：状态里已经提示去设置手动登录
                if (!silent) clearMarkLater()
                // 刷到了新内容就告诉界面刷新状态。
                //
                // **这里不再自己调 `dav.autoSync()`**：教务刷新会在启动、下拉、定时任务里
                // 各跑一遍，把它无条件接上网盘同步就等于「打开 App 就同步」。
                // 要不要同步由调用方决定，并通过 [onFinished] 在刷完之后再说 ——
                // 这样同步看到的是**这一轮的新数据**，不是上一轮的旧课表。
                if (anySuccess) notify.refreshHealth()
                // 两个已登录账户都失败时不再读云端兜底：课表、余额这些官网能重新拉，
                // 同步包里只有手动考试与设置，救不了「看不到课表」这件事。
                onFinished?.invoke(snapshot != null)
            } finally {
                if (refreshingGeneration.compareAndSet(gen, -1) && gate.isCurrent(gen)) {
                    _ui.update { it.copy(refreshing = false) }
                }
            }
        }
    }

    /** 标记停留 1.8~4 秒后回到普通图标。 */
    private fun clearMarkLater() {
        // 上一次的收尾还在等，就先取消：连续两次刷新时，先启动的那个协程
        // 会在 2 秒后把后一次刚点亮的标记清掉，看着像「第二次点击没生效」。
        clearMarkJob?.cancel()
        clearMarkJob = scope.launch {
            // 对号只需要证明「回来了」，1.8 秒足够；带原因的提示要读完那句话，给 4 秒。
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

    // ------------------------------------------------------------------ 登录与退出

    /**
     * 登录页把 Cookie 交回来：拿到就换账号重刷，没拿到按「有没有缓存」分别处理。
     */
    var onSessionChanged: () -> Unit = {}

    fun onLoginResult(cookie: String?) {
        if (cookie.isNullOrBlank() || !cookie.contains("JSESSIONID")) {
            if (hasEduSession) return
            // 只剩只读数据的人点「重新登录」又取消了：不要把已有数据一起收走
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
        // 换了账号：上一个账号还在飞的刷新结果不能再落到这个账号上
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
        events.toast("登录成功")
        refreshAfterLogin(silent = false)
    }

    /**
     * 「退出登录」之后的状态收尾（账号与凭证的清理由外壳负责，那里要同时动
     * 校园卡 / 电费 / 澡堂 / 统一身份四块）。
     *
     * 有缓存就留在 Ready + 只读：用户说过「有 webdav 还是能用的」。
     */
    fun onLoggedOut() {
        onSessionChanged()
        val hasCache = _ui.value.snapshot != null
        _ui.update {
            it.copy(
                // 没有缓存可看时不要硬撑在 Ready：那会停在一张空页面，而且再也没有数据来源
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

    /** 「完全退出」之后的状态收尾：回到初始登录门，快照与刷新反馈一并清掉。 */
    fun resetToLogin() {
        _ui.value = EduUiState(phase = Phase.NeedLogin)
    }

    /**
     * 保存并验证教务凭证后，保留已有缓存并补一次静默刷新。
     * 会话写入与代际推进由 `EduAuthController` 负责，这里只管界面阶段。
     */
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

    /**
     * 成绩 Repository 等其他数据源写入快照后，重新同步只读状态与结算时间。
     */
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

    // ------------------------------------------------------------------ 网盘导入的界面收尾

    /**
     * 网盘导入完成：磁盘上的快照换了，重读内容与只读态。
     *
     * 「从没登录过、也没有缓存」时导入成功要顺手把登录门放行 —— 这正是这个入口存在的
     * 意义：换手机之后不用先登录教务就能把数据搬过来。放行后进只读态，因为登录态还是没有。
     * （考试 / 校园卡 / 外观 / 导航排布的重读由外壳在同一回调里完成。）
     */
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

    // ------------------------------------------------------------------ 界面动作

    /** 课表页切周。快照还没到（size=0）时不动，等恢复完自然会定位到本周。 */
    fun setWeek(index: Int) = _ui.update {
        val size = it.snapshot?.data?.weeks?.size ?: 0
        if (size == 0) it else it.copy(weekIndex = index.coerceIn(0, size - 1))
    }

    /** 回到今天所在的那一周。 */
    fun jumpToToday() = _ui.update { it.copy(weekIndex = weekIndexOfToday(it.snapshot)) }

    companion object {

        /** 卡片余额多久算「旧」：超过就顺手在启动时拉一次。 */
        private const val CARD_STALE_MS = 3 * 60 * 60 * 1000L

        /** 查寝状态多久算「旧」：超过 30 分钟或跨天就在启动时顺手刷新。 */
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
