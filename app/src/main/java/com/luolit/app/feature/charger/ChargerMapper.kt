package com.luolit.app.feature.charger

import com.luolit.app.model.ChargerArea
import com.luolit.app.model.ChargerDetailState
import com.luolit.app.model.ChargerDeviceState
import com.luolit.app.model.ChargerSort
import com.luolit.app.model.ChargerUiState
import java.util.Locale

/** 纯函数：把 Controller 原始状态翻成页面可画的文字、排序与标签。 */
object ChargerMapper {

    fun map(raw: ChargerUiState): ChargerListUiState {
        val inArea = raw.devices.filter { device -> inArea(device, raw.area) }
        val keyword = raw.query.trim()
        val searched = if (keyword.isEmpty()) {
            inArea
        } else {
            inArea.filter { device ->
                device.name.contains(keyword, ignoreCase = true) ||
                    device.stationName.contains(keyword, ignoreCase = true) ||
                    device.sn.contains(keyword, ignoreCase = true) ||
                    device.address.contains(keyword, ignoreCase = true)
            }
        }
        val sorted = when (raw.sort) {
            ChargerSort.Distance -> searched.sortedWith(
                compareBy<ChargerDeviceState> { it.distanceMeters ?: Int.MAX_VALUE }
                    .thenBy { it.name },
            )
            ChargerSort.Available -> searched.sortedWith(
                compareByDescending<ChargerDeviceState> { it.availablePorts ?: -1 }
                    .thenBy { it.distanceMeters ?: Int.MAX_VALUE }
                    .thenBy { it.name },
            )
        }
        val areaFreePorts = if (inArea.isNotEmpty() && inArea.all { it.statusLoaded }) {
            inArea.sumOf { it.availablePorts ?: 0 }
        } else {
            null
        }
        val statusPending = raw.loading || raw.refreshing || raw.loadingMore
        return ChargerListUiState(
            loaded = raw.loaded,
            loading = raw.loading,
            refreshing = raw.refreshing,
            locating = raw.locating,
            hasLocationPermission = raw.hasLocationPermission,
            usingRealLocation = raw.usingRealLocation,
            locationHint = raw.locationHint.ifBlank {
                if (raw.hasLocationPermission) "点击右下角定位" else "未授权定位，已使用开元校区位置"
            },
            area = raw.area,
            query = raw.query,
            sort = raw.sort,
            items = sorted.take(raw.visibleLimit.coerceAtLeast(1)).map { itemOf(it, statusPending) },
            totalInArea = inArea.size,
            areaFreePorts = areaFreePorts,
            priceSummary = raw.priceSummary,
            priceLines = raw.priceLines,
            priceLoading = raw.priceLoading,
            matchedCount = sorted.size,
            hasMore = sorted.size > raw.visibleLimit,
            visibleLimit = raw.visibleLimit,
            loadingMore = raw.loadingMore,
            refreshVersion = raw.refreshVersion,
            error = raw.error,
        )
    }

    fun detail(raw: ChargerDetailState): ChargerDetailUiState {
        val ports = raw.ports.map { port ->
            ChargerPortItem(
                number = port.number,
                status = port.status,
                label = portLabel(port.status),
            )
        }
        val free = raw.ports.count { it.status == "IDLE" }
        val busy = raw.ports.count { it.status == "CHARGING" }
        val error = raw.ports.count { it.status == "ERROR" || it.status == "UNKNOWN" }
        val offline = raw.ports.count { it.status == "OFFLINE" || it.status == "DISABLED" }
        val summary = when {
            raw.chargerStatus == "OFFLINE" -> "设备离线"
            ports.isEmpty() -> "暂无插座信息"
            free > 0 -> "可充电 · 空闲 $free"
            else -> "暂无空闲插座"
        }
        val cleanedName = cleanPlace(raw.name)
            .removeSuffix("充电站")
            .removeSuffix("充电桩")
            .trim()
        return ChargerDetailUiState(
            id = raw.id,
            loading = raw.loading,
            loaded = raw.loaded,
            sn = raw.sn,
            name = cleanedName.ifBlank { raw.name },
            stationName = raw.stationName,
            address = cleanPlace(raw.address).ifBlank { raw.address },
            lat = raw.lat,
            lng = raw.lng,
            totalPorts = raw.totalPorts,
            ports = ports,
            freeCount = free,
            busyCount = busy,
            errorCount = error,
            offlineCount = offline,
            summary = summary,
            priceLines = raw.priceLines,
            serviceTel = raw.serviceTel,
            error = raw.error,
        )
    }

    private fun inArea(device: ChargerDeviceState, area: ChargerArea): Boolean =
        device.stationId == area.stationId

    private fun itemOf(device: ChargerDeviceState, statusPending: Boolean): ChargerItemUi {
        val tone = when {
            device.offline -> ChargerTone.Offline
            !device.statusLoaded || device.availablePorts == null -> ChargerTone.Unknown
            device.availablePorts > 0 -> ChargerTone.Free
            else -> ChargerTone.Full
        }
        val statusLabel = when (tone) {
            ChargerTone.Offline -> "离线"
            ChargerTone.Unknown -> if (statusPending) "刷新中" else "请刷新"
            ChargerTone.Free -> "空闲 ${device.availablePorts}/${device.totalPorts}"
            ChargerTone.Full -> "暂无空闲"
        }
        val title = cleanPlace(device.name)
            .removeSuffix("充电站")
            .removeSuffix("充电桩")
            .trim()
            .ifBlank { "充电站" }
        val subtitle = cleanPlace(device.address)
            .ifBlank { cleanPlace(device.stationName) }
        return ChargerItemUi(
            id = device.id,
            sn = device.sn,
            title = title,
            subtitle = subtitle,
            distanceLabel = distanceLabel(device.distanceMeters),
            statusLabel = statusLabel,
            tone = tone,
            availableCount = device.availablePorts,
            totalPorts = device.totalPorts,
        )
    }

    /**
     * 去掉列表里每条都重复的「洛阳理工学院…校区」「充电站——」前缀，把空间留给真正区分设备的位置名。
     */
    private fun cleanPlace(raw: String): String {
        var text = raw
        PLACE_PREFIXES.forEach { prefix -> text = text.replace(prefix, "") }
        text = text.replace("——", " ").replace("—", " ")
        return text.replace(Regex("\\s+"), " ")
            .trim()
            .trim('·', '-', '—', ':', '：', ' ')
            .trim()
    }

    private val PLACE_PREFIXES = listOf(
        "洛阳理工学院开元校区",
        "洛阳理工学院王城校区",
        "洛阳理工学院九都校区",
        "洛阳理工学院",
        "洛理开元校区",
    )

    fun distanceLabel(meters: Int?): String = when {
        meters == null -> "距离未知"
        meters < 1000 -> "$meters 米"
        else -> String.format(Locale.US, "%.1f 公里", meters / 1000.0)
    }

    fun portLabel(status: String): String = when (status) {
        "IDLE" -> "空闲"
        "CHARGING" -> "占用"
        "ERROR" -> "故障"
        "OFFLINE" -> "离线"
        "DISABLED" -> "停用"
        else -> "未知"
    }
}
