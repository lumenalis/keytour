# 钥途 · KeyTour

> 面向捷途车主的**非官方开源 Android 蓝牙数字钥匙 / 车控客户端**。
> 每位使用者登录**自己的**捷途账号、导入**自己的**本车蓝牙钥匙材料，所有凭据只保存在本人手机。
> 本仓库**不包含**任何作者或他人的账号、车辆 VIN、车控密码、令牌、蓝牙 MAC、钥匙材料、后端地址或官方 App 图片素材。

[![License: MIT](https://img.shields.io/badge/License-MIT-7CE8C6.svg)](LICENSE)
![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84.svg)
![Kotlin](https://img.shields.io/badge/Kotlin-1.9-7F52FF.svg)
[![CI](https://github.com/lumenalis/keytour/actions/workflows/android.yml/badge.svg)](https://github.com/lumenalis/keytour/actions/workflows/android.yml)

仓库地址：<https://github.com/lumenalis/keytour> · 下载 APK：<https://github.com/lumenalis/keytour/releases/latest>

> ⚠️ **先读这个**：[DISCLAIMER.md](DISCLAIMER.md)（非官方声明、合法使用边界、车辆控制安全风险）。安装即表示你已阅读并同意：**仅用于操作你本人账号下的本人车辆，风险自担**。

> 📌 **自用与免责声明**：本项目最初只是作者为**自己的车**编写的自用工具，出于学习、研究与交流目的开源；它不是商业产品，不承诺持续维护或兼容性。软件按「现状」（AS IS）提供，**使用或误用造成的一切后果（包括但不限于车辆损坏、安全事故、账号封禁、数据丢失、法律纠纷等）均由使用者自行承担，作者与贡献者不承担任何责任**。如果你不能接受，请不要使用本软件。

---

## 目录

- [功能特性](#功能特性)
- [它不包含什么](#它不包含什么)
- [给其他车主的使用步骤](#给其他车主的使用步骤)
- [蓝牙钥匙材料 JSON 格式](#蓝牙钥匙材料-json-格式)
- [自行构建](#自行构建)
- [仓库结构](#仓库结构)
- [隐私与数据流](#隐私与数据流)
- [已知限制](#已知限制)
- [法律与合规说明](#法律与合规说明)
- [参与贡献](#参与贡献)
- [参考的开源项目与致谢](#参考的开源项目与致谢)

---

## 功能特性

| 模块 | 说明 |
|---|---|
| 蓝牙数字钥匙 | BLE 认证握手、加密会话、解锁/上锁、PEPS 位置包；解锁成功后进入「驾驶窗口」上报启动区，支持带手机直接启动 |
| 无感解锁/上锁 | 基于 RSSI 20 点截尾均值 + 连续 2 次确认去抖；阈值可调（默认走近 -68 dBm / 远离 -84 dBm） |
| 后台保活与低功耗 | 前台服务 + 仅连接期间持有 CPU 唤醒锁；断开后「低功耗待机」= 系统 autoConnect + 按车机 MAC 过滤的周期窗口扫描（灭屏 15s / 亮屏 4s 间隔），永不放弃重连；已锁车且持续 90s 远距（≤ -82 dBm）主动断开休眠 |
| 账号与车况 | 使用本人手机号 + 密码/短信验证码登录捷途账号，读取本人账号下的车辆列表、车况（SOC / 油量 / 续航 / 里程 / 胎压 / 温度 / 位置等）；未知数据保持未知 |
| 数字钥匙页 | 连接状态、RSSI 分区、PEPS 发送计数、手动解锁/上锁、实时协议日志、钥匙材料导入、系统电池/后台权限入口 |
| 续航三分口径 | 首页车况条混动默认 8 栏（油量、电量、油量续航、纯电续航、综合续航、里程、车辆状态、平均油耗）；车机未上报纯电续航时按「SOC × 满电续航基准」折算，基准可在设置中按车型修改 |
| 桌面小组件 | 2×2 / 4×2 / 4×3 尺寸，支持锁车、寻车、关窗、通风、开空调、刷新等按钮；控制类操作二次点击确认防误触 |
| 车辆地图 | 高德免 Key 栅格底图（无需申请 Key），本地 WGS84 → GCJ-02 坐标转换后显示车辆位置 |
| 充电停充（可选） | 仅在配置了自建云控后端后可用：按目标 SOC 下发停充计划 |
| 云控兜底（可选） | 仅在配置了自建云控后端后可用：BLE 未就绪/失败时改走后端解锁/上锁 |

---

## 它不包含什么

本仓库与发布的 APK **有意不包含**以下内容，以后也不会加入：

- ❌ 任何人的账号手机号、会话 token、验证码、车控密码；
- ❌ 任何真实车辆的 VIN、蓝牙 MAC、BLE 广播名、`vckKey / df / eDF / vckinfo` 等钥匙材料或测试抓包；
- ❌ 任何自建后端地址、API 令牌、内网/Tailscale 地址；
- ❌ 官方 App 的车辆照片、厂商 Logo 或其他未授权素材（车图来自上游 MIT 开源项目，App 图标为本项目原创）；
- ❌ 自动提取/抓取官方 App 数据、绕过登录/滑块/设备验证的工具；
- ❌ 可用的默认后端或共享密钥。

> 钥匙材料等同于车钥匙：**请勿**把真实材料、截图或日志贴到 Issue / PR / 聊天群中。诊断日志默认隐藏手机号、token、车控密码与坐标等敏感字段，但分享前仍请自行检查。

---

## 给其他车主的使用步骤

安装包可从 [GitHub Releases](https://github.com/lumenalis/keytour/releases/latest) 获取（`KeyTour-<版本>-debug.apk`，使用 Android 调试签名，适合体验试用；若你自行构建的 APK 签名不同，需先卸载旧版再安装），也可以按[自行构建](#自行构建)编译。

1. **登录自己的账号**
   打开「钥途」，输入本人手机号，选择密码或短信验证码登录；首次登录会拉取本人账号下的车辆列表。
2. **保存自己的车控密码（六位）**
   车辆页 →「捷途控车密码」→ 输入自己的 6 位数字车控密码。它只保存在本机（按账号 + VIN 加密），用于云端遥控与回执；开启蓝牙无感并不必须。
3. **导入本车蓝牙钥匙材料**
   车辆页 →「蓝牙数字钥匙」→ 右上角设置 →「导入本车钥匙材料（JSON）」，粘贴**你自己的**本车材料（见下一节）。导入后材料用 Android Keystore AES-GCM 加密保存在本机。
4. **填写本车蓝牙匹配信息**
   同一设置面板中可按需填写：
   - **车机蓝牙广播名 / 前缀**：车机 BLE 广播名的前 3 位或完整名称（每辆车可能不同；留空则使用材料里的 `bleName`）；
   - **车机蓝牙 MAC**（可选，`AA:BB:CC:DD:EE:FF`）：填写后低功耗待机可用硬件地址过滤与系统 autoConnect；
   - **纯电满电续航基准（km）**：仅用于车机未上报纯电续航时按 SOC 折算，按你的车型/电池版本填写（默认 206）。
5. **开启后台常驻与无感**
   数字钥匙页点「后台常驻」，打开「走近自动解锁」「远离自动上锁」；再点「系统电池与后台权限」，把本应用设为「无限制 / 允许后台活动」并允许自启动（MagicOS / MIUI / ColorOS 等均需此步，否则锁屏后会被系统冻结）。
6. **（可选）自建云控后端**
   仅当你自己部署了兼容后端时，才在设置中填写服务地址与 API 令牌；**留空即纯蓝牙模式**，不会发送任何请求到第三方服务器。
7. **（可选）开发者选项**
   如果你使用自己的高德 Web JS Key 查看行程轨迹地图，可通过环境变量 `CHERY_AMAP_WEB_KEY` / `CHERY_AMAP_WEB_SERVICE_HOST` 配置后构建（见 [docs/BUILD.md](docs/BUILD.md)）。车辆位置地图无需任何 Key。

---

## 蓝牙钥匙材料 JSON 格式

在「导入本车钥匙材料」弹窗中粘贴**你自己的**材料（只在本机解析与保存，不联网）。支持两种格式，任选其一：

**① 已派生材料**

```json
{
  "vin": "你的17位VIN",
  "vckKey": "64位十六进制",
  "df": "64位十六进制",
  "eDF": "64位十六进制",
  "vckinfo": "十六进制字符串",
  "keyId": "可选",
  "bleName": "可选：车机蓝牙广播名",
  "bleMac": "可选：AA:BB:CC:DD:EE:FF"
}
```

**② 离线钥匙原始字段（应用内本地派生）**

```json
{
  "vin": "你的17位VIN",
  "sk": "64位十六进制",
  "vck": "64位十六进制",
  "eDF": "64位十六进制",
  "cloudVckinfo": "十六进制字符串（也接受 vckinfoCloud 字段名）"
}
```

- VIN 必须 17 位且不含 `I/O/Q`；`vckKey/df/eDF/sk/vck` 必须 64 位十六进制；`bleMac` 必须 `AA:BB:CC:DD:EE:FF`。
- 省略 `vin` 时使用设置里的 VIN（进入数字钥匙页会自动填入当前选中车辆）。
- `bleName` / `bleMac` 可留空，之后在设置中手动填写。
- 派生逻辑见 [`VckProto.kt`](android/jetour-ble/src/main/java/io/github/cherycontrol/jetourble/VckProto.kt)，导入校验见 [`KeyMaterialImport.kt`](android/app/src/main/java/io/github/cherycontrol/KeyMaterialImport.kt)。

> 如何合法取得本车材料？本项目**不提供**任何提取工具或脚本。材料来源于你本人所拥有的车辆与官方 App 中属于你本人的授权数据；请自行通过合法途径获取，并自行承担使用风险。详见 [docs/KEY_MATERIAL.md](docs/KEY_MATERIAL.md)。

---

## 自行构建

环境：JDK 17、Android SDK Platform 35、Build-Tools 35.0.0、Gradle 8.14（仓库自带 wrapper）。

```bash
cd android
# 配置 SDK 路径（二选一：设置 ANDROID_HOME 或在 android/local.properties 写入 sdk.dir=...）
./gradlew :jetour-ble:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug
# 产物：android/app/build/outputs/apk/debug/app-debug.apk
```

- 包名：`com.keytour.carkey`；版本：`0.1.0`（versionCode `1000001`）。
- 正式签名：使用你自己的 keystore，不要把 `*.jks / *.p12 / signing.properties` 提交到仓库（`.gitignore` 已忽略）。
- 更多说明见 [docs/BUILD.md](docs/BUILD.md)。

---

## 仓库结构

```
android/
  app/                   Android 应用（UI、车控、地图、小组件、KeyActivity、材料导入…）
  jetour-ble/            蓝牙数字钥匙模块：Lion/vck 协议、GATT 客户端、无感状态机、低功耗策略、云控客户端
sdk/chery-vehicle-sdk/   车辆 SDK（账号登录、车辆列表、车况、NTSP/STSP 协议、回执票据）
docs/                    架构、构建、隐私、钥匙材料、开源发布清单
tools/privacy_scan.py    提交前隐私扫描脚本（无真实数据也可运行）
.github/                  Issue 模板、PR 模板、CI 构建工作流（.github/workflows/android.yml）
```

详细架构与数据流见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)。

---

## 隐私与数据流

- **账号与会话**：只保存在本机（Android Keystore 加密）；密码与验证码不落盘。
- **车控密码**：按账号 + VIN 加密保存在本机，输入框遮蔽显示；同步到自建后端的请求仅在使用者自行配置后才会发生。
- **钥匙材料**：AES-GCM 加密保存在本机；界面不显示密钥内容，日志不记录密钥。
- **车辆坐标**：仅用于本地地图显示；底图瓦片请求只含 `x/y/z`，不含坐标、VIN 或账号信息。
- **诊断日志**：默认隐藏手机号、token、密码、坐标等敏感字段；日志只在本机环形缓冲中，可一键清空。
- **应用关闭备份**：`allowBackup=false`，系统云备份与 adb backup 均不会带走凭据。
- 本应用**不内置任何统计 SDK、广告 SDK、崩溃上报或第三方登录**。

详见 [docs/PRIVACY.md](docs/PRIVACY.md)。

---

## 已知限制

- 仅适配捷途 STSP（platform 2）部分车型的协议路径；车况字段、遥控能力与兼容性因车型/年款/区域而异，以实车回执为准。其他品牌/平台已移除入口。
- 蓝牙钥匙材料必须由使用者自行提供；材料过期、更换手机或清除应用数据后需要重新导入。
- 首次靠近仍可能有数秒等待：待机状态下的系统 autoConnect 与周期扫描存在固有延迟，属省电与响应速度的折中（详见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) 的「待机与靠近延迟」一节）。
- 部分厂商系统（尤其 MagicOS / HarmonyOS）对后台蓝牙扫描/前台服务限制严格，需要手动设置电池无限制与自启动；重启手机后后台常驻不会自动恢复（需重新打开 App 或等待系统调度）。
- 小组件刷新与车况更新依赖账号会话有效性；云端接口变更可能导致部分字段暂不可用，应用保持「未知」而不是猜测。
- `VckProtoTest` 中的协议向量测试需要你自行提供 `vck_vectors.json`，仓库不含抓包向量；缺少时相关 6 个用例会自动跳过（其余测试照常执行）。
- 车辆控制属于高风险操作，仅在安全、非驾驶场景下测试与使用。

---

## 法律与合规说明

- 本项目为**非官方独立开源项目**，与奇瑞汽车、捷途品牌及其关联公司、官方 App **无任何关联、合作或授权**；文中提及的品牌/车型名称仅用于说明兼容对象，商标归权利人所有。
- 本项目仅用于**车主操作本人账号下的本人车辆**，属于学习、研究与个人互操作用途。**禁止**用于：他人车辆或账号、规避安全验证、商业运营、代客控车、批量控制、任何违反法律法规的用途。
- 协议实现来自公开渠道的协议分析与互操作研究；仓库不包含厂商二进制、官方 App 代码、官方素材或任何通过绕过技术保护措施获取的数据。如权利人认为内容不妥，请通过 Issue 或 Security 渠道联系，我们将在核实后配合处理。
- 使用者应遵守所在地区法律法规，包括但不限于《网络安全法》《数据安全法》《个人信息保护法》《汽车数据安全管理若干规定（试行）》等，不得将本工具用于危害车辆安全、公共安全或他人权益的行为。
- 软件按 MIT 许可「原样」提供，不附带任何明示或默示担保；因使用或误用造成的车辆损坏、安全事故、账号风险、数据丢失及其他损失，由使用者自行承担。

完整声明见 [DISCLAIMER.md](DISCLAIMER.md)。

---

## 参与贡献

欢迎提交 Issue / PR 改进兼容性、稳定性与文档。**提交前务必阅读 [CONTRIBUTING.md](CONTRIBUTING.md)**：禁止提交真实 VIN、手机号、token、钥匙材料、后端地址或含此类信息的日志/截图；建议先运行 `python tools/privacy_scan.py`。安全问题请按 [SECURITY.md](SECURITY.md) 私下报告，不要公开贴出细节。

---

## 参考的开源项目与致谢

本项目能存在，首先要感谢上游开源作者与所有第三方组件的作者。完整版权与许可文本见 [LICENSE](LICENSE) 与 [THIRD_PARTY_NOTICES.txt](THIRD_PARTY_NOTICES.txt)。

### 上游项目（主要参考）

| 项目 | 作者 | 许可 | 本项目的使用方式 |
|---|---|---|---|
| [q10283245/zhilian-car-control](https://github.com/q10283245/zhilian-car-control)（智联车控 · 云控/蓝牙钥匙版） | **q10283245** 及上游贡献者 | MIT | 本项目最直接的上游：沿用了其 Android 车控框架、`sdk/chery-vehicle-sdk` 车辆 SDK 与部分 UI/图标素材；在其基础上重写了蓝牙数字钥匙模块（`jetour-ble`）、无感与低功耗策略、续航口径、桌面小组件、车辆地图与通用化配置，并移除了原作者个人功能与第三方后端依赖。 |

> 特别感谢 **q10283245** 将智联车控以 MIT 协议开源，让车控协议互操作研究与独立客户端开发有了可参考的起点。如果你也认可上游的工作，欢迎去给 [原仓库](https://github.com/q10283245/zhilian-car-control) 点一个 Star。

### 其他开源项目与第三方组件

| 项目 / 组件 | 作者 / 维护方 | 许可 | 用途 |
|---|---|---|---|
| [Kotlin](https://kotlinlang.org/) | JetBrains 及贡献者 | Apache-2.0 | 应用与蓝牙模块开发语言 |
| [AndroidX / Jetpack](https://developer.android.com/jetpack)（含 `androidx.webkit`） | The Android Open Source Project / Google | Apache-2.0 | Android 平台兼容与 WebView 支持 |
| [Font Awesome Free](https://fontawesome.com/) | Fonticons, Inc. 及贡献者 | 图标 CC BY 4.0 / 字体 SIL OFL 1.1 / 代码 MIT | 界面图标（许可文本见 `assets/FONT_AWESOME_LICENSE.txt`） |
| [Material Design Icons](https://fonts.google.com/icons) | Google | Apache-2.0 | 界面图标（许可文本见 `assets/MATERIAL_ICONS_LICENSE.txt`） |
| [JUnit 4](https://junit.org/junit4/) | JUnit 团队 / Eclipse Foundation | EPL-1.0 | 单元测试（仅测试依赖） |
| [org.json](https://github.com/stleary/JSON-java) | JSON.org / 贡献者 | JSON License | 本地单元测试中的 JSON 解析（仅测试依赖） |
| [Gradle](https://gradle.org/) / Android Gradle Plugin | Gradle, Inc. / Google | Apache-2.0 | 构建工具 |
| 高德地图（底图瓦片） | 高德地图 / AutoNavi | 高德服务条款 | 车辆位置页面底图（不使用高德 SDK，仅按公开瓦片协议加载） |

### 本项目自身的声明

- 本项目以 **MIT** 许可证开源，详见 [LICENSE](LICENSE)；第三方组件、地图服务条款与商标声明见 [THIRD_PARTY_NOTICES.txt](THIRD_PARTY_NOTICES.txt)。
- **自用声明**：本项目是作者个人自用工具的开源版本，非商业产品、非官方客户端、不提供任何服务等级承诺；软件按「原样」（AS IS）提供，**不附带任何明示或默示担保，作者与贡献者不对使用或误用造成的任何后果承担责任**（详见 [DISCLAIMER.md](DISCLAIMER.md)）。
- 商标「捷途」「奇瑞」及车型名称归其权利人所有，本项目仅在说明兼容对象时作指示性使用，与厂商无任何关联或授权关系。
