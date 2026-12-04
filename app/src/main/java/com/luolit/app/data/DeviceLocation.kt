package com.luolit.app.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume
import com.luolit.app.core.data.campus.XsfwService

/**
 * Android 原生真实设备定位与逆地理编码（不使用任何模拟/固定假坐标）。
 */
internal object DeviceLocation {

    private const val MAX_CACHE_AGE_MS = 2 * 60_000L

    data class Fix(
        val lngWgs84: Double,
        val latWgs84: Double,
        val lngBd09: Double,
        val latBd09: Double,
        val accuracyMeters: Float,
        val provider: String,
    )

    fun hasPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    suspend fun locate(context: Context, timeoutMs: Long = 12_000L): Fix? {
        if (!hasPermission(context)) return null
        val appContext = context.applicationContext ?: context
        val lm = appContext.getSystemService(LocationManager::class.java) ?: return null

        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }.filter { p -> runCatching { lm.isProviderEnabled(p) }.getOrDefault(false) }

        val fresh = withTimeoutOrNull(timeoutMs) {
            for (provider in providers) {
                val loc = requestSingle(lm, provider, timeoutMs / providers.size.coerceAtLeast(1))
                if (loc != null) return@withTimeoutOrNull loc
            }
            null
        } ?: bestLastKnown(lm)

        val loc = fresh ?: return null
        val bd = XsfwService.wgs84ToBd09(loc.longitude, loc.latitude)
        return Fix(
            lngWgs84 = loc.longitude,
            latWgs84 = loc.latitude,
            lngBd09 = bd.lng,
            latBd09 = bd.lat,
            accuracyMeters = if (loc.hasAccuracy()) loc.accuracy else 0f,
            provider = loc.provider.orEmpty(),
        )
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestSingle(
        lm: LocationManager,
        provider: String,
        timeoutMs: Long,
    ): Location? = withTimeoutOrNull(timeoutMs.coerceAtLeast(3_000L)) {
        suspendCancellableCoroutine { cont ->
            val main = Handler(Looper.getMainLooper())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val signal = CancellationSignal()
                cont.invokeOnCancellation { signal.cancel() }
                val mainExecutor = java.util.concurrent.Executor { r -> main.post(r) }
                runCatching {
                    lm.getCurrentLocation(provider, signal, mainExecutor) { loc ->
                        if (cont.isActive) cont.resume(loc)
                    }
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
            } else {
                @Suppress("DEPRECATION")
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        runCatching { lm.removeUpdates(this) }
                        if (cont.isActive) cont.resume(location)
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(p: String?, status: Int, extras: Bundle?) = Unit
                    override fun onProviderEnabled(p: String) = Unit
                    override fun onProviderDisabled(p: String) = Unit
                }
                cont.invokeOnCancellation { main.post { runCatching { lm.removeUpdates(listener) } } }
                main.post {
                    runCatching {
                        @Suppress("DEPRECATION")
                        lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                    }.onFailure {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun bestLastKnown(lm: LocationManager): Location? {
        val now = System.currentTimeMillis()
        val candidates = runCatching { lm.getProviders(true) }.getOrDefault(emptyList())
            .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
            .filter { loc -> now - loc.time <= MAX_CACHE_AGE_MS }
        return candidates.minByOrNull { loc -> if (loc.hasAccuracy()) loc.accuracy else Float.MAX_VALUE }
    }

    suspend fun reverseGeocode(context: Context, lngWgs84: Double, latWgs84: Double): String {
        if (!Geocoder.isPresent()) return ""
        return withTimeoutOrNull(3_000L) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val geocoder = Geocoder(context.applicationContext, Locale.CHINA)
                    @Suppress("DEPRECATION")
                    val list = geocoder.getFromLocation(latWgs84, lngWgs84, 1)
                    val addr = list?.firstOrNull()
                    addr?.getAddressLine(0)?.trim().orEmpty()
                }.getOrDefault("")
            }
        }.orEmpty()
    }
}
