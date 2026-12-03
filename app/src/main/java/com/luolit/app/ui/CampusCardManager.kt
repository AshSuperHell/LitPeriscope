package com.luolit.app.ui

import android.webkit.CookieManager
import com.luolit.app.data.ApiException
import com.luolit.app.data.AuthLog
import com.luolit.app.data.CardApi
import com.luolit.app.data.CardService
import com.luolit.app.data.CasAutoAuth
import com.luolit.app.data.CasSso
import com.luolit.app.data.PowerForecast
import com.luolit.app.data.SecretStore
import com.luolit.app.data.Store
import com.luolit.app.data.ZhydService
import com.luolit.app.data.ZhydWebSession
import com.luolit.app.login.WebSession
import com.luolit.app.notify.KeepAliveScheduler
import com.luolit.app.notify.PowerAlertChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 统一身份域下的校园卡与寝室电费状态管理器。
 */
internal class CampusCardManager(
    private val store: Store,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<UiState>,
    private val sessionGen: () -> Int,
    private val onUploadIfConfigured: () -> Unit,
) {

    fun loadCard(): CardUi = readCard(store)

    fun loadPower(): PowerUi = readPower(store)

    companion object {
        fun readCard(store: Store): CardUi = CardUi(
            bound = store.cardBound,
            balance = store.cardBalance,
            name = store.cardName,
            cardNo = store.cardNo,
            department = store.cardDept,
            validUntil = store.cardValid,
            at = store.cardAt,
        )

        fun readSsoAuto(store: Store): EduAutoUi = EduAutoUi(
            enabled = store.secrets.has(SecretStore.Scope.Sso),
            autoLogin = store.ssoAutoLoginOn,
            blockedReason = store.ssoAutoBlockedReason,
        )

        fun readPower(store: Store): PowerUi {
            val daily = store.readPowerDaily()
            val history = store.readPowerHistory()
            val est = PowerForecast.estimateBest(daily, history, store.powerKwh.toDoubleOrNull())
            return PowerUi(
                building = store.powerBuilding,
                room = store.powerRoom,
                kwh = store.powerKwh,
                money = store.powerMoney,
                subsidy = store.powerSubsidy,
                subsidyMoney = store.powerSubsidyMoney,
                at = store.powerAt,
                dailyKwh = est.dailyKwh,
                daysLeft = est.daysLeft,
                depleteDate = est.depleteDate,
                forecastText = est.summary,
                sampleCount = est.sampleCount,
                recentUsage = daily.take(30),
            )
        }
    }

    fun requestBind() = state.update {
        it.copy(card = it.card.copy(bindRequest = it.card.bindRequest + 1))
    }

    fun consumeBindRequest() = state.update {
        it.copy(card = it.card.copy(bindRequest = 0L))
    }

    private fun idsKeysInWebView(): String = AuthLog.cookieKeys(CasSso.readIdsCookie())

    private fun currentSsoAuto(
        testBusy: Boolean = state.value.ssoAuto.testBusy,
        testOk: Boolean? = state.value.ssoAuto.testOk,
        testMessage: String? = state.value.ssoAuto.testMessage,
    ): EduAutoUi = readSsoAuto(store).copy(
        testBusy = testBusy,
        testOk = testOk,
        testMessage = testMessage,
    )

    fun onCardCookie(cookie: String?) {
        if (!CardApi.hasSession(cookie)) return
        AuthLog.record("CardMgr", "bound cookie=${AuthLog.cookieKeys(cookie)} ids=${idsKeysInWebView()}")
        store.cardCookie = cookie!!
        store.cardEverBound = true
        store.ssoAutoBlockedReason = ""
        store.ssoAutoLastFailAt = 0L
        runCatching { KeepAliveScheduler.sync(store.appContext, store) }
        state.update {
            it.copy(
                card = it.card.copy(bound = true, busy = true, error = null),
                ssoAuto = currentSsoAuto(),
            )
        }
        fetchCard()
        fetchPower()
    }

    fun refreshCard() {
        if (!store.cardBound) {
            AuthLog.record("CardMgr", "refreshCard -> not bound, opening login")
            requestBind()
            return
        }
        if (state.value.card.busy) return
        state.update { it.copy(card = it.card.copy(busy = true, error = null)) }
        fetchCard()
    }

    fun failAuth(reasonMessage: String? = null) {
        AuthLog.record("CardMgr", "failAuth ids=${idsKeysInWebView()}")
        store.cardCookie = ""
        val fallbackMsg = if (store.ssoAutoBlockedReason.isNotBlank()) {
            CasAutoAuth.blockedMessage(store.ssoAutoBlockedReason)
        } else {
            "登录已失效，请到设置里重新登录"
        }
        state.update {
            it.copy(
                card = it.card.copy(
                    bound = false,
                    busy = false,
                    error = reasonMessage?.takeIf { m -> m.isNotBlank() } ?: fallbackMsg,
                ),
                ssoAuto = currentSsoAuto(),
            )
        }
    }

    fun fetchCard() {
        val cookie = store.cardCookie
        val gen = sessionGen()
        val idsCookie = CasSso.readIdsCookie()
        scope.launch {
            try {
                val info = fetchOrRenewCard(cookie, idsCookie)
                if (gen != sessionGen()) return@launch
                withContext(Dispatchers.IO) {
                    store.cardBalance = info.balance
                    store.cardName = info.name
                    store.cardNo = info.cardNo
                    store.cardDept = info.department
                    store.cardValid = info.validUntil
                    if (info.waterOpenId.isNotBlank()) store.cardWaterOpenId = info.waterOpenId
                    store.cardAt = System.currentTimeMillis()
                }
                if (gen != sessionGen()) return@launch
                state.update {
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
                        ssoAuto = currentSsoAuto(),
                    )
                }
                runCatching { KeepAliveScheduler.sync(store.appContext, store) }
                onUploadIfConfigured()
            } catch (e: ApiException) {
                if (gen != sessionGen()) return@launch
                state.update { it.copy(ssoAuto = currentSsoAuto()) }
                if (e.auth) {
                    failAuth(e.message)
                } else {
                    state.update {
                        it.copy(card = it.card.copy(busy = false, error = e.message ?: "读取余额失败"))
                    }
                }
            }
        }
    }

    /**
     * 先用当前 `ecard` 会话读余额；若提示会话过期（`auth = true`），仅在 `ids.lit.edu.cn`
     * 仍有有效 `TGC` 时走隐身 WebView 静默换取新 `JSESSIONID`，不触发动态验证码；无 `TGC` 时直接短路返回失效。
     */
    suspend fun fetchOrRenewCard(cookie: String, idsCookie: String): CardApi.CardInfo {
        if (cookie.isNotBlank()) {
            val first = runCatching { withContext(Dispatchers.IO) { CardService.fetch(cookie) } }
            first.getOrNull()?.let {
                if (it.waterOpenId.isNotBlank()) {
                    withContext(Dispatchers.IO) { store.cardWaterOpenId = it.waterOpenId }
                }
                return it
            }
            val failure = first.exceptionOrNull()
            if ((failure as? ApiException)?.auth != true) {
                throw failure ?: ApiException(false, "读取余额失败")
            }
        }
        return CasSso.withCardRenewLock {
            // 等待锁期间可能刚被保活探针或其他刷新换回了新 cookie，先复用一次避免重复开 WebView
            val latestCookie = withContext(Dispatchers.IO) { store.cardCookie }
            if (latestCookie.isNotBlank() && latestCookie != cookie) {
                val retry = runCatching { withContext(Dispatchers.IO) { CardService.fetch(latestCookie) } }
                retry.getOrNull()?.let {
                    if (it.waterOpenId.isNotBlank()) {
                        withContext(Dispatchers.IO) { store.cardWaterOpenId = it.waterOpenId }
                    }
                    return@withCardRenewLock it
                }
                val retryErr = retry.exceptionOrNull()
                if ((retryErr as? ApiException)?.auth != true) {
                    throw retryErr ?: ApiException(false, "读取余额失败")
                }
            }
            val latestIds = CasSso.readIdsCookie().ifBlank { idsCookie }
            val silentCookie = if (CasSso.hasTgc(latestIds)) {
                CasSso.obtainSessionWeb(
                    context = store.appContext,
                    homeUrl = CardApi.HOME,
                    targetHost = "ecard.lit.edu.cn",
                    fallbackCookieUrl = CardApi.BASE,
                    logTag = "CardWeb",
                )
            } else {
                AuthLog.record("CardMgr", "renew skip: no TGC ids=${AuthLog.cookieKeys(latestIds)}")
                null
            }

            val finalCookie = silentCookie ?: when (
                val autoRes = CasAutoAuth.tryAutoLoginIfEnabled(store.appContext, store, bypassCooldown = true)
            ) {
                is CasAutoAuth.Result.Success -> autoRes.ecardCookie
                is CasAutoAuth.Result.DynamicCodeRequired -> throw ApiException(true, autoRes.message)
                is CasAutoAuth.Result.BadCredentials -> throw ApiException(true, autoRes.message)
                is CasAutoAuth.Result.Failed -> throw ApiException(true, autoRes.message)
                is CasAutoAuth.Result.Skipped -> {
                    val blocked = store.ssoAutoBlockedReason
                    val msg = if (blocked.isNotBlank()) CasAutoAuth.blockedMessage(blocked) else "校园卡登录已失效，请重新绑定"
                    throw ApiException(true, msg)
                }
            }
            withContext(Dispatchers.IO) {
                store.cardCookie = finalCookie
                store.cardEverBound = true
            }
            AuthLog.record("CardMgr", "silent renew ok cookie=${AuthLog.cookieKeys(finalCookie)}")
            val info = withContext(Dispatchers.IO) { CardService.fetch(finalCookie) }
            if (info.waterOpenId.isNotBlank()) {
                withContext(Dispatchers.IO) { store.cardWaterOpenId = info.waterOpenId }
            }
            info
        }
    }

    fun fetchPower() {
        if (state.value.power.busy) return
        val gen = sessionGen()
        val saved = store.zhydCookie
        val idsCookie = CasSso.readIdsCookie()
        val hasTgc = CasSso.hasTgc(idsCookie)
        val webPowerCookie = runCatching {
            CookieManager.getInstance().getCookie("http://${ZhydService.HOST}/zhyd/")
        }.getOrNull().orEmpty()
        var cookie = when {
            saved.isNotBlank() -> saved
            hasTgc && webPowerCookie.contains("JSESSIONID") -> webPowerCookie
            else -> ""
        }
        if (cookie.isBlank() && !hasTgc && !CasAutoAuth.canAttempt(store)) {
            AuthLog.record("PowerMgr", "fetchPower skip: no session and no TGC ids=${AuthLog.cookieKeys(idsCookie)}")
            val blocked = store.ssoAutoBlockedReason
            state.update {
                it.copy(
                    power = it.power.copy(
                        busy = false,
                        error = if (blocked.isNotBlank()) CasAutoAuth.blockedMessage(blocked) else "统一身份未登录，请重新绑定校园卡",
                    ),
                )
            }
            return
        }
        AuthLog.record(
            "PowerMgr",
            "fetchPower start saved=${AuthLog.cookieKeys(saved)} web=${AuthLog.cookieKeys(webPowerCookie)} ids=${AuthLog.cookieKeys(idsCookie)}",
        )
        state.update { it.copy(power = it.power.copy(busy = true, error = null)) }
        scope.launch {
            try {
                var info: ZhydService.PowerInfo? = null
                if (cookie.isNotBlank()) {
                    val attempt = runCatching { withContext(Dispatchers.IO) { ZhydService.fetch(cookie) } }
                    info = attempt.getOrNull()
                    val failure = attempt.exceptionOrNull()
                    if (info == null && (failure as? ApiException)?.auth != true) {
                        throw failure ?: ApiException(false, "读取电费失败")
                    }
                }
                if (info == null) {
                    val staleCookie = cookie
                    val (renewedCookie, renewedInfo) = CasSso.withPowerRenewLock {
                        val latestCookie = withContext(Dispatchers.IO) { store.zhydCookie }
                        if (latestCookie.isNotBlank() && latestCookie != staleCookie) {
                            val retry = runCatching { withContext(Dispatchers.IO) { ZhydService.fetch(latestCookie) } }
                            retry.getOrNull()?.let { return@withPowerRenewLock latestCookie to it }
                            val retryErr = retry.exceptionOrNull()
                            if ((retryErr as? ApiException)?.auth != true) {
                                throw retryErr ?: ApiException(false, "读取电费失败")
                            }
                        }
                        val latestIds = CasSso.readIdsCookie()
                        var session = if (CasSso.hasTgc(latestIds)) {
                            ZhydWebSession.obtain(store.appContext)
                        } else {
                            AuthLog.record("PowerMgr", "renew skip: no TGC ids=${AuthLog.cookieKeys(latestIds)}")
                            null
                        }
                        if (session == null) {
                            when (val autoRes = CasAutoAuth.tryAutoLoginIfEnabled(store.appContext, store, bypassCooldown = true)) {
                                is CasAutoAuth.Result.Success -> {
                                    session = ZhydWebSession.obtain(store.appContext)
                                }
                                is CasAutoAuth.Result.DynamicCodeRequired -> throw ApiException(true, autoRes.message)
                                is CasAutoAuth.Result.BadCredentials -> throw ApiException(true, autoRes.message)
                                is CasAutoAuth.Result.Failed -> throw ApiException(true, autoRes.message)
                                is CasAutoAuth.Result.Skipped -> Unit
                            }
                        }
                        val validSession = session ?: throw ApiException(
                            true,
                            store.ssoAutoBlockedReason.takeIf { it.isNotBlank() }?.let { CasAutoAuth.blockedMessage(it) }
                                ?: "统一身份认证需重新登录",
                        )
                        val fetched = withContext(Dispatchers.IO) { ZhydService.fetch(validSession) }
                        withContext(Dispatchers.IO) { store.zhydCookie = validSession }
                        validSession to fetched
                    }
                    cookie = renewedCookie
                    info = renewedInfo
                }
                if (gen != sessionGen()) return@launch
                val data = info ?: throw ApiException(false, "读取电费失败")
                val at = System.currentTimeMillis()
                val (cachedDaily, needDaily) = withContext(Dispatchers.IO) {
                    val cached = store.readPowerDaily()
                    val need = PowerForecast.shouldFetchDaily(
                        cached = cached,
                        cachedRoom = store.powerDailyRoom,
                        cachedAt = store.powerDailyAt,
                        currentRoom = data.room,
                        nowAt = at,
                    )
                    cached to need
                }
                val fetchedDaily = if (needDaily) {
                    runCatching {
                        withContext(Dispatchers.IO) { ZhydService.fetchDailyHistory(cookie) }
                    }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                val (dailyList, est) = withContext(Dispatchers.IO) {
                    store.zhydCookie = cookie
                    store.powerBuilding = data.building
                    store.powerRoom = data.room
                    store.powerKwh = data.kwh
                    store.powerMoney = data.money
                    store.powerSubsidy = data.subsidy
                    store.powerSubsidyMoney = data.subsidyMoney
                    store.powerAt = at
                    val daily = if (fetchedDaily.isNotEmpty()) {
                        store.writePowerDaily(fetchedDaily, room = data.room, at = at)
                        fetchedDaily
                    } else {
                        cachedDaily
                    }
                    val history = store.recordPowerSample(data, at)
                    PowerAlertChecker.evaluateAndNotify(store.appContext, store, data.kwh, data.room, at)
                    daily to PowerForecast.estimateBest(daily, history, data.kwh.trim().toDoubleOrNull(), nowAt = at)
                }
                if (gen != sessionGen()) return@launch
                state.update {
                    it.copy(
                        power = it.power.copy(
                            building = data.building,
                            room = data.room,
                            kwh = data.kwh,
                            money = data.money,
                            subsidy = data.subsidy,
                            subsidyMoney = data.subsidyMoney,
                            at = at,
                            busy = false,
                            error = null,
                            dailyKwh = est.dailyKwh,
                            daysLeft = est.daysLeft,
                            depleteDate = est.depleteDate,
                            forecastText = est.summary,
                            sampleCount = est.sampleCount,
                            recentUsage = dailyList.take(30),
                        ),
                    )
                }
                AuthLog.record("PowerMgr", "fetchPower ok")
                runCatching { KeepAliveScheduler.sync(store.appContext, store) }
            } catch (e: Exception) {
                if (gen != sessionGen()) return@launch
                val auth = (e as? ApiException)?.auth == true
                AuthLog.record("PowerMgr", "fetchPower failed auth=$auth msg=${e.message}")
                if (auth) store.zhydCookie = ""
                state.update {
                    it.copy(
                        power = it.power.copy(
                            busy = false,
                            error = if (auth) "统一身份未登录，请重新绑定校园卡" else (e.message ?: "读取电费失败"),
                        ),
                    )
                }
            }
        }
    }

    fun saveSsoCredentials(account: String, password: String) {
        val user = account.trim()
        if (user.isEmpty() || password.isEmpty()) {
            state.update { it.copy(ssoAuto = it.ssoAuto.copy(error = "学号和密码都要填")) }
            return
        }
        val gen = sessionGen()
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                store.secrets.remember(SecretStore.Scope.Sso, user, password)
            }
            if (gen != sessionGen()) return@launch
            if (saved) {
                withContext(Dispatchers.IO) {
                    store.ssoAutoBlockedReason = ""
                    store.ssoAutoLastFailAt = 0L
                }
            }
            state.update {
                if (saved) {
                    it.copy(
                        ssoAuto = currentSsoAuto(),
                        toast = "统一身份账号密码已加密存本机（不上传）",
                    )
                } else {
                    it.copy(ssoAuto = it.ssoAuto.copy(error = "这台机器存不了本地加密凭证"))
                }
            }
        }
    }

    fun setSsoAutoLogin(on: Boolean) {
        if (on && !store.secrets.has(SecretStore.Scope.Sso)) {
            state.update {
                it.copy(
                    ssoAuto = currentSsoAuto().copy(error = "请先在下方保存统一身份账号密码"),
                    toast = "请先保存统一身份账号密码",
                )
            }
            return
        }
        store.ssoAutoLoginOn = on
        if (on) {
            store.ssoAutoBlockedReason = ""
            store.ssoAutoLastFailAt = 0L
        }
        state.update {
            it.copy(
                ssoAuto = currentSsoAuto(),
                toast = if (on) "已开启统一身份掉线自动重登（遇动态码停手）" else "已关闭统一身份掉线自动重登",
            )
        }
    }

    /** 仅清掉当前登录态（TGC 与子站 JSESSIONID），保留统一身份账号密码与自动重登配置，方便反复测试掉线恢复。 */
    fun simulateSsoOffline() {
        AuthLog.record("CasTest", "simulate offline (clear cookies, keep Sso creds)")
        store.cardCookie = ""
        store.zhydCookie = ""
        store.ssoAutoBlockedReason = ""
        store.ssoAutoLastFailAt = 0L
        WebSession.clear()
        state.update {
            it.copy(
                card = it.card.copy(bound = false, busy = false, error = "已模拟掉线（保留自动重登凭证）"),
                power = it.power.copy(busy = false, error = "已模拟掉线"),
                ssoAuto = currentSsoAuto(
                    testBusy = false,
                    testOk = null,
                    testMessage = "已清空 TGC 与子站会话（账号密码已保留），可下拉刷新或直接点「模拟掉线并测试重登」",
                ),
                toast = "已模拟掉线（保留账号密码）",
            )
        }
    }

    /** 清空现有会话后立即执行一次完整自动过滑块重登并校验校园卡与电费接口。 */
    fun testSsoAutoLogin() {
        if (state.value.ssoAuto.testBusy) return
        if (!store.secrets.has(SecretStore.Scope.Sso)) {
            state.update {
                it.copy(
                    ssoAuto = currentSsoAuto(
                        testBusy = false,
                        testOk = false,
                        testMessage = "请先在上方保存统一身份账号密码",
                    ).copy(error = "请先在上方保存统一身份账号密码"),
                    toast = "请先保存统一身份账号密码",
                )
            }
            return
        }
        val gen = sessionGen()
        val t0 = System.currentTimeMillis()
        AuthLog.record("CasTest", "start clear-and-relogin")
        store.cardCookie = ""
        store.zhydCookie = ""
        store.ssoAutoBlockedReason = ""
        store.ssoAutoLastFailAt = 0L
        WebSession.clear()
        state.update {
            it.copy(
                card = it.card.copy(bound = false, busy = true, error = null),
                power = it.power.copy(busy = true, error = null),
                ssoAuto = currentSsoAuto(
                    testBusy = true,
                    testOk = null,
                    testMessage = "已清空当前会话，正在自动过滑块重登…",
                ).copy(error = null),
            )
        }
        scope.launch {
            val res = CasAutoAuth.tryAutoLoginIfEnabled(
                context = store.appContext,
                store = store,
                timeoutMs = 18_000L,
                bypassCooldown = true,
                force = true,
            )
            if (gen != sessionGen()) return@launch
            when (res) {
                is CasAutoAuth.Result.Success -> {
                    val cardRes = runCatching { withContext(Dispatchers.IO) { CardService.fetch(res.ecardCookie) } }
                    val cardInfo = cardRes.getOrNull()
                    if (cardInfo != null) {
                        withContext(Dispatchers.IO) {
                            store.cardCookie = res.ecardCookie
                            store.cardEverBound = true
                            store.cardBalance = cardInfo.balance
                            store.cardName = cardInfo.name
                            store.cardNo = cardInfo.cardNo
                            store.cardDept = cardInfo.department
                            store.cardValid = cardInfo.validUntil
                            if (cardInfo.waterOpenId.isNotBlank()) store.cardWaterOpenId = cardInfo.waterOpenId
                            store.cardAt = System.currentTimeMillis()
                        }
                    }
                    val zhydCookie = ZhydWebSession.obtain(store.appContext)
                    val powerInfo = if (!zhydCookie.isNullOrBlank()) {
                        runCatching { withContext(Dispatchers.IO) { ZhydService.fetch(zhydCookie) } }.getOrNull()
                    } else {
                        null
                    }
                    if (powerInfo != null && !zhydCookie.isNullOrBlank()) {
                        val at = System.currentTimeMillis()
                        withContext(Dispatchers.IO) {
                            store.zhydCookie = zhydCookie
                            store.powerBuilding = powerInfo.building
                            store.powerRoom = powerInfo.room
                            store.powerKwh = powerInfo.kwh
                            store.powerMoney = powerInfo.money
                            store.powerSubsidy = powerInfo.subsidy
                            store.powerSubsidyMoney = powerInfo.subsidyMoney
                            store.powerAt = at
                            store.recordPowerSample(powerInfo, at)
                        }
                    }
                    if (gen != sessionGen()) return@launch
                    val ms = System.currentTimeMillis() - t0
                    val ok = cardInfo != null
                    val cardSummary = if (cardInfo != null) "校园卡 ¥${cardInfo.balance}" else "校园卡验证失败"
                    val powerSummary = if (powerInfo != null) "电费 ${powerInfo.kwh}度" else "电费未拉取"
                    val msg = "${if (ok) "重登成功" else "拿到会话但验卡失败"}（${"%.1f".format(ms / 1000.0)}s）：$cardSummary · $powerSummary"
                    AuthLog.record("CasTest", "done ok=$ok ms=$ms card=${cardInfo != null} zhyd=${powerInfo != null}")
                    if (ok) runCatching { KeepAliveScheduler.sync(store.appContext, store) }
                    state.update {
                        it.copy(
                            card = readCard(store).copy(
                                bound = ok,
                                busy = false,
                                error = cardRes.exceptionOrNull()?.message,
                            ),
                            power = readPower(store).copy(
                                busy = false,
                                error = if (powerInfo == null) "电费拉取失败" else null,
                            ),
                            ssoAuto = currentSsoAuto(
                                testBusy = false,
                                testOk = ok,
                                testMessage = msg,
                            ),
                            toast = if (ok) "自动重登测试成功" else "重登后验卡失败",
                        )
                    }
                }
                else -> {
                    val ms = System.currentTimeMillis() - t0
                    val err = when (res) {
                        is CasAutoAuth.Result.DynamicCodeRequired -> res.message
                        is CasAutoAuth.Result.BadCredentials -> res.message
                        is CasAutoAuth.Result.Failed -> res.message
                        is CasAutoAuth.Result.Skipped -> "跳过：${res.reason}"
                        is CasAutoAuth.Result.Success -> ""
                    }
                    AuthLog.record("CasTest", "failed ms=$ms err=$err")
                    state.update {
                        it.copy(
                            card = readCard(store).copy(bound = false, busy = false, error = err),
                            power = readPower(store).copy(busy = false, error = err),
                            ssoAuto = currentSsoAuto(
                                testBusy = false,
                                testOk = false,
                                testMessage = "重登失败（${"%.1f".format(ms / 1000.0)}s）：$err",
                            ),
                            toast = err,
                        )
                    }
                }
            }
        }
    }

    fun clearSsoCredentials() {
        store.ssoAutoLoginOn = false
        store.ssoAutoBlockedReason = ""
        store.ssoAutoLastFailAt = 0L
        scope.launch(Dispatchers.IO) { store.secrets.forget(SecretStore.Scope.Sso) }
        state.update {
            it.copy(
                ssoAuto = EduAutoUi(),
                toast = "已清除统一身份本地账号密码",
            )
        }
    }

    fun unbind() {
        AuthLog.record("CardMgr", "unbind card & power")
        store.clearCard()
        store.clearPower()
        store.clearCheckin()
        WebSession.clear()
        store.ssoAutoLoginOn = false
        scope.launch(Dispatchers.IO) { store.secrets.forget(SecretStore.Scope.Sso) }
        store.autoCardRefreshOn = false
        state.update {
            it.copy(
                card = CardUi(),
                power = PowerUi(),
                bath = BathUi(),
                ssoAuto = EduAutoUi(),
                cardRefresh = it.cardRefresh.copy(enabled = false),
                toast = "已解绑校园卡",
            )
        }
    }
}
