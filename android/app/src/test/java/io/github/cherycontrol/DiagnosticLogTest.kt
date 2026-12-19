package io.github.cherycontrol

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import java.nio.file.Files

class DiagnosticLogTest {
    @Test fun recursiveRedactionHidesPrivateFieldsAndPreservesEndpointAndCorrelations() {
        val id="123e4567-e89b-12d3-a456-426614174000"
        val input=JSONObject().put("requestId",id).put("nonce",id).put("url","https://example.test/api/vehicle?access_token=synthetic-sensitive")
            .put("vin","LAAAAAAAAAAAAAAAA").put("nested",JSONObject().put("lat",31.2).put("ownerName","姓名").put("iccid","123456789"))
            .put("body","""{"accessToken":"synthetic-token","location":{"lat":31.2},"phone":"13800000000"}""")
        val safe=DiagnosticRedactor.clean(input) as JSONObject
        assertEquals(id,safe.getString("requestId"));assertEquals(id,safe.getString("nonce"))
        assertTrue(safe.getString("url").contains("/api/vehicle"));assertFalse(safe.toString().contains("synthetic-sensitive"))
        assertFalse(safe.toString().contains("synthetic-token"));assertFalse(safe.toString().contains("13800000000"));assertFalse(safe.toString().contains("姓名"))
        assertEquals("[VIN…AAAA]",safe.getString("vin"))
        assertEquals(safe.toString(),(DiagnosticRedactor.clean(safe) as JSONObject).toString())
    }
    @Test fun disabledLoggingRotationAndExportRedactsEarlierRawData() {
        val dir=Files.createTempDirectory("chery-log-").toFile()
        val export=Files.createTempFile("chery-export-",".jsonl").toFile()
        var enabled=false;var redacts=false
        try {
            val log=DiagnosticLog(dir,{enabled},{redacts},500)
            log.record("ignored");assertEquals(0,dir.listFiles()!!.size)
            enabled=true
            for(i in 0..20) log.record("test",JSONObject().put("accessToken","synthetic-sensitive-$i"))
            assertTrue(dir.listFiles()!!.size<=3)
            assertTrue(dir.listFiles()!!.any {it.readText().contains("synthetic-sensitive")})
            log.export(export,true);assertFalse(export.readText().contains("synthetic-sensitive"))
            log.export(export,false);assertTrue(export.readText().contains("synthetic-sensitive"))
            log.clear();assertEquals(0,dir.listFiles()!!.size)
        } finally {dir.deleteRecursively();export.delete()}
    }
}
