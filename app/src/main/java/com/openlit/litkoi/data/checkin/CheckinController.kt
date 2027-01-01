package com.openlit.litkoi.data.checkin

import android.webkit.CookieManager
import com.openlit.litkoi.core.data.campus.XsfwService
import com.openlit.litkoi.core.data.jw.AuthLog
import com.openlit.litkoi.core.data.net.ApiException
import com.openlit.litkoi.data.AppEvent
import com.openlit.litkoi.data.AppEvents
import com.openlit.litkoi.data.CasAutoAuth
import com.openlit.litkoi.data.CasSso
import com.openlit.litkoi.data.DeviceLocation
import com.openlit.litkoi.data.SessionGate
import com.openlit.litkoi.data.Store
import com.openlit.litkoi.data.XsfwWebSession
import com.openlit.litkoi.data.campus.skippedRenewException
import com.openlit.litkoi.data.hasCampusIdentity
import com.openlit.litkoi.model.CheckinUiState
import com.openlit.litkoi.notify.AppNotifier
import com.openlit.litkoi.notify.CheckinReminderScheduler
import com.openlit.litkoi.notify.KeepAliveScheduler
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CheckinController(
    private val store: Store,
    private val events: AppEvents,
    private val gate: SessionGate,
    private val scope: CoroutineScope,
) {

    @Volatile
    private var cachedPoints: List<XsfwService.CheckinPoint> = emptyList()

    private val _ui = MutableStateFlow(initialUi())
    val ui: StateFlow<CheckinUiState> = _ui.asStateFlow()

    private fun initialUi(): CheckinUiState = readCachedState(store)

    fun reload() {
        val disk = readCachedState(store)
        _ui.update { cur ->
            if (!disk.loaded && cur.loaded && isSameLocalDay(cur.at, LocalDate.now())) {
                cur.copy(bound = disk.bound)
            } else {
                disk.copy(
                    nearestName = cur.nearestName,
                    distanceMeters = cur.distanceMeters,
                    allowMeters = cur.allowMeters,
                    inRange = cur.inRange,
                    accuracyMeters = cur.accuracyMeters,
                )
            }
        }
    }

    fun reset() {
        AppNotifier.cancelCheckin(store.appContext)
        cachedPoints = emptyList()
        _ui.value = initialUi()
    }

    fun resetBusy() {
        _ui.update { it.copy(busy = false, locating = false, signing = false) }
    }

    fun dismissMessage() {
        if (_ui.value.message == null) return
        _ui.update { it.copy(message = null, messageErr = false) }
    }

    fun requestOpenWeb() {
        events.emit(AppEvent.OpenWeb(XsfwService.SERVICE_URL, tag = "checkin"))
    }

    fun onWebFinished(updated: Boolean) {
        if (updated) runCatching { KeepAliveScheduler.sync(store.appContext, store) }
        refreshStatus(withLocation = DeviceLocation.hasPermission(store.appContext))
    }

    fun refreshStatus(withLocation: Boolean = false) {
        val cur = _ui.value
        if (cur.busy || cur.signing) return
        //没有任何统一身份时不要发请求：fetchOrRenewStatus 最终只会拿到一个 auth 失败
        if (!store.hasCampusIdentity()) {
            _ui.update { it.copy(bound = false, error = null) }
            return
        }
        val gen = gate.current()
        val today = LocalDate.now()
        _ui.update { state ->
            //刷新开始前先清掉跨天旧态，避免这次刷新失败时界面继续拿着昨天状态误导用户。
            val staleDay = state.loaded && !isTodayCache(state.kqrq, state.at, today)
            if (staleDay) {
                state.copy(
                    busy = true,
                    loaded = false,
                    kqrq = "",
                    inDate = false,
                    inTime = false,
                    hasQd = false,
                    qdsj = "",
                    isZcgs = false,
                    isWg = false,
                    isQj = false,
                    isCqmd = false,
                    canSign = false,
                    statusText = "",
                    error = null,
                    message = null,
                    messageErr = false,
                )
            } else {
                state.copy(busy = true, error = null, message = null, messageErr = false)
            }
        }
        scope.launch {
            try {
                val (cookie, status) = fetchOrRenewStatus()
                if (!gate.isCurrent(gen)) return@launch
                cachedPoints = status.points
                val now = System.currentTimeMillis()
                withContext(Dispatchers.IO) {
                    store.session.xsfwCookie = cookie
                    store.saveCheckinStatus(status, now)
                }
                val fix = if (withLocation && DeviceLocation.hasPermission(store.appContext)) {
                    DeviceLocation.locate(store.appContext)
                } else {
                    null
                }
                if (!gate.isCurrent(gen)) return@launch
                val nearest = fix?.let { XsfwService.pickNearest(it.lngBd09, it.latBd09, status.points) }
                applyStatus(status, bound = true, at = now, fix = fix, nearest = nearest)
                runCatching { KeepAliveScheduler.sync(store.appContext, store) }
            } catch (e: Exception) {
                if (!gate.isCurrent(gen)) return@launch
                val auth = (e as? ApiException)?.auth == true
                if (auth) withContext(Dispatchers.IO) { store.session.xsfwCookie = "" }
                _ui.update {
                    it.copy(
                        bound = store.hasCampusIdentity(),
                        busy = false,
                        error = e.message ?: "读取查寝状态失败",
                    )
                }
            }
        }
    }

    fun locateNow() {
        val cur = _ui.value
        if (cur.locating || cur.signing) return
        if (!DeviceLocation.hasPermission(store.appContext)) {
            _ui.update { it.copy(message = "请先授予定位权限后再获取当前位置", messageErr = true) }
            return
        }
        val gen = gate.current()
        _ui.update { it.copy(locating = true, message = null, messageErr = false) }
        scope.launch {
            val fix = DeviceLocation.locate(store.appContext)
            if (!gate.isCurrent(gen)) return@launch
            if (fix == null) {
                _ui.update {
                    it.copy(
                        locating = false,
                        message = "无法获取设备定位，请确认系统定位开关已开启",
                        messageErr = true,
                    )
                }
                return@launch
            }
            val nearest = XsfwService.pickNearest(fix.lngBd09, fix.latBd09, cachedPoints)
            _ui.update {
                it.copy(
                    locating = false,
                    nearestName = nearest?.point?.name ?: it.nearestName,
                    distanceMeters = nearest?.distanceMeters?.roundToInt(),
                    allowMeters = nearest?.point?.radiusMeters?.roundToInt(),
                    inRange = nearest?.inRange,
                    accuracyMeters = if (fix.accuracyMeters > 0f) fix.accuracyMeters.roundToInt() else null,
                    message = if (nearest == null) "已定位，刷新查寝状态后可计算签到点距离" else null,
                    messageErr = false,
                )
            }
        }
    }

    fun submitCheckin() {
        val cur = _ui.value
        if (cur.signing || cur.busy) return
        if (!DeviceLocation.hasPermission(store.appContext)) {
            _ui.update { it.copy(message = "定位签到需要授予定位权限", messageErr = true) }
            return
        }
        val gen = gate.current()
        _ui.update { it.copy(signing = true, error = null, message = null, messageErr = false) }
        scope.launch {
            try {
                val (cookie, status) = fetchOrRenewStatus()
                if (!gate.isCurrent(gen)) return@launch
                cachedPoints = status.points
                withContext(Dispatchers.IO) { store.session.xsfwCookie = cookie }
                if (!status.canSign) {
                    applyStatus(
                        status = status,
                        bound = true,
                        at = System.currentTimeMillis(),
                        fix = null,
                        nearest = null,
                        message = status.statusDetail(),
                    )
                    return@launch
                }

                val fix = DeviceLocation.locate(store.appContext)
                if (!gate.isCurrent(gen)) return@launch
                if (fix == null) {
                    _ui.update {
                        it.copy(signing = false, message = "定位失败，请打开系统定位服务后重试", messageErr = true)
                    }
                    return@launch
                }
                val nearest = XsfwService.pickNearest(fix.lngBd09, fix.latBd09, status.points)
                if (nearest != null && !nearest.inRange) {
                    val dist = nearest.distanceMeters.roundToInt()
                    val allow = nearest.point.radiusMeters.roundToInt()
                    applyStatus(
                        status = status,
                        bound = true,
                        at = System.currentTimeMillis(),
                        fix = fix,
                        nearest = nearest,
                        message = "当前距离最近签到点 $dist 米，超出允许范围 $allow 米，已中止提交",
                        messageErr = true,
                    )
                    return@launch
                }

                val geoAddr = DeviceLocation.reverseGeocode(store.appContext, fix.lngWgs84, fix.latWgs84)
                val address = geoAddr.ifBlank { nearest?.point?.name.orEmpty() }
                val (signed, signCookie) = withContext(Dispatchers.IO) {
                    XsfwService.submitSignWithCookie(cookie, fix.lngBd09, fix.latBd09, address)
                }
                if (!gate.isCurrent(gen)) return@launch
                withContext(Dispatchers.IO) { store.session.xsfwCookie = signCookie }
                val ok = signed.first
                val msg = signed.second

                if (!ok) {
                    applyStatus(
                        status = status,
                        bound = true,
                        at = System.currentTimeMillis(),
                        fix = fix,
                        nearest = nearest,
                        message = "签到失败：$msg",
                        messageErr = true,
                    )
                    return@launch
                }

                delay(1_500L)
                val verified = runCatching {
                    withContext(Dispatchers.IO) { XsfwService.fetchStatusWithCookie(signCookie) }
                }.getOrNull()?.second ?: status.copy(hasQd = true)
                if (!gate.isCurrent(gen)) return@launch
                cachedPoints = verified.points
                val now = System.currentTimeMillis()
                withContext(Dispatchers.IO) {
                    store.saveCheckinStatus(verified, now)
                }
                val tip = if (verified.hasQd) {
                    "查寝签到成功${if (verified.qdsj.isNotBlank()) "（${verified.qdsj}）" else ""}"
                } else {
                    "签到请求已提交：$msg"
                }
                applyStatus(
                    status = verified,
                    bound = true,
                    at = now,
                    fix = fix,
                    nearest = nearest,
                    message = tip,
                )
                events.toast(tip)
                runCatching { KeepAliveScheduler.sync(store.appContext, store) }
            } catch (e: Exception) {
                if (!gate.isCurrent(gen)) return@launch
                val auth = (e as? ApiException)?.auth == true
                if (auth) withContext(Dispatchers.IO) { store.session.xsfwCookie = "" }
                _ui.update {
                    it.copy(
                        bound = store.hasCampusIdentity(),
                        signing = false,
                        busy = false,
                        error = e.message ?: "签到失败",
                        message = e.message ?: "签到失败",
                        messageErr = true,
                    )
                }
            }
        }
    }

    //顺序：本机 cookie，WebView 里的 cookie，统一身份（TGC）换票，自动登录换票。
    //只有「明确是 auth 失败」才继续往下走，网络错误直接抛给调用方，否则一次断网就会触发一轮自动登录，白白消耗验证码。
    //拿这份新的往下用（签到、验证）才不会每步都从头绑一遍；存盘时也必须存它。
    private suspend fun fetchOrRenewStatus(): Pair<String, XsfwService.CheckinStatus> {
        val saved = withContext(Dispatchers.IO) { store.session.xsfwCookie }
        val webCookie = runCatching {
            CookieManager.getInstance().getCookie(XsfwService.SERVICE_URL)
        }.getOrNull().orEmpty()
        val initial = when {
            XsfwService.hasSession(saved) -> saved
            XsfwService.hasSession(webCookie) -> webCookie
            else -> ""
        }
        if (initial.isNotBlank()) {
            val res = runCatching { withContext(Dispatchers.IO) { XsfwService.fetchStatusWithCookie(initial) } }
            res.getOrNull()?.let { return it }
            val err = res.exceptionOrNull()
            if ((err as? ApiException)?.auth != true) {
                throw err ?: ApiException(false, "读取查寝状态失败")
            }
            if (initial == saved && XsfwService.hasSession(webCookie) && webCookie != saved) {
                val webRes = runCatching { withContext(Dispatchers.IO) { XsfwService.fetchStatusWithCookie(webCookie) } }
                webRes.getOrNull()?.let { return it }
                val webErr = webRes.exceptionOrNull()
                if ((webErr as? ApiException)?.auth != true) {
                    throw webErr ?: ApiException(false, "读取查寝状态失败")
                }
            }
        }

        return CasSso.withXsfwRenewLock {
            val latest = withContext(Dispatchers.IO) { store.session.xsfwCookie }
            if (XsfwService.hasSession(latest) && latest != initial) {
                val retry = runCatching {
                    withContext(Dispatchers.IO) { XsfwService.fetchStatusWithCookie(latest) }
                }
                retry.getOrNull()?.let { return@withXsfwRenewLock it }
                val retryErr = retry.exceptionOrNull()
                if ((retryErr as? ApiException)?.auth != true) {
                    throw retryErr ?: ApiException(false, "读取查寝状态失败")
                }
            }

            val idsCookie = CasSso.readIdsCookie()
            var renewed = if (CasSso.hasTgc(idsCookie)) {
                XsfwWebSession.obtain(store.appContext)
            } else {
                AuthLog.record("CheckinMgr", "renew skip: no TGC ids=${AuthLog.cookieKeys(idsCookie)}")
                null
            }
            if (renewed.isNullOrBlank()) {
                when (val autoRes = CasAutoAuth.tryAutoLoginIfEnabled(store.appContext, store, bypassCooldown = true)) {
                    is CasAutoAuth.Result.Success -> renewed = XsfwWebSession.obtain(store.appContext)
                    is CasAutoAuth.Result.DynamicCodeRequired -> throw ApiException(true, autoRes.message)
                    is CasAutoAuth.Result.BadCredentials -> throw ApiException(true, autoRes.message)
                    is CasAutoAuth.Result.Failed -> throw ApiException(true, autoRes.message)
                    is CasAutoAuth.Result.Skipped -> throw skippedRenewException(
                        reason = autoRes.reason,
                        transient = autoRes.transient,
                        blockedReason = store.preference.ssoAutoBlockedReason,
                        fallback = "请先绑定校园卡或打开官方查寝页登录",
                    )
                }
            }

            val validCookie = renewed?.takeIf { XsfwService.hasSession(it) } ?: throw ApiException(
                true,
                store.preference.ssoAutoBlockedReason.takeIf { it.isNotBlank() }
                    ?.let { CasAutoAuth.blockedMessage(it) }
                    ?: "请先绑定校园卡或打开官方查寝页登录",
            )
            withContext(Dispatchers.IO) { XsfwService.fetchStatusWithCookie(validCookie) }
        }
    }

    private fun applyStatus(
        status: XsfwService.CheckinStatus,
        bound: Boolean,
        at: Long,
        fix: DeviceLocation.Fix?,
        nearest: XsfwService.NearestPoint?,
        message: String? = null,
        messageErr: Boolean = false,
    ) {
        if (CheckinReminderScheduler.shouldCancelNotification(
                status = status,
                nowMillis = at,
                lastNotifiedDate = store.preference.checkinReminderLastDate,
            )
        ) {
            AppNotifier.cancelCheckin(store.appContext)
        }
        _ui.update { cur ->
            cur.copy(
                bound = bound,
                busy = false,
                locating = false,
                signing = false,
                loaded = true,
                cqfs = status.cqfs,
                kqrq = status.kqrq,
                inDate = status.inDate,
                inTime = status.inTime,
                hasQd = status.hasQd,
                qdsj = status.qdsj,
                isZcgs = status.isZcgs,
                isWg = status.isWg,
                isQj = status.isQj,
                isCqmd = status.isCqmd,
                canSign = status.canSign,
                statusText = status.statusBadge(),
                nearestName = nearest?.point?.name ?: cur.nearestName,
                distanceMeters = nearest?.distanceMeters?.roundToInt() ?: cur.distanceMeters,
                allowMeters = nearest?.point?.radiusMeters?.roundToInt() ?: cur.allowMeters,
                inRange = nearest?.inRange ?: cur.inRange,
                accuracyMeters = fix?.accuracyMeters?.takeIf { it > 0f }?.roundToInt() ?: cur.accuracyMeters,
                at = at,
                message = message ?: status.statusDetail(),
                messageErr = messageErr,
                error = null,
            )
        }
    }

    companion object {

        internal fun isSameLocalDay(
            atMillis: Long,
            today: LocalDate,
            zone: ZoneId = ZoneId.systemDefault(),
        ): Boolean {
            if (atMillis <= 0L) return false
            return Instant.ofEpochMilli(atMillis).atZone(zone).toLocalDate() == today
        }

        internal fun isTodayCache(
            kqrq: String,
            atMillis: Long,
            today: LocalDate,
            zone: ZoneId = ZoneId.systemDefault(),
        ): Boolean {
            val parsedKqrq = kqrq.trim().take(10).takeIf { it.length == 10 }?.let {
                runCatching { LocalDate.parse(it) }.getOrNull()
            }
            if (parsedKqrq != null && parsedKqrq != today) return false
            if (atMillis > 0L) return isSameLocalDay(atMillis, today, zone)
            return parsedKqrq == today
        }

        //查寝按自然日判定：昨天缓存不能当今天用；旧版仅有文案时按文案反推 inDate、inTime、isCqmd、isZcgs，避免标题与副标题打架。
        internal fun readCachedState(
            store: Store,
            today: LocalDate = LocalDate.now(),
            zone: ZoneId = ZoneId.systemDefault(),
        ): CheckinUiState {
            val bound = store.hasCampusIdentity()
            val status = store.checkinLastStatus
            val kqrq = store.checkinLastDate
            val at = store.checkinLastAt
            if ((at <= 0L && status.isBlank()) || !isTodayCache(kqrq, at, today, zone)) {
                return CheckinUiState(bound = bound, loaded = false)
            }
            if (store.checkinHasSnapshot) {
                val snapshot = XsfwService.CheckinStatus(
                    cqfs = store.checkinLastCqfs,
                    inDate = store.checkinLastInDate,
                    inTime = store.checkinLastInTime,
                    kqrq = kqrq,
                    hasQd = store.checkinLastHasQd,
                    qdsj = store.checkinLastQdsj,
                    isZcgs = store.checkinLastZcgs,
                    isWg = store.checkinLastWg,
                    isQj = store.checkinLastQj,
                    isCqmd = store.checkinLastCqmd,
                )
                return CheckinUiState(
                    bound = bound,
                    loaded = true,
                    cqfs = snapshot.cqfs,
                    kqrq = snapshot.kqrq,
                    inDate = snapshot.inDate,
                    inTime = snapshot.inTime,
                    hasQd = snapshot.hasQd,
                    qdsj = snapshot.qdsj,
                    isZcgs = snapshot.isZcgs,
                    isWg = snapshot.isWg,
                    isQj = snapshot.isQj,
                    isCqmd = snapshot.isCqmd,
                    canSign = snapshot.canSign,
                    statusText = status.ifBlank { snapshot.statusBadge() },
                    at = at,
                )
            }
            //兼容旧版缓存或仅导入文案的场景：根据当日状态文案还原对应布尔标记
            val hasQd = status.contains("已签到")
            val isZcgs = status.contains("正常归宿")
            val isWg = status.contains("晚归")
            val isQj = status.contains("请假")
            val notInList = status.contains("不在名单")
            val notInDate = status.contains("非考勤日")
            val notInTime = status.contains("未到时段")
            val canSign = status.contains("可立即签到")
            val cqfs = when {
                status.contains("扫码") -> "1"
                status.contains("非定位") -> "0"
                else -> "2"
            }
            return CheckinUiState(
                bound = bound,
                loaded = true,
                cqfs = cqfs,
                kqrq = kqrq,
                inDate = !notInDate && (canSign || notInTime || hasQd || isZcgs || isWg || status.contains("扫码") || status.contains("非定位")),
                inTime = canSign,
                hasQd = hasQd,
                isZcgs = isZcgs,
                isWg = isWg,
                isQj = isQj,
                isCqmd = !notInList,
                canSign = canSign,
                statusText = status,
                at = at,
            )
        }
    }
}
