package io.github.cherycontrol

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** 本地坐标转换：高德地图使用 GCJ-02，车辆可能上报 WGS84（GPS 原始）或 BD09（百度）。不联网、不上传坐标。 */
object GeoCoord {
    private fun outOfChina(longitude: Double, latitude: Double)=longitude<72.004 || longitude>137.8347 || latitude<0.8293 || latitude>55.8271

    private fun transformLat(x: Double, y: Double): Double {
        var r=-100.0+2.0*x+3.0*y+0.2*y*y+0.1*x*y+0.2*sqrt(abs(x))
        r+=(20.0*sin(6.0*x*PI)+20.0*sin(2.0*x*PI))*2.0/3.0
        r+=(20.0*sin(y*PI)+40.0*sin(y/3.0*PI))*2.0/3.0
        r+=(160.0*sin(y/12.0*PI)+320.0*sin(y*PI/30.0))*2.0/3.0
        return r
    }

    private fun transformLng(x: Double, y: Double): Double {
        var r=300.0+x+2.0*y+0.1*x*x+0.1*x*y+0.1*sqrt(abs(x))
        r+=(20.0*sin(6.0*x*PI)+20.0*sin(2.0*x*PI))*2.0/3.0
        r+=(20.0*sin(x*PI)+40.0*sin(x/3.0*PI))*2.0/3.0
        r+=(150.0*sin(x/12.0*PI)+300.0*sin(x/30.0*PI))*2.0/3.0
        return r
    }

    /** 返回 (纬度, 经度)。 */
    fun wgs84ToGcj02(latitude: Double, longitude: Double): Pair<Double,Double> {
        if(outOfChina(longitude,latitude)) return latitude to longitude
        val a=6378245.0
        val ee=0.00669342162296594323
        val radLat=latitude/180.0*PI
        var magic=sin(radLat)
        magic=1.0-ee*magic*magic
        val sqrtMagic=sqrt(magic)
        var dLat=transformLat(longitude-105.0,latitude-35.0)
        var dLng=transformLng(longitude-105.0,latitude-35.0)
        dLat=dLat*180.0/((a*(1.0-ee))/(magic*sqrtMagic)*PI)
        dLng=dLng*180.0/(a/sqrtMagic*cos(radLat)*PI)
        return (latitude+dLat) to (longitude+dLng)
    }

    /** 返回 (纬度, 经度)。 */
    fun bd09ToGcj02(latitude: Double, longitude: Double): Pair<Double,Double> {
        val x=longitude-0.0065
        val y=latitude-0.006
        val z=sqrt(x*x+y*y)-0.00002*sin(y*PI*3000.0/180.0)
        val theta=atan2(y,x)-0.000003*cos(x*PI*3000.0/180.0)
        return (z*sin(theta)) to (z*cos(theta))
    }

    /**
     * 转为高德地图使用的 GCJ-02 坐标 (纬度, 经度)。
     * UNKNOWN 保持原值，与旧版地图页面一致，并在状态栏提示可能存在偏移。
     */
    fun toGcj02(location: VehicleLocation): Pair<Double,Double> = when(location.system) {
        VehicleCoordinateSystem.WGS84 -> wgs84ToGcj02(location.latitude,location.longitude)
        VehicleCoordinateSystem.BD09 -> bd09ToGcj02(location.latitude,location.longitude)
        else -> location.latitude to location.longitude
    }
}
