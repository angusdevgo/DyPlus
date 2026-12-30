package com.angus.dylite.core.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.nio.charset.Charset
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

enum class LocationSource {
    MANUAL,
    SYSTEM,
    IP,
}

data class ResolvedCity(
    val cityName: String,
    val cityCode: String = "",
    val source: LocationSource = LocationSource.IP,
) {
    val fromSystemLocation: Boolean
        get() = source == LocationSource.SYSTEM || source == LocationSource.MANUAL
}

/**
 * Low-power, drift-resistant city resolver for the Nearby tab:
 * - Strict priority: MANUAL > persisted/fresh SYSTEM > IP (never downgrades SYSTEM/MANUAL to IP).
 * - Zero background tracking: no persistent listeners, no GPS wakeups, 12-hour persisted TTL.
 * - Single low-power NETWORK_PROVIDER fix with 4s timeout + immediate cancellation.
 * - Dual reverse geocoding: system Geocoder first, offline 330+ city catalog fallback on failure.
 * - IP fallback skips active VPN/proxy and rejects province-only values (e.g. "山西省").
 */
object CityLocationResolver {
    private const val TAG = "CityLocationResolver"
    private const val PREFS_NAME = "dyplus_location_prefs"
    private const val KEY_MANUAL_NAME = "manual_city_name"
    private const val KEY_MANUAL_CODE = "manual_city_code"
    private const val KEY_SYS_NAME = "sys_city_name"
    private const val KEY_SYS_CODE = "sys_city_code"
    private const val KEY_SYS_TIME = "sys_city_time"

    private const val SYSTEM_CACHE_TTL_MS = 12L * 60L * 60L * 1000L
    private const val LAST_KNOWN_MAX_AGE_MS = 30L * 60L * 1000L
    private const val SINGLE_FIX_TIMEOUT_MS = 4000L
    private const val GEOCODER_TIMEOUT_MS = 2500L

    @Volatile
    private var cachedCity: ResolvedCity? = null

    private val ipClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .build()
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun hasCoarseLocationPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Synchronous zero-power lookup of in-memory or persisted MANUAL / SYSTEM city.
     * Safe to call during Compose initialization without triggering any location hardware or network.
     */
    fun getCachedOrPersistedCity(context: Context): ResolvedCity? {
        loadManualCity(context)?.let { manual ->
            cachedCity = manual
            return manual
        }
        loadPersistedSystemCity(context)?.first?.let { persisted ->
            if (cachedCity == null || cachedCity?.source == LocationSource.IP) {
                cachedCity = persisted
            }
            return persisted
        }
        return cachedCity
    }

    fun setManualCity(context: Context, cityName: String, cityCode: String = ""): ResolvedCity {
        val clean = ChinaCityCatalog.normalizeName(cityName).ifBlank { cityName.trim() }
        val resolvedCode = cityCode.ifBlank { ChinaCityCatalog.findByName(clean)?.code.orEmpty() }
        prefs(context).edit()
            .putString(KEY_MANUAL_NAME, clean)
            .putString(KEY_MANUAL_CODE, resolvedCode)
            .apply()
        val result = ResolvedCity(
            cityName = clean,
            cityCode = resolvedCode,
            source = LocationSource.MANUAL,
        )
        cachedCity = result
        return result
    }

    fun clearManualCity(context: Context) {
        prefs(context).edit()
            .remove(KEY_MANUAL_NAME)
            .remove(KEY_MANUAL_CODE)
            .apply()
        if (cachedCity?.source == LocationSource.MANUAL) {
            cachedCity = loadPersistedSystemCity(context)?.first
        }
    }

    /**
     * Resolves current city on demand (only when user opens Nearby or taps relocate).
     * Never wakes up GPS; honors 12-hour persisted system cache unless [forceRefresh] is true.
     */
    suspend fun resolveCity(context: Context, forceRefresh: Boolean = false): ResolvedCity? =
        withContext(Dispatchers.IO) {
            // 1. User manual city always wins and never drifts
            loadManualCity(context)?.let { manual ->
                cachedCity = manual
                return@withContext manual
            }

            // 2. Reuse persisted system city within 12h TTL (zero hardware wakeup)
            val persistedSys = loadPersistedSystemCity(context)
            val now = System.currentTimeMillis()
            if (!forceRefresh && persistedSys != null && (now - persistedSys.second) < SYSTEM_CACHE_TTL_MS) {
                cachedCity = persistedSys.first
                return@withContext persistedSys.first
            }

            // 3. Low-power single system location (network/passive only, never GPS)
            val hasPerm = hasCoarseLocationPermission(context)
            if (hasPerm) {
                val fromSys = resolveFromSystemLocation(context, forceRefresh = forceRefresh)
                if (fromSys != null) {
                    persistSystemCity(context, fromSys)
                    cachedCity = fromSys
                    return@withContext fromSys
                }
            }

            // 4. Never downgrade an existing persisted SYSTEM city to a noisy IP lookup
            if (persistedSys != null) {
                cachedCity = persistedSys.first
                return@withContext persistedSys.first
            }

            // 5. Reuse recent in-memory IP result if not forcing refresh
            val current = cachedCity
            if (!forceRefresh && current != null) {
                return@withContext current
            }

            // 6. IP fallback only when no VPN/proxy is active and no system city exists
            if (isVpnActive(context)) {
                Log.i(TAG, "Active VPN detected; skipping IP city fallback to avoid drift")
                return@withContext null
            }

            val fromIp = resolveFromIp()
            if (fromIp != null) {
                cachedCity = fromIp
                return@withContext fromIp
            }

            cachedCity
        }

    private fun loadManualCity(context: Context): ResolvedCity? {
        val p = prefs(context)
        val name = p.getString(KEY_MANUAL_NAME, "").orEmpty().trim()
        if (name.isBlank()) return null
        val code = p.getString(KEY_MANUAL_CODE, "").orEmpty()
            .ifBlank { ChinaCityCatalog.findByName(name)?.code.orEmpty() }
        return ResolvedCity(cityName = name, cityCode = code, source = LocationSource.MANUAL)
    }

    private fun loadPersistedSystemCity(context: Context): Pair<ResolvedCity, Long>? {
        val p = prefs(context)
        val name = p.getString(KEY_SYS_NAME, "").orEmpty().trim()
        if (name.isBlank()) return null
        val code = p.getString(KEY_SYS_CODE, "").orEmpty()
            .ifBlank { ChinaCityCatalog.findByName(name)?.code.orEmpty() }
        val time = p.getLong(KEY_SYS_TIME, 0L)
        return ResolvedCity(cityName = name, cityCode = code, source = LocationSource.SYSTEM) to time
    }

    private fun persistSystemCity(context: Context, city: ResolvedCity) {
        prefs(context).edit()
            .putString(KEY_SYS_NAME, city.cityName)
            .putString(KEY_SYS_CODE, city.cityCode)
            .putLong(KEY_SYS_TIME, System.currentTimeMillis())
            .apply()
    }

    @SuppressLint("MissingPermission")
    private suspend fun resolveFromSystemLocation(
        context: Context,
        forceRefresh: Boolean,
    ): ResolvedCity? {
        return runCatching {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
            val now = System.currentTimeMillis()

            // First try zero-power recent cached location (within 30 minutes)
            var location: Location? = if (!forceRefresh) {
                findRecentLastKnownLocation(lm, now)
            } else {
                null
            }

            // If missing or forced refresh, request ONE low-power network fix (never GPS) with 4s timeout
            if (location == null) {
                location = requestSingleLowPowerFix(context, lm)
            }

            // Last resort: accept any non-expired last known location
            if (location == null) {
                location = findRecentLastKnownLocation(lm, now, maxAgeMs = SYSTEM_CACHE_TTL_MS)
            }

            val loc = location ?: return null
            reverseGeocodeToCity(context, loc.latitude, loc.longitude)
        }.onFailure {
            Log.w(TAG, "System location resolve skipped: ${it.message}")
        }.getOrNull()
    }

    @SuppressLint("MissingPermission")
    private fun findRecentLastKnownLocation(
        lm: LocationManager,
        now: Long,
        maxAgeMs: Long = LAST_KNOWN_MAX_AGE_MS,
    ): Location? {
        val providers = buildList {
            add(LocationManager.NETWORK_PROVIDER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.PASSIVE_PROVIDER)
        }
        var best: Location? = null
        for (p in providers) {
            val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
            val age = now - loc.time
            if (age in 0..maxAgeMs && (best == null || loc.time > best.time)) {
                best = loc
            }
        }
        return best
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestSingleLowPowerFix(
        context: Context,
        lm: LocationManager,
    ): Location? {
        // Prefer NETWORK_PROVIDER (cell/Wi-Fi only, no GPS radio wakeup); fallback to FUSED on API 31+
        val provider = when {
            runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false) ->
                LocationManager.NETWORK_PROVIDER
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                runCatching { lm.isProviderEnabled(LocationManager.FUSED_PROVIDER) }.getOrDefault(false) ->
                LocationManager.FUSED_PROVIDER
            else -> return null
        }

        return withTimeoutOrNull(SINGLE_FIX_TIMEOUT_MS) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                suspendCancellableCoroutine { cont ->
                    val signal = CancellationSignal()
                    cont.invokeOnCancellation { runCatching { signal.cancel() } }
                    runCatching {
                        lm.getCurrentLocation(
                            provider,
                            signal,
                            context.mainExecutor,
                        ) { loc ->
                            if (cont.isActive) cont.resume(loc)
                        }
                    }.onFailure {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            } else {
                suspendCancellableCoroutine { cont ->
                    val listener = object : LocationListener {
                        override fun onLocationChanged(loc: Location) {
                            runCatching { lm.removeUpdates(this) }
                            if (cont.isActive) cont.resume(loc)
                        }

                        @Deprecated("Deprecated in Android API")
                        override fun onStatusChanged(p: String?, status: Int, extras: Bundle?) {}
                        override fun onProviderEnabled(p: String) {}
                        override fun onProviderDisabled(p: String) {
                            runCatching { lm.removeUpdates(this) }
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                    cont.invokeOnCancellation { runCatching { lm.removeUpdates(listener) } }
                    runCatching {
                        @Suppress("DEPRECATION")
                        lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                    }.onFailure {
                        runCatching { lm.removeUpdates(listener) }
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
        }
    }

    private suspend fun reverseGeocodeToCity(
        context: Context,
        lat: Double,
        lon: Double,
    ): ResolvedCity? {
        // 1. Try system Geocoder first (fast & district-accurate when ROM supports it)
        val geocoded = runCatching {
            if (!Geocoder.isPresent()) return@runCatching null
            val geocoder = Geocoder(context, Locale.CHINA)
            val addr = fetchAddressFromGeocoder(geocoder, lat, lon) ?: return@runCatching null
            val rawCity = addr.locality?.takeIf { it.isNotBlank() }
                ?: addr.subAdminArea?.takeIf { it.isNotBlank() }
                ?: addr.adminArea?.takeIf { it.isNotBlank() }
                ?: return@runCatching null
            if (ChinaCityCatalog.isProvinceOnlyName(rawCity)) return@runCatching null
            val matched = ChinaCityCatalog.findByName(rawCity)
            val clean = matched?.name ?: ChinaCityCatalog.normalizeName(rawCity)
            if (clean.isBlank()) null
            else ResolvedCity(
                cityName = clean,
                cityCode = matched?.code.orEmpty(),
                source = LocationSource.SYSTEM,
            )
        }.getOrNull()

        if (geocoded != null) return geocoded

        // 2. Offline deterministic fallback using 330+ Chinese prefecture coordinates
        val nearest = ChinaCityCatalog.findNearestCity(lat, lon) ?: return null
        return ResolvedCity(
            cityName = nearest.name,
            cityCode = nearest.code,
            source = LocationSource.SYSTEM,
        )
    }

    private suspend fun fetchAddressFromGeocoder(
        geocoder: Geocoder,
        lat: Double,
        lon: Double,
    ): Address? {
        return withTimeoutOrNull(GEOCODER_TIMEOUT_MS) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    runCatching {
                        geocoder.getFromLocation(lat, lon, 1) { addresses ->
                            if (cont.isActive) cont.resume(addresses.firstOrNull())
                        }
                    }.onFailure {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            } else {
                withContext(Dispatchers.IO) {
                    @Suppress("DEPRECATION")
                    runCatching { geocoder.getFromLocation(lat, lon, 1)?.firstOrNull() }.getOrNull()
                }
            }
        }
    }

    private fun isVpnActive(context: Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val active = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(active) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }.getOrDefault(false)
    }

    private fun resolveFromIp(): ResolvedCity? {
        runCatching {
            val req = Request.Builder()
                .url("https://whois.pconline.com.cn/ipJson.jsp?json=true")
                .header("User-Agent", "Mozilla/5.0")
                .get()
                .build()
            ipClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val bytes = resp.body?.bytes() ?: return@use
                    val text = String(bytes, Charset.forName("GBK"))
                    val city = Regex(""""city"\s*:\s*"([^"]*)"""").find(text)?.groupValues?.getOrNull(1).orEmpty()
                    val pro = Regex(""""pro"\s*:\s*"([^"]*)"""").find(text)?.groupValues?.getOrNull(1).orEmpty()
                    val code = Regex(""""cityCode"\s*:\s*"(\d+)"""").find(text)?.groupValues?.getOrNull(1).orEmpty()
                    return parseAndValidateIpCity(city = city, pro = pro, rawCode = code)
                }
            }
        }
        return null
    }

    /**
     * Validates IP geolocation fields and rejects province-only fallbacks such as "山西省".
     */
    internal fun parseAndValidateIpCity(
        city: String,
        pro: String,
        rawCode: String = "",
    ): ResolvedCity? {
        val cityTrim = city.trim()
        if (cityTrim.isNotBlank() && !ChinaCityCatalog.isProvinceOnlyName(cityTrim)) {
            val matched = ChinaCityCatalog.findByName(cityTrim)
            val clean = matched?.name ?: ChinaCityCatalog.normalizeName(cityTrim)
            if (clean.isNotBlank()) {
                return ResolvedCity(
                    cityName = clean,
                    cityCode = matched?.code ?: rawCode,
                    source = LocationSource.IP,
                )
            }
        }

        // Only allow province field when it is a municipality or SAR (e.g. 北京市 / 上海市 / 香港)
        val proClean = ChinaCityCatalog.normalizeName(pro)
        if (proClean in ChinaCityCatalog.MUNICIPALITIES_AND_SARS) {
            val matched = ChinaCityCatalog.findByName(proClean)
            return ResolvedCity(
                cityName = matched?.name ?: proClean,
                cityCode = matched?.code ?: rawCode,
                source = LocationSource.IP,
            )
        }
        return null
    }
}
