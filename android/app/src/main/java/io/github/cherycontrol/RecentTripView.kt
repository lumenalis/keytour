package io.github.cherycontrol
import android.app.Activity
import android.app.AlertDialog
import android.view.View
import android.webkit.*
import android.widget.LinearLayout
import org.json.JSONObject
import org.json.JSONArray
import java.io.ByteArrayInputStream
object RecentTripView {
 fun points(j: JSONObject): JSONArray {
  val a=j.optJSONArray("points") ?: return JSONArray();if(a.length()>10000) return JSONArray()
  val out=JSONArray()
  for(i in 0 until a.length()) {
   val p=a.optJSONObject(i) ?: return JSONArray()
   val lat=(p.opt("lat") ?: p.opt("latitude"))?.toString()?.toDoubleOrNull() ?: return JSONArray()
   val lon=(p.opt("lon") ?: p.opt("lng") ?: p.opt("longitude"))?.toString()?.toDoubleOrNull() ?: return JSONArray()
   if(!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0 || (lat==0.0 && lon==0.0)) return JSONArray()
   out.put(JSONArray().put(lon).put(lat))
  };return out
 }
 fun render(a: Activity,body: LinearLayout,j: JSONObject) {
  val ui=UiKit(a)
  for((k,label) in listOf("startTime" to "开始时间","endTime" to "结束时间","distance" to "行程距离","consumeTime" to "行程时长")) {ui.label(body,label+"："+j.optString(k).takeUnless {it.isBlank() || it=="null"}.orEmpty().ifBlank {"未上报"}.take(80),15f);ui.space(body,8)}
  ui.label(body,"距离、时长按服务端原值展示，单位未确认，不估算能耗。",12f,ui.secondary);ui.space(body,12)
  renderMap(a,body,j)
 }
 fun renderMap(a: Activity,body: LinearLayout,j: JSONObject) {
  val ui=UiKit(a)
  val p=points(j)
  if(p.length()==0) {ui.label(body,"本次未返回完整有效轨迹",14f,ui.secondary);return}
  val host=ui.column().apply {background=ui.shape(ui.card,16);clipToOutline=true};body.addView(host)
  ui.space(body,10);ui.label(body,"轨迹坐标系未确认，地图可能存在偏移。",12f,ui.secondary)
  val open={host.removeAllViews();try {showMap(a,host,p)} catch(_: Exception) {ui.label(host,"地图暂时无法加载，请返回后重试。",14f,ui.secondary)} catch(_: LinkageError) {ui.label(host,"地图组件不可用，请更新系统WebView。",14f,ui.secondary)}}
  if(a.getSharedPreferences("map_privacy",0).getBoolean("amap_web_v1",false)) {open();return}
  host.addView(ui.action("显示行程轨迹") {
   AlertDialog.Builder(a).setTitle("显示高德行程地图？").setMessage("将使用高德地图服务展示轨迹坐标，不传递VIN或登录凭据，不申请手机定位。坐标系未确认，可能存在偏移。") .setNegativeButton("取消",null).setPositiveButton("同意并显示") {_,_->a.getSharedPreferences("map_privacy",0).edit().putBoolean("amap_web_v1",true).apply();if(host.isAttachedToWindow && !a.isFinishing && !a.isDestroyed) open()}.show()
  });ui.space(body,12)
 }
 @Suppress("SetJavaScriptEnabled") private fun showMap(a: Activity,body: LinearLayout,points: JSONArray) {
  if(body.findViewWithTag<View>("trip-map")!=null) return
  CookieManager.getInstance().setAcceptCookie(false)
  val host=a.getString(R.string.amap_web_service_host);val key=a.getString(R.string.amap_web_key)
  val config=runCatching {WebMapPolicy.configuration(key,host)}.getOrNull() ?: run {UiKit(a).label(body,"地图配置暂不可用",14f);return}
  val html="""<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1"><style>html,body,#map{height:100%;margin:0}#notice{position:absolute;top:8px;left:8px;right:8px;background:#17231fe8;color:white;padding:10px;border-radius:8px;font:14px sans-serif;z-index:99}.amap-marker-label{border:0;background:#17231f;color:#f5f7f6;border-radius:6px;padding:4px 8px}</style><div id="map"></div><div id="notice">轨迹坐标未校准 · 加载中</div><script>const cfg=$config;window._AMapSecurityConfig={serviceHost:cfg.serviceHost};const s=document.createElement('script');s.src='https://webapi.amap.com/maps?v=2.0&key='+encodeURIComponent(cfg.key);s.onload=()=>{try{const p=$points;const m=new AMap.Map('map',{viewMode:'2D'});window.tripMap=m;m.on('complete',()=>{const line=new AMap.Polyline({path:p,strokeColor:'#2196F3',strokeWeight:4,strokeOpacity:1});m.add(line);m.add(new AMap.Marker({position:p[0],title:'起点',label:{content:'起点',direction:'top'}}));m.add(new AMap.Marker({position:p[p.length-1],title:'终点',label:{content:'终点',direction:'top'}}));m.setFitView();document.getElementById('notice').hidden=true;});}catch(e){document.getElementById('notice').textContent='地图加载失败，请稍后重试';}};s.onerror=()=>document.getElementById('notice').textContent='地图加载失败，请稍后重试';document.head.appendChild(s);</script>"""
  val view=WebView(a);view.tag="trip-map";view.settings.apply {javaScriptEnabled=true;allowFileAccess=false;allowContentAccess=false;mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW;setGeolocationEnabled(false)}
  view.webViewClient=object: WebViewClient() {
   override fun shouldOverrideUrlLoading(v: WebView,r: WebResourceRequest)=true
   override fun onReceivedSslError(v: WebView,h: SslErrorHandler,e: android.net.http.SslError) {h.cancel()}
   override fun shouldInterceptRequest(v: WebView,r: WebResourceRequest): WebResourceResponse? {
    if(WebMapPolicy.trustedDocument(r.url.toString(),host)) return WebResourceResponse("text/html","UTF-8",200,"OK",mapOf("Content-Security-Policy" to WebMapPolicy.csp(host),"Cache-Control" to "no-store"),ByteArrayInputStream(html.toByteArray()))
    if(!WebMapPolicy.resource(r.url.toString(),host)) return WebResourceResponse("text/plain","UTF-8",ByteArrayInputStream(ByteArray(0)))
    return null
   }
  }
  view.addOnAttachStateChangeListener(object: View.OnAttachStateChangeListener {override fun onViewAttachedToWindow(v: View) {};override fun onViewDetachedFromWindow(v: View) {view.stopLoading();view.clearCache(true);view.destroy()}})
  body.addView(view,LinearLayout.LayoutParams(-1,UiKit(a).dp((a.resources.configuration.screenHeightDp * .43f).toInt().coerceIn(260,360))));view.loadUrl(WebMapPolicy.document(host));UiKit(a).space(body,8);body.addView(UiKit(a).action("全览轨迹") {view.evaluateJavascript("window.tripMap && window.tripMap.setFitView()",null)})
 }
}
