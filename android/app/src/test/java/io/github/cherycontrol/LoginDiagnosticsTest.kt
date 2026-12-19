package io.github.cherycontrol
import io.github.cheryvehiclesdk.*
import org.junit.Assert.*
import org.junit.Test
class LoginDiagnosticsTest {
    private fun call(path: String,reply: HTTPResponse): HTTPResponse = LoginDiagnosticsTransport(HTTPTransport {_,_,_,_,_ -> reply}).request("POST","https://example.test$path",emptyMap(),null,1000)
    @Test fun retainsSMSStageAnd999Message() {
        val e = assertThrows(LoginRequestFailure::class.java) {call("/api/v1/common/mobile/sms",HTTPResponse(200,"""{"status":999,"message":"请先完成安全验证"}"""))}
        assertEquals("获取短信验证码失败",e.stage);assertEquals(200,e.httpStatus);assertEquals("999",e.businessCode);assertTrue(e.message!!.contains("请先完成安全验证"))
    }
    @Test fun separatesLoginFromSMSAndHTTPFailures() {
        val e = assertThrows(LoginRequestFailure::class.java) {call("/api/v1/uaa/mobile/mobile-code-login",HTTPResponse(400,"""{"status":500,"msg":"验证码已过期"}"""))}
        assertEquals("验证码登录失败",e.stage);assertEquals(400,e.httpStatus);assertEquals("验证码已过期",e.serverMessage)
    }
    @Test fun successAndNonLoginResponsesPassThrough() {
        val good = HTTPResponse(200,"""{"status":200,"data":{"accessToken":"test"}}""");assertSame(good,call("/api/v1/uaa/mobile/mobile-code-login",good))
        val other = HTTPResponse(200,"""{"status":999,"message":"unchanged"}""");assertSame(other,call("/web/chery/car-service/v2/car-manage/list",other))
    }
    @Test fun diagnosticsPreserveSMSCooldownClassification() {
        assertEquals(SmsFailurePolicy.Outcome.REJECTED,SmsFailurePolicy.outcome(LoginRequestFailure("短信",200,"500","拒绝")))
        assertEquals(SmsFailurePolicy.Outcome.RATE_LIMITED,SmsFailurePolicy.outcome(LoginRequestFailure("短信",200,"429","限流")))
        assertEquals(SmsFailurePolicy.Outcome.UNCERTAIN,SmsFailurePolicy.outcome(LoginRequestFailure("短信",503,"","繁忙")))
    }
    @Test fun sanitizesCredentialsAndBoundsMessages() {
        val e = LoginRequestFailure("验证码登录失败",200,"999","手机号13800000000 验证码123456 password=secret token=abc echoed-pass".repeat(10)).redacting("echoed-pass")
        assertFalse(e.message!!.contains("13800000000"));assertFalse(e.message!!.contains("123456"));assertFalse(e.message!!.contains("secret"));assertFalse(e.message!!.contains("token=abc"));assertFalse(e.message!!.contains("echoed-pass"));assertTrue(e.serverMessage.length <= 280)
    }
}
