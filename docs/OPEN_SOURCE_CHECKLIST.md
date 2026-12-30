# 开源发布清单（Open Source Checklist）

本清单记录「钥途」从私有自用版整理为公开仓库时执行的每一步，供维护者复查，也可供其他想开源类似项目的人参考。

> 实际发布：<https://github.com/lumenalis/keytour> · Release v0.1.0：<https://github.com/lumenalis/keytour/releases/tag/v0.1.0>（APK `KeyTour-0.1.0-debug.apk`，3,730,066 B，MD5 `159a4542912449ff4d4b5131bc17df29`，SHA-256 `afc85b7d…fde43584`）。
>
> 更新发布（2026-12-20）：Release v0.2.0：<https://github.com/lumenalis/keytour/releases/tag/v0.2.0>（新增应用内「一键领取本车钥匙」与「扫描车机蓝牙」；APK `KeyTour-0.2.0-debug.apk`，3,742,850 B，MD5 `1cc65a2a4a845f13272ecae9413b4ecd`，SHA-256 `cf1da509…0747f9fce`）。
>
> 更新发布（2026-12-20）：Release v0.3.0：<https://github.com/lumenalis/keytour/releases/tag/v0.3.0>（默认车图改为第一版自用版捷途山海 T2 车型示意图；点按首页车图或「设置 → 车辆图片」可自定义本机车辆图片并一键恢复默认，修复 jetour 无法进入车辆图片页；APK `KeyTour-0.3.0-debug.apk`，4,381,491 B，MD5 `b297a342465f30cb7be664f1724605e5`，SHA-256 `fcda8316…12986de6`）。
>
> 更新发布（2026-12-20）：Release v0.4.0：<https://github.com/lumenalis/keytour/releases/tag/v0.4.0>（充电停充改为直接经官方云端下发慢充预约时间窗 `charge_schedule`，无需自建服务器；新增 `ChargePlanner` 与电池容量/慢充功率/预留电量参数、待确认回执处理；APK `KeyTour-0.4.0-debug.apk`，4,392,383 B，MD5 `7511973e11a193c11a4ce521ada6bfd6`，SHA-256 `8c9229ca…2744e83b`）。
>
> 更新发布（2026-12-22）：Release v0.6.3：<https://github.com/lumenalis/keytour/releases/tag/v0.6.3>（通用版合并 0.5.0–0.6.3：运动传感器自适应扫描、首页按钮全量自选、一键组合全量开放、方向盘加热、App 内更新、靠近解锁提速与状态复位；APK `KeyTour-0.6.3-debug.apk`，4,488,039 B，MD5 `b6d478bb4b37bbf8e89b140c794a5bf4`，SHA-256 `f8ca5725…60478f5`）。
>
> 更新发布（2026-12-22）：Release v0.6.4：<https://github.com/lumenalis/keytour/releases/tag/v0.6.4>（发行包由 debug 切换为 release 构建：`android:debuggable=false`、关闭 JDWP/`run-as`；签名证书与 0.6.3 相同，可直接覆盖安装并保留数据；功能与 0.6.3 一致；APK `KeyTour-0.6.4-release.apk`，3,705,936 B，MD5 `2e1d59e64167056c696701a75f71fd23`，SHA-256 `0c33342c…94e6cbfc18`；0.6.3 的 debug 发行包已撤回）。
>
> 更名记录（2026-12-19）：项目最初暂定名「山行钥匙 / Shanxing Key」（仓库 `shanxing-key`，包名 `com.shanxing.carkey`）；因名称含义不够直观，正式定名为 **「钥途 / KeyTour」**，仓库同步更名为 `keytour`（旧链接由 GitHub 自动跳转），包名改为 `com.keytour.carkey`、Application 类 `KeyTourApp`、布局标识 `com.keytour.carkey.home-layout`；原暂定名仅存在于早期 git 提交历史中，从未作为正式版本对外发布过 APK。

## A. 代码与素材去个人信息

- [x] **车辆身份**：删除按 VIN 特判的逻辑（`JetourDisplayName` 中不再有固定 VIN）、删除所有真实 VIN；
- [x] **钥匙材料 / 抓包**：删除 `vck_vectors.json` 及测试中的固定 VIN；`VckProtoTest` 的向量用例缺少文件时自动跳过；
- [x] **车图素材**：v0.1.0 清理时删除了作者实车照片 `studio_t2.png`；v0.3.0 起按作者要求换回**第一版自用版的捷途山海 T2 车型示意图**（透明底黑车，作为默认车图），并开放使用者自定义本机车辆图片；0.6.19 起该图裁掉透明留白并转存为 `res/drawable-nodpi/studio_t2.webp`（1,074×518，约 69 KB），`studio_suv.webp` / `studio_suv_light.webp` 同理；该示意图仅作兼容车型展示，不含 VIN、车牌或任何个人车辆信息，商标与车型形象归权利人所有（见 `THIRD_PARTY_NOTICES.txt` 第 5 节）；
- [x] **本机配置**：删除 `android/local.properties`、`gradle.properties` 中的本机 JDK 与代理配置、`android/.gradle`、`android/.kotlin`、所有 `build/` 目录；
- [x] **示例地址与文案**：内网地址示例改为 `http://你的后端地址:8899`；删除「自研 / 山海车控」等个人版本字样；
- [x] **上游作者个人信息**：删除赞助页、收款人姓名、抖音主页、QQ 群、作者实测库页面与相关单测（`AuthorSupport` / `AuthorSponsorActivity` / `SupporterBoardActivity` / `SupporterFeed` / `SponsorImageProvider` / `VehicleReportsActivity`）；
- [x] **第三方后端依赖**：删除应用内在线更新（上游作者的部署域名）与工程模式密码在线计算（上游接入的第三方计算服务，会把 VIN 发给第三方），并将 `AppUpdateProtocol.digest` 提取为本地工具 `Hashing.sha256Hex`；
- [x] **标识符**：布局格式标识由上游域名前缀改为 `com.keytour.carkey.home-layout`；包名改为 `com.keytour.carkey`；应用名「钥途」；原创矢量图标；
- [x] **权限精简**：移除 QQ 群跳转 `queries`；`REQUEST_INSTALL_PACKAGES` 在 0.6.2 自建应用内更新时重新引入，仅用于把校验通过的更新包交给系统安装器（需使用者授权，不会静默安装）；
- [x] **360° 车模序列帧（0.6.10，已由维护者确认接受）**：`assets/car360/<color>/001..036.webp`（5 色 × 36 帧，960×419，约 9.1 MB）由捷途官网「2026 款旅行者」360° 展示页的公开序列帧裁切、缩放、重压而来，画面含车身造型、格栅字母与「旅行者」牌照字样；该素材不属 MIT 许可范围，与下方「删除一切官方素材」相冲突。**2026-12-24 维护者确认随公开版发布并自行承担版权风险**（RISK-ACCEPTED，若后期收到权利主张则移除 360 序列帧、回退为静态自绘车图，并同步清理公开站的对应 APK）。须继续保留 `THIRD_PARTY_NOTICES.txt` 第 5 节声明与下载页脚注；
- [x] **品牌声明**：仅在兼容说明与必要文案中保留「捷途」；删除一切官方素材与「官方合作」暗示（360° 车模序列帧为上述唯一例外，见上一条待确认项）。

## B. 通用化改造

- [x] 所有账号、车辆、车控密码、钥匙材料由使用者在运行期自行登录/导入；
- [x] 钥匙材料支持「已派生材料」「离线原始字段本地派生」「官方云端 `getPullOfflineVk` 响应原样」三种导入格式，校验错误不回声密钥；
- [x] 新增应用内「一键领取本车钥匙」：用使用者本人登录会话直连官方云端同名接口，仅允许当前账号名下车辆，本地派生并 Keystore 加密保存，不显示/不记录密钥、不经过第三方；
- [x] 新增「扫描车机蓝牙」：扫描附近有名称的 BLE 广播约 8 秒，疑似本车（广播本车数字钥匙服务 UUID）优先并按 RSSI 排序，点选后自动填入蓝牙名/MAC；不连接、不读写数据；
- [x] 车机蓝牙名/前缀、MAC、近/远阈值、冷却时间、纯电满电续航基准均可在「钥匙与高级设置」中配置；
- [x] 自建后端地址与令牌留空即纯蓝牙模式；
- [x] 移除其他品牌车辆服务入口文案，固定捷途车控；
- [x] 移除在线更新，改为提示前往项目仓库获取新版本。

## C. 法律与合规文件

- [x] `LICENSE`：MIT，保留上游版权行与本项目版权行；
- [x] `THIRD_PARTY_NOTICES.txt`（并拷贝到 APK assets）：上游项目（作者 q10283245）、Kotlin/AndroidX/Jetpack/Font Awesome/Material 图标/JUnit/org.json/Gradle/AGP、高德瓦片条款、商标声明、自用声明；
- [x] `DISCLAIMER.md` + README 顶部醒目声明：非官方、无关联、**个人自用工具按现状提供、作者与贡献者不承担任何后果**、合法使用边界、禁止用途、风险自担；
- [x] `SECURITY.md`：漏洞与敏感信息私下报告渠道、支持范围；
- [x] `CONTRIBUTING.md`：禁止提交真实敏感数据、DCO/许可约定、代码风格；
- [x] `CHANGELOG.md`、`README.md`（含「它不包含什么」与使用步骤）、`docs/ARCHITECTURE.md`、`docs/BUILD.md`、`docs/PRIVACY.md`、`docs/KEY_MATERIAL.md`、本清单；
- [x] 明确不提供任何提取工具/绕过工具，不内置任何默认后端或共享密钥。

## D. 隐私与安全检查

- [x] `.gitignore` 忽略 `local.properties`、`*.jks / *.p12 / *.keystore`、`signing.properties`、`vck_vectors.json`、`build/`、`.apk` 等；
- [x] `tools/privacy_scan.py` 自动扫描（VIN、手机号、GitHub token、内网/Tailscale 地址、长十六进制串、抓包文件、签名文件等）；
- [x] 人工 grep：真实 VIN 片段与底盘号、`192.168`、`ts.net`、`100.`、上游在线更新/计算服务的域名、`douyin`、`q10283245` 的个人主页/群号、`gho_` / `github_pat_`；
- [x] 检查 APK 内容（`unzip -l` / 解包后扫描 assets、resources、dex 字符串），确认不含真实 VIN、手机号、token、材料、后端地址；
- [x] 单元测试全部通过（`app` 229 项 + `jetour-ble` 18 项，6 项向量用例按设计跳过）；
- [x] 使用全新 git 历史（`git init -b main`），不携带自用版任何旧提交。

## E. GitHub 发布

```bash
# 1. 在已清理的目录初始化全新仓库
git init -b main
git add -A
git status                      # 确认无 local.properties / build / apk / vck_vectors.json
python tools/privacy_scan.py    # 必须返回 0
git commit -m "chore: initial public release of KeyTour 0.1.0"

# 2. 创建公开仓库并推送（也可用 GitHub 网页或 API）
#    仓库名建议 keytour，description 与 topics 见下
git remote add origin https://github.com/<owner>/keytour.git
git push -u origin main
```

- [x] 仓库可见性：Public；默认分支：`main`；
- [x] About：中文简介 + topics（`jetour`、`android`、`ble`、`digital-key`、`car-control`、`kotlin`、`open-source`）；
- [x] 创建 Release：tag `v0.1.0`，标题「钥途 v0.1.0（KeyTour 0.1.0）」，说明与 `CHANGELOG.md` 对应并含致谢与自用免责；
- [x] 上传构建产物：`KeyTour-0.1.0-debug.apk`（包名 `com.keytour.carkey`、应用名「钥途」，3,730,066 B；附 `SHA256SUMS.txt`）；
- [x] 推送后实测：仓库页面 HTTP 200、API 返回 `private=false`、Release 资产可下载、下载后校验 SHA-256 一致；
- [x] GitHub Actions（`.github/workflows/android.yml`）：已推送，push / PR 自动执行隐私扫描 + 单测 + Debug 构建并上传 APK；首次运行已通过（run 50507448091，全部步骤 success；首版因 `android-actions/setup-android@v3` 的 `sdkmanager tools` 失效而失败，已改为 runner 预装 sdkmanager 安装 platform 35 / build-tools 35 并在 CI 内切换官方 Gradle 下载源）；
- [x] Issue 模板（bug / feature）与 PR 模板启用，模板中提醒「勿贴敏感信息」。

## F. 后续路线（Roadmap）

- [x] **首次靠近延迟优化**（0.6.3 落地）：每来一个 RSSI 样本实时判定（走近约 0.8 秒截尾快均值 + 连续 2 个样本确认，远离 20 点慢均值 + 连续 12 个样本）、握手阶段预热采样、就绪后立即发送首个 O 位置包、握手单步超时重发与建链看门狗、重连退避与扫描间隔缩短、建链窗口短暂唤醒锁、自动上锁失败/断链重连状态复位（见 `docs/ARCHITECTURE.md` 第 6 节）；
- [ ] 更多捷途车型/年款的兼容性反馈与适配（欢迎附脱敏后的日志与车型年款）；
- [ ] 界面与文案打磨、无障碍支持；
- [ ] 签名 Release 构建与可复现构建说明；
- [ ] 持续运行 `privacy_scan.py`，每次发布前复查 `git log --stat` 与 APK 内容。

## G. 紧急处理：发现敏感信息已公开

1. 立即私下评估影响范围（是否含可用 token / 钥匙材料 / 后端凭据）；
2. 对已泄露凭据：**先作废/轮换**（官方 App 改密码/使旧钥匙失效、撤销 GitHub token、更换自建后端令牌）；
3. 再重写 git 历史（`git filter-repo`）并 force-push，同时删除对应 Release 资产；
4. 若涉及个人隐私或他人权益，按平台规则与法律法规要求通知受影响方并留存处理记录。
