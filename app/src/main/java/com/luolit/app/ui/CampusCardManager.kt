package com.luolit.app.ui

import android.webkit.CookieManager
import com.luolit.app.data.ApiException
import com.luolit.app.data.AuthLog
import com.luolit.app.data.CardApi
import com.luolit.app.data.CardService
import com.luolit.app.data.CasSso
import com.luolit.app.data.PowerForecast
import com.luolit.app.data.SecretStore
import com.luolit.app.data.Store
import com.luolit.app.data.ZhydService
import com.luolit.app.data.ZhydWebSession
import com.luolit.app.login.WebSession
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

    fun onCardCookie(cookie: String?) {
        if (!CardApi.hasSession(cookie)) return
        AuthLog.record("CardMgr", "bound cookie=${AuthLog.cookieKeys(cookie)} ids=${idsKeysInWebView()}")
        store.cardCookie = cookie!!
        store.cardEverBound = true
        state.update { it.copy(card = it.card.copy(bound = true, busy = true, error = null)) }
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

    fun failAuth() {
        AuthLog.record("CardMgr", "failAuth ids=${idsKeysInWebView()}")
        store.cardCookie = ""
        state.update {
            it.copy(
                card = it.card.copy(
                    bound = false,
                    busy = false,
                    error = "登录已失效，请到设置里重新登录",
                ),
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
                    )
                }
                onUploadIfConfigured()
            } catch (e: ApiException) {
                if (gen != sessionGen()) return@launch
                if (e.auth) {
                    failAuth()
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
            first.getOrNull()?.let { return it }
            val failure = first.exceptionOrNull()
            if ((failure as? ApiException)?.auth != true) {
                throw failure ?: ApiException(false, "读取余额失败")
            }
        }
        if (!CasSso.hasTgc(idsCookie)) {
            AuthLog.record("CardMgr", "renew skip: no TGC ids=${AuthLog.cookieKeys(idsCookie)}")
            throw ApiException(true, "校园卡登录已失效，请重新绑定")
        }
        val renewed = CasSso.obtainSessionWeb(
            context = store.appContext,
            homeUrl = CardApi.HOME,
            targetHost = "ecard.lit.edu.cn",
            fallbackCookieUrl = CardApi.BASE,
            logTag = "CardWeb",
        ) ?: throw ApiException(true, "校园卡登录已失效，请重新绑定")
        withContext(Dispatchers.IO) {
            store.cardCookie = renewed
            store.cardEverBound = true
        }
        AuthLog.record("CardMgr", "silent renew ok cookie=${AuthLog.cookieKeys(renewed)}")
        return withContext(Dispatchers.IO) { CardService.fetch(renewed) }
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
        if (cookie.isBlank() && !hasTgc) {
            AuthLog.record("PowerMgr", "fetchPower skip: no session and no TGC ids=${AuthLog.cookieKeys(idsCookie)}")
            state.update {
                it.copy(
                    power = it.power.copy(
                        busy = false,
                        error = "统一身份未登录，请重新绑定校园卡",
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
                    if (!hasTgc) {
                        AuthLog.record("PowerMgr", "renew skip: no TGC ids=${AuthLog.cookieKeys(idsCookie)}")
                        throw ApiException(true, "统一身份认证需重新登录")
                    }
                    val session = ZhydWebSession.obtain(store.appContext)
                        ?: throw ApiException(true, "统一身份认证需重新登录")
                    cookie = session
                    info = withContext(Dispatchers.IO) { ZhydService.fetch(cookie) }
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
            state.update {
                if (saved) {
                    it.copy(
                        ssoAuto = EduAutoUi(enabled = true),
                        toast = "统一身份账号密码已加密存本机（不上传）",
                    )
                } else {
                    it.copy(ssoAuto = it.ssoAuto.copy(error = "这台机器存不了本地加密凭证"))
                }
            }
        }
    }

    fun clearSsoCredentials() {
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
        WebSession.clear()
        scope.launch(Dispatchers.IO) { store.secrets.forget(SecretStore.Scope.Sso) }
        store.autoCardRefreshOn = false
        state.update {
            it.copy(
                card = CardUi(),
                power = PowerUi(),
                ssoAuto = EduAutoUi(),
                cardRefresh = it.cardRefresh.copy(enabled = false),
                toast = "已解绑校园卡",
            )
        }
    }
}
