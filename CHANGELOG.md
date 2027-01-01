# Changelog

本项目遵循语义化版本。日期为发布或提交日期。

## [0.6.25] - 2027-01-01

### 修复
- **车辆启动时无感解锁死循环重试**：`CommandFailure` 把 BLE 回执 `0x79` 与云端「PEPS非远程模式」识别为车辆非远程模式，不再走云端兜底、不再 2.5 秒快速重试；`AutoUnlockGuard` 对自动解锁失败设上限（非远程模式立即暂停，其它原因连续 3 次后暂停），离开近场（带 6 dB 滞回）或重新连接后恢复。
- **蓝牙断开后云端反复补上锁**：`CloudLockFallback` 在扫描/连接/发现/握手期间不再抢发云端锁车（`MAX_PROBES` 12 轮封顶）；`KeyManager` 同一次离开只开一轮补上锁（`cloudLockRound` / `cloudLockBlocked`），READY 或解锁成功即作废并恢复；云端明确拒绝（非远程/车门未关）不再自动重试。
- **重连瞬间误判远离锁车**：新增 `ReconnectLockGuard`，连上后前 8 秒且未见稳定近场时不自动上锁。
- **日志可读性**：回执码 `0x79 / 0x04 / 0x0f / 0x02` 与云端提示补中文解释；车端明确拒绝时跳过官方云端兜底，失败返回更快。

## [0.6.24] - 2026-12-31

### 修复
- **高德 Key 申请所需的签名 SHA-1 格式**：`AmapKey.signingSha1()` 改为输出大写、冒号分隔格式（`1A:3A:38:…:B4`），与高德开放平台「发布版安全码 SHA1」输入框一致；`MapKeyUi` 的 SHA-1 行可换行完整显示，并补充格式说明与「复制即粘贴」提示。此前为无冒号小写格式，直接粘贴会导致 Key 校验失败。

## [0.6.23] - 2026-12-31

### 新增 / 改进
- **桌面小组件默认「状态卡」**：`WidgetDesign` 新增 `mode`（`status` 默认 / `classic` 保留旧行为）。`status` 下主区固定显示「电量 + 综合续航 + 进度条 + 车图」，换肤只改颜色/圆角/按钮，不再因外观改动导致主区被隐藏；车况项改为续航下方的一行附加小字；图案位置与大小仅属于 `classic`。新增 `statusCapacity()` / `statusRowHeight()` / `buttonLookDefault()` / `statusFits()`。
- **整卡点按进 App + 编辑齿轮**：`VehicleWidgetProvider` 为根布局与标题设置指向 `MainActivity`（`studioTab=home`）的 PendingIntent；头部新增 `widget_edit` 小齿轮才进入 `WidgetConfigureActivity`。`MainActivity` 新增 `onNewIntent` 与 `onCreate` 的 `studioTab` extra 支持（状态恢复优先）。`widget_dynamic.xml` / `widget_dynamic_small.xml` 增加 `widget_root` 与 `widget_edit`（新 `widget_ic_edit.xml`）。
- **小组件渲染重写**：`statusCard = design.mode != "classic"`；状态卡走 `WidgetArtwork.bounded` 圆角/背景与 `design.legible()` 文字色（图标用 `tinted()` 生成 48×48 位图）；车图优先自定义 PNG（新增 `WidgetStickerImage.widgetBitmap(code,118,68)` 降采样缓存）、其次当前 360 车模帧、最后默认山海 T2/SUV；经典样式分支保留旧逻辑。
- **底部导航**：「车辆」改为「车控」，空车库标题同步。
- **「我的」重排去重**：新增账号卡片（账号、绑定车辆数、当前车辆与尾号、车辆别名、车辆服务说明）；「显示与首页」收纳外观与显示（深浅模式 + 主题色/胎压单位入口）、车辆图片、首页按钮、胎压位置、桌面小组件、桌面快捷操作、小组件后台刷新；「我的」仅保留「地图与位置」一个入口；「交互」含车控前确认与快捷触发方式（改为多选对话框）；「应用」含版本与更新、操作引导、诊断与日志、开源仓库外链；蓝牙数字钥匙/充电停充只保留在「车控」页。
- **「地图与位置」单面板**：`MapKeyUi.show()` 重写为一个面板同时管理 ① 高德 Key（状态卡、包名/SHA-1 复制、3 步申请说明、保存/验证、清除本机 Key）与 ② 首页地址解析开关（无 Key 置灰并说明），保留 `onChange` 回调与对话框圆角背景。

### 测试
- 新增 `WidgetDesignTest` 用例覆盖 `mode` 解析/序列化/校验、`statusCapacity`、`statusRowHeight`、`buttonLookDefault`、`statusFits`（各尺寸与超限）与 `classic` 模式判定。

## [0.6.22] - 2026-12-31

### 修复
- **小组件不显示车辆大图**：`WidgetConfigureActivity` 保存时总是把 `designCode` 写成非空 JSON（即使外观为默认 `WidgetDesign.defaults()`），`VehicleWidgetProvider.views()` 用 `!r.designCode.isNullOrBlank()` 判断 `customized`，于是所有在配置页保存过的小组件都被当作自定义样式，永久跳过 W1 状态总览卡分支；自定义分支隐藏 `widget_hero`，仅把 `widget_car` 画在标题旁 30×22dp 的 `widget_header_sticker` 里。新增 `WidgetDesign.isDefaultAppearance()`（默认外观，或经 `validate()` 自动收紧按钮尺寸/字号/间距/圆角后的默认外观），`backgroundOpacity==100` 且非 2×2 时仍按 W1 处理。
- **零按钮纯展示卡没有车图**：`WidgetDesign.w1Hero()` 去掉 `style=="small" || count>0` 限制（`dense` 仅在 `style=="full" && count>0` 时为真），0 个按钮也保留「电量 + 车图」主区。
- 已安装的旧组件无需重新添加，升级后刷新一次或打开 App 重绘即可套用。

### 测试
- `WidgetDesignTest.defaultConfiguredWidgetStillCountsAsW1StatusCard`：默认外观与收紧后的默认外观判定为默认，用户改主题/车况项/贴纸位置/背景色后不再视为默认；0 按钮时 `w1Hero` 为真。
- 说明：本环境仍无真机/模拟器，小组件渲染结果以逻辑单测与代码路径核对。

## [0.6.21] - 2026-12-31

### 修复
- **首页胎压标签位置错乱**：0.6.19 裁掉车图透明留白时把 `StudioCarView` 默认锚点误改成了贴底一排（`listOf(.98f to .82f, .61f to .85f, .37f to .77f, .02f to .81f)`），四个标签全部挤在车图底部且与车轮对不上。现恢复 0.6.18 的四角布局（前左→右上、前右→右下、后左→左上、后右→左下）。
- **锚点改为跟随车图实际显示区域**：新增纯几何 `StudioCarLayout`（`imageRect` / `badgeTopLeft` / `anchorFromTopLeft`），按车图 `FIT_CENTER` 后的实际矩形定位（默认图取 drawable 固有宽高比、360 车模取 `Car360View.FRAME_WIDTH/FRAME_HEIGHT` = 960×411、自定义照片取 bitmap 宽高比）；锚点语义改为“标签中心在车图显示矩形内的比例”，并夹在车图矩形内侧留 8dp。此前锚点按整个视图比例计算，与居中缩放后的车图比例不一致时会随屏幕比例跑位。
- 校准拖动改存到 `studio_wheel_anchors_v2`（旧键值作废，旧坐标系的校准值会回到默认四角）。

### 测试
- 新增 `StudioCarLayoutTest`（4 项：默认锚点语义为四角、`imageRect` 宽高留白/居中、标签夹在车图矩形四角与中心对齐、拖动反算往返）。
- 说明：本环境无真机/模拟器，标签位置以几何单测与按车图比例的模拟图核对。

## [0.6.20] - 2026-12-31

> 0.6.19 因首页启动即闪退已紧急撤回；0.6.20 在 0.6.19 全部改动的基础上修复崩溃，可直接覆盖安装。

### 修复
- **首页渲染必然崩溃（IllegalStateException: The specified child already has a parent）**：`MainActivity.addCarStage()` 的位置条文本与 `updateBanner()` 的横幅标题先用 `ui.label(parent, …)`（内部已 `parent.addView`）创建，随后又交给 `ui.weighted(parent, child)`（内部再次 `addView`），同一视图被加入父容器两次导致主线程抛异常、进程退出。两处改为 `ui.text(…)` 后再 `ui.weighted(…)`；并全仓扫描确认不存在其他「`ui.label` 返回值再被 `addView`/`weighted`」的写法。
- **首页位置读取占用车控队列**：`requestHomeLocation()` 优先复用当前车况快照里的经纬度（`JetourVehicleService.locationFromState()`，与 `mapLocation()` 同一套解析与上报时间换算），不再每次进首页都经 `VehicleExecution` 额外发一次 `state()` 网络请求、阻塞车控/刷新；仅当快照没有有效坐标时才回退到原队列查询路径。`JetourVehicleService.mapLocation()` 抽取为文件级 `jetourLocation()` 共用。
- **`HomeDock.load()` 每次渲染都重写 prefs**：`normalize()` 每次都会生成新列表，原 `normalized !== clean` 恒为真；改为按序列化内容比较，只在迁移或清洗真的改变了内容时才写回。

### 测试
- 新增 `HomeLocationTest.jetourLocationFromStateReadsSnapshotWithoutNetworkAndRejectsInvalid`（有效快照解析为 WGS84 + 上报时间、零坐标/缺坐标/车辆不匹配/空对象返回 null）。
- `app` 单测 291 项、`jetour-ble` 47 项（6 项跳过）全部通过；`assembleRelease` 仅 `lib/arm64-v8a`，签名证书不变（SHA-1 `1a3a3808…694b4`）。
- 说明：构建环境仍无真机/模拟器，崩溃根因由代码与 APK 静态比对定位；建议安装后先确认首页能正常打开、位置条显示正常、填写 Key 后车辆位置页可用。

## [0.6.19] - 2026-12-31

### 新增
- **App 内自填高德 Key（选填，不内置任何 Key）**：新增 `AmapKey`（本机 SharedPreferences `amap_key/android`，不内置、不上传、不写日志）与 `MapKeyUi` 面板，入口「我的 → 设置与账号 → 地图与位置 → 高德地图 Key」。面板展示当前包名与签名证书 SHA-1（`AmapKey.signingSha1`，API<28 回退 `GET_SIGNATURES`）并可一键复制；保存后立即运行时注入 `MapsInitializer.setApiKey()`（3dmap）与 `ServiceSettings.setApiKey()`（search），无需重新打包；非法格式拒绝保存；「验证 Key」用示例坐标做一次逆地理编码（1001/1002/1008/1009 判为 Key 可能无效）；「恢复免 Key 地图」清空并回退栅格底图。`VehicleMapActivity` 的原生路径改为 `AmapKey.current()` + `AmapKey.consentMapSdk()`，超时/Key 失效提示追加「Key 可能无效 · 去填写 Key」「恢复免 Key 地图」快捷出口；构建期注入（`CHERY_AMAP_ANDROID_KEY` / `maps.properties`）保留兼容。
- **首页位置条 + 地址解析**：`HomeLocation` / `HomeLocationStore`（`home_location` 本机缓存：经纬度、坐标系、上报时间、地址、`addressAt`、`fetchedAt`）与 `GeocodeKeyException`。首页 `studioHome()` 车图下方原「更新于」一行替换为可点击位置条：有地址显示地址，只有经纬度显示「已定位 · 31.2304, 121.4737」（GCJ-02），无缓存显示「点击查看车辆位置」，右侧相对时间，点击进入车辆位置页。`MainActivity.requestHomeLocation()`：位置超过 10 分钟经 `VehicleExecution.execute` 调 `gateway.mapLocation(vin)`（失败 5 分钟内不重试）；地址仅在用户已填 Key 且开启「首页地址解析」（`map_privacy/geocode_v1`）时经独立后台线程调 `HomeLocationStore.reverseGeocode()`（高德搜索 SDK `com.amap.api:search:9.7.1` 的 `GeocodeSearch.getFromLocation`），失败 10 分钟冷却，不透传第三方地址服务。
- **依赖**：新增高德搜索 SDK 9.7.1（逆地理编码）。因其与 `3dmap:10.0.600` 有 2 个重名核心类（`AMapUtilCoreApi`、`NetProxy`，`javap` 比对签名完全一致）会导致 `checkReleaseDuplicateClasses` 失败，改为本地 `android/app/libs/amap-search-9.7.1-nocore.jar`（剔除这 2 个类，运行时使用 3dmap 自带同名类），来源与复现步骤见 `android/app/libs/README-amap-search.md`。

### 改进（首页一屏与体积）
- **ABI 裁剪**：`defaultConfig.ndk.abiFilters` 仅保留 `arm64-v8a`，移除 `armeabi-v7a` 的 `libAMapSDK_MAP_v10_0_600.so`（约 6.4 MB）。
- **车图瘦身**：`studio_t2` / `studio_suv` / `studio_suv_light` 按 alpha 内容框裁掉透明留白（四周留 8px，只裁透明像素不裁车身）并转 WebP（`studio_t2.webp` 1,074×518 ≈ 69 KB；三图合计约 2.1 MB → 约 0.25 MB）；`StudioCarView` 默认胎压标签锚点按新图重新对位（前左/前右/后左/后右轮）。
- **首页布局**：车图区 `StudioCarView` 改为 `LayoutParams(-1, 0, 1f)` + `minimumHeight = 150dp` 占满剩余高度并居中，不再使用 `screenHeightDp - 590`；快捷坞 `HomeDock.defaults()` 改为 3 项不重复入口（尾门 / 天窗 / 全部控制），`HomeDock.normalize()` 自动迁移仍是旧默认 6 项的已保存数据、手动改过的保留；磁贴一行 3 格（> 6 个才 4 列紧凑）；删去常驻「自定义下方按钮」行，改为长按非高危磁贴或坞区进入 `openHomeDockEditor()`；底部提示仅在蓝牙会话就绪时显示；更新横幅压成单行（版本 + 大小 + 更新药丸）；充电高亮色统一为 `ui.ready`（深色 `#34D399` / 浅色 `#17A866`，含 `hero()` 电量项与进度条）。
- 版本 `0.6.18` → `0.6.19`（versionCode `1000026` → `1000027`）；APK 29.79 MB → 约 22.0 MB。

### 修复（桌面小组件）
- **主区被隐藏**：`WidgetDesign.dense()` / `w1Hero()` 抽出：W1 状态总览卡只在按钮数 > 6 时收起「电量 + 车图」，不再套用旧版 `plan().showHero` 的高度阈值（此前 4 键 4×3 在高度 < 约 227dp 时整块隐藏主区）；自定义组件仍沿用旧阈值。
- **背景位图过大**：W1 背景由 `WidgetArtwork.card()` 位图（0.7–0.9 MB）改为 XML 渐变 `widget_background.xml`（`setImageViewResource`），传输量降约 80%。
- **车图与首页不同源**：W1 主区车图改为与首页一致——开启 360° 车模且无自定义照片时取 `assets/car360/<Car360.color>/<DEFAULT_INDEX+1>.webp`（`WidgetArtwork.vehicleBitmapFromAssets`），否则默认 `studio_t2`（捷途）/`studio_suv`；自定义 PNG 贴纸码仍优先；去掉对旧贴纸值 `suv` 的依赖；2×2 不放车图（保留「充电中」标记与电量进度条）。

### 测试
- 新增 `HomeLocationTest`（5 项：位置文案回退、相对时间、10 分钟刷新判定、JSON 往返、Key 格式）与 `WidgetDesignTest.w1StatusCardKeepsHeroForFourButtonsEvenWhenPlanSaysHeightIsTight`；更新 `HomeDockTest`（新默认 3 项 + 旧默认迁移 / 手动修改保留）。
- `app` 单测 290 项、`jetour-ble` 47 项（6 项跳过）全部通过；`assembleRelease` 产物仅 `lib/arm64-v8a`，签名证书不变（SHA-1 `1a3a3808…694b4`）。
- 说明：本版本的小组件渲染、原生 3D 地图与 Key 验证未在真机/模拟器截图验证（构建环境无可用设备），以编译与单测为准。

## [0.6.18] - 2026-12-29

### 修复（桌面小组件无法加载 / 添加后显示加载失败）
- 0.6.17 的小组件新布局 `widget_dynamic.xml`、`widget_dynamic_small.xml` 以及三个 `vehicle_widget*.xml` 预览使用了 `<View>` 标签（`widget_live_dot` 状态点、`widget_spacer` 占位）；`RemoteViews` 不允许 inflate `android.view.View`，桌面在加载小组件时抛 `InflateException`，表现为添加后加载失败或点击无响应。
- 修复：状态点改为 `ImageView`（背景仍为 `widget_live_dot` 椭圆 drawable），弹性占位改为空 `FrameLayout`（`layout_weight=1`）；三份静态预览同步替换。
- 新增 `WidgetLayoutTest`（3 项）：扫描所有 `widget_dynamic*.xml` / `vehicle_widget*.xml`，只允许 RemoteViews 支持的标签；校验主卡与 2×2 卡暴露同一组 `widget_*` id；校验三个默认预览存在且含电量预览条，防止同类问题回归。
- 说明：0.6.17 的首页充电动态、高德原生 3D 地图、W1 状态总览卡设计均未改动；0.6.17 因小组件问题为短命版本，请直接升级 0.6.18。
- 版本号 `0.6.18`（versionCode `1000026`），内置 `release-notes-0.6.18.txt`。

## [0.6.17] - 2026-12-29

### 新增
- 首页充电动态显示（仅默认首页现有电量位置，不改卡片布局）：`ChargeBarView`（流动高光 + 末端呼吸光点的 `ValueAnimator` 进度条）接入 `studioHome()` 顶部电量槽与 `legacyDashboard()/hero()` 电量进度条；`chargeStatus=1` 时电量数值与「电量 · 充电中」标签高亮、状态行追加「⚡ 充电中」（`=2` 显示「已插枪」）。
- 前台充电轮询：`MainActivity` 在默认首页且车况充电中时每 15 秒经 `VehicleExecution.execute` 静默刷新一次（不置 `busy`、不弹 loading），离开首页/后台/弹窗/编辑布局时停止，`chargeStatus` 非 1 自动停。

### 改进
- 车辆位置地图接入高德 Android 3D 矢量地图 SDK（`com.amap.api:3dmap:10.0.600`）：`VehicleMapActivity` 新增 `initializeNativeMap()/showNative()/disposeNativeMap()`，保留隐私同意流程（`amap_sdk_v1`）；`GeoCoord` 将 WGS84/BD09 统一转 GCJ-02（新增 `GeoCoordTest` 4 项）。通过 `resValue` 注入 `amap_android_key`（`CHERY_AMAP_ANDROID_KEY` 或 `maps.properties` 的 `amapAndroidKey`），为空时自动回退 0.6.16 的 WebView 高清栅格地图。
- 桌面小组件改为「状态总览卡」（W1，未自定义时默认生效）：新增 `widget_dynamic.xml` 主卡与 `widget_dynamic_small.xml` 2×2 专用布局、横向图标磁贴 cell 与 28dp 行布局、`WidgetArtwork.card/chargeBar/vehicleBitmap` 位图绘制；显示电量大字、综合续航、充电进度条、锁车/充电状态标签与 4 个快捷按钮（2×2 为 2 个）。`WidgetCustomization.defaults()` 按键随卡片规格变化，三个 `previewLayout/initialLayout` 更新为 W1 样式；自定义外观与原有安全逻辑保持不变。

### 测试
- `app` 单测 280 项（含 `GeoCoordTest` 4 项）、`jetour-ble` 47 项（6 项跳过），全部通过。
- 说明：本版本桌面小组件与高德原生地图未在真机/模拟器做截图验证（构建环境无可用设备），以编译与单测为准。
- 版本号 `0.6.17`（versionCode `1000025`），内置 `release-notes-0.6.17.txt`。

## [0.6.16] - 2026-12-27

### 改进
- 360° 车模：`Car360View` 移除自动旋转（`autoTick` 与 `AUTO_*` 定时轮播），仅保留按住横向拖动与松手轻微惯性；`VehicleStickerActivity` 文案同步为「不会自动旋转」。
- 车辆位置地图（`assets/map/index.html`）：底图由 `style=7&scl=1` 普通 256 瓦片改为 `style=8&scl=2` 512px 高清无注记底图，叠加 `style=8&scl=1&ltype=4` 透明注记层（地名 / POI 图标）；默认缩放 15 → 16，仍为免 Key 的纯栅格页面。
- 诊断日志：`JetourDiagnosticTransport` 记录 `path`；`JetourVehicleService` 新增 `logSubmit` 记录 `jetour.command.submit`（指令名 / feature / has_send_id / accepted / 耗时）与 `jetour.command.submit_failed`（失败分类 / cloud_code / request_sent），不含请求体、密码或密钥。
- 「待确认」文案（`MainActivity`、`ChargeActivity`、`JetourVehicleService`）：未取得 `sendId` 时明确提示「云端未返回受理编号：可能该车型/账号未开放此功能或指令未被受理，请先核实实际车况，不要重复发送」，首页按钮副标题显示「未取得受理编号」。
- 版本号 `0.6.16`（versionCode `1000024`），内置 `release-notes-0.6.16.txt`。

## [0.6.15] - 2026-12-25

### 改进（蓝牙页云控改走官方云端，彻底移除自建后端）
- 新增 `jetour-ble/OfficialCloud.kt` 扩展点（`control(vin, kind)` / `state(vin)`）与 `KeyManager.cloudState()`；`KeyManager.cloudAction()` 改为调用 `OfficialCloud.handler`，不再依赖 `serverUrl/token`。`KeyTourApp` 注册实现：`VehicleProviders.service().submit(Action.UNLOCK/LOCK, vin, 24, 10)` + `receipt(true)`，复用登录会话、车型代码与六位控车密码；`state(vin)` 读取官方车况。
- 删除 `jetour-ble/CloudClient.kt`、`BleConfig.serverUrl/token`、`KeyManager.fetchMaterial()`、`JetourVehicleService.pushControlCode()`（控车密码不再同步到任何自建后端；`setControlCode` 仅本机保存）。
- `KeyActivity`：移除「服务地址 / API 令牌」输入、「保存并从自建后端获取材料（/vk）」按钮与相关说明；「云控解锁/上锁/状态」改为「云端解锁 / 云端上锁 / 云端车况」（车况按 SOC / 充电状态 / 车锁 / 纯电续航展示）；「远离自动上锁」描述更新为「蓝牙断开 10s 后仍连不上则由官方云端补上锁」。
- 安全边界：`AndroidManifest.xml` 移除 `usesCleartextTraffic="true"`（不再需要访问自建 HTTP 后端）。

### 修复（蓝牙断开后未自动补上锁的风险）
- 旧逻辑两处缺陷导致补锁被跳过：① `cloudAction` 依赖自建后端，未配置时直接报「未配置服务端地址」；② `onLinkLost` 10 秒后检查 `autoLockState == "unlocked"`，但重连的 `launch()` 已把状态复位成 `unknown`。
- 新增 `jetour-ble/CloudLockFallback.kt` 纯逻辑：`armedOnLinkLost`（断开瞬间处于 unlocked / lockRetryArmed 且开启「远离自动上锁」、服务仍常驻）、`stillNeeded`（未 READY 且未 locked）、`shouldWait`（正在连接/发现/握手时最多再观察 2 次、每次 5 秒）。
- `KeyManager.onLinkLost()` + `scheduleCloudLock()`：断开时记录令牌并捕获判定；10 秒后仍未连上则由官方云端补上锁，失败 20 秒后再试 1 次，成功记 `✅ 自动：蓝牙断开后已由官方云端补上锁`；`startLink()` / `disconnect()` 会作废旧令牌，`launch()` 不再影响补锁判定。
- 手动解锁/上锁 BLE 失败时始终尝试官方云端兜底（不再要求配置过后端）。

### 测试
- 新增 `CloudLockFallbackTest`（5 项：解锁/armed 才安排、关闭或手动断开或已锁不安排、重连复位后仍需补锁、READY/已锁跳过、重连中等待但不无限等待）；`jetour-ble` 单测 42 → 47 项（6 项跳过），`app` 276 项，全部通过。
- 版本号 `0.6.15`（versionCode `1000023`），内置 `release-notes-0.6.15.txt`。

## [0.6.14] - 2026-12-24

### 修复（山海 L9 等车型报「车辆列表和权限接口均未返回有效车型代码」）
- 依据新日志 `jetour.model_code.unresolved`：车辆列表行本身**没有** `modelCode` 字段（20 个字段中无此项），权限接口 `permissions.modelCode` 返回的是 `"T1P PHEV"`（含一个空格）。
- `JetourModelCode.parse()` 原先只接受 `33..126`，把 0x20 空格判为无效，导致 L9 被误判为「无有效车型代码」而未发送指令；现与官方 SDK `STSP.rawBody().valid()` 对齐：UTF-8 ≤128 字节、无控制字符（<0x20）与 DEL（0x7F），允许空格。占位符（空/0/65535/0xffff/unknown/null）仍拒绝。
- `JetourModelCodeTest`：`"a b"` 从拒绝用例移到接受用例，新增 `"T1P PHEV"` 与 L9 权限接口解析用例。

## [0.6.13] - 2026-12-24

### 调整（360° 车模默认关闭）
- `Car360.enabled()` 默认值 `true` → `false`：未手动开启过的设备首页与车辆图片页默认展示静态山海 T2 车图，360° 车模改为在「车辆图片」页手动开启；已手动设置过的偏好保持不变。
- `VehicleStickerActivity` 文案同步：「360° 车模默认关闭，首页显示静态山海 T2 车图；想使用可点下方按钮开启。」与底部说明改为「默认关闭，可在上方开启」。
- 版本号 `0.6.13`（versionCode `1000021`），内置 `release-notes-0.6.13.txt`；其余功能与 0.6.12 相同。

## [0.6.12] - 2026-12-24

### 改进（0x0e：A 认证被车端拒绝时自动重拉离线钥匙）
- `JetourBleClient`：A 认证响应状态非 0 时细分日志与文案；`0x0e` 触发 `Listener.onAuthRejected(status, raw)` 回调，由上层接管恢复；`describe()` 对 `41…0e` 标注「被拒 0x0e：车端不认可当前离线钥匙/会话」。
- `KeyManager`：收到 `0x0e` 时用当前登录的本人账号自动重拉本车离线钥匙（经 `OfflineKeyRefresh.handler`）：重拉成功且材料有变化 → 6 秒后用新材料重连；材料未变化 → 6 秒后重连一次并在日志说明可能是车端钥匙状态/会话被官方 App 或其他钥匙占用；重拉失败/超时（20 秒）→ 记录原因并按常规重连。限频对齐官方 `AuthManager` 错误码 14 处理：两次至少间隔 10 分钟、每天最多 4 次（`SharedPreferences` 持久化，App 重启不清零）。
- 新增 `KeyRefreshPolicy`（`allowed` / `next` 纯逻辑限频，`MIN_INTERVAL_MS=10 分钟`、`MAX_PER_DAY=4`、`RECONNECT_DELAY_MS=6 秒`、`PULL_TIMEOUT_MS=20 秒`）与 `OfflineKeyRefresh` 扩展点（`jetour-ble` 不依赖官方 SDK）。
- `KeyTourApp` 注册 `OfflineKeyRefresh.handler`：`VehicleProviders.service(c).pullOfflineKeyMaterial(vin)`（官方 `getPullOfflineVk`）→ `KeyMaterialImport.parse` 本地派生 → 与 `SecurePrefs` 已存材料比较，有变化才覆盖保存，并保留本机 `bleName`/`bleMac`。
- 未注册 handler、未登录账号、缺少 VIN 或已限频时返回 `false`，维持原有自动重连，并在日志给出明确提示。

### 修复（握手每一步可能误用陈旧通知）
- `JetourBleClient.step()` 在每次发送前 `drainNotifyQ()` 清空通知队列并记录丢弃数量；`handshake()` 开始时同样丢弃残留通知。避免上一步或重发遗留的旧响应（如旧 I 帧的 tRnd）被本步 `waitForCmd` 当作回复，导致用过期随机数计算 A 帧被车端以 `0x0e` 拒绝。
- 未改动 `runCommand()` 既有的 `notifyQ.clear()`。

### 测试
- 新增 `KeyRefreshPolicyTest`（首次允许、10 分钟内拦截、间隔到点允许、每天 4 次上限、次日重置、时钟回拨不永久锁死）；`VckProtoTest` 补充 `41010e` 与多字节负载的 `0x0e` 解析用例（`jetour-ble` 单测 42 项 / 42 通过，含 6 项跳过）。
- 版本号 `0.6.12`（versionCode `1000020`），内置 `release-notes-0.6.12.txt`。

## [0.6.11] - 2026-12-24

### 修复（360° 车模偏右 / 旋转晃动 / 打开是正前方）
- 重新裁切 5 色共 180 帧素材：改为以旋转轴 `x=960` 为中心（1920×1080 原帧的左右各 840 像素，纵向 220..940），输出 960×411、WebP q80（约 9.06 MB）。0.6.10 的裁切框为 24..1720，中心 872 偏离旋转轴 88 像素，导致车模在卡片中固定偏右约 5%（≈55 px）且各帧质心在 505–554 间摆动（旋转时左右晃动）。
- `Car360.DEFAULT_INDEX = 33`（第 34 帧，前右 3/4 视角）：打开首页或车辆图片页时不再停在正前方第 1 帧。
- `Car360Test` 增加默认角度用例（312→313 项）。

## [0.6.10] - 2026-12-24

### 修复（部分捷途车型如山海 L9 无法云控）
- `JetourModelCode.parse` 放宽为与官方 SDK `STSP.rawBody` 一致的校验：`modelCode` 可为字符串或数值，trim 后非空、长度 ≤ 128、仅可见 ASCII（33..126），仍拒绝 `0` / `65535` / `0xffff` / `unknown` / `null` 占位值；山海 L9 在车辆列表与 `getVehFuns` 均未给出旧规则认可的代码，导致提交前直接抛“车辆列表和权限接口均未返回有效车型代码”，全程没有发出 `remoteControl` 请求。
- `JetourModelCode.resolve` 失败前记录 `jetour.model_code.unresolved`：车辆列表与权限接口两处 `modelCode` 是否存在、类型、原值片段（截断 64 字）及权限接口前 24 个字段名，用于后续适配少见车型。
- `JetourVehicleService.receipt` 新增 `jetour.command.receipt` 日志（status / message / reasons / elapsed_ms），受理后云端执行失败可直接从日志读到原因。
- 测试：`JetourModelCodeTest` 更新并补充数字型、可打印 ASCII、长度与占位值用例。

### 新增（首页 360° 旋转车模）
- 新增 `Car360View`（本地序列帧车模）：36 帧 × 10°，横向拖动旋转（半屏宽 = 180°）、松手惯性衰减、静止 420 ms 一帧自转；横向拖动起手才请求父容器不拦截，纵向滑动照常滚动页面；视图不可见或销毁时停止定时器与解码。
- 素材：`assets/car360/<color>/001..036.webp`，5 色（black / gray / silver / white / blue），由 `jetour-360` 的 1920×1080 透明序列帧统一裁切（去掉四周透明留白）并缩至 960×419、WebP q80，合计约 9.1 MB，APK 由 3.7 MB 增至 13.3 MB；解码在单线程守护线程池完成，`LruCache` 上限 16 MB（约 10 帧）。
- `StudioCarView`：捷途且未导入自定义照片且未关闭 360° 车模时使用 `Car360View`，否则维持原静态 `ImageView` 与拖动回弹反馈。
- `VehicleStickerActivity`：预览改用可旋转的 `Car360View`，新增 5 色切换芯片、360° 车模开关；设置写入 `appearance` 偏好（`car360Color` / `car360Enabled`），由 `MainActivity.onResume` 的偏好指纹自动触发首页重绘。
- 默认车色跟随主题：浅色主题极夜黑、深色主题雪山银（未手动选择时生效）。
- 测试：新增 `Car360Test`（角度→帧序号换算、边界、配色表）。
- 版本号 `0.6.10`（versionCode `1000018`）；已发布公开站与 GitHub Release（含 360 序列帧素材，维护者已确认承担版权风险，见 `docs/OPEN_SOURCE_CHECKLIST.md`）。

## [0.6.9] - 2026-12-23

### 回滚（首页车辆展示还原为 0.6.5 静态车图）
- 用户反馈 3D 车模与「照片 360°」旋转卡片都不满意，要求退回 0.6.5 展示方式。
- `StudioCarView.kt` 与 `VehicleStickerActivity.kt` 恢复为 0.6.4/0.6.5 版本内容：首页直接显示静态 `ImageView`（内置山海 T2 车图或上传照片，仅保留轻微拖动回弹），移除了「首页展示方式」切换与 3D/照片舞台分支；`Car3DView.kt`、`Car3DModel.kt`、`CarRenderer.kt` 及 `Car3DModelRenderTest.kt` 删除。
- 偏好中的 `carStagePhotoMode`、`car_3d_stage` 不再读取，无需迁移。
- 保留 0.6.6–0.6.8 的更新检查入口、更新内容弹窗、实时日志分享/持久化以及 0.6.5 的 L7 帧识别兼容修复。
- 版本号 `0.6.9`（versionCode `1000017`），内置 `release-notes-0.6.9.txt`（release 构建）；高于 0.6.8 的 versionCode 使现有用户可通过应用内更新直接升级并保留数据。

## [0.6.8] - 2026-12-23

### 变更（首页默认展示还原为「照片 360°」）
- 收集到反馈：内置 3D 车模即使重做为金属漆曲面造型，观感仍与实车照片差距明显。首页默认展示方式改回 `照片 360°`：`StudioCarView.kt` 与 `VehicleStickerActivity.kt` 中 `carStagePhotoMode` 缺省值由 `false` 改为 `true`。
  - 未主动设置过的用户升级后首页立即恢复显示原车图（内置山海 T2 车图）或自己上传的车辆照片，左右拖动 360° 旋转（立体卡片 + 背面/侧转压暗）。
  - 已主动切到 3D 车模的用户偏好保留，不会强行覆盖。
- 「车辆图片」页的「首页展示方式」选项顺序调整为 `照片 360°`（默认）在前、`3D 车模` 在后，并更新两段当前模式说明与上传成功提示。
- 3D 车模（`Car3DModel.kt` / `CarRenderer.kt` / `Car3DView.kt`）保留为可选展示方式，仍支持车门/尾门/车窗/车灯联动；未删除代码。

### 变更
- 版本号 `0.6.8`（versionCode `1000016`），内置 `release-notes-0.6.8.txt`（release 构建）。

## [0.6.7] - 2026-12-23

### 重做（首页 3D 车模观感：从低多边形方块升级为平滑金属漆车辆）
- 重写 `Car3DModel.kt`：以闭合截面放样生成圆角车身（前脸/引擎盖/腰线/尾门过渡平滑，前后收窄）、开弧座舱（倾斜风挡 + 平直车顶 + 隐私玻璃）、独立四门（外板/内板/降窗玻璃/门缝与窗台饰条/镀铬把手）、侧开尾门（含后挡风玻璃与牌照，与山海 T2 一样向右后方摆开）、A/B/C/D 柱与车顶扰流板、车顶行李架、外后视镜（含镜片与转向灯条）、侧踏板、黑色轮眉、轮胎 + 五辐双色轮毂（辐条/亮圈/中心盖）、前脸（格栅、横条、车标、双透镜大灯、日行灯带、雾灯、下包围、银色护板）、车尾（竖向尾灯、反光片、后包围）与简化内饰座椅。
- 新增 `CarRenderer.kt`（纯 Kotlin 逐像素软件光栅化，可在 JVM 单测离线渲染）：透视相机 + Z-Buffer + 双面法线翻转、重心坐标透视校正、分区材质（金属银车漆/镀铬/亮黑/隐私玻璃/哑光塑料/轮胎/轮毂/自发光灯组）、半球环境光 + 主光/补光/前向补光 + 金属漆与环境反射（天空渐变、摄影棚顶灯与侧灯箱、地平线柔光）+ Blinn-Phong 高光 + 菲涅尔玻璃、高光软肩色调映射；车灯辉光按深度遮挡并仅在灯面朝向镜头时叠加。
- `Car3DView.kt` 改为渲染到离屏位图（约 62% 分辨率，双线性放大）并复用像素/深度缓冲；默认主题下车身为「星云银」金属漆，日夜主题均清晰可辨。
- 联动关系保持：四门/车窗/尾门/车灯按车况快照变化；逐角度离线预览（7 张，含开门、开尾门、亮灯、侧视、前后 3/4、深色主题）核对造型与联动，单帧 JVM 渲染约 6–10 ms（热身后）。
- `Car3DModelRenderTest` 改为调用新渲染器输出 PPM 预览图到 `app/build/car3d-preview/` 用于人工核对。

### 变更
- 版本号 `0.6.7`（versionCode `1000015`），内置 `release-notes-0.6.7.txt`（release 构建）。

## [0.6.6] - 2026-12-23

### 新增（首页 3D 车模与车况联动）
- 新增纯 Kotlin 几何模块 `Car3DModel.kt`（车身截面放样、车轮、座舱玻璃、A/C 柱、四门、可掀尾门、行李架、座椅、后视镜、格栅、灯具）与软件渲染视图 `Car3DView.kt`（轨道相机、背面剔除、方向光着色、灯光辉光），首页车模由静态图片改为可拖动 3D 车模：左右拖动 360° 旋转、上下调节俯仰角、松手带惯性，角度按车架号（无 VIN 时按车型）分别记忆于 `car_3d_stage` 偏好设置；仅横向起手才接管手势，不影响首页纵向滚动。
- 车况联动：`VehicleClosures.readings(snapshot, true)` 判定四门/尾门/车窗开启，对应车门绕铰链打开 58°、车窗降下、尾门绕顶部铰链掀起 52°；发动机运行或灯光字段（`lightState / headLight / lightLamp / lowBeam / highBeam / positionLamp / lightStatus / lights / headlights / exteriorLight / lightSwitch` 等）上报开启时点亮前大灯、日行灯、雾灯与红色尾灯并带辉光，未上报或熄火时保持熄灭。
- 上传过自定义照片的车型同样可用：`StudioCarView.kt` 改为优先挂载 `Car3DView`（失败时回退静态 `ImageView`），`VehicleStickerActivity.kt` 新增「首页展示方式」切换（`外观.carStagePhotoMode`，默认 `false` = 3D 车模；`true` = 照片 360°），照片模式通过 `drawBitmapMesh` 将图片弯曲为可左右旋转的立体卡片（背面压暗，不联动开门/车灯），默认车图也可用该模式。
- 新增离线单测 `Car3DModelRenderTest`：以画家算法将 6 个视角/状态渲染为 SVG（`app/build/car3d-preview.svg`）用于人工核对模型外观与开门/亮灯效果。

### 新增（更新检查入口与更新内容弹窗）
- 设置页 `profileContent` 在「主题与显示」后新增「版本与更新」行（显示当前版本，点击打开 `UpdateActivity`），补齐此前缺失的更新入口。
- `UpdateActivity.kt` 顶部新增快捷按钮行：发现新版本时可一键「下载并安装更新」/「安装更新」（已下载并校验时），旁边始终提供「检查更新」；移除底部重复按钮，底部仅保留取消与忽略此版本。
- 新增更新内容弹窗：
  - 设置页/主界面检查到新版本时 `maybeShowUpdateFound()` 弹窗展示本次更新内容（读取内置 `assets/release-notes-<version>.txt`），提供「查看并更新 / 稍后 / 忽略此版本」，以 `notifiedOfferCode` 去重；
  - 升级后首次进入 `maybeShowWhatsNew()` 首次弹出当前版本更新内容（`whatsNewSeenCode` 记录，每版本一次，与操作引导不互相打断）；
  - 更新页手动检查到新版本时 `showOfferDialog()` 弹出同样的说明与操作。
- 本版本同时包含 0.6.5 的全部改动（山海 L7 等车型按命令首字节识别响应、`4301` 短应答提示、实时日志持久化与「分享」导出）。

### 变更
- 版本号 `0.6.6`（versionCode `1000014`），内置 `release-notes-0.6.6.txt`（release 构建）。

## [0.6.5] - 2026-12-22

### 修复（山海 L7 等车型连接与解锁兼容）
- **所有响应改为按「命令首字节 + 帧内长度」匹配，不再写死 `494b` / `4805` / `5901` / `4101` / `5360` / `4310` 等固定帧头**：帧格式为 `[命令 1B][负载长度/类型 1B][负载]`，首字节是协议命令码（H=48、Y=59、I=49、A=41、S=53、C=43，不能随意变），第二字节随帧内容与车型变化。山海 L7 的 I 响应因 field3 varint 较长返回 `494d`（79B，原 `494b` 77B），旧代码将其丢弃导致 I 读车辆信息超时、始终握手失败。现等待响应只匹配命令首字节，`parseIFrame` 按长度字段截取任意长度负载解析；`parseSAck` 接受任意 16 字节整数倍的密文；`decryptCAck` / `parseAStatus` / `parseShortCStatus` 按命令与负载解析；日志 `describe` 同步按命令首字节识别。
- **识别 `4301 <status>` C 命令短应答**：车机因会话被抢占/拒绝时会在 4310 前回一条非加密短应答（如 `430103`），旧代码忽略它并继续等待 4310，随后拿别的会话的 C_Ack 解密失败，报出误导性的「pb 不支持 wire 3」。现立即失败并提示「会话可能被官方 App/其他钥匙连接占用」；C_Ack 解密失败也给出明确原因。
- 新增 `VckProtoTest` 用例：L7 77B（`494d`）、普通 75B（`494b`）、更长 81B（`4951`）I 帧解析，A 状态与短应答解析。

### 新增（实时日志分享/导出与持久化）
- 「蓝牙数字钥匙」页实时日志旁新增 **「分享」** 按钮：将完整日志（最多 1500 行，附带版本、机型、Android 版本、导出时间）写入应用缓存 `shared-logs/<token>/KeyTour-log-<时间>.txt`，经只读 `LogShareProvider`（`com.keytour.carkey.sharedlogs`，仅暴露本次导出文件）通过 `ACTION_SEND` 调起系统分享面板，可发送给车友/开发者或保存到文件。
- 实时日志改为持久化到应用私有目录 `files/key-logs.txt`（追加写入，超过 512 KB 用当前环形缓冲重写），App 重启/被系统回收后仍可查看与分享；`clearLogs()` 同时清空该文件。

### 变更
- 版本号 `0.6.5`（versionCode `1000013`），内置 `release-notes-0.6.5.txt`（release 构建）。

## [0.6.4] - 2026-12-22

### 安全加固
- **发行包切换为 release 构建**：`android/app/build.gradle.kts` 的 `release` 构建（`isDebuggable = false`，`isMinifyEnabled = false`）用于公开发行，产物关闭 `android:debuggable`，移除 JDWP 调试与 `adb run-as` 读取应用私有目录的能力；`debug` 构建仅用于本地开发。
- **保持签名证书不变**：沿用 0.6.3 的签名密钥并导入独立 PKCS12 发行密钥库（随机密码，存于仓库外本机配置），证书 SHA-256 不变，可直接覆盖安装 0.6.3 且保留应用数据与钥匙材料。
- **更新分发说明**：应用内更新密文的 AES 密钥位于包内，仅作分发混淆；完整性依赖 HTTPS、清单 SHA-256 与系统同签名覆盖安装校验，不再将其描述为安全边界。

### 测试
- app 50 套件 268 用例、jetour-ble 5 套件 36 用例（6 跳过）全部通过；`AppUpdateTest` 夹具版本更新为 0.6.4 / `1000012`。

### 变更
- 版本号 `0.6.4`（versionCode `1000012`），内置 `release-notes-0.6.4.txt`；功能与 0.6.3 一致。
- 公开下载站与 GitHub Release 更新为 release 构建 APK（`KeyTour-0.6.4-release.apk`）；撤回 0.6.3 的 debug 发行包。

## [0.6.3] - 2026-12-22

### 修复（朝近解锁「罚站」与状态卡死）
- **状态复位**（`AutoGate.kt` 新增 `AutoRecovery` 纯状态机，`KeyManager.kt` 接入）：
  - 自动上锁失败（日志中 09:14 门未关 → 回执 `0x0f`）后不再永久停在 `autoNear=true / autoLockState=unlocked`：第 1 次失败保持解锁等冷却重试；第 2 次复位为 `unknown + lockRetryArmed`（远处再试一次上锁，走近可重新解锁）；armed 再失败则彻底复位等待走近；
  - 断链 / 重连（`launch()`）复位无感状态：之前自动解锁待上锁 → `unknown + armed`，不再卡在「已判定走近」导致 09:20–09:28 连续 7 分钟零次「判定走近」；
  - 自动解锁失败后 2.5 秒即可重试（原需等满 12 秒冷却）；就绪重连后重置冷却。
- **走近判定提速**：`JetourBleClient.onSample()` 每来一个 RSSI 样本就回调（约 10Hz），`autoCheck()` 不再依赖 1Hz 的 O 位置包；走近用约 0.8 秒截尾快均值（`fastAverage()`）+ 连续 2 个样本确认（`NEAR_CONFIRM=2`），远离保持 20 点慢均值 + 连续 12 个样本（`FAR_CONFIRM=12`，约 1.2 秒）防误锁。
- **握手阶段预热采样**：`onConnectionStateChange(CONNECTED)` 即启动 100ms RSSI 采样；会话就绪保留样本，`pepsTick` 在 `pepsSent==0` 时立即发首个 O 位置包（原需等约 0.9–1.0 秒）；握手成功后不再清空 RSSI 窗口。
- **握手单步重试与超时**：`step()` 每步失败自动重发 1 次；超时收紧为 H/Y 900ms、I 1000ms、A/S 1200ms；去除步骤间固定 sleep；CCCD 响应后立即握手；MTU 回调日志加耗时。
- **看门狗与旧连接释放**：连接 8 秒未建链、服务发现/握手 6 秒未完成 → `fail()`；`fail()` 时主动断开并关闭旧 GATT 释放车机连接槽；所有 GATT 回调增加 `g !== gatt` 旧连接过滤，避免失败重连后「连上即断」。
- **连接优先级**：建链/握手用 `CONNECTION_PRIORITY_HIGH`，就绪后切回 `BALANCED`。
- **重连与扫描节拍**（`PowerPolicy.kt`、`JetourKeyService.kt`）：
  - 断链快速重试等待改为 0.8 / 1.6 / 2.4 秒（原 2.5 / 5 / 7.5 秒），低功耗首轮 1.0 秒；
  - 窗口扫描：走动 2.5 秒、灭屏默认 12 秒、静止 25 秒、亮屏 3 秒（原 3.5 / 15 / 30 / 4 秒）；
  - 前台服务在 `DISCONNECTED/ERROR/SCANNING/CONNECTING/DISCOVERING/HANDSHAKING` 期间短暂持有一个 10 秒自动过期的 PARTIAL_WAKE_LOCK（`holdLinkWake()`），避免息屏/后台时 `postDelayed` 重连定时器被系统休眠拖延数秒至数十秒；READY 仍为长锁、待机释放。
- **默认阈值**：`BleConfig.DEFAULT_NEAR` -68 → -74（`tuneRev=2` 迁移，仅迁移旧默认值，用户自定义过的阈值不动）；`KeyActivity` 阈值说明同步更新。
- **可观测性**：日志新增「连接→就绪（含握手）」「就绪→首个 O 包」「特征就绪（连接后 X ms）」耗时；上锁失败日志区分「稍后重试 / 已复位再试一次 / 已复位等待走近」并提示检查车门/尾门/引擎盖；实时日志缓冲 500 → 1500 行。

### 测试
- `AutoGateTest` 改写并扩充为 7 个用例（快均值走近、慢均值远离、连续 12 样本上锁等）；新增 `AutoRecoveryTest`（12 个用例：上锁失败重试 / 复位 armed / armed 再失败、断链复位、手动解锁不自动上锁、解锁失败重试、闭环）；`PowerPolicyTest` 更新延迟与窗口断言。
- app 50 套件 268 用例、jetour-ble 5 套件 36 用例（6 跳过）全部通过。

### 变更
- 版本号 `0.6.3`（versionCode `1000011`），内置 `release-notes-0.6.3.txt`。
- 通用版公开发布：App 内更新源指向公开下载站（与 GitHub Releases 同步发布）；界面与内置说明统一为通用版措辞；发布前经 `tools/privacy_scan.py` 与 APK 字符串扫描确认不含任何个人信息。

## [0.6.2] - 2026-12-21

### 新增
- **App 内检查更新与下载安装**（`AppUpdate.kt`、`UpdateActivity.kt`、`UpdatePackageProvider.kt`）：
  - 打开 App（`MainActivity.onResume`）静默检查公开下载站 `update.json`，10 分钟内不重复请求；发现新版本且未被忽略时，在首页顶部展示「发现新版本 x.y.z」提示条，点击进入「版本与更新」；
  - 登录页底部、首页 / 设置「版本与更新」入口均可打开更新页（原「开源版已关闭在线更新」占位已移除），自动检查并可手动「检查更新」；
  - 更新页展示当前版本与内置说明（`release-notes-<版本>.txt`）、新版本说明与大小；「下载并安装更新」在 App 内完成下载（进度百分比）、本机 AES-256-GCM 解密、大小与 SHA-256 校验、包名 / versionCode / versionName / 签名一致性校验，再通过 `UpdatePackageProvider` 一次性读授权交给系统安装器；
  - 支持「忽略此版本」（首页不再提示，下个新版本仍提示）与取消下载；未授予「安装未知应用」时跳转系统设置页，返回后点「安装更新」继续；
  - 更新清单仅接受固定下载站来源、`upd-<hex>.bin` 文件名、1–120 MB 大小范围、64 位小写 SHA-256 与 12 字节 IV；拒绝畸形清单与任何字段不符的安装包。
- 新增 `AppUpdateTest`（9 个用例）：清单解析与版本比较、畸形清单拒绝、说明控制字符清理、URL 固定来源与 sharecode、清单序列化往返、AES-256-GCM 加解密与篡改 / 错密钥拒绝、SHA-256 已知向量与错误文案。

### 变更
- `AndroidManifest.xml`：新增 `REQUEST_INSTALL_PACKAGES` 权限，注册 `UpdateActivity` 与 `UpdatePackageProvider`（`${applicationId}.updates`，不导出）。
- 版本号 `0.6.2`（versionCode `1000010`），内置 `release-notes-0.6.2.txt`；同时包含 0.6.1 的方向盘加热修复。

## [0.6.1] - 2026-12-21

### 修复
- **方向盘加热补进首页按钮与一键组合**：0.5.2 / 0.6.0 重构候选目录时漏了 `steering_wheel_control`（原本只在「全部车控与自定义」里可用），现已在 `HomeDockCatalog` 中补为「空调与座椅 → 方向盘加热」，首页按钮与一键组合选择器同步可用：
  - 参数：操作方式（开启加热 / 关闭加热）与档位（不设置 / 1 档 / 2 档 / 3 档，选填）；默认开启加热、不带档位；
  - 自动建议按钮名：「方向盘加热」「方向盘加热·2档」「关闭方向盘加热」；场景中对同时开启与关闭方向盘加热给出覆盖提示；
  - 仍仅在捷途 STSP 车型（平台 2 且非 NTSP 老平台）出现，底层沿用 SDK 已有的 `steering_wheel_control` → `STEERING_WHEEL_HEATING` 指令。

### 变更
- 「全部车控与自定义」里的方向盘加热：归入「空调与舒适」分类；`level` 字段由手填数字改为「档位」下拉（1/2/3 档，可不设置）；必填的「操作方式」不再出现「不设置」空项，新建时默认「开启加热」；参数摘要显示为「操作方式：开启加热；档位：2 档」。

## [0.6.0] - 2026-12-21

### 新增
- **一键组合场景全量开放**：步骤模型从固定 14 项枚举升级为“动作 + 预置参数 + 自定义标题”的 `SceneStep` 列表：
  - 新增 `SceneCatalog`，复用首页按钮的候选目录并按车型平台、账号权限与动力类型过滤，同时排除页面入口、智能开关与预约类入口，只保留可立即执行、能确认回执的动作；
  - 支持基础一键动作、带参数的空调（各步独立温度）、座椅加热 / 通风（座位 + 档位）、天窗 / 车窗 / 尾门、充电启停，以及捷途 STSP 一键功能（快速降温 / 升温、座舱清洁、宠物 / 哨兵 / 露营 / 小憩模式、充电上限、迎宾灯效、车辆自检等）；
  - 每步独立保存参数与名称：带参数的动作添加时先设参数并自动建议步骤名（如「空调 24℃」「主驾座椅加热 · 高档」「充电上限 80%」），之后仍可改名、上移 / 下移或移除，最多 12 步；
  - 选择器支持分类筛选与搜索；带参数动作按“先设参数、再入列”的流程添加。
- 执行前确认：步骤按序号逐条列出；含解锁、开窗 / 天窗、尾门、发动机的组合额外提示「注意：本组合包含…」，要求确认车辆周边与车门安全。
- 冲突提示：同一组合里同时出现开窗与关窗、锁车与解锁、开启与关闭空调、打开与关闭尾门，或同一座位同时加热与通风时，在编辑器与执行确认中提示“按顺序执行，后一步覆盖前一步”，但不阻止保存或执行。
- 新增 `SceneCatalogTest` 相关用例并重写 `VehicleScenesTest`，覆盖旧版固定步骤迁移、每步独立温度 / 参数、自定义名称、非法动作与超长标题拒绝、平台参数整理、冲突提示与执行中止逻辑。

### 变更
- 场景不再有全局“空调目标温度”：旧版 JSON（字符串步骤 + `temperature`）在读取时自动迁移，含 `AIR_ON` 的步骤转换为带温度的 `basic:AIR_ON`（如「空调 26℃」），其余固定步骤换算为等价动作，旧组合无需重新配置；
- 组合执行复用通用车控：基础动作走 `submit`（`AIR_ON` 使用该步自己的温度），其余步骤走 `submitConfigured` 并携带各步参数；纯电车型仍自动跳过发动机启停步骤；
- 场景卡片与列表图标改由动作映射（`HomeDock.icon`），带参数步骤在编辑器中显示参数副标题。

## [0.5.2] - 2026-12-21

### 新增
- **首页按钮全量自选**：新增 `HomeDockCatalog`，首页按钮不再局限于固定 6 个，可从「全部车控与自定义」里挑选当前车型可用的动作，最多 8 个：
  - 页面入口：空调设置、天窗控制、尾门控制、车辆位置、全部车控；
  - 基础一键动作：锁车、解锁、鸣笛闪灯、启动 / 熄火、关窗、车窗通风、开窗、尾门开关、开启 / 关闭空调；
  - 智能开关：车锁 / 空调 / 发动机 / 车窗开关（按车况自动切换，受平台限制）；
  - 带参数动作：空调（设温度）、座椅加热 / 通风（座位 + 档位）、天窗、车窗、尾门、充电启停，以及捷途 STSP 一键功能（快速降温 / 升温、座舱清洁、高温杀菌、健康座舱、宠物 / 哨兵 / 防御 / 露营 / 小憩模式、整车 / 混动电源、空气净化、充电口盖、充电枪锁、电池预热、近光灯、迎宾灯效、充电上限、车辆自检）。添加时先设好参数并自动建议按钮名，首页点按直接按该组参数执行；
  - 候选列表按车型平台、账号权限与动力类型过滤，支持分类筛选与搜索；编辑器支持改名、上移 / 下移、移除与恢复默认（至少保留 1 个）。
- 首页按钮布局自适应：1–3 个一行，4 个两行两列，5–6 个两行三列，7–8 个两行四列紧凑格子；按钮区为空时仍保留「自定义下方按钮」入口。
- 新增 `HomeDockCatalogTest`，重写 `HomeDockTest` 覆盖候选过滤、参数默认值与校验、建议标题、旧版按钮迁移等。

### 变更
- 首页按钮存储升级为 JSON（`HomeDockItem`：动作 + 标题 + 参数）；0.5.1 及以前保存的 `air/vent/close/tailgate/sunroof/location` 首次读取时自动换算为等价动作，无需重新配置。
- 捷途 STSP 的「开启空调」以 `basic:AIR_ON` + 目标温度参数呈现，点按时把预设温度传给空调指令；发动机启停仍走基础动作；带参数动作的候选仅在 STSP 平台且非 NTSP 老平台车型时出现。
- 安全规则沿用：解锁、开窗、尾门等易误触动作在未开启「每次确认」时需长按触发；状态型按钮继续按车况高亮；参数型动作仍逐个校验并走原有确认流程。

## [0.5.1] - 2026-12-21

### 修复
- **首页按钮可自定义**：车辆图片下方的功能按钮（空调、车窗通风、关车窗、尾门开关、天窗控制、车辆位置）支持隐藏、恢复与调整顺序；入口为按钮区「自定义下方按钮」、「设置 → 首页按钮」与「车辆 → 扩展与工具 → 首页按钮」；配置仅保存在本机。
- **首页车辆图片不再点按更换**：移除车图点击回调与 `performClick`，仅保留轻微拖动反馈以避免误触；更换图片仍从「设置 → 车辆图片」或扩展工具进入。
- **一键组合场景不再强制设定空调温度**：`VehicleScene.parse` 仅在包含 `AIR_ON` 步骤时校验并使用温度（其余场景归一为 24℃ 且不展示温度选择器）；编辑页动态显示/隐藏温度项，执行时仅对 `AIR_ON` 传入场景温度。
- **桌面快捷操作修复（捷途）**：`HomeQuickAction.validate` 的提供方白名单与推荐/设置页的车型平台白名单补入捷途（`jetour` / `platform=2`）；登录后自动发布推荐快捷操作；短标签截断到 10 字符、长标签截断到 80 字符以兼容启动器。
- **桌面小组件修复**：`WidgetDesign.plan` 计入 4×3 车况主区高度并在空间不足时优先保留按钮区（`showHero`）；`WidgetDesignEditor.validate` 在尺寸偏紧时自动收紧按钮样式而非直接拒绝保存；`VehicleWidgetProvider` 用实际选中数量重算 plan；配置保存时按需同步 `WidgetFollow` 跟随目标（含空调参数）；保存/更新渲染失败直接显示原因且不中断配置结果；`onUpdate/onDeleted` 异常不再影响组件刷新调度；预设模板按当前提供方过滤不支持的按钮。
- **509 友好提示**：`VehicleService.message` 对 `509 / UNBIND` 返回「登录已失效或设备绑定已解除：请退出登录后重新登录」。
- 单元测试：新增场景温度、捷途快捷操作与推荐、首页按钮配置清洗、4×3 小组件空间分配用例。

### 说明
- 本版本已随 0.6.3 一并开源发布（首页按钮的自定义能力在 0.5.2 扩展为全量自选）。

## [0.5.0] - 2026-12-21

### 新增
- **运动传感器自适应省电**：低功耗待机时通过 `MotionMonitor` 监听运动传感器——优先 `TYPE_STEP_DETECTOR` + `TYPE_SIGNIFICANT_MOTION`，未授予 `ACTIVITY_RECOGNITION` 或无计步器时回退 5 Hz 加速度计阈值检测；仅用于判断走动/静止，不保存步数、不读取位置、不上报任何数据。
- `PowerPolicy` 新增运动档（`MotionLevel`）：灭屏窗口扫描间隔分三档——走动中 3.5s、默认 15s、无运动 45s 后降频 30s；亮屏保持 4s；从非运动档进入运动档时立即触发一轮扫描（冷却 3s）。`autoConnect` 主路径、协议与无感阈值不变。
- 数字钥匙页请求 `ACTIVITY_RECOGNITION` 权限（Android 10+）；拒绝不影响功能（自动回退加速度计或默认间隔）；协议日志显示当前传感模式。
- `PowerPolicyTest` 新增运动档位与分档间隔用例。

### 说明
- 本版本已随 0.6.3 一并开源发布（0.6.3 将相关间隔进一步调整为走动 2.5s / 默认 12s / 静止 25s / 亮屏 3s）。

## [0.4.0] - 2026-12-20

### 改进
- **充电停充改为直接经官方云端下发**：不再需要配置自建云控后端地址。App 读取当前 SOC 后，按目标电量、电池容量、慢充功率与预留电量估算所需分钟数，经官方云端 STSP 直接下发单次慢充预约时间窗（`charge_schedule`：`enabled=1`、`repeat=0`、`start_minute=当前时刻`、`duration_minutes=预计分钟数`），到达结束时刻自动停止充电；跨零点时截断到 23:59，过零点后可重新下发。
- 充电停充页新增电池容量 / 慢充功率 / 预留电量参数（本机保存，默认 45 kWh / 7 kW / 0.5%）、当前充电状态与纯电续航显示；新增待确认指令的「查询原回执 / 仅清除本机记录」处理，超时后不会重复发送。
- 新增纯函数 `ChargePlanner` 与单测（时间窗估算、跨零点截断、已达标与参数校验）。
- `VehicleGateway.submitChargeSchedule` 与 `JetourVehicleService.submitChargeSchedule`：需已登录捷途账号与六位控车密码，仅支持 STSP 车型。

### 文档
- README、PRIVACY、ARCHITECTURE、BUILD、release-notes 更新：自建后端仅保留为可选的解锁/上锁兜底与材料备选；充电停充改用官方云端直下。

## [0.3.0] - 2026-12-20

### 新增
- **自定义车辆图片**：点按首页车图，或从「设置 → 车辆图片」/「扩展与工具 → 车辆图片」进入车辆图片页，通过系统文件选择器导入自己的车辆照片（PNG/JPEG，≤ 2 MB，宽高 ≤ 4096）。图片自动去纯色背景、按最长边缩至 512 像素，每辆车独立保存在本机私有目录，不上传；支持一键恢复默认。
- 默认车图改为内置的**捷途山海 T2 车型示意图**（取自第一版自用版的黑车透明底图），首页车辆区域、胎压位置校准与车辆图片预览统一使用。
- `StudioCarView.defaultImage(provider, light)` 统一默认车图选择；`StudioCarView` 新增 `onPickImage` 点击回调。

### 修复
- 通用开源版固定捷途车控（`jetour`）时，`VehicleStickerActivity` 因 provider 白名单不含 `jetour` 直接关闭、无法更换车图的问题；现在 `jetour` 可正常进入并设置车辆图片。
- 首页自定义「车辆图片」区块与「更换车辆图片」入口的默认图改为山海 T2，文案由「车辆贴纸」统一为「车辆图片」；设置页新增「车辆图片」入口。

### 文档
- README、THIRD_PARTY_NOTICES、docs/PRIVACY.md、docs/OPEN_SOURCE_CHECKLIST.md 同步车辆图片功能与默认车图素材说明（车型示意图仅作兼容车型展示，相关商标与形象归权利人所有）。

## [0.2.0] - 2026-12-20

### 新增
- **一键从云端领取本车钥匙**：数字钥匙页新增「① 一键领取本车钥匙」。使用当前登录的本人捷途账号，调用官方云端 `v1/kdc/getPullOfflineVk` 领取本车离线蓝牙钥匙原始字段（`sk/vck/eDF/vckinfo/key_id`），在本地派生并由 Android Keystore 加密保存；不显示、不记录密钥，仅允许当前账号名下车辆。
- **扫描车机蓝牙**：数字钥匙页新增「② 扫描车机蓝牙」。扫描约 8 秒列出附近有名称的 BLE 设备（疑似车机优先、按 RSSI 排序），点选后自动填入车机蓝牙名与 MAC，免手填。
- `KeyMaterialImport` 支持直接解析云端 `getPullOfflineVk` 响应格式（`sk/vck/eDF/vckinfo/key_id`），作为手动导入的第三种格式。
- SDK `JetourSTSPClient.pullOfflineVk(vin)`：新增带签名的 KDC 领取路由与单测；`VehicleGateway` 增加 `pullOfflineKeyMaterial` 扩展点。
- 新增 `BleCandidate` 排序纯函数与 `BleDiscovery` 扫描器及单测。

### 改进
- 数字钥匙页与设置页加入两步引导（云端领取 → 扫描车机），保留 JSON 导入与自建后端 `/vk` 作为备选；更新 README、钥匙材料、隐私说明等文档。

## [0.1.0] - 2026-12-19

首个公开开源通用版（钥途 / KeyTour）。

### 新增 / 通用化
- 新名称「钥途」、新包名 `com.keytour.carkey`、原创矢量 App 图标（钥匙环 + 山峰）；移除作者个人车辆照片，通用车图改用上游 MIT 车图。
- 蓝牙数字钥匙页新增「导入本车钥匙材料（JSON）」：支持已派生材料与离线钥匙原始字段（应用内本地派生），仅本机加密保存，不回显密钥内容。
- 设置新增：车机蓝牙广播名/前缀、车机蓝牙 MAC、纯电满电续航基准（km），按车型自行填写；未提供蓝牙名/MAC 时拒绝扫描，避免误连其他设备。
- 纯电续航折算基准 `VehiclePresentation.evFullKm` 可在设置中修改（默认 206 km）。
- 自建云控后端地址/令牌改为完全可选，留空即纯蓝牙模式；移除示例内网地址。
- 移除上游 iOS/HarmonyOS/手表目录、遗留 Ingeek 蓝牙模块与旧文档，精简仓库。
- 移除上游作者的赞助页/收款码素材、交流群、作者实测库入口，以及第三方在线更新与工程模式密码在线计算（后者会把 VIN 发送给第三方）；移除对应的 `REQUEST_INSTALL_PACKAGES` 权限与 QQ 群跳转配置。
- 新增免责声明、隐私说明、安全策略、贡献指南、架构/构建/钥匙材料文档、Issue/PR 模板与 GitHub Actions CI。

### 修复 / 改进（自用版合并）
- 首页续航三分口径：油量续航（车机剩余油量续航）与纯电续航（SOC × 满电续航基准）分开显示，综合续航 = 两者之和；混动默认 8 栏（油量、电量、油量续航、纯电续航、综合续航、里程、车辆状态、平均油耗）；车辆健康、综合车况卡、小组件统一口径。
- 桌面小组件：修复捷途记录无法解析导致按钮无点击事件；命令服务在前台通知不可用/异常时仍执行并写回状态；配置页车辆匹配与跟随兜底；不提供无状态依据的空调/发动机开关切换。
- 地图模式：去掉 Web JS Key 依赖，改为高德免 Key 栅格瓦片页面（本地墨卡托投影 + 拖拽/缩放 + 车辆标记），内置 WGS84 → GCJ-02 转换，显示车辆上报时间。
- 蓝牙低功耗重连：重连永不放弃（3 次快速扫描后转低功耗待机：系统 autoConnect + 按车机 MAC 过滤的周期窗口扫描，灭屏 15s / 亮屏 4s 间隔）；CPU 唤醒锁仅在 READY 期间持有；锁车且持续 90s RSSI ≤ -82 主动断开休眠。
- 无感优化：连续 2 次越阈值确认去抖；默认阈值 -68 / -84；解锁后「驾驶窗口」固定上报启动区，支持带手机直接启动。
- 手机号、token、车控密码、坐标等日志脱敏。

### 安全
- 仓库不含任何真实账号、VIN、令牌、蓝牙材料或抓包向量；协议向量测试改为缺少本地向量时自动跳过。
- 新增 `tools/privacy_scan.py` 提交前隐私扫描脚本。

## 上游历史

本项目基于 [q10283245/zhilian-car-control](https://github.com/q10283245/zhilian-car-control)（MIT）。上游的版本历史与说明请参见其仓库；本仓库不包含上游历史提交。
