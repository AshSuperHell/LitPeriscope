package com.luolit.app.feature.charger

import com.luolit.app.model.ChargerArea
import com.luolit.app.model.ChargerSort
import com.luolit.app.model.ChargerUiState

/** 列表行状态色调，页面只按这个选主题色。 */
enum class ChargerTone {
    Free,
    Full,
    Offline,
    Unknown,
}

data class ChargerItemUi(
    val id: Long,
    val sn: String,
    val title: String,
    val subtitle: String,
    val distanceLabel: String,
    val statusLabel: String,
    val tone: ChargerTone,
    val availableCount: Int?,
    val totalPorts: Int,
)

/** 充电桩列表页状态（已经过滤、排序、写好文案）。 */
data class ChargerListUiState(
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val locating: Boolean = false,
    val hasLocationPermission: Boolean = false,
    val usingRealLocation: Boolean = false,
    val locationHint: String = "未授权定位，已使用开元校区位置",
    val area: ChargerArea = ChargerArea.Kaiyuan,
    val query: String = "",
    val sort: ChargerSort = ChargerSort.Distance,
    val items: List<ChargerItemUi> = emptyList(),
    val totalInArea: Int = 0,
    val areaFreePorts: Int? = null,
    val priceSummary: String = "",
    val priceLines: List<String> = emptyList(),
    val priceLoading: Boolean = false,
    val matchedCount: Int = 0,
    val hasMore: Boolean = false,
    val visibleLimit: Int = ChargerUiState.PAGE_SIZE,
    val loadingMore: Boolean = false,
    val refreshVersion: Int = 0,
    val error: String? = null,
)

data class ChargerPortItem(
    val number: Int,
    val status: String,
    val label: String,
)

/** 充电桩详情页状态。 */
data class ChargerDetailUiState(
    val id: Long = 0L,
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val sn: String = "",
    val name: String = "",
    val stationName: String = "",
    val address: String = "",
    val lat: Double? = null,
    val lng: Double? = null,
    val totalPorts: Int = 0,
    val ports: List<ChargerPortItem> = emptyList(),
    val freeCount: Int = 0,
    val busyCount: Int = 0,
    val errorCount: Int = 0,
    val offlineCount: Int = 0,
    val summary: String = "",
    val priceLines: List<String> = emptyList(),
    val serviceTel: String = "",
    val error: String? = null,
)

/** 页面所有意图由这一组动作转发给 Controller。 */
interface ChargerActions {
    fun selectArea(area: ChargerArea)
    fun updateQuery(query: String)
    fun selectSort(sort: ChargerSort)
    fun refresh()
    /** 进页自动刷新：当前校区在冷却期内且缓存完整时不发请求。 */
    fun refreshIfStale()
    fun locateNow()
    fun onLocationPermissionResult(granted: Boolean)
    fun openDetail(id: Long)
    fun refreshDetail(id: Long)

    /** 给当前可见的设备补拉实时状态（只请求缓存里还没有的 ID）。 */
    fun ensureStatuses(ids: List<Long>)

    /** 校外地多时按页追加可见设备。 */
    fun loadMore()
}
