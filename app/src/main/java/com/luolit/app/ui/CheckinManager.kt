package com.luolit.app.ui

import android.webkit.CookieManager
import com.luolit.app.core.data.campus.XsfwService
import com.luolit.app.core.data.jw.AuthLog
import com.luolit.app.core.data.net.ApiException
import com.luolit.app.data.CasAutoAuth
import com.luolit.app.data.CasSso
import com.luolit.app.data.DeviceLocation
import com.luolit.app.data.Store
import com.luolit.app.data.XsfwWebSession
import com.luolit.app.notify.KeepAliveScheduler
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 智能查寝（`xsfw.sec.lit.edu.cn`）状态与真实定位签到管理器。
 */
internal class CheckinManager(
    private val store: Store,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<UiState>,
    private val sessionGen: () -> Int,
) {

    @Volatile
    private var cachedPoints: List<XsfwService.CheckinPoint> = emptyList()

    @Volatile
    private var cachedStatus: XsfwService.CheckinStatus? = null

    fun initialUi(): CheckinUi = CheckinUi(
        bound = store.session.xsfwBound,
        kqrq = store.checkinLastDate,
        statusText = store.checkinLastStatus,
        at = store.checkinLastAt,
    )

    fun requestOpenWeb() = state.update {
        it.copy(checkin = it.checkin.copy(openWebRequest = it.checkin.openWebRequest + 1))
    }

    fun consumeOpenWebRequest() = state.update {
        it.copy(checkin = it.checkin.copy(openWebRequest = 0L))
    }

    fun onWebFinished(updated: Boolean) {
        if (updated) {
            runCatching { KeepAliveScheduler.sync(store.appContext, store) }
        }
        refreshStatus(withLocation = DeviceLocation.hasPermission(store.appContext))
    }

    fun refreshStatus(withLocation: Boolean = false) {
        if (state.value.checkin.busy || state.value.checkin.signing) return
        val gen = sessionGen()
        state.update {
            it.copy(
                checkin = it.checkin.copy(
                    busy = true,
                    error = null,
                    message = null,
                    messageErr = false,
                ),
            )
        }
        scope.launch {
            try {
                val (cookie, status) = fetchOrRenewStatus()
                if (gen != sessionGen()) return@launch
                cachedPoints = status.points
                cachedStatus = status
                val now = System.currentTimeMillis()
                withContext(Dispatchers.IO) {
                    store.session.xsfwCookie = cookie
                    store.checkinLastDate = status.kqrq
                    store.checkinLastStatus = status.statusBadge()
                    store.checkinLastAt = now
                }
                val fix = if (withLocation && DeviceLocation.hasPermission(store.appContext)) {
                    DeviceLocation.locate(store.appContext)
                } else {
                    null
                }
                if (gen != sessionGen()) return@launch
                val nearest = fix?.let { XsfwService.pickNearest(it.lngBd09, it.latBd09, status.points) }
                applyStatusUi(status, bound = true, at = now, fix = fix, nearest = nearest)
                runCatching { KeepAliveScheduler.sync(store.appContext, store) }
            } catch (e: Exception) {
                if (gen != sessionGen()) return@launch
                val auth = (e as? ApiException)?.auth == true
                if (auth) {
                    withContext(Dispatchers.IO) { store.session.xsfwCookie = "" }
                }
                state.update {
                    it.copy(
                        checkin = it.checkin.copy(
                            bound = !auth && store.session.xsfwBound,
                            busy = false,
                            error = e.message ?: "读取查寝状态失败",
                        ),
                    )
                }
            }
        }
    }

    fun locateNow() {
        if (state.value.checkin.locating || state.value.checkin.signing) return
        if (!DeviceLocation.hasPermission(store.appContext)) {
            state.update {
                it.copy(
                    checkin = it.checkin.copy(
                        message = "请先授予定位权限后再获取当前位置",
                        messageErr = true,
                    ),
                )
            }
            return
        }
        val gen = sessionGen()
        state.update {
            it.copy(
                checkin = it.checkin.copy(
                    locating = true,
                    message = null,
                    messageErr = false,
                ),
            )
        }
        scope.launch {
            val fix = DeviceLocation.locate(store.appContext)
            if (gen != sessionGen()) return@launch
            if (fix == null) {
                state.update {
                    it.copy(
                        checkin = it.checkin.copy(
                            locating = false,
                            message = "无法获取设备定位，请确认系统定位开关已开启",
                            messageErr = true,
                        ),
                    )
                }
                return@launch
            }
            val pts = cachedPoints
            val nearest = XsfwService.pickNearest(fix.lngBd09, fix.latBd09, pts)
            state.update {
                it.copy(
                    checkin = it.checkin.copy(
                        locating = false,
                        nearestName = nearest?.point?.name ?: it.checkin.nearestName,
                        distanceMeters = nearest?.distanceMeters?.roundToInt(),
                        allowMeters = nearest?.point?.radiusMeters?.roundToInt(),
                        inRange = nearest?.inRange,
                        accuracyMeters = if (fix.accuracyMeters > 0f) fix.accuracyMeters.roundToInt() else null,
                        message = if (nearest == null) "已定位，刷新查寝状态后可计算签到点距离" else null,
                        messageErr = false,
                    ),
                )
            }
        }
    }

    fun submitCheckin() {
        if (state.value.checkin.signing || state.value.checkin.busy) return
        if (!DeviceLocation.hasPermission(store.appContext)) {
            state.update {
                it.copy(
                    checkin = it.checkin.copy(
                        message = "定位签到需要授予定位权限",
                        messageErr = true,
                    ),
                )
            }
            return
        }
        val gen = sessionGen()
        state.update {
            it.copy(
                checkin = it.checkin.copy(
                    signing = true,
                    error = null,
                    message = null,
                    messageErr = false,
                ),
            )
        }
        scope.launch {
            try {
                val (cookie, status) = fetchOrRenewStatus()
                if (gen != sessionGen()) return@launch
                cachedPoints = status.points
                cachedStatus = status
                withContext(Dispatchers.IO) { store.session.xsfwCookie = cookie }
                if (!status.canSign) {
                    applyStatusUi(
                        status = status,
                        bound = true,
                        at = System.currentTimeMillis(),
                        fix = null,
                        nearest = null,
                        message = status.statusDetail(),
                        messageErr = false,
                    )
                    return@launch
                }

                // 签到提交前强制获取一次设备真实实时定位
                val fix = DeviceLocation.locate(store.appContext)
                if (gen != sessionGen()) return@launch
                if (fix == null) {
                    state.update {
                        it.copy(
                            checkin = it.checkin.copy(
                                signing = false,
                                message = "定位失败，请打开系统定位服务后重试",
                                messageErr = true,
                            ),
                        )
                    }
                    return@launch
                }
                val nearest = XsfwService.pickNearest(fix.lngBd09, fix.latBd09, status.points)
                if (nearest != null && !nearest.inRange) {
                    val dist = nearest.distanceMeters.roundToInt()
                    val allow = nearest.point.radiusMeters.roundToInt()
                    applyStatusUi(
                        status = status,
                        bound = true,
                        at = System.currentTimeMillis(),
                        fix = fix,
                        nearest = nearest,
                        message = "当前距离最近签到点 ${dist} 米，超出允许范围 ${allow} 米，已中止提交",
                        messageErr = true,
                    )
                    return@launch
                }

                val geoAddr = DeviceLocation.reverseGeocode(store.appContext, fix.lngWgs84, fix.latWgs84)
                val address = geoAddr.ifBlank { nearest?.point?.name.orEmpty() }
                val (ok, msg) = withContext(Dispatchers.IO) {
                    XsfwService.submitSign(cookie, fix.lngBd09, fix.latBd09, address)
                }
                if (gen != sessionGen()) return@launch

                if (!ok) {
                    applyStatusUi(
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
                    withContext(Dispatchers.IO) { XsfwService.fetchStatus(cookie) }
                }.getOrNull() ?: status.copy(hasQd = true)
                if (gen != sessionGen()) return@launch
                cachedPoints = verified.points
                cachedStatus = verified
                val now = System.currentTimeMillis()
                withContext(Dispatchers.IO) {
                    store.checkinLastDate = verified.kqrq
                    store.checkinLastStatus = verified.statusBadge()
                    store.checkinLastAt = now
                }
                val tipText = if (verified.hasQd) {
                    "查寝签到成功${if (verified.qdsj.isNotBlank()) "（${verified.qdsj}）" else ""}"
                } else {
                    "签到请求已提交：$msg"
                }
                applyStatusUi(
                    status = verified,
                    bound = true,
                    at = now,
                    fix = fix,
                    nearest = nearest,
                    message = tipText,
                    messageErr = false,
                    toast = tipText,
                )
                runCatching { KeepAliveScheduler.sync(store.appContext, store) }
            } catch (e: Exception) {
                if (gen != sessionGen()) return@launch
                val auth = (e as? ApiException)?.auth == true
                if (auth) {
                    withContext(Dispatchers.IO) { store.session.xsfwCookie = "" }
                }
                state.update {
                    it.copy(
                        checkin = it.checkin.copy(
                            bound = !auth && store.session.xsfwBound,
                            signing = false,
                            busy = false,
                            error = e.message ?: "签到失败",
                            message = e.message ?: "签到失败",
                            messageErr = true,
                        ),
                    )
                }
            }
        }
    }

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
            val res = runCatching { withContext(Dispatchers.IO) { XsfwService.fetchStatus(initial) } }
            res.getOrNull()?.let { return initial to it }
            val err = res.exceptionOrNull()
            if ((err as? ApiException)?.auth != true) {
                throw err ?: ApiException(false, "读取查寝状态失败")
            }
        }

        return CasSso.withXsfwRenewLock {
            val latest = withContext(Dispatchers.IO) { store.session.xsfwCookie }
            if (XsfwService.hasSession(latest) && latest != initial) {
                val retry = runCatching { withContext(Dispatchers.IO) { XsfwService.fetchStatus(latest) } }
                retry.getOrNull()?.let { return@withXsfwRenewLock latest to it }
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
                    is CasAutoAuth.Result.Success -> {
                        renewed = XsfwWebSession.obtain(store.appContext)
                    }
                    is CasAutoAuth.Result.DynamicCodeRequired -> throw ApiException(true, autoRes.message)
                    is CasAutoAuth.Result.BadCredentials -> throw ApiException(true, autoRes.message)
                    is CasAutoAuth.Result.Failed -> throw ApiException(true, autoRes.message)
                    is CasAutoAuth.Result.Skipped -> Unit
                }
            }

            val validCookie = renewed?.takeIf { XsfwService.hasSession(it) } ?: throw ApiException(
                true,
                store.preference.ssoAutoBlockedReason.takeIf { it.isNotBlank() }?.let { CasAutoAuth.blockedMessage(it) }
                    ?: "请先绑定校园卡或打开官方查寝页登录",
            )
            val status = withContext(Dispatchers.IO) { XsfwService.fetchStatus(validCookie) }
            validCookie to status
        }
    }

    private fun applyStatusUi(
        status: XsfwService.CheckinStatus,
        bound: Boolean,
        at: Long,
        fix: DeviceLocation.Fix?,
        nearest: XsfwService.NearestPoint?,
        message: String? = null,
        messageErr: Boolean = false,
        toast: String? = null,
    ) {
        state.update { cur ->
            cur.copy(
                checkin = cur.checkin.copy(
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
                    nearestName = nearest?.point?.name ?: cur.checkin.nearestName,
                    distanceMeters = nearest?.distanceMeters?.roundToInt() ?: cur.checkin.distanceMeters,
                    allowMeters = nearest?.point?.radiusMeters?.roundToInt() ?: cur.checkin.allowMeters,
                    inRange = nearest?.inRange ?: cur.checkin.inRange,
                    accuracyMeters = fix?.accuracyMeters?.takeIf { it > 0f }?.roundToInt() ?: cur.checkin.accuracyMeters,
                    at = at,
                    message = message ?: status.statusDetail(),
                    messageErr = messageErr,
                    error = null,
                ),
                toast = toast ?: cur.toast,
            )
        }
    }
}
