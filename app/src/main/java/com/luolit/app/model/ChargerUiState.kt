package com.luolit.app.model

/** 顶部位置选择器的三个校内校区。 */
enum class ChargerArea(val label: String, val stationId: Long?) {
    Kaiyuan("开元校区", 43137806L),
    Wangcheng("王城校区", 29733545L),
    Jiudu("九都校区", 43137805L),
    ;

    companion object {
        /** 校园内三个站点。 */
        val campusStationIds: Set<Long> = setOf(43137806L, 29733545L, 43137805L)
    }
}

/** 设备列表筛选/排序方式。默认按距离递增。 */
enum class ChargerSort(val label: String) {
    Distance("距离最近"),
    Available("空闲最多"),
}

data class ChargerDeviceState(
    val id: Long,
    val sn: String,
    val name: String,
    val stationId: Long,
    val stationName: String,
    val address: String,
    val lat: Double?,
    val lng: Double?,
    val totalPorts: Int,
    val availablePorts: Int?,
    val chargingPorts: Int?,
    val errorPorts: Int?,
    val offline: Boolean,
    val statusLoaded: Boolean,
    val distanceMeters: Int?,
)

data class ChargerUiState(
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val locating: Boolean = false,
    val hasLocationPermission: Boolean = false,
    val usingRealLocation: Boolean = false,
    val locationLat: Double = DEFAULT_LAT,
    val locationLng: Double = DEFAULT_LNG,
    val locationHint: String = "",
    val area: ChargerArea = ChargerArea.Kaiyuan,
    val query: String = "",
    val sort: ChargerSort = ChargerSort.Distance,
    val devices: List<ChargerDeviceState> = emptyList(),
    val priceSummary: String = "",
    val priceLines: List<String> = emptyList(),
    val priceLoading: Boolean = false,
    val visibleLimit: Int = PAGE_SIZE,
    val loadingMore: Boolean = false,
    val refreshVersion: Int = 0,
    val error: String? = null,
) {
    companion object {
        const val DEFAULT_LAT = 34.612323
        const val DEFAULT_LNG = 112.422146
        const val PAGE_SIZE = 30
    }
}

data class ChargerPortState(
    val number: Int,
    val status: String,
)

data class ChargerDetailState(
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
    val ports: List<ChargerPortState> = emptyList(),
    val chargerStatus: String = "",
    val priceLines: List<String> = emptyList(),
    val serviceTel: String = "",
    val error: String? = null,
)
