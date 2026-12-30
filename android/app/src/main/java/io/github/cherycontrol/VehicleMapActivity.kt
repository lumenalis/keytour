package io.github.cherycontrol

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.*
import android.webkit.*
import android.net.http.SslError
import com.amap.api.maps.AMap
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.MapView
import com.amap.api.maps.MapsInitializer
import com.amap.api.maps.model.BitmapDescriptor
import com.amap.api.maps.model.BitmapDescriptorFactory
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.Marker
import com.amap.api.maps.model.MarkerOptions
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.util.UUID

/** Dedicated, non-exported map screen. Vehicle reads use the same serialized account queue. */
class VehicleMapActivity: Activity() {
 private val ui by lazy {UiKit(this)}
 private val handler=Handler(Looper.getMainLooper())
 private val privacy by lazy {getSharedPreferences("map_privacy",MODE_PRIVATE)}
 private lateinit var mapHost: FrameLayout
 private lateinit var status: TextView
 private lateinit var details: TextView
 private lateinit var refreshButton: View
 private lateinit var recenterButton: View
 private lateinit var navigationButton: View
 private lateinit var failure: LinearLayout
 private lateinit var failureScroll: ScrollView
 private var mapView: WebView?=null
 private var nativeMap: MapView?=null
 private var aMap: AMap?=null
 private var marker: Marker?=null
 private var nativeLoaded=false
 private var pointToken=""
 private var deliveredToken=""
 private var pageEpoch=0
 private var location: VehicleLocation?=null
 private var displayedPoint: VehicleLocation?=null
 private var account: String?=null
 private var request=0
 private var reading=false
 private var loaded=false
 private var resumed=false
 private val vin get()=intent.getStringExtra("vin").orEmpty()
 private val provider get()=intent.getStringExtra("provider").orEmpty()
 private val name get()=intent.getStringExtra("name").orEmpty().take(60).ifBlank {"我的爱车"}
 private val preview get()=applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE!=0 && intent.getBooleanExtra("preview",false)
 private val loadingTimeout=Runnable {if(!loaded && !isDestroyed && (mapView!=null || nativeMap!=null)) showFailure("地图加载超时","请检查网络后重试；若使用高德原生地图，请确认已填写有效的高德 Android Key（设置与账号 → 高德地图 Key）。",keyFix=true)}
 private val poll=object: Runnable {override fun run() {pollMap();if(resumed && mapView!=null) handler.postDelayed(this,500)}}
 /** 自己填写或构建时注入了高德 Android Key 时使用原生 3D 矢量地图（M1）；否则回退免 Key 高清栅格地图。 */
 private fun nativeAvailable()=AmapKey.current(this).isNotBlank()
 private fun consentKey()=if(nativeAvailable()) "amap_sdk_v1" else "amap_web_v1"
 override fun onCreate(state: Bundle?) {
  super.onCreate(state)
  val root=ui.column().apply {setBackgroundColor(ui.bg)}
  window.statusBarColor=android.graphics.Color.TRANSPARENT;window.navigationBarColor=android.graphics.Color.TRANSPARENT
  if(android.os.Build.VERSION.SDK_INT>=30) window.setDecorFitsSystemWindows(false)
  window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
  root.setOnApplyWindowInsetsListener {v,insets->
   if(android.os.Build.VERSION.SDK_INT>=30) {val bars=insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout());v.setPadding(bars.left,bars.top,bars.right,bars.bottom);WindowInsets.CONSUMED}
   else {var left=insets.stableInsetLeft;var top=insets.stableInsetTop;var right=insets.stableInsetRight;var bottom=insets.stableInsetBottom
    if(android.os.Build.VERSION.SDK_INT>=28) insets.displayCutout?.let {left=maxOf(left,it.safeInsetLeft);top=maxOf(top,it.safeInsetTop);right=maxOf(right,it.safeInsetRight);bottom=maxOf(bottom,it.safeInsetBottom)}
    v.setPadding(left,top,right,bottom);insets}
  }
  val header=ui.row().apply {setPadding(ui.dp(16),ui.dp(8),ui.dp(16),ui.dp(8))}
  header.addView(ui.iconButton(R.drawable.ic_back,"返回") {finish()});ui.gap(header,12)
  val heading=ui.column();ui.label(heading,if(preview) "演示车辆位置" else "车辆位置",20f,ui.white,true);ui.space(heading,4);ui.label(heading,name,12f,ui.secondary).maxLines=1;ui.weighted(header,heading)
  header.addView(ui.iconButton(R.drawable.ic_info,"地图服务说明") {privacySettings()});ui.gap(header,6)
  refreshButton=ui.iconButton(R.drawable.ic_refresh,"刷新车辆位置") {readLocation()};header.addView(refreshButton);root.addView(header)
  mapHost=FrameLayout(this).apply {setBackgroundColor(ui.card)};root.addView(mapHost,LinearLayout.LayoutParams(-1,0,1f))
  failure=ui.panel(20).apply {gravity=Gravity.CENTER}
  failureScroll=ScrollView(this).apply {isFillViewport=true;setPadding(ui.dp(20),ui.dp(12),ui.dp(20),ui.dp(12));addView(failure)}
  mapHost.addView(failureScroll,FrameLayout.LayoutParams(-1,-1))
  val footer=ui.column().apply {setPadding(ui.dp(20),ui.dp(12),ui.dp(20),ui.dp(12))}
  status=ui.label(footer,"准备地图…",13f,ui.white,true).apply {maxLines=3}
  ui.space(footer,5);details=ui.label(footer,"显示车辆最近上报位置，以车辆实际位置为准。",11f,ui.secondary).apply {maxLines=3}
  val actions=ui.row();ui.space(footer,12)
  recenterButton=ui.action("回到车辆") {recenter()};actions.addView(recenterButton,LinearLayout.LayoutParams(0,-2,1f));ui.gap(actions,10)
  navigationButton=ui.action("打开导航") {navigate()};actions.addView(navigationButton,LinearLayout.LayoutParams(0,-2,1f));footer.addView(actions);root.addView(footer)
  setContentView(root);root.requestApplyInsets();setControls()
  if(!Regex("[A-HJ-NPR-Z0-9]{17}").matches(vin) || provider !in setOf("chery","jetour","qq")) {showFailure("无法读取此车辆位置","请返回车库重新选择车辆。");return}
  prepareMap()
 }
 private fun prepareMap() {
  if(!privacy.getBoolean(consentKey(),false)) {
   failure.removeAllViews();ui.label(failure,"在 App 内查看地图",18f,ui.white,true);ui.space(failure,12)
   val provider=if(nativeAvailable()) "高德地图 SDK（原生矢量地图）" else "高德地图底图"
   ui.label(failure,"地图由${provider}提供。本页面会联网加载高德地图服务，车辆坐标仅用于在地图上显示车辆位置，并产生必要的网络/设备信息。不申请手机定位权限。",14f,ui.secondary)
   ui.space(failure,14);failure.addView(ui.action("查看高德隐私政策") {openPrivacy()});ui.space(failure,8)
   failure.addView(ui.action("同意并显示地图",true) {
    if(privacy.edit().putBoolean(consentKey(),true).commit()) initializeMap() else status.text="同意状态保存失败，请重试"
   });ui.space(failure,8);failure.addView(ui.action("暂不使用") {finish()});failureScroll.visibility=View.VISIBLE;status.text="首次使用前，请阅读地图服务说明";return
  }
  initializeMap()
 }
 private fun initializeMap() {
  if(mapView!=null || nativeMap!=null) return
  if(nativeAvailable()) {
   try {initializeNativeMap();return} catch(_: Throwable) {disposeNativeMap()}
  }
  initializeWebMap()
 }
 private fun initializeNativeMap() {
  // 运行时注入用户自填的 Key（也兼容构建期注入），随后声明 SDK 隐私合规状态。
  AmapKey.consentMapSdk(this)
  MapsInitializer.updatePrivacyShow(this,true,true)
  MapsInitializer.updatePrivacyAgree(this,true)
  val view=MapView(this);nativeMap=view
  mapHost.addView(view,0,FrameLayout.LayoutParams(-1,-1))
  view.onCreate(null)
  val map=view.map;aMap=map
  map.mapType=AMap.MAP_TYPE_NORMAL
  map.uiSettings.apply {
   isZoomControlsEnabled=true;isCompassEnabled=true;isScaleControlsEnabled=true;isMyLocationButtonEnabled=false
   isRotateGesturesEnabled=true;isTiltGesturesEnabled=true;isZoomGesturesEnabled=true;isScrollGesturesEnabled=true
  }
  map.setOnMapLoadedListener {
   if(nativeMap!==view) return@setOnMapLoadedListener
   nativeLoaded=true;loaded=true;handler.removeCallbacks(loadingTimeout)
   if(location!=null) displayedPoint=location
   updateStatus();setControls()
  }
  map.setOnMarkerClickListener {true}
  failureScroll.visibility=View.GONE
  handler.postDelayed(loadingTimeout,20000)
  if(resumed) view.onResume()
  readLocation()
 }
 @Suppress("DEPRECATION")
 private fun initializeWebMap() {
  if(mapView!=null) return
  try {
   val view=WebView(this);mapView=view;val epoch=++pageEpoch
   view.setBackgroundColor(ui.card)
   view.settings.apply {
    javaScriptEnabled=true;domStorageEnabled=true;databaseEnabled=false;allowFileAccess=false;allowContentAccess=false
    allowFileAccessFromFileURLs=false;allowUniversalAccessFromFileURLs=false
    javaScriptCanOpenWindowsAutomatically=false;setSupportMultipleWindows(false);setGeolocationEnabled(false)
    mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW;cacheMode=WebSettings.LOAD_NO_CACHE;mediaPlaybackRequiresUserGesture=true
    safeBrowsingEnabled=true
   }
   // This is the app's only WebView; vehicle HTTP sessions never use its cookie storage.
   CookieManager.getInstance().setAcceptCookie(false)
   CookieManager.getInstance().setAcceptThirdPartyCookies(view,false)
   view.webChromeClient=object: WebChromeClient() {
    override fun onGeolocationPermissionsShowPrompt(origin: String?,callback: GeolocationPermissions.Callback?) {callback?.invoke(origin,false,false)}
    override fun onPermissionRequest(request: PermissionRequest?) {request?.deny()}
    override fun onShowFileChooser(webView: WebView?,callback: android.webkit.ValueCallback<Array<Uri>>?,params: FileChooserParams?): Boolean {callback?.onReceiveValue(null);return true}
   }
   val html=assets.open("map/index.html").bufferedReader().use {it.readText()}
   view.webViewClient=object: WebViewClient() {
    override fun shouldOverrideUrlLoading(v: WebView,request: WebResourceRequest)=true
    override fun onReceivedError(v: WebView,r: WebResourceRequest,e: WebResourceError) {if(r.isForMainFrame && mapView===v) showFailure("地图网络错误","请检查网络后重试。")}
    override fun onReceivedSslError(v: WebView,h: SslErrorHandler,e: SslError) {h.cancel();if(mapView===v) showFailure("地图连接失败","地图服务安全连接未通过，请检查网络或稍后重试。")}
    override fun onRenderProcessGone(v: WebView,detail: RenderProcessGoneDetail): Boolean {if(mapView===v) showFailure("地图组件已停止","请重试，或更新系统 WebView 后再试。");return true}
   }
   mapHost.addView(view,0,FrameLayout.LayoutParams(-1,-1))
   // 自包含瓦片地图页面（无第三方 SDK/Key）；车辆坐标只在 JS 内从 WebView 传到地图标记。
   view.loadDataWithBaseURL("https://localhost/",html,"text/html","utf-8",null)
   failureScroll.visibility=View.GONE
   handler.postDelayed(loadingTimeout,25000);handler.removeCallbacks(poll);if(resumed) handler.post(poll)
   readLocation()
  } catch(_: Exception) {showFailure("地图组件不可用","请更新系统 WebView，或检查网络后重试。")}
  catch(_: LinkageError) {showFailure("地图组件不可用","请更新系统 WebView 后重试。")}
 }
 private fun pollMap() {
  val view=mapView ?: return;val epoch=pageEpoch
  view.evaluateJavascript("window.cheryMap ? window.cheryMap.status() : null") {value->
   if(mapView!==view || epoch!=pageEpoch || isDestroyed || isFinishing || !resumed) return@evaluateJavascript
   if(!preview && account!=null && !sameAccount()) {showFailure("账号已变化","请返回车库重新打开位置。");return@evaluateJavascript}
   try {
    val raw=JSONTokener(value ?: "null").nextValue() as? String ?: return@evaluateJavascript
    val current=WebMapPolicy.status(raw)
    if(current.error.isNotEmpty()) {showFailure(if(current.error=="conversion") "坐标转换失败" else "地图加载失败",if(current.error=="conversion") "车辆坐标无效，暂不能显示位置标记。请刷新重试。" else "地图底图加载失败，请检查网络后重试。");return@evaluateJavascript}
    if(location!=null && pointToken.isNotEmpty() && deliveredToken!=pointToken) {
     deliveredToken=pointToken
     view.evaluateJavascript("window.cheryMap.setPoint("+WebMapPolicy.point(location!!,pointToken)+")",null)
    }
    loaded=current.ready
    if(loaded) handler.removeCallbacks(loadingTimeout)
    displayedPoint=if(current.token==pointToken && pointToken.isNotEmpty() && loaded) current.point else null
    updateStatus();setControls()
   } catch(_: Exception) {showFailure("地图状态异常","请重新加载地图后重试。")}
  }
 }
 private fun setControls() {
  if(!::refreshButton.isInitialized) return
  refreshButton.isEnabled=!reading && (mapView!=null || nativeMap!=null);refreshButton.alpha=if(refreshButton.isEnabled) 1f else .4f
  val enabled=displayedPoint!=null && loaded && !reading
  for(view in listOf(recenterButton,navigationButton)) {view.isEnabled=enabled;view.alpha=if(enabled) 1f else .4f}
 }
 private fun readLocation() {
  if(reading || (mapView==null && nativeMap==null) || isDestroyed) return
  reading=true;val generation=++request;clearPoint();status.text="正在读取车辆上报位置…";setControls()
  VehicleExecution.executor.execute {
   try {
    val result=if(preview) VehicleLocation(31.2155,121.5510,runCatching {VehicleCoordinateSystem.valueOf(intent.getStringExtra("preview_coordinate_system") ?: "GCJ02")}.getOrDefault(VehicleCoordinateSystem.GCJ02),"演示数据") else {
     check(VehicleProviders.active(this)==provider) {"车辆服务已切换，请返回车库"}
     val service=VehicleProviders.service(this,provider);check(service.restore()) {"请先返回 App 登录"}
     val owner=service.accountTag();if(account!=null) check(owner==account) {"账号已变化，请返回车库"};account=owner
     val car=service.vehicles().singleOrNull {it.optString("vin")==vin} ?: error("车辆不属于当前账号")
     check((provider in setOf("chery","jetour") && car.optString("platform") in setOf("0","1","2")) || (provider=="qq" && car.optString("platform")=="qq")) {"当前车辆平台暂不支持位置查询"}
     val point=service.mapLocation(vin)
     check(VehicleProviders.active(this)==provider && service.accountTag()==owner && WidgetStore.currentAccount(this,provider)==owner) {"账号已变化，请返回车库"}
     point
    }
    runOnUiThread {
     if(isDestroyed || isFinishing || generation!=request) return@runOnUiThread
     reading=false
     if(!preview && !sameAccount()) {showFailure("账号已变化","请返回车库重新打开位置。");return@runOnUiThread}
     try {display(result)} catch(_: Exception) {clearPoint();status.text="位置显示失败，请刷新重试";setControls()}
    }
   } catch(e: Exception) {runOnUiThread {
    if(isDestroyed || isFinishing || generation!=request) return@runOnUiThread
    reading=false;clearPoint();status.text=VehicleService.message(e);details.text="本次未取得有效位置，已清除旧标记。";setControls()
   }}
  }
 }
 private fun sameAccount()=VehicleProviders.active(this)==provider && runCatching {WidgetStore.currentAccount(this,provider)==account}.getOrDefault(false)
 private fun display(point: VehicleLocation) {
  if(nativeMap!=null || aMap!=null) {showNative(point);return}
  if(mapView==null) return
  location=point;displayedPoint=null;pointToken=UUID.randomUUID().toString();deliveredToken=""
  updateStatus();setControls()
 }
 private fun showNative(point: VehicleLocation) {
  val map=aMap ?: return
  location=point
  val (lat,lng)=GeoCoord.toGcj02(point)
  val position=LatLng(lat,lng)
  runCatching {marker?.remove()}
  marker=runCatching {
   map.addMarker(MarkerOptions().position(position).icon(markerIcon()).title(name)
    .snippet(if(point.reportedAt.isNotBlank()) "上报时间 ${point.reportedAt}" else "车辆最近上报位置").anchor(.5f,.5f).zIndex(10f))
  }.getOrNull()
  runCatching {map.animateCamera(CameraUpdateFactory.newLatLngZoom(position,16f))}
  displayedPoint=if(loaded) point else null
  updateStatus();setControls()
 }
 private fun markerIcon(): BitmapDescriptor {
  val d=resources.displayMetrics.density
  val size=(40*d).toInt().coerceAtLeast(24)
  val bitmap=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888)
  val canvas=Canvas(bitmap)
  val paint=Paint(Paint.ANTI_ALIAS_FLAG)
  paint.color=0xFF173A24.toInt();canvas.drawCircle(size/2f,size/2f,size/2f,paint)
  paint.style=Paint.Style.STROKE;paint.strokeWidth=2f*d;paint.color=0xFF6FD08C.toInt();canvas.drawCircle(size/2f,size/2f,size/2f-2f*d,paint)
  runCatching {
   getDrawable(R.drawable.ic_car)?.mutate()?.let {drawable->
    drawable.setTint(0xFFA9F0BD.toInt())
    val s=(24*d).toInt();val left=(size-s)/2
    drawable.setBounds(left,left,left+s,left+s);drawable.draw(canvas)
   }
  }
  return BitmapDescriptorFactory.fromBitmap(bitmap)
 }
 private fun updateStatus() {
  val point=location ?: return
  status.text=if(point.system==VehicleCoordinateSystem.UNKNOWN) "车辆上报位置 · 坐标类型未注明，可能存在偏移" else if(preview) "演示位置 · 不代表真实车辆" else "车辆最近上报位置"
  details.text=if(point.reportedAt.isNotBlank()) "车辆上报时间：${point.reportedAt}" else "接口未提供上报时间；此位置不是手机实时定位。"
  if(!loaded) status.text=status.text.toString()+" · 底图加载中"
  else if(displayedPoint==null) status.text=status.text.toString()+" · 正在绘制位置"
 }
 private fun recenter() {
  val point=displayedPoint ?: return
  if(nativeMap!=null || aMap!=null) {
   val (lat,lng)=GeoCoord.toGcj02(point)
   runCatching {aMap?.animateCamera(CameraUpdateFactory.newLatLng(LatLng(lat,lng)))}
  } else mapView?.evaluateJavascript("window.cheryMap && window.cheryMap.recenter()",null)
 }
 private fun clearPoint() {pointToken="";deliveredToken="";location=null;displayedPoint=null;runCatching {marker?.remove()};marker=null;mapView?.let {runCatching {it.evaluateJavascript("window.cheryMap && window.cheryMap.clear()",null)}};setControls()}
 private fun showFailure(title: String,message: String,keyFix: Boolean=false) {
  ++request;reading=false;clearPoint();disposeMap();failure.removeAllViews();failureScroll.visibility=View.VISIBLE
  ui.label(failure,title,19f,ui.white,true);ui.space(failure,10);ui.label(failure,message,14f,ui.secondary);ui.space(failure,18)
  failure.addView(ui.action("重试") {prepareMap()})
  if(keyFix && nativeAvailable()) {
   ui.space(failure,8)
   failure.addView(ui.action("Key 可能无效 · 去填写 Key") {MapKeyUi.show(this) {recreate()}})
   ui.space(failure,8)
   failure.addView(ui.action("恢复免 Key 地图") {AmapKey.clear(this);recreate()})
  }
  status.text=title;details.text="车辆位置不会自动跳转到其他 App。";setControls()
 }
 private fun navigate() {
  if(!preview && !sameAccount()) {showFailure("账号已变化","请返回车库重新打开位置。");return}
  val point=displayedPoint ?: return
  val open={val uri=Uri.parse("https://uri.amap.com/navigation").buildUpon().appendQueryParameter("to","${point.longitude},${point.latitude},车辆位置").appendQueryParameter("mode","car").appendQueryParameter("coordinate","gaode").appendQueryParameter("src",getString(R.string.app_name)).build()
   try {startActivity(Intent(Intent.ACTION_VIEW,uri))} catch(_: android.content.ActivityNotFoundException) {Toast.makeText(this,"没有可用的导航应用或浏览器",Toast.LENGTH_LONG).show()}}
  if(location?.system==VehicleCoordinateSystem.UNKNOWN) AlertDialog.Builder(this).setTitle("导航位置可能有偏移").setMessage("车辆未注明坐标类型，地图使用原始上报坐标。请核实车辆位置后再导航。").setNegativeButton("取消",null).setPositiveButton("继续导航") {_,_->open()}.show() else open()
 }
 private fun privacySettings(): AlertDialog {
  val key=consentKey()
  val provider=if(nativeAvailable()) "高德地图 SDK（原生矢量地图）" else "高德地图底图"
  val dialog=AlertDialog.Builder(this).setTitle("高德地图服务").setMessage("仅在此页面加载$provider。车辆坐标用于地图显示；若你在设置里开启了「首页地址解析」，坐标还会发送给高德换取文字地址。均不申请手机定位权限。可查看隐私政策或撤回地图服务同意。")
   .setNegativeButton("关闭",null).setNeutralButton("隐私政策") {_,_->openPrivacy()}
  if(privacy.getBoolean(key,false)) dialog.setPositiveButton("撤回同意") {_,_->
   if(privacy.edit().remove(key).commit()) {
    ++request;reading=false;clearPoint();disposeMap();prepareMap()
   } else status.text="设置保存失败，请重试"
  }
  return dialog.show()
 }
 private fun openPrivacy() {try {startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://lbs.amap.com/pages/privacy/")))} catch(_: android.content.ActivityNotFoundException) {Toast.makeText(this,"请使用浏览器查看高德开放平台隐私政策",Toast.LENGTH_LONG).show()}}
 private fun disposeMap() {
  handler.removeCallbacks(loadingTimeout);handler.removeCallbacks(poll);++pageEpoch;loaded=false
  val view=mapView;mapView=null
  view?.let {
   mapHost.removeView(it)
   runCatching {it.stopLoading();it.loadUrl("about:blank")}
   runCatching {it.clearHistory();it.clearCache(true)}
   runCatching {it.removeAllViews();it.destroy()}
  }
  disposeNativeMap()
  runCatching {WebStorage.getInstance().deleteAllData()}
 }
 private fun disposeNativeMap() {
  val view=nativeMap;nativeMap=null;aMap=null;marker=null;nativeLoaded=false
  view?.let {
   runCatching {mapHost.removeView(it)}
   runCatching {it.onPause()}
   runCatching {it.onDestroy()}
  }
 }
 override fun onResume() {super.onResume();resumed=true;mapView?.onResume();nativeMap?.onResume();handler.removeCallbacks(poll);if(mapView!=null) handler.post(poll);if(!preview && account!=null && !sameAccount()) {showFailure("账号已变化","请返回车库重新打开位置。")}}
 override fun onPause() {resumed=false;handler.removeCallbacks(poll);mapView?.onPause();nativeMap?.onPause();super.onPause()}
 override fun onDestroy() {++request;handler.removeCallbacksAndMessages(null);disposeMap();super.onDestroy()}
}
