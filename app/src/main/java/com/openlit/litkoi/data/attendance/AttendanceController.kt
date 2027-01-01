package com.openlit.litkoi.data.attendance

import android.webkit.CookieManager
import com.openlit.litkoi.core.data.campus.AttendanceService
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
import com.openlit.litkoi.model.AttendancePointState
import com.openlit.litkoi.model.AttendanceTaskUiState
import com.openlit.litkoi.model.AttendanceUiState
import com.openlit.litkoi.notify.KeepAliveScheduler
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

class AttendanceController(
    private val store: Store,
    private val events: AppEvents,
    private val gate: SessionGate,
    private val scope: CoroutineScope,
) {

    private val _ui = MutableStateFlow(initialUi())
    val ui: StateFlow<AttendanceUiState> = _ui.asStateFlow()

    private fun initialUi(): AttendanceUiState =
        AttendanceUiState(bound = store.hasCampusIdentity())

    fun reload() {
        _ui.update { it.copy(bound = store.hasCampusIdentity()) }
    }

    fun reset() {
        _ui.value = initialUi()
    }

    fun resetBusy() {
        _ui.update { it.copy(busy = false, locating = false, signingTask = null) }
    }

    fun dismissMessage() {
        if (_ui.value.message == null) return
        _ui.update { it.copy(message = null, messageErr = false) }
    }

    fun requestOpenWeb(rwbh: String? = null) {
        events.emit(AppEvent.OpenWeb(AttendanceService.pageUrl(rwbh), tag = "attendance"))
    }

    fun onWebFinished(updated: Boolean) {
        if (updated) {
            runCatching { KeepAliveScheduler.sync(store.appContext, store) }
                .onFailure { AuthLog.record("Attendance", "keepalive sync failed: ${it.message}") }
        }
        refreshStatus(withLocation = DeviceLocation.hasPermission(store.appContext))
    }

    fun refreshStatus(withLocation: Boolean = false) {
        val cur = _ui.value
        if (cur.busy || cur.signingTask != null) return
        if (!store.hasCampusIdentity()) {
            _ui.update { it.copy(bound = false, error = null) }
            return
        }
        val gen = gate.current()
        _ui.update { it.copy(busy = true, error = null, message = null, messageErr = false) }
        scope.launch {
            try {
                val (cookie, tasks) = fetchOrRenewTasks()
                if (!gate.isCurrent(gen)) return@launch
                withContext(Dispatchers.IO) { store.session.attendanceCookie = cookie }
                val fix = if (withLocation && DeviceLocation.hasPermission(store.appContext)) {
                    DeviceLocation.locate(store.appContext)
                } else {
                    null
                }
                if (!gate.isCurrent(gen)) return@launch
                applyTasks(
                    tasks = tasks,
                    fix = fix,
                    at = System.currentTimeMillis(),
                    bound = true,
                )
            } catch (e: Exception) {
                if (!gate.isCurrent(gen)) return@launch
                val auth = (e as? ApiException)?.auth == true
                if (auth) withContext(Dispatchers.IO) { store.session.attendanceCookie = "" }
                _ui.update {
                    it.copy(
                        bound = store.hasCampusIdentity(),
                        busy = false,
                        locating = false,
                        signingTask = null,
                        error = e.message ?: "读取签到状态失败",
                    )
                }
            }
        }
    }

    fun locateNow() {
        val cur = _ui.value
        if (cur.locating || cur.signingTask != null) return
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
            _ui.update { state ->
                val located = state.tasks.map { task -> task.withLocation(fix) }
                val hasPoint = located.any { it.distanceMeters != null }
                state.copy(
                    locating = false,
                    tasks = located,
                    accuracyMeters = if (fix.accuracyMeters > 0f) fix.accuracyMeters.roundToInt() else null,
                    message = if (!hasPoint && located.isNotEmpty()) "已定位，刷新签到状态后可计算签到点距离" else null,
                    messageErr = false,
                )
            }
        }
    }

    fun submitSign(rwbh: String) {
        val cur = _ui.value
        if (cur.signingTask != null || cur.busy || cur.locating) return
        val task = cur.tasks.find { it.rwbh == rwbh } ?: return
        if (!task.nativeLocationOnly) {
            requestOpenWeb(rwbh)
            return
        }
        if (!DeviceLocation.hasPermission(store.appContext)) {
            _ui.update { it.copy(message = "定位签到需要授予定位权限", messageErr = true) }
            return
        }
        if (!task.canSign) {
            _ui.update { it.copy(message = statusReason(task), messageErr = true) }
            return
        }
        val gen = gate.current()
        _ui.update {
            it.copy(signingTask = rwbh, error = null, message = null, messageErr = false)
        }
        scope.launch {
            try {
                val (cookie, tasks) = fetchOrRenewTasks()
                if (!gate.isCurrent(gen)) return@launch
                withContext(Dispatchers.IO) { store.session.attendanceCookie = cookie }
                val fresh = tasks.find { it.rwbh == rwbh }
                if (fresh == null) {
                    _ui.update {
                        it.copy(
                            signingTask = null,
                            busy = false,
                            loaded = true,
                            tasks = tasks.map { item -> item.toUi() },
                            message = "签到任务不存在",
                            messageErr = true,
                        )
                    }
                    return@launch
                }
                if (!fresh.canSign) {
                    applyTasks(
                        tasks = tasks,
                        fix = null,
                        at = System.currentTimeMillis(),
                        bound = true,
                        message = statusReason(fresh.toUi()),
                        messageErr = true,
                    )
                    return@launch
                }

                val fix = DeviceLocation.locate(store.appContext)
                if (!gate.isCurrent(gen)) return@launch
                if (fix == null) {
                    _ui.update {
                        it.copy(signingTask = null, message = "定位失败，请打开系统定位服务后重试", messageErr = true)
                    }
                    return@launch
                }
                val nearest = AttendanceService.pickNearest(fix.lngBd09, fix.latBd09, fresh.points)
                val inRange = nearest?.inRange == true
                if (!fresh.allowOutOfRange && !inRange) {
                    val nearestUi = if (nearest != null) {
                        val dist = nearest.distanceMeters.roundToInt()
                        val allow = nearest.point.radiusMeters.roundToInt()
                        "当前距离最近签到点 $dist 米，超出允许范围 $allow 米，已中止提交"
                    } else {
                        "当前任务没有可用的签到地点，已中止提交"
                    }
                    applyTasks(
                        tasks = tasks,
                        fix = fix,
                        at = System.currentTimeMillis(),
                        bound = true,
                        message = nearestUi,
                        messageErr = true,
                    )
                    return@launch
                }

                val geoAddr = DeviceLocation.reverseGeocode(store.appContext, fix.lngWgs84, fix.latWgs84)
                val point = if (inRange) nearest.point else null
                val pointName = point?.name.orEmpty()
                val place = if (inRange) pointName else geoAddr.ifBlank { pointName.ifBlank { "当前位置" } }
                val request = AttendanceService.SignRequest(
                    rwbh = rwbh,
                    inRange = inRange,
                    pointCode = point?.code,
                    pointName = place,
                    lngBd09 = fix.lngBd09,
                    latBd09 = fix.latBd09,
                )
                val (result, liveCookie) = withContext(Dispatchers.IO) {
                    AttendanceService.submitSignWithCookie(cookie, request)
                }
                if (!gate.isCurrent(gen)) return@launch
                withContext(Dispatchers.IO) { store.session.attendanceCookie = liveCookie }
                val ok = result.first
                val msg = result.second
                if (!ok) {
                    applyTasks(
                        tasks = tasks,
                        fix = fix,
                        at = System.currentTimeMillis(),
                        bound = true,
                        message = "签到失败：$msg",
                        messageErr = true,
                    )
                    return@launch
                }

                delay(800L)
                val verified = runCatching {
                    withContext(Dispatchers.IO) { AttendanceService.fetchTasksWithCookie(liveCookie) }
                }.getOrNull()
                if (!gate.isCurrent(gen)) return@launch
                verified?.first?.let { updatedCookie ->
                    withContext(Dispatchers.IO) { store.session.attendanceCookie = updatedCookie }
                }
                val verifiedTasks = verified?.second ?: tasks.map { item ->
                    if (item.rwbh == rwbh) item.copy(signed = true) else item
                }
                val now = System.currentTimeMillis()
                val verifiedTask = verifiedTasks.find { it.rwbh == rwbh }
                val tip = if (verifiedTask != null && verifiedTask.signed) {
                    "签到成功${if (verifiedTask.signedAt.isNotBlank()) "（${verifiedTask.signedAt}）" else ""}"
                } else {
                    "签到请求已提交：$msg"
                }
                applyTasks(
                    tasks = verifiedTasks,
                    fix = fix,
                    at = now,
                    bound = true,
                    message = tip,
                )
                events.toast(tip)
                runCatching { KeepAliveScheduler.sync(store.appContext, store) }
                    .onFailure { AuthLog.record("Attendance", "keepalive sync failed: ${it.message}") }
            } catch (e: Exception) {
                if (!gate.isCurrent(gen)) return@launch
                val auth = (e as? ApiException)?.auth == true
                if (auth) withContext(Dispatchers.IO) { store.session.attendanceCookie = "" }
                _ui.update {
                    it.copy(
                        bound = store.hasCampusIdentity(),
                        signingTask = null,
                        busy = false,
                        error = e.message ?: "签到失败",
                        message = e.message ?: "签到失败",
                        messageErr = true,
                    )
                }
            }
        }
    }

    private suspend fun fetchOrRenewTasks(): Pair<String, List<AttendanceService.Task>> {
        val saved = withContext(Dispatchers.IO) { store.session.attendanceCookie }
        val webCookie = runCatching {
            CookieManager.getInstance().getCookie(AttendanceService.SERVICE_URL)
        }.getOrNull().orEmpty()
        val initial = when {
            XsfwService.hasSession(saved) -> saved
            XsfwService.hasSession(webCookie) -> webCookie
            else -> ""
        }
        if (initial.isNotBlank()) {
            val res = runCatching {
                withContext(Dispatchers.IO) { AttendanceService.fetchTasksWithCookie(initial) }
            }
            res.getOrNull()?.let { return it }
            val err = res.exceptionOrNull()
            if ((err as? ApiException)?.auth != true) {
                throw err ?: ApiException(false, "读取签到状态失败")
            }
            if (initial == saved && XsfwService.hasSession(webCookie) && webCookie != saved) {
                val webRes = runCatching {
                    withContext(Dispatchers.IO) { AttendanceService.fetchTasksWithCookie(webCookie) }
                }
                webRes.getOrNull()?.let { return it }
                val webErr = webRes.exceptionOrNull()
                if ((webErr as? ApiException)?.auth != true) {
                    throw webErr ?: ApiException(false, "读取签到状态失败")
                }
            }
        }

        return CasSso.withXsfwRenewLock {
            val latest = withContext(Dispatchers.IO) { store.session.attendanceCookie }
            if (XsfwService.hasSession(latest) && latest != initial) {
                val retry = runCatching {
                    withContext(Dispatchers.IO) { AttendanceService.fetchTasksWithCookie(latest) }
                }
                retry.getOrNull()?.let { return@withXsfwRenewLock it }
                val retryErr = retry.exceptionOrNull()
                if ((retryErr as? ApiException)?.auth != true) {
                    throw retryErr ?: ApiException(false, "读取签到状态失败")
                }
            }

            val idsCookie = CasSso.readIdsCookie()
            var renewed = if (CasSso.hasTgc(idsCookie)) {
                XsfwWebSession.obtain(
                    context = store.appContext,
                    homeUrl = AttendanceService.PAGE_URL,
                    fallbackCookieUrl = AttendanceService.SERVICE_URL,
                    logTag = "AttendanceWeb",
                )
            } else {
                AuthLog.record("Attendance", "renew skip: no TGC ids=${AuthLog.cookieKeys(idsCookie)}")
                null
            }
            if (renewed.isNullOrBlank()) {
                when (val autoRes = CasAutoAuth.tryAutoLoginIfEnabled(store.appContext, store, bypassCooldown = true)) {
                    is CasAutoAuth.Result.Success -> renewed = XsfwWebSession.obtain(
                        context = store.appContext,
                        homeUrl = AttendanceService.PAGE_URL,
                        fallbackCookieUrl = AttendanceService.SERVICE_URL,
                        logTag = "AttendanceWeb",
                    )

                    is CasAutoAuth.Result.DynamicCodeRequired -> throw ApiException(true, autoRes.message)
                    is CasAutoAuth.Result.BadCredentials -> throw ApiException(true, autoRes.message)
                    is CasAutoAuth.Result.Failed -> throw ApiException(true, autoRes.message)
                    is CasAutoAuth.Result.Skipped -> throw skippedRenewException(
                        reason = autoRes.reason,
                        transient = autoRes.transient,
                        blockedReason = store.preference.ssoAutoBlockedReason,
                        fallback = "请先绑定校园卡或打开官方签到页登录",
                    )
                }
            }

            val validCookie = renewed?.takeIf { XsfwService.hasSession(it) } ?: throw ApiException(
                true,
                store.preference.ssoAutoBlockedReason.takeIf { it.isNotBlank() }
                    ?.let { CasAutoAuth.blockedMessage(it) }
                    ?: "请先绑定校园卡或打开官方签到页登录",
            )
            withContext(Dispatchers.IO) { AttendanceService.fetchTasksWithCookie(validCookie) }
        }
    }

    private fun applyTasks(
        tasks: List<AttendanceService.Task>,
        fix: DeviceLocation.Fix?,
        at: Long,
        bound: Boolean,
        message: String? = null,
        messageErr: Boolean = false,
    ) {
        _ui.update { cur ->
            val previous = cur.tasks.associateBy { it.rwbh }
            val mapped = tasks.map { task ->
                val ui = task.toUi()
                when {
                    fix != null -> ui.withLocation(fix)
                    else -> {
                        val old = previous[task.rwbh]
                        if (old == null) ui else ui.copy(
                            nearestName = old.nearestName,
                            distanceMeters = old.distanceMeters,
                            allowMeters = old.allowMeters,
                            inRange = old.inRange,
                        )
                    }
                }
            }
            cur.copy(
                bound = bound,
                busy = false,
                locating = false,
                signingTask = null,
                loaded = true,
                tasks = mapped,
                accuracyMeters = fix?.accuracyMeters?.takeIf { it > 0f }?.roundToInt() ?: cur.accuracyMeters,
                at = at,
                message = message,
                messageErr = messageErr,
                error = null,
            )
        }
    }

    private fun AttendanceService.Task.toUi(): AttendanceTaskUiState = AttendanceTaskUiState(
        rwbh = rwbh,
        title = title,
        startDate = startDate,
        endDate = endDate,
        startTime = startTime,
        endTime = endTime,
        qdfs = qdfs,
        qdfsLabel = qdfsLabel,
        qdpl = qdpl,
        qdplLabel = qdplLabel,
        sfqj = sfqj,
        qjxssfqd = qjxssfqd,
        finished = finished,
        todayNeeded = todayNeeded,
        signed = signed,
        signedAt = signedAt,
        signedPlace = signedPlace,
        inWindow = inWindow,
        allowOutOfRange = allowOutOfRange,
        needsAdditional = needsAdditional,
        curTime = curTime,
        points = points.map {
            AttendancePointState(
                code = it.code,
                name = it.name,
                lng = it.lng,
                lat = it.lat,
                radiusMeters = it.radiusMeters,
            )
        },
    )

    private fun AttendanceTaskUiState.withLocation(fix: DeviceLocation.Fix): AttendanceTaskUiState {
        val nearest = AttendanceService.pickNearest(
            lngBd09 = fix.lngBd09,
            latBd09 = fix.latBd09,
            points = points.map {
                AttendanceService.Point(it.code, it.name, it.lng, it.lat, it.radiusMeters)
            },
        )
        return copy(
            nearestName = nearest?.point?.name ?: nearestName,
            distanceMeters = nearest?.distanceMeters?.roundToInt(),
            allowMeters = nearest?.point?.radiusMeters?.roundToInt(),
            inRange = nearest?.inRange,
        )
    }

    private fun statusReason(task: AttendanceTaskUiState): String = when {
        task.finished -> "任务已结束"
        task.blockedByLeave -> "今日已请假，无需签到"
        task.signed -> "今天已签到"
        !task.todayNeeded -> "今天无需签到"
        !task.inWindow -> "当前时间不在签到时段内"
        else -> "当前不可签到"
    }
}
