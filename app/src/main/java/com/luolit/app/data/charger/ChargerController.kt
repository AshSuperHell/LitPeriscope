package com.luolit.app.data.charger

import com.luolit.app.core.data.campus.XsfwService
import com.luolit.app.core.data.charger.ChargerService
import com.luolit.app.data.DeviceLocation
import com.luolit.app.data.Store
import com.luolit.app.model.ChargerArea
import com.luolit.app.model.ChargerDetailState
import com.luolit.app.model.ChargerDeviceState
import com.luolit.app.model.ChargerPortState
import com.luolit.app.model.ChargerSort
import com.luolit.app.model.ChargerUiState
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * 充电桩页的数据编排。
 *
 * - 目录来自 `assets/charger-catalog.json`（站点 → 充电桩映射需要微信登录态，
 *   原生 App 无法获取，所以把已知的洛阳 34 个站点 / 249 个充电桩作为本地目录）；
 * - 展示前调用公开的 `/userapi/chargerstatus?ids=...` 拉实时插座状态；
 * - 定位使用系统真实位置（[DeviceLocation]），坐标从 WGS-84 转成高德/腾讯地图
 *   使用的 GCJ-02 后再算与充电桩的距离；没权限时退回开元校区坐标。
 */
class ChargerController internal constructor(
    private val scope: CoroutineScope,
    private val loadCatalogData: () -> List<CatalogCharger>,
    private val fetchStatusesRemote: suspend (List<Long>) -> Map<Long, ChargerService.Status>,
    private val fetchChargerRemote: suspend (Long) -> ChargerService.Detail,
    private val hasLocationPermission: () -> Boolean,
    private val locateDevice: suspend () -> DeviceLocation.Fix?,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val locateSpinMinMs: Long = LOCATE_SPIN_MIN_MS,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {

    constructor(
        store: Store,
        scope: CoroutineScope,
    ) : this(
        scope = scope,
        loadCatalogData = { loadCatalogFromAssets(store) },
        fetchStatusesRemote = ChargerService::fetchStatuses,
        fetchChargerRemote = ChargerService::fetchCharger,
        hasLocationPermission = { DeviceLocation.hasPermission(store.appContext) },
        locateDevice = { DeviceLocation.locate(store.appContext) },
    )

    private val _ui = MutableStateFlow(initialUi())
    val ui: StateFlow<ChargerUiState> = _ui.asStateFlow()

    private val _detail = MutableStateFlow(ChargerDetailState())
    val detail: StateFlow<ChargerDetailState> = _detail.asStateFlow()

    private val catalog: List<CatalogCharger> by lazy { loadCatalogData() }

    /** 已取到的实时插座状态。切换区域/搜索/翻页后直接复用，避免重复请求。 */
    private val statusCache = java.util.concurrent.ConcurrentHashMap<Long, ChargerService.Status>()
    private val inFlightStatusIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
    private val priceCache = java.util.concurrent.ConcurrentHashMap<Long, PriceInfo>()
    private val areaRefreshedAt = java.util.concurrent.ConcurrentHashMap<ChargerArea, Long>()

    private var refreshGeneration: Long = 0L
    private var refreshJob: Job? = null
    private var statusJob: Job? = null
    private var detailJob: Job? = null
    private var priceJob: Job? = null

    private fun initialUi(): ChargerUiState {
        val allowed = hasLocationPermission()
        return ChargerUiState(
            hasLocationPermission = allowed,
            locationHint = if (allowed) "正在获取当前位置…" else "未授权定位，已使用开元校区位置",
        )
    }

    fun selectArea(area: ChargerArea) {
        if (_ui.value.area == area) return
        _ui.update { it.copy(area = area, visibleLimit = ChargerUiState.PAGE_SIZE) }
        val state = _ui.value
        if (state.loaded && !state.loading && !state.refreshing && !isAreaFresh(area)) {
            refresh()
        } else {
            ensurePrice(area)
        }
    }

    fun updateQuery(query: String) {
        if (_ui.value.query == query) return
        _ui.update { it.copy(query = query, visibleLimit = ChargerUiState.PAGE_SIZE) }
    }

    fun selectSort(sort: ChargerSort) {
        _ui.update { it.copy(sort = sort, visibleLimit = ChargerUiState.PAGE_SIZE) }
    }

    fun loadMore() {
        _ui.update { it.copy(visibleLimit = it.visibleLimit + ChargerUiState.PAGE_SIZE) }
    }

    /** 给当前可见设备补拉实时状态，单批最多 [ChargerUiState.PAGE_SIZE] 台；已缓存/请求中的 ID 不再发请求。 */
    fun ensureStatuses(ids: List<Long>) {
        if (ids.isEmpty() || _ui.value.loading || _ui.value.refreshing) return
        val missing = ids.distinct()
            .filter { id -> id > 0L && !statusCache.containsKey(id) && !inFlightStatusIds.contains(id) }
            .take(ChargerUiState.PAGE_SIZE)
            .filter { id -> inFlightStatusIds.add(id) }
        if (missing.isEmpty()) return
        val gen = refreshGeneration
        _ui.update { it.copy(loadingMore = true) }
        statusJob = scope.launch {
            try {
                val fetched = withContext(ioDispatcher) { fetchStatusesRemote(missing) }
                if (gen != refreshGeneration) {
                    inFlightStatusIds.removeAll(missing.toSet())
                    return@launch
                }
                statusCache.putAll(fetched)
                inFlightStatusIds.removeAll(missing.toSet())
                _ui.update { current ->
                    current.copy(
                        loadingMore = inFlightStatusIds.isNotEmpty(),
                        error = null,
                        devices = current.devices.map { device ->
                            device.withStatus(statusCache[device.id])
                        },
                    )
                }
            } catch (e: CancellationException) {
                inFlightStatusIds.removeAll(missing.toSet())
                if (gen == refreshGeneration) {
                    _ui.update { it.copy(loadingMore = inFlightStatusIds.isNotEmpty()) }
                }
                throw e
            } catch (e: Exception) {
                inFlightStatusIds.removeAll(missing.toSet())
                if (gen == refreshGeneration) {
                    _ui.update {
                        it.copy(
                            loadingMore = inFlightStatusIds.isNotEmpty(),
                            error = e.message ?: "读取充电桩状态失败",
                        )
                    }
                }
            }
        }
    }

    private fun ensurePrice(area: ChargerArea) {
        val stationId = area.stationId ?: return
        val cached = priceCache[stationId]
        if (cached != null) {
            _ui.update {
                it.copy(
                    priceSummary = cached.summary,
                    priceLines = cached.lines,
                    priceLoading = false,
                )
            }
            return
        }
        priceJob?.cancel()
        _ui.update { it.copy(priceSummary = "", priceLines = emptyList(), priceLoading = true) }
        priceJob = scope.launch {
            try {
                val representative = withContext(defaultDispatcher) {
                    catalog.firstOrNull { it.stationId == stationId }?.id
                }
                if (representative == null) {
                    if (_ui.value.area == area) _ui.update { it.copy(priceLoading = false) }
                    return@launch
                }
                val detail = withContext(ioDispatcher) { fetchChargerRemote(representative) }
                val info = PriceInfo(detail.priceSummary, detail.priceLines)
                priceCache[stationId] = info
                if (_ui.value.area == area) {
                    _ui.update {
                        it.copy(
                            priceSummary = info.summary,
                            priceLines = info.lines,
                            priceLoading = false,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (_ui.value.area == area) {
                    _ui.update { it.copy(priceLoading = false) }
                }
            }
        }
    }

    private fun inArea(stationId: Long, area: ChargerArea): Boolean =
        stationId == area.stationId

    /** 指定校区的全部设备 ID。 */
    private fun areaIds(entries: List<CatalogCharger>, area: ChargerArea): List<Long> =
        entries.filter { inArea(it.stationId, area) }.map { it.id }

    /** 当前校区缓存是否完整且仍在自动刷新冷却期内。 */
    private fun isAreaFresh(area: ChargerArea, now: Long = nowMs()): Boolean {
        val state = _ui.value
        if (!state.loaded || state.error != null) return false
        val lastAt = areaRefreshedAt[area] ?: return false
        if (now - lastAt >= AUTO_REFRESH_COOLDOWN_MS) return false
        return areaIds(catalog, area).all { statusCache.containsKey(it) }
    }

    /** 进页自动刷新：仍在冷却期且缓存完整时不发请求，避免反复进出制造无谓连接。 */
    fun refreshIfStale() {
        if (isAreaFresh(_ui.value.area)) return
        refresh()
    }

    fun refresh() {
        val current = _ui.value
        if (current.loading || current.refreshing) return
        val first = !current.loaded
        val allowed = hasLocationPermission()
        val targetArea = current.area
        val gen = ++refreshGeneration
        statusJob?.cancel()
        statusJob = null
        inFlightStatusIds.clear()
        // 计费规则按校区在会话内缓存，不随刷新清空；实时状态缓存保留到本次成功后再按校区替换
        refreshJob?.cancel()
        _ui.update {
            it.copy(
                loading = first,
                refreshing = !first,
                loadingMore = false,
                visibleLimit = ChargerUiState.PAGE_SIZE,
                error = null,
                hasLocationPermission = allowed,
                refreshVersion = it.refreshVersion + 1,
            )
        }
        refreshJob = scope.launch {
            try {
                val entries = withContext(ioDispatcher) { catalog }
                // 计费规则（命中缓存不发请求）与定位在后台并行更新；一次批量请求拉齐当前校区全部设备
                ensurePrice(targetArea)
                if (allowed) locateNow()

                val targetIds = areaIds(entries, targetArea)
                var statusError: Exception? = null
                try {
                    val fetched = if (targetIds.isEmpty()) {
                        emptyMap()
                    } else {
                        withContext(ioDispatcher) {
                            fetchStatusesRemote(targetIds)
                        }
                    }
                    if (gen != refreshGeneration) return@launch
                    targetIds.forEach { statusCache.remove(it) }
                    statusCache.putAll(fetched)
                    areaRefreshedAt[targetArea] = nowMs()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (gen != refreshGeneration) return@launch
                    statusError = e
                }

                _ui.update { state ->
                    val devices = entries.map { entry ->
                        entry.toDevice(statusCache[entry.id], state.locationLat, state.locationLng)
                    }
                    val hint = when {
                        !allowed -> "未授权定位，已使用开元校区位置"
                        state.usingRealLocation -> "已使用系统当前位置"
                        state.locationHint.isNotBlank() -> state.locationHint
                        else -> "正在获取当前位置…"
                    }
                    state.copy(
                        loaded = true,
                        loading = false,
                        refreshing = false,
                        hasLocationPermission = allowed,
                        locationHint = hint,
                        devices = devices,
                        error = statusError?.let { it.message ?: "读取充电桩状态失败" },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen != refreshGeneration) return@launch
                _ui.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        hasLocationPermission = hasLocationPermission(),
                        error = e.message ?: "读取充电桩失败",
                    )
                }
            }
        }
    }

    fun locateNow() {
        val state = _ui.value
        if (state.locating) return
        if (!hasLocationPermission()) {
            _ui.update {
                it.copy(
                    hasLocationPermission = false,
                    locationHint = "未授权定位，已使用开元校区位置",
                )
            }
            return
        }
        _ui.update { it.copy(locating = true, hasLocationPermission = true, error = null) }
        scope.launch {
            val started = System.currentTimeMillis()
            try {
                val fix = locateDevice()
                // 定位常常几十毫秒就返回；让按钮至少转够一圈，用户点下去能看见反馈
                val elapsed = System.currentTimeMillis() - started
                if (locateSpinMinMs > 0L && elapsed < locateSpinMinMs) delay(locateSpinMinMs - elapsed)
                if (fix == null) {
                    _ui.update {
                        it.copy(
                            locating = false,
                            locationHint = "无法获取当前位置，请确认系统定位已开启",
                        )
                    }
                    return@launch
                }
                val gcj = XsfwService.wgs84ToGcj02(fix.lngWgs84, fix.latWgs84)
                _ui.update { current ->
                    current.copy(
                        locating = false,
                        hasLocationPermission = true,
                        usingRealLocation = true,
                        locationLat = gcj.lat,
                        locationLng = gcj.lng,
                        locationHint = "已使用系统当前位置",
                        error = null,
                        devices = current.devices.map { device ->
                            device.copy(
                                distanceMeters = metersBetween(
                                    device.lat, device.lng, gcj.lat, gcj.lng,
                                ),
                            )
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update {
                    it.copy(
                        locating = false,
                        locationHint = "定位失败：${e.message ?: "请稍后再试"}",
                    )
                }
            }
        }
    }

    fun onLocationPermissionResult(granted: Boolean) {
        val real = granted || hasLocationPermission()
        _ui.update {
            it.copy(
                hasLocationPermission = real,
                locationHint = if (real) "正在获取当前位置…" else "未授权定位，已使用开元校区位置",
            )
        }
        if (real) locateNow()
    }

    fun openDetail(id: Long) {
        detailJob?.cancel()
        _detail.update { current ->
            if (current.id == id) {
                current.copy(loading = true, error = null)
            } else {
                ChargerDetailState(id = id, loading = true)
            }
        }
        detailJob = scope.launch {
            try {
                val remote = withContext(ioDispatcher) { fetchChargerRemote(id) }
                val local = catalog.firstOrNull { it.id == id }
                val latestStatus = ChargerService.Status(id, remote.chargerStatus, remote.portStatuses)
                statusCache[id] = latestStatus
                _ui.update { current ->
                    current.copy(
                        devices = current.devices.map { device ->
                            if (device.id == id) device.withStatus(latestStatus) else device
                        },
                    )
                }
                _detail.value = ChargerDetailState(
                    id = id,
                    loading = false,
                    loaded = true,
                    sn = remote.sn,
                    name = remote.name,
                    stationName = remote.stationName.ifBlank { local?.stationName.orEmpty() },
                    address = remote.address.ifBlank { local?.address.orEmpty() },
                    lat = remote.lat ?: local?.lat,
                    lng = remote.lng ?: local?.lng,
                    totalPorts = remote.portCount,
                    ports = remote.portStatuses.mapIndexed { index, status ->
                        ChargerPortState(number = index + 1, status = status)
                    },
                    chargerStatus = remote.chargerStatus,
                    priceLines = remote.priceLines,
                    serviceTel = remote.serviceTel,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _detail.update {
                    it.copy(
                        loading = false,
                        error = e.message ?: "读取充电桩详情失败",
                    )
                }
            }
        }
    }

    fun refreshDetail(id: Long) = openDetail(id)

    private fun CatalogCharger.toDevice(
        status: ChargerService.Status?,
        originLat: Double,
        originLng: Double,
    ): ChargerDeviceState = ChargerDeviceState(
        id = id,
        sn = sn,
        name = name,
        stationId = stationId,
        stationName = stationName,
        address = address,
        lat = lat,
        lng = lng,
        totalPorts = totalPorts,
        availablePorts = null,
        chargingPorts = null,
        errorPorts = null,
        offline = false,
        statusLoaded = false,
        distanceMeters = metersBetween(lat, lng, originLat, originLng),
    ).withStatus(status)

    private fun ChargerDeviceState.withStatus(status: ChargerService.Status?): ChargerDeviceState {
        val ports = status?.portStatuses.orEmpty()
        val offline = status?.chargerStatus == "OFFLINE"
        val available = when {
            status == null -> null
            offline -> 0
            else -> ports.count { it == "IDLE" }
        }
        val charging = when {
            status == null -> null
            offline -> 0
            else -> ports.count { it == "CHARGING" }
        }
        val errors = when {
            status == null -> null
            offline -> 0
            else -> ports.count { it == "ERROR" }
        }
        return copy(
            totalPorts = maxOf(totalPorts, ports.size),
            availablePorts = available,
            chargingPorts = charging,
            errorPorts = errors,
            offline = offline,
            statusLoaded = status != null,
        )
    }

    private data class PriceInfo(
        val summary: String,
        val lines: List<String>,
    )

    internal data class CatalogCharger(
        val id: Long,
        val sn: String,
        val name: String,
        val stationId: Long,
        val stationName: String,
        val address: String,
        val lat: Double?,
        val lng: Double?,
        val totalPorts: Int,
    )

    companion object {
        private const val CATALOG_ASSET = "charger-catalog.json"
        private const val LOCATE_SPIN_MIN_MS = 800L
        internal const val AUTO_REFRESH_COOLDOWN_MS = 60_000L

        private fun loadCatalogFromAssets(store: Store): List<CatalogCharger> {
            val text = store.appContext.assets.open(CATALOG_ASSET).bufferedReader().use { it.readText() }
            val root = JSONObject(text)
            val array = root.optJSONArray("chargers") ?: JSONArray()
            return buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val id = item.optLong("id", 0L)
                    val stationId = item.optLong("stationId", 0L)
                    // 校外充电桩太多且不在当前功能范围，只保留三个校内校区
                    if (id <= 0L || stationId !in ChargerArea.campusStationIds) continue
                    add(
                        CatalogCharger(
                            id = id,
                            sn = item.optString("sn").trim(),
                            name = item.optString("name").trim(),
                            stationId = stationId,
                            stationName = item.optString("stationName").trim(),
                            address = item.optString("address").trim(),
                            lat = item.doubleOrNull("lat"),
                            lng = item.doubleOrNull("lng"),
                            totalPorts = item.optInt("totalPorts", 0),
                        ),
                    )
                }
            }
        }

        private fun JSONObject.doubleOrNull(key: String): Double? {
            if (!has(key) || isNull(key)) return null
            return optDouble(key).takeUnless { it.isNaN() || it.isInfinite() || it in -0.0001..0.0001 }
        }

        /** 两点球面距离（米）；任一坐标缺失返回 null，界面显示「距离未知」。 */
        fun metersBetween(lat1: Double?, lng1: Double?, lat2: Double?, lng2: Double?): Int? {
            if (lat1 == null || lng1 == null || lat2 == null || lng2 == null) return null
            val r = 6_371_008.8
            val phi1 = lat1 * PI / 180.0
            val phi2 = lat2 * PI / 180.0
            val dPhi = (lat2 - lat1) * PI / 180.0
            val dLambda = (lng2 - lng1) * PI / 180.0
            val a = sin(dPhi / 2).pow(2) + cos(phi1) * cos(phi2) * sin(dLambda / 2).pow(2)
            val c = 2 * asin(sqrt(a.coerceIn(0.0, 1.0)))
            return (r * c).toInt()
        }
    }
}
