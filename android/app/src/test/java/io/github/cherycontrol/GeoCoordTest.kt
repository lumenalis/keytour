package io.github.cherycontrol

import org.junit.Assert.assertEquals
import org.junit.Test

class GeoCoordTest {
    @Test fun wgs84ConvertsToGcj02InChina() {
        val (lat,lng)=GeoCoord.toGcj02(VehicleLocation(31.2304,121.4737,VehicleCoordinateSystem.WGS84))
        assertEquals(31.2284577,lat,1e-5)
        assertEquals(121.4782231,lng,1e-5)
    }

    @Test fun bd09ConvertsToGcj02() {
        val (lat,lng)=GeoCoord.toGcj02(VehicleLocation(31.2304,121.4737,VehicleCoordinateSystem.BD09))
        assertEquals(31.224342,lat,1e-5)
        assertEquals(121.4671951,lng,1e-5)
    }

    @Test fun gcj02AndUnknownStayUnchanged() {
        for(system in listOf(VehicleCoordinateSystem.GCJ02,VehicleCoordinateSystem.UNKNOWN)) {
            val (lat,lng)=GeoCoord.toGcj02(VehicleLocation(31.2304,121.4737,system))
            assertEquals(31.2304,lat,0.0)
            assertEquals(121.4737,lng,0.0)
        }
    }

    @Test fun outsideChinaStaysUnchanged() {
        val (lat,lng)=GeoCoord.toGcj02(VehicleLocation(48.8566,2.3522,VehicleCoordinateSystem.WGS84))
        assertEquals(48.8566,lat,0.0)
        assertEquals(2.3522,lng,0.0)
    }
}
