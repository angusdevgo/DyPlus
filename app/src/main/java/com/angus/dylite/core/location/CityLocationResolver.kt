package com.angus.dylite.core.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.nio.charset.Charset
import java.util.Locale
import java.util.concurrent.TimeUnit

data class ResolvedCity(
    val cityName: String,
    val cityCode: String = "",
    val fromSystemLocation: Boolean = false,
)

object CityLocationResolver {
    private const val TAG = "CityLocationResolver"

    @Volatile
    private var cachedCity: ResolvedCity? = null

    private val ipClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .build()
    }

    fun hasCoarseLocationPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
    }

    suspend fun resolveCity(context: Context, forceRefresh: Boolean = false): ResolvedCity? = withContext(Dispatchers.IO) {
        val current = cachedCity
        val hasPerm = hasCoarseLocationPermission(context)
        if (!forceRefresh && current != null && (current.fromSystemLocation || !hasPerm)) {
            return@withContext current
        }

        // 1. Try system coarse/network location + Geocoder when permitted
        if (hasPerm) {
            val fromSys = resolveFromSystemLocation(context)
            if (fromSys != null) {
                cachedCity = fromSys
                return@withContext fromSys
            }
        }

        // 2. Zero-friction IP geolocation fallback (works immediately even before permission grant)
        val fromIp = resolveFromIp()
        if (fromIp != null) {
            cachedCity = fromIp
            return@withContext fromIp
        }

        cachedCity
    }

    @SuppressLint("MissingPermission")
    private fun resolveFromSystemLocation(context: Context): ResolvedCity? {
        return runCatching {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
            val providers = listOf(
                LocationManager.NETWORK_PROVIDER,
                LocationManager.GPS_PROVIDER,
                LocationManager.PASSIVE_PROVIDER,
            )
            var best: Location? = null
            for (p in providers) {
                val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
                if (best == null || loc.time > best.time) {
                    best = loc
                }
            }
            val location = best ?: return null
            if (!Geocoder.isPresent()) return null
            val geocoder = Geocoder(context, Locale.CHINA)
            @Suppress("DEPRECATION")
            val addresses = geocoder.getFromLocation(location.latitude, location.longitude, 1)
            val addr = addresses?.firstOrNull() ?: return null
            val rawCity = addr.locality?.takeIf { it.isNotBlank() }
                ?: addr.subAdminArea?.takeIf { it.isNotBlank() }
                ?: addr.adminArea?.takeIf { it.isNotBlank() }
                ?: return null
            val clean = normalizeCityName(rawCity)
            if (clean.isBlank()) null
            else ResolvedCity(
                cityName = clean,
                cityCode = CITY_CODE_MAP[clean].orEmpty(),
                fromSystemLocation = true,
            )
        }.onFailure {
            Log.w(TAG, "System location resolve skipped: ${it.message}")
        }.getOrNull()
    }

    private fun resolveFromIp(): ResolvedCity? {
        // Primary: pconline IP JSON (fast in CN, GBK-encoded)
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
                    val city = Regex(""""city"\s*:\s*"([^"]+)"""").find(text)?.groupValues?.getOrNull(1).orEmpty()
                    val pro = Regex(""""pro"\s*:\s*"([^"]+)"""").find(text)?.groupValues?.getOrNull(1).orEmpty()
                    val code = Regex(""""cityCode"\s*:\s*"(\d+)"""").find(text)?.groupValues?.getOrNull(1).orEmpty()
                    val clean = normalizeCityName(city.ifBlank { pro })
                    if (clean.isNotBlank()) {
                        return ResolvedCity(
                            cityName = clean,
                            cityCode = CITY_CODE_MAP[clean] ?: code,
                            fromSystemLocation = false,
                        )
                    }
                }
            }
        }
        return null
    }

    private fun normalizeCityName(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        return trimmed
            .removeSuffix("市")
            .removeSuffix("特别行政区")
            .removeSuffix("地区")
            .removeSuffix("自治州")
            .trim()
    }

    private val CITY_CODE_MAP = mapOf(
        "北京" to "110000",
        "天津" to "120000",
        "上海" to "310000",
        "重庆" to "500000",
        "广州" to "440100",
        "深圳" to "440300",
        "珠海" to "440400",
        "佛山" to "440600",
        "东莞" to "441900",
        "惠州" to "441300",
        "杭州" to "330100",
        "宁波" to "330200",
        "温州" to "330300",
        "南京" to "320100",
        "苏州" to "320500",
        "无锡" to "320200",
        "成都" to "510100",
        "武汉" to "420100",
        "西安" to "610100",
        "郑州" to "410100",
        "长沙" to "430100",
        "青岛" to "370200",
        "济南" to "370100",
        "沈阳" to "210100",
        "大连" to "210200",
        "哈尔滨" to "230100",
        "长春" to "220100",
        "福州" to "350100",
        "厦门" to "350200",
        "合肥" to "340100",
        "昆明" to "530100",
        "南宁" to "450100",
        "贵阳" to "520100",
        "太原" to "140100",
        "石家庄" to "130100",
        "南昌" to "360100",
        "海口" to "460100",
        "兰州" to "620100",
        "乌鲁木齐" to "650100",
    )
}
