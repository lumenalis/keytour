package io.github.cherycontrol

/** Only fixed local reasons are displayed; never expose a callback payload or proof. */
object SliderFailureFeedback {
 fun cancelled(error:Throwable)=error.message=="Slider cancelled"
 fun message(error:Throwable):String {
  val reason=when(error.message) {
   "Slider cancelled"->"你已取消滑块验证"
   "Slider expired","Slider session not pending"->"滑块验证已过期"
   "Slider source mismatch"->"验证结果来源校验失败"
   "Slider TLS validation failed"->"验证页面安全连接失败"
   "Slider HTTP error","Slider page failed to load"->"验证页面加载失败"
   "Slider WebView stopped"->"系统验证组件意外退出"
   "Verification component failed"->"验证组件返回失败"
   else->"滑块结果未被 App 接受"
  }
  return "$reason，未发送短信，请重新获取。"
 }
}
