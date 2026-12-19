package io.github.cherycontrol
import org.junit.Test
import org.junit.Assert.*
class SmsCaptchaPolicyTest {
 private fun failure(message:String,http:Int=400,code:String="5001",stage:String="获取短信验证码失败")=LoginRequestFailure(stage,http,code,message)
 @Test fun onlyExplicitDefinitiveCaptchaRejectionRequestsSlider() {
  for(m in listOf("请先完成滑块验证","滑块验证失败","图形验证码不能为空","需要人机验证","captcha required","slideVerifyParam missing"))assertTrue(m,SmsFailurePolicy.requiresSlider(failure(m)))
  assertTrue(SmsFailurePolicy.requiresSlider(failure("滑块校验未通过",200)))
 }
 @Test fun genericErrorsAndUncertainSendsCannotOpenSlider() {
  for(m in listOf("","请求参数格式不正确","验证码错误","安全验证服务异常","滑块验证服务不可用"))assertFalse(m,SmsFailurePolicy.requiresSlider(failure(m)))
  assertFalse(SmsFailurePolicy.requiresSlider(failure("请先完成滑块验证",500)))
  assertFalse(SmsFailurePolicy.requiresSlider(failure("请先完成滑块验证",stage="验证码登录失败")))
  assertFalse(SmsFailurePolicy.requiresSlider(failure("captcha required",200,"200")))
  assertFalse(SmsFailurePolicy.requiresSlider(java.io.IOException("timeout")))
 }
 @Test fun rateLimitAlwaysTakesPriority() {
  val e=failure("滑块验证请求过于频繁，请稍后再试");assertFalse(SmsFailurePolicy.requiresSlider(e));assertEquals(SmsFailurePolicy.Outcome.RATE_LIMITED,SmsFailurePolicy.outcome(e))
  assertFalse(SmsFailurePolicy.requiresSlider(failure("captcha required",429)))
 }
 @Test fun screenshotResponseReachesPolicyThroughActualTransport() {
  val transport=LoginDiagnosticsTransport(io.github.cheryvehiclesdk.HTTPTransport {_,_,_,_,_->io.github.cheryvehiclesdk.HTTPResponse(200,"""{"status":400,"message":"滑动验证失败"}""")})
  val responseFailure=assertThrows(LoginRequestFailure::class.java) {transport.request("POST","https://example.test/api/v1/common/mobile/sms",emptyMap(),null,1000)}
  assertEquals(200,responseFailure.httpStatus);assertEquals("400",responseFailure.businessCode);assertEquals("滑动验证失败",responseFailure.serverMessage);assertTrue(SmsFailurePolicy.requiresSlider(responseFailure))
  assertFalse(SmsFailurePolicy.requiresSlider(failure("滑动验证失败",500)))
  assertFalse(SmsFailurePolicy.requiresSlider(failure("滑动验证失败",stage="验证码登录失败")))
  assertFalse(SmsFailurePolicy.requiresSlider(failure("滑动验证请求频繁，请稍后再试")))
 }
}
