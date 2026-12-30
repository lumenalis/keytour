package io.github.cherycontrol

import android.content.Context
import com.amap.api.services.core.AMapException
import com.amap.api.services.core.LatLonPoint
import com.amap.api.services.core.ServiceSettings
import com.amap.api.services.geocoder.GeocodeSearch
import com.amap.api.services.geocoder.RegeocodeQuery
import org.json.JSONObject
import java.util.Locale

/** 首页定位条使用的最近一次车辆位置（本机缓存）。 */
data class HomeLocation(
    val latitude: Double,
    val longitude: Double,
    val system: VehicleCoordinateSystem = VehicleCoordinateSystem.UNKNOWN,
    val reportedAt: String = "",
    val address: String = "",
    val addressAt: Long = 0L,
    val fetchedAt: Long = 0L
) {
    /** 地图/地址统一使用 GCJ-02 坐标。 */
    fun displayPoint(): Pair<Double, Double> =
        GeoCoord.toGcj02(VehicleLocation(latitude, longitude, system, reportedAt))

    fun json(): JSONObject = JSONObject()
        .put("lat", latitude).put("lng", longitude).put("system", system.name)
        .put("reportedAt", reportedAt).put("address", address)
        .put("addressAt", addressAt).put("fetchedAt", fetchedAt)

    companion object {
        fun parse(raw: String?): HomeLocation? = runCatching {
            val j = JSONObject(raw ?: return null)
            val sys = runCatching { VehicleCoordinateSystem.valueOf(j.optString("system")) }.getOrDefault(VehicleCoordinateSystem.UNKNOWN)
            HomeLocation(j.getDouble("lat"), j.getDouble("lng"), sys, j.optString("reportedAt"), j.optString("address"), j.optLong("addressAt"), j.optLong("fetchedAt"))
        }.getOrNull()
    }
}

/** Key 无效 / 未绑定包名与签名等错误（UI 上提示「Key 可能无效」）。 */
class GeocodeKeyException(message: String) : Exception(message)

/**
 * 首页位置条的数据：
 * - 车辆位置（经纬度）每 10 分钟最多读取一次，来自车况服务；
 * - 地址解析（逆地理编码）仅在用户填写了自己的高德 Key 且明确同意「坐标发送给高德换取地址」后调用；
 * - 未填 Key、未同意或解析失败时显示经纬度 / 「点击查看车辆位置」，不接第三方地址服务。
 */
object HomeLocationStore {
    private const val PREFS = "home_location"
    const val FRESH_MS = 10 * 60 * 1000L
    const val GEOCODE_RETRY_MS = 10 * 60 * 1000L

    fun cached(c: Context, vin: String): HomeLocation? =
        HomeLocation.parse(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(vin, null))

    fun save(c: Context, vin: String, loc: HomeLocation) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(vin, loc.json().toString()).apply()
    }

    fun clear(c: Context, vin: String) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(vin).apply()
    }

    fun needsFetch(loc: HomeLocation?, now: Long): Boolean = loc == null || now - loc.fetchedAt > FRESH_MS

    /** 是否该尝试解析地址：有 Key、用户同意、还没有地址且不在失败冷却期内。 */
    fun needsAddress(c: Context, loc: HomeLocation?, now: Long): Boolean {
        if (loc == null || loc.address.isNotBlank()) return false
        if (AmapKey.current(c).isBlank() || !AmapKey.geocodeAllowed(c)) return false
        return loc.addressAt == 0L || now - loc.addressAt > GEOCODE_RETRY_MS
    }

    fun displayText(loc: HomeLocation?): String = when {
        loc == null -> "点击查看车辆位置"
        loc.address.isNotBlank() -> loc.address
        else -> "已定位 · " + formatCoords(loc.displayPoint().first, loc.displayPoint().second)
    }

    fun relativeTime(ms: Long, now: Long): String {
        if (ms <= 0L) return ""
        val d = now - ms
        return when {
            d < 60_000L -> "刚刚"
            d < 3_600_000L -> "${(d / 60_000L).coerceAtLeast(1)} 分钟前"
            d < 86_400_000L -> "${(d / 3_600_000L).coerceAtLeast(1)} 小时前"
            else -> "${(d / 86_400_000L).coerceAtLeast(1)} 天前"
        }
    }

    fun formatCoords(lat: Double, lng: Double): String = String.format(Locale.US, "%.4f, %.4f", lat, lng)

    /** 同步逆地理编码（必须放在后台线程调用）；失败时抛出 [GeocodeKeyException] 或原异常。 */
    fun reverseGeocode(c: Context, gcjLat: Double, gcjLng: Double): String {
        val key = AmapKey.current(c)
        require(key.isNotBlank()) { "未配置高德 Key" }
        require(AmapKey.geocodeAllowed(c)) { "地址解析未开启" }
        ServiceSettings.updatePrivacyShow(c, true, true)
        ServiceSettings.updatePrivacyAgree(c, true)
        ServiceSettings.getInstance().setApiKey(key)
        try {
            val search = GeocodeSearch(c)
            val address = search.getFromLocation(RegeocodeQuery(LatLonPoint(gcjLat, gcjLng), 200f, GeocodeSearch.AMAP))
            return address.formatAddress?.trim().orEmpty()
        } catch (e: AMapException) {
            val code = e.errorCode
            if (code == AMapException.CODE_AMAP_INVALID_USER_KEY ||
                code == AMapException.CODE_AMAP_INVALID_USER_SCODE ||
                code == AMapException.CODE_AMAP_USERKEY_PLAT_NOMATCH ||
                code == AMapException.CODE_AMAP_SIGNATURE_ERROR) {
                throw GeocodeKeyException(e.errorMessage ?: "Key 可能无效")
            }
            throw e
        }
    }
}
