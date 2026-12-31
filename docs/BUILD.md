# 构建指南

## 1. 环境要求

| 项目 | 版本 |
|---|---|
| JDK | 17（`JAVA_HOME` 指向 JDK 17） |
| Android SDK Platform | 35 |
| Android Build-Tools | 35.0.0 |
| Gradle | 8.14（仓库自带 wrapper，自动从 `mirrors.cloud.tencent.com` 下载；如在海外可把 `android/gradle/wrapper/gradle-wrapper.properties` 的 `distributionUrl` 改为 `https\://services.gradle.org/distributions/gradle-8.14-bin.zip`） |
| Kotlin | 由根 `build.gradle.kts` 插件版本决定（Android 插件配套） |
| 系统 | Windows / macOS / Linux 均可 |

> 仓库**不包含** `local.properties`、任何 keystore、签名密码或地图 Key。请按下面步骤在本机配置。

## 2. 配置 SDK 路径（三选一）

1. 设置环境变量 `ANDROID_HOME` 指向 Android SDK 目录；
2. 在 `android/local.properties` 写入（已被 `.gitignore` 忽略）：

   ```properties
   sdk.dir=/path/to/Android/sdk
   # Windows 示例：sdk.dir=D\:/AndroidDev/sdk
   ```

3. CI 中使用 GitHub Actions 时由 `android-actions/setup-android` 自动配置。

## 3. 构建 Debug APK 并运行单元测试

```bash
cd android
# Linux / macOS
export JAVA_HOME=/path/to/jdk17
./gradlew :jetour-ble:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug
# Windows
set JAVA_HOME=D:\AndroidDev\jdk17
gradlew.bat :jetour-ble:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug
```

产物：`android/app/build/outputs/apk/debug/app-debug.apk`（包名 `com.keytour.carkey`）。

测试说明：

- `app` 模块单测约 46 个套件 / 229 个用例，`jetour-ble` 约 3 个套件 / 18 个用例；
- `VckProtoTest` 的 6 个协议向量用例需要自行提供 `android/jetour-ble/src/test/resources/vck_vectors.json`（真实车辆的协议向量，仓库故意不包含，也被 `.gitignore` 忽略）；缺失时这 6 个用例自动跳过，其余用例照常执行；
- `androidTest` 为设备端集成测试，需要连接真机/模拟器，不属于默认构建流程。

## 4. 可选配置（均可留空）

### 4.1 高德 Key（均为可选）

**车辆位置地图（原生 3D 矢量地图）与首页地址解析**：在高德开放平台创建「Android 平台」Key，绑定包名 `com.keytour.carkey` 与本应用签名证书的 SHA-1（当前发布签名证书 SHA-1 为 `1A:3A:38:08:28:E0:31:4C:C0:31:BC:A1:33:60:A3:A8:C6:94:B4`，即无冒号小写 `1a3a380828e0e6314cc031bca13360a3a8c694b4`；App 内「地图与位置」显示/复制的就是高德要求的带冒号大写格式，也可用 `keytool` 或 `apksigner verify --print-certs` 自行核对）。

推荐方式（0.6.19 起）：**直接在 App 内填写**——「我的 → 设置与账号 → 地图与位置 → 高德地图 Key」，面板会显示包名与签名 SHA-1 并可复制，保存后运行时生效（`MapsInitializer.setApiKey` + `ServiceSettings.setApiKey`），无需重新打包；地址解析需另开「首页地址解析」开关。Key 只存在本机，不出现在仓库或日志里。

也可以在构建时注入（保留作备选），通过环境变量或 `maps.properties`，**不要**写进仓库：

```bash
export CHERY_AMAP_ANDROID_KEY=你的高德AndroidKey
```

或在本机 `~/.android/chery-control-release/maps.properties` 写：

```properties
amapAndroidKey=你的高德AndroidKey
```

配置后构建产物使用高德 3D 矢量地图 SDK（`com.amap.api:3dmap:10.0.600`，Manifest 通过 `@string/amap_android_key` 注入）与首页地址解析（高德搜索 SDK 9.7.1，`android/app/libs/amap-search-9.7.1-nocore.jar`，已剔除与 3dmap 重复的 2 个核心类，见 `android/app/libs/README-amap-search.md`）；未配置时 `amap_android_key` 为空，App 自动回退到免 Key 的高清栅格底图、首页位置条只显示经纬度，**无需任何 Key 也能正常看车辆位置**。

**行程轨迹地图（Web JS Key，可选）**：只有「行程记录」中的轨迹地图需要你自己的高德 Web JS Key，以及可选的 `_AMapService` 代理地址：

```bash
export CHERY_AMAP_WEB_KEY=你的高德WebJSKey
export CHERY_AMAP_WEB_SERVICE_HOST=https://你的代理域名/_AMapService   # 可选，仅当使用 Web 服务代理时需要
```

或在本机 `maps.properties` 写：

```properties
amapWebKey=你的高德WebJSKey
amapWebServiceHost=https://你的代理域名/_AMapService
```

未配置时行程轨迹页会提示缺少 Key，不影响其他功能。

### 4.2 正式签名与 release 构建（公开发行必需）

Debug APK 直接用 Android 调试签名，无需额外配置。若要构建 `assembleRelease`，需要自备 keystore 并创建本机签名配置文件（默认路径 `~/.android/chery-control-release/signing.properties`，或通过 Gradle 属性 `cherySigningProperties` / 环境变量 `CHERY_SIGNING_PROPERTIES` 指定）：

```properties
storeFile=/path/to/your-release.p12
storePassword=******
keyAlias=your-alias
keyPassword=******
```

构建公开发行包：

```bash
./gradlew :app:assembleRelease
# 产物：android/app/build/outputs/apk/release/app-release.apk（android:debuggable=false）
```

公开分发请使用 release 产物；debug 包带有 `android:debuggable=true`，仅供本地调试。升级用户需使用同一签名证书，否则系统会拒绝覆盖安装。

`.gitignore` 已忽略 `*.jks`、`*.p12`、`*.keystore`、`signing.properties`。**请勿把签名文件或密码提交到仓库。**

### 4.3 云端兜底（0.6.15 起不需要自建后端）

BLE 兜底解锁/上锁、蓝牙断开补上锁与页面「云端解锁 / 云端上锁」均直接使用当前登录账号走官方云端 STSP；构建与运行期都不再需要配置任何服务地址或令牌。

## 5. 常见问题

| 现象 | 处理 |
|---|---|
| `SDK location not found` | 检查 `ANDROID_HOME` 或 `android/local.properties` 的 `sdk.dir` |
| `Unsupported class file major version` | 确认 `JAVA_HOME` 与 Gradle 使用的都是 JDK 17 |
| 下载依赖超时 | `settings.gradle.kts` 已同时配置阿里云镜像与官方仓库，可检查网络或代理设置（不要提交代理配置） |
| `VckProtoTest` 只有部分用例执行 | 正常：缺少 `vck_vectors.json` 时 6 个向量用例自动跳过 |
| 构建输出 `assertion "bc_ctl.arg_max >= LINE_MAX" failed` | 某些 Windows 环境 `xargs` 噪声，不影响构建结果（退出码 0） |

## 6. CI

CI 工作流位于 `.github/workflows/android.yml`，在 push / PR 时自动执行：

1. 检出代码、安装 JDK 17；使用 runner 预装的 Android SDK 安装 `platforms;android-35` 与 `build-tools;35.0.0`（不再使用已失效的 `android-actions/setup-android`）；
2. 运行 `python3 tools/privacy_scan.py` 做隐私扫描；
3. 将 wrapper 的 Gradle 下载地址临时替换为官方 `services.gradle.org`（本地默认使用腾讯镜像）；
4. `./gradlew :jetour-ble:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug --console=plain`；
5. 上传测试报告与 Debug APK 为构建产物（artifact）。

CI 不持有任何密钥或签名材料。
