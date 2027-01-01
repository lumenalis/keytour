# 架构与数据流

本文说明「钥途」的模块划分、蓝牙数字钥匙协议实现、无感与低功耗策略，以及「首次靠近仍有等待」的原因与可优化方向。

> 所有协议字段、阈值与常量均可在仓库源码中检索到；文中不包含任何真实车辆的 VIN、MAC、蓝牙名、钥匙材料或抓包数据。

---

## 1. 模块总览

```
┌────────────────────────────────────────────────────────────────┐
│ android/app  (com.keytour.carkey)                              │
│   UI：MainActivity / KeyActivity / ChargeActivity / 桌面小组件 │
│       车辆地图 / 诊断日志 / 主题与布局                         │
└───────────┬────────────────────────────┬───────────────────────┘
            │                            │
┌───────────▼─────────────┐  ┌─────────────▼──────────────┐
│ sdk/chery-vehicle-sdk   │  │ android/jetour-ble         │
│   账号登录（密码/短信） │  │   蓝牙数字钥匙（vck 协议） │
│   车辆列表与车况快照    │  │   VckProto / GATT 客户端   │
│   NTSP/STSP 云端车控    │  │   KeyManager 状态机        │
│   回执票据              │  │   AutoGate / PowerPolicy   │
└─────────────────────────┘  └────────────────────────────┘
            │                            │
官方 HTTPS 接口（云端车控）
                                BLE GATT（本地近场）
```

| 模块 | 职责 | 关键文件 |
|---|---|---|
| `android/app` | 界面与业务编排；不直接实现蓝牙协议 | `MainActivity.kt`、`KeyActivity.kt`、`VehicleGateway.kt`、`VehiclePresentation.kt`、`WidgetEngine.kt`、`VehicleMapActivity.kt` |
| `android/jetour-ble` | 蓝牙钥匙完整链路：配置/材料存储、协议、GATT、无感、低功耗、前台服务 | `KeyManager.kt`、`JetourBleClient.kt`、`VckProto.kt`、`AutoGate.kt`、`CloudLockFallback.kt`、`PowerPolicy.kt`、`BlePrefs.kt`、`JetourKeyService.kt`、`OfficialCloud.kt` |
| `sdk/chery-vehicle-sdk` | 账号登录、车辆列表、车况、云端车控与回执 | 上游 MIT 项目的 SDK 模块 |

---

## 2. 数据流

### 2.1 账号与车况（云端，用户本人账号）

1. 使用者在首页登录**本人**捷途账号（密码或短信验证码）。
2. 会话凭据保存在本机（Android Keystore 加密，`allowedBackup=false`）。
3. 车辆列表与车况快照由 SDK 向厂商云端请求；应用只展示，不做猜测——未上报字段显示「—」。
4. 云端车控（开锁/空调/寻车等）在用户确认后由 SDK 发送，并以回执票据确认结果。

### 2.2 蓝牙数字钥匙（本地 BLE + 可选的云端领钥匙）

1. 使用者在数字钥匙页点「① 一键领取本车钥匙」：`JetourSTSPClient.pullOfflineVk(vin)` 用本人登录会话、按与其他云端请求相同的签名信封请求官方 `/app-btkey/v1/kdc/getPullOfflineVk`（先校验 VIN 属于当前账号），返回 `sk / vck / eDF / vckinfo / key_id`；`KeyMaterialImport` 在本地派生 `vckKey / df / eDF / vckinfo`，再由 `SecurePrefs` 以 Android Keystore AES-256-GCM 加密存入 `jetour_ble_secure`。日志与界面均不回显密钥。也支持手动导入 JSON（已派生 / 离线原始字段 / 云端响应原样）。
2. 使用者点「② 扫描车机蓝牙」：`BleDiscovery` 扫描附近有名称的 BLE 广播约 8 秒，按「广播本车数字钥匙服务 UUID → RSSI 强弱」排序供选择；点选后把蓝牙名/MAC 写入 `jetour_ble_cfg`。扫描不连接设备、不读写数据。
3. `KeyManager` 启动后由 `JetourBleClient` 按配置的蓝牙名/MAC 扫描车机广播，连接 GATT 并完成协议握手。
4. 握手成功进入 `READY`，按官方 PEPS 节奏发位置包并采样 RSSI，驱动无感解锁/上锁。
5. 手动解锁/上锁优先走 BLE；BLE 未就绪/失败时回退到**官方云端**（`OfficialCloud` 扩展点，由 `KeyTourApp` 注册，经 `VehicleProviders.service().submit(Action.UNLOCK/LOCK) + receipt(true)` 下发并等回执，复用登录会话、车型代码与六位控车密码），无需任何自建服务器。

### 2.3 官方云端兜底（不依赖自建后端）

- 0.6.15 起移除自建 `jetour-car` 后端依赖：不再有「服务地址 / API 令牌」配置，也不再向任何自建后端请求 `/vk`、`/u`、`/l`、`/pcode`；`usesCleartextTraffic` 已移除。
- BLE 未就绪或失败、页面「云端解锁 / 云端上锁」、蓝牙断开后补上锁，统一走 `OfficialCloud.handler` → 官方 SDK STSP 云端控车并等待最终回执（与首页云控同一套登录会话与六位控车密码）。
- 「云端车况」同样直接读取官方 `state(vin)` 快照。

### 2.4 充电停充（官方云端直下慢充时间窗）

1. 使用者在车辆页进入「充电停充」（`ChargeActivity`，由首页传入当前车辆 VIN）：应用通过已登录账号的 `JetourVehicleService.state(vin)` 读取当前 SOC 与充电状态（官方云端）。
2. `ChargePlanner.plan(socNow, target, settings, nowMinute)` 在本地计算：`rate = 功率(kW) / 容量(kWh) × 100 / 60`（%/分钟），`minutes = ceil((目标 − 当前SOC + 预留%) / rate)`，并把时间窗限制在当天剩余时间内（`limit = 1439 − 当前分钟`，超出则截断到 23:59 并提示，避免 `HHMM` 时刻跨零点回绕）；当前 SOC 已不低于目标时拒绝下发。
3. 用户确认后 `JetourVehicleService.submitChargeSchedule(vin, startMinute, durationMinutes)` 直接经官方云端 STSP 调用 `JetourSTSPClient.submitFeature(vin, "charge_schedule", {enabled:1, repeat:0, start_minute, duration_minutes}, modelCode, pcode)` 并等待最终回执；与云端遥控共用同一套登录会话、车型代码与六位控车密码（`pcode`），不经过任何自建服务器。
4. 回执超时或网络中断时保留待确认票据，页面提供「查询原回执 / 仅清除本机记录」，避免重复下发；参数（电池容量/慢充功率/预留电量）只保存在本机 `charge_plan` SharedPreferences。

---

## 3. 蓝牙数字钥匙协议（Lion / vck 通道）

实现位于 `VckProto.kt`（纯 JVM 字节运算，便于单测）与 `JetourBleClient.kt`（GATT 收发）。

### 3.1 会话建立

连接并订阅通知后，按顺序完成：

| 步骤 | 方向 | 说明 |
|---|---|---|
| `H` | 写 | `4802fefd`，发起握手 |
| `Y` | 写 | `5903590000` |
| `I` | 写 | `4903490000`，车机返回 iFrame（含 `tRnd / seid / vin / sn`） |
| `A` | 写 | 用钥匙材料 `vckKey / df / eDF / vckinfo` 与 `tRnd` 现算（AES 系列运算） |
| `S` | 写 | 现造 sFrame（含 `rand8 / rand32`） |
| `S_Ack` | 收 | 车机返回确认帧，解析出 `f1 / f2 / f3 / f4 / f6` |
| 派生 | 本地 | 由 `tRnd / rand8 / rand32 / f6` 派生 `SSC`（会话计数基数）与 `SK`（会话密钥） |

> 材料中的密钥永远不离开本机；握手帧全部在内存中现算，不落盘、不写日志。

### 3.2 控制命令（C 帧）

- 结构：`4310` + 加密的 C_Ack（状态 `100`）等；命令字：
  - 解锁 `cmd1=1, cmd2=1, receiptCmd=0x01`
  - 上锁 `cmd1=2, cmd2=2, receiptCmd=0x02`
- 车机以 `0x63` 回执确认：`63 08 <cmd> <status>`，`status=0x01` 成功、`0x02` 异常。
- 无回执时切换下一 `g` 值重试（≤3 次）；发命令前暂停 RSSI 采样，命令后约 200ms 恢复。
- 厂商 GATT 服务基址为自定义 `0010-0080-0080-00805f9b34fb` 系列（见 `JetourBleClient.kt`）。

### 3.3 PEPS 位置包（O 帧）

- 帧格式：`4f 02 0c <zone>`，约每 1 秒发送一次。
- 会话刚建立的前 3 次固定报 `zone=3`（PSPE 解锁+启动区），之后按 RSSI 均值分档：

| 条件（dBm 均值） | zone | 含义 |
|---|---|---|
| ≥ -54 | 2 | PS 启动区 |
| -65 < avg < -54 | 3 | PSPE 解锁+启动区 |
| -78 ≤ avg ≤ -65 | 1 | PE 解锁区 |
| < -78 | 4 | 远区 |

### 3.4 驾驶窗口（Drive Mode）

- **任何解锁成功**（手动 / 无感 / 云控兜底）→ 打开驾驶窗口：O 位置包固定报 `zone=2`（`4f020c02`），车机允许直接启动车辆。
- **上锁成功 / 连接断开 / 重连** → 关闭驾驶窗口，恢复按 RSSI 分档，锁车状态不暴露启动区。

---

## 4. 无感解锁 / 上锁（AutoGate）

RSSI 采样：连接就绪后每 100ms 读一次 RSSI，维护 20 点窗口取**截尾均值**（去掉极端值）。`AutoGate.next(...)` 为纯函数：

- 均值 ≥ `nearRssi`（默认 **-68 dBm**）连续 **2** 次（默认 `CONFIRM_SAMPLES=2`）且当前非解锁态 → 触发自动解锁；
- 均值 ≤ `farRssi`（默认 **-84 dBm**）连续 **2** 次且当前为解锁态 → 触发自动上锁；
- 两次自动动作之间有冷却时间 `autoCooldownSec`（默认 10 秒），防止抖动反复触发；
- 自动解锁失败分类（0.6.25，`CommandFailure` / `AutoUnlockGuard`）：车辆启动后的 PEPS 非远程模式（BLE 回执 `0x79` / 云端「PEPS非远程模式」）立即暂停自动解锁，不再 2.5 秒快速重试也不走云端兜底；其它失败 2.5 秒快速重试最多连续 3 次后暂停；暂停后在 RSSI 跌破 `nearRssi - 6`（带滞回）或重新连接/解锁成功后恢复。车端明确拒绝（非远程、上锁时车门未关 `0x04/0x0f`）时跳过官方云端兜底；
- 自动上锁失败保持解锁状态并稍后重试（`AutoRecovery` 最多 3 级：retry → reset-armed → give-up）；重连后保护（`ReconnectLockGuard`）：READY 后 8 秒内且未见过稳定近场时不自动上锁，避免重连初期弱 RSSI 误判远离；
- 蓝牙意外断开时若处于「解锁 / 待补锁」态且开启了「远离自动上锁」（`CloudLockFallback`）：先等 10 秒；期间重连成功（`READY`）立即作废本轮补锁；扫描/连接/发现/握手期间不发云端锁车（每 5 秒再看，最多 12 次），状态下落到 DISCONNECTED/ERROR/WAITING 才发；同一次离开只开一轮补锁（`cloudLockRound` / `cloudLockBlocked`），失败 20 秒后再试 1 次，云端明确拒绝（非远程/车门未关）或达到次数后不再自动重试，重新连上或解锁成功后才恢复。判定以断开瞬间状态为准，不受重连 `launch()` 复位 `autoLockState` 影响。

阈值、冷却、开关均可在数字钥匙页「钥匙与高级设置」中按实车调整。

---

## 5. 后台保活与低功耗（PowerPolicy）

### 5.1 前台服务与唤醒锁

- `JetourKeyService` 为 `connectedDevice` 类型前台服务，通知栏常驻，锁屏后保持进程优先级。
- CPU 唤醒锁只在**连接就绪期间**持有；断开或远距待机时释放。
- 系统层面仍需使用者将应用设为「电池无限制 / 允许后台活动」并允许自启动（MagicOS / MIUI / ColorOS 等）。

### 5.2 断线重连

`KeyManager.scheduleReconnect()` 永不放弃：

| 阶段 | 行为 |
|---|---|
| 前 3 次（`FAST_RETRIES=3`） | 快速扫描重连，间隔 `2.5s × 次数` |
| 之后 | 进入**低功耗待机**：1.5 秒后启动 |

### 5.3 低功耗待机（`JetourBleClient.lowPowerWait()`）

1. 对已知车机 MAC 调用 `connectGatt(autoConnect=true)`：由系统/蓝牙芯片在车机广播出现时自动建连，App 不耗 CPU；
2. 同时做**过滤后的周期窗口扫描**兜底（`SCAN_MODE_LOW_POWER`，仅匹配车机 MAC / 广播名前缀）：
   - 每次扫描持续 `WINDOW_SCAN_MS = 2.5s`；
   - 亮屏时固定间隔 `WINDOW_GAP_SCREEN_ON_MS = 3s`；灭屏时按运动传感器档位自适应（`PowerPolicy.MotionLevel`）：
     - 走动中（最近 `MOVING_HOLD_MS = 10s` 内有迈步/显著运动）→ `MOVING_GAP_MS = 2.5s`；
     - 默认 → `WINDOW_GAP_SCREEN_OFF_MS = 12s`；
     - 无运动 ≥ `STILL_HOLD_MS = 45s` → `STILL_GAP_MS = 25s`；
   - 从非运动档进入运动档时立即触发一轮扫描（延迟 250ms，冷却 `MOTION_COOLDOWN_MS = 3s`）；
   - 运动传感器由 `MotionMonitor` 提供：优先 `TYPE_STEP_DETECTOR` + `TYPE_SIGNIFICANT_MOTION`（需 `ACTIVITY_RECOGNITION`，Android 10+），无权限/无计步器时回退 5 Hz 加速度计线性加速度阈值检测；均不可用则维持默认 12s；只用于窗口分档，不保存步数、不读取位置、不上传；
   - 窗口扫描发现车辆后放弃挂起的 autoConnect GATT，改用直接连接，同时停止运动监听；
3. 蓝牙被关闭期间每 5 秒轻量检查，重新打开后重新挂 autoConnect 并继续窗口扫描；
4. 连接成功后自动恢复官方 PEPS 节奏（100ms RSSI / 1s 位置包）。

### 5.4 远距待机

- 车已上锁（`autoLockState != "unlocked"`）且 RSSI 均值持续 ≤ `FAR_SLEEP_RSSI = -82 dBm` 达到 `FAR_SLEEP_HOLD_MS = 90s` → 主动断开 GATT，释放连接与唤醒锁，转入低功耗待机；下次靠近由 autoConnect / 窗口扫描重新建连。
- 目的：避免手机在家、车在楼下时全天维持 100ms 采样。

---

## 6. 待机与靠近延迟（「首次到车前罚站」）

这是省电与响应速度的固有折中，也是目前体验上最明显的短板。0.6.3 已针对以下各段做了缓解（每样本快均值判定、握手阶段预热采样、握手单步重试与看门狗、断链/重连状态复位、建链窗口短暂唤醒锁）；把延迟拆开看，第一次靠近（已进入远距待机后）通常由以下几段组成：

| 阶段 | 典型耗时 | 说明 |
|---|---|---|
| ① 发现车机广播 | 0 ~ 12s+ | 灭屏低功耗窗口扫描间隔默认 12s（走动 2.5s / 静止 25s）、每窗口 2.5s；autoConnect 由系统调度，若车机广播与扫描窗口错开，最坏接近「间隔 + 窗口」。**这是主要变量。** |
| ② GATT 建连 + 服务发现 | 1 ~ 3s | `connectGatt` → 发现服务/订阅通知；高连接优先级，8 秒未连上/服务发现 6 秒未完成则放弃并重连 |
| ③ 协议握手 | 0.5 ~ 2s | H→Y→I→A→S→S_Ack 多轮 GATT 读写，单步 900–1200ms 超时并自动重发 1 次，去掉步骤间固定 sleep |
| ④ RSSI 均值收敛 + 2 次确认 | 约 1 ~ 2s | 握手阶段即预热采样，就绪后立即发首个 O 位置包；走近用约 0.8 秒截尾快均值 + 连续 2 个样本确认（远离仍用 20 点慢均值 + 12 样本防误锁） |
| ⑤ 解锁命令往返 | 0.5 ~ 1.5s | C 帧 + C_Ack + `0x63` 回执，必要时换 `g` 重试 |

**合计**：快则 2~4 秒；慢则仍受系统后台调度（扫描窗口、autoConnect 调度、息屏唤醒锁）影响，可能到 10 秒以上。第一次靠近（从远距待机唤醒）总是比「已连接状态下再次靠近」慢，因为 ①~④ 都要重新走一遍。

### 6.1 不改代码就能改善的项（建议先试）

1. **缩短灭屏扫描间隔**：`PowerPolicy.WINDOW_GAP_SCREEN_OFF_MS` 15s → 8s（耗电略增，发现更快）；或把 `WINDOW_SCAN_MS` 2.5s → 3.5s。
2. **合适的走近阈值**：默认 `nearRssi = -74 dBm`（0.6.3 已由 -68 放宽）。若仍想更早触发，可尝试 -70 / -68（可能在人从车旁路过时解锁，需结合冷却时间自行权衡）。
3. **延迟远距休眠**：`FAR_SLEEP_HOLD_MS` 90s → 180s，适合「刚到车边又走开、马上回来」的场景；代价是离车后更久才释放连接。
4. **系统保活必须到位**：电池无限制、自启动、关闭「智能省电/后台清理」，否则系统会冻结前台服务，窗口扫描与 autoConnect 都不会按时执行。
5. **填写车机 MAC**：有 MAC 时才能挂 `autoConnect` 与精确过滤，比按广播名前缀扫描更稳、更快。

### 6.2 代码层可做的优化方向（需实车验证后合入）

以下为 0.4.0 时期的分析，其中握手提速、均值预热、分档休眠/低功耗扫描调整、状态复位已在 0.6.3 实现；其余方向保留作后续参考。所有方向均不改变协议本身：

| 优先级 | 方向 | 做法 | 风险 |
|---|---|---|---|
| 高 | 亮屏即触发窗口扫描 | 在 `JetourKeyService` 注册 `ACTION_SCREEN_ON` / `ACTION_USER_PRESENT`，亮屏时立刻启动一轮窗口扫描（相当于把 15s 间隔变成「亮屏即扫」），用户「掏手机看时间/解锁手机」的动作就能提前建连 | 低；仅增加亮屏时刻的一次 2.5s 扫描 |
| 高 | 握手提速 | 建连后立即 `requestConnectionPriority(CONNECTION_PRIORITY_HIGH)`；评估 GATT 写能否流水线化（取决于车机是否要求逐条等待通知，必须在实车抓 GATT 时序验证） | 中；协议时序敏感 |
| 中 | 均值预热 | 连接刚建立时，用最近 `k` 个样本（如 5 点）先做一次初判，满足连续 2 次确认才动作，同时不跳过防抖；随样本增多切回 20 点窗口 | 中；需防误触发，建议保留 2 次确认与冷却 |
| 中 | 分档休眠 | 区分「车内/车旁已锁车」与「远距」：车旁短时未动不断开 GATT，只降采样频率（100ms → 500ms），远距才进入 autoConnect 待机 | 中；状态机复杂度上升 |
| 低 | 分场景扫描参数 | 白天 / 夜间、充电中 / 未充电使用不同窗口间隔 | 低但收益有限 |

> 0.6.3 已合入握手提速、每样本快均值走近判定、握手阶段预热采样、握手单步重试与看门狗、重连退避与扫描间隔缩短等改动；相关常量集中在 `PowerPolicy.kt` / `AutoGate.kt` / `JetourBleClient.kt`，欢迎带实测数据提交 PR。

---

## 7. 车况与续航口径

- 界面只展示真实可解释的口径：**油量续航**、**纯电续航**（混动车型）；未上报时按 `SOC × 满电续航基准` 折算，基准可在设置中按车型修改（默认 206 km，仅作折算，不代表任何具体车辆参数）。
- 「综合续航」在部分车型上实际是油量续航，应用不混用概念。
- 车辆健康、胎压、门窗、位置等数据都来自账号下的车况快照，未上报字段显示「—」，不做猜测。

## 8. 地图

- 车辆位置有两条渲染路径，由当前生效的高德 Key（`AmapKey.current(context)`：用户自填优先，其次构建期注入的 `amap_android_key`）是否为空决定：
  - **高德原生 3D 矢量地图**（有 Key 时）：`com.amap.api:3dmap:10.0.600`，`VehicleMapActivity.initializeNativeMap()` 先调 `AmapKey.consentMapSdk()`（运行时 `MapsInitializer.setApiKey` + 隐私同意），再创建 `MapView`/`AMap`，首次进入按隐私流程调用 `MapsInitializer.updatePrivacyShow/updatePrivacyAgree`（同意记录键 `amap_sdk_v1`）；`showNative()` 用 `Marker` + `animateCamera` 显示与移动车标，惰性失败时 `disposeNativeMap()` 并自动回退栅格路径；超时/Key 失效时提供「去填写 Key」(`MapKeyUi.show`) 与「恢复免 Key 地图」(`AmapKey.clear`)。
  - **免 Key 高清栅格底图**（无 Key 或原生初始化失败）：`assets/map/index.html`，512px 高清无注记底图（`style=8&scl=2`）叠加透明注记层（`style=8&scl=1&ltype=4`），默认缩放 16。
- 两条路径统一由 `GeoCoord.toGcj02()` 在本机完成坐标转换：STSP 上报为 WGS84、部分来源为 BD09，均转 GCJ-02；`GCJ02`/`UNKNOWN` 保持不变。
- 栅格底图瓦片请求只含 `x/y/z`，不带坐标、VIN 或账号信息；原生 SDK 仅按高德 SDK 自身协议加载底图。
- **App 内自填 Key（0.6.19，0.6.23 合并为单面板）**：`AmapKey` 把 Key 存在本机 SharedPreferences（`amap_key/android`），不内置、不上传、不写日志；入口「我的 → 地图与位置」（`MapKeyUi.show`）用同一个面板管理 ① 高德地图 Key（状态卡、包名/SHA-1 复制、3 步申请说明、保存并启用、验证、清除本机 Key）与 ② 首页地址解析开关（未填 Key 时置灰并提示），面板展示包名与本机签名 SHA-1（`AmapKey.signingSha1`，API<28 回退 `GET_SIGNATURES`）供高德开放平台绑定，支持保存后立即 `MapsInitializer.setApiKey` + `ServiceSettings.setApiKey` 生效、示例坐标「验证 Key」、清空回退。构建期注入（`CHERY_AMAP_ANDROID_KEY` / `maps.properties` 的 `amapAndroidKey`，见 `docs/BUILD.md`）仍保留作备选；仓库不内置任何 Key。行程轨迹所需的 Web JS Key 同理。
- **首页位置条与地址解析（0.6.19）**：首页车图下方（原「更新于」一行）改为位置条，文案由 `HomeLocationStore.displayText()` 决定——有地址显示地址，只有经纬度显示「已定位 · lat, lng」（GCJ-02），无缓存显示「点击查看车辆位置」，右侧显示相对时间，点击进入 `VehicleMapActivity`。`MainActivity.requestHomeLocation()` 在车况位置缓存超过 10 分钟时经 `VehicleExecution.execute` 调 `gateway.mapLocation(vin)`（失败 5 分钟内不重试）；地址来自 `HomeLocationStore.reverseGeocode()`（高德搜索 SDK `com.amap.api:search:9.7.1`，来源 `app/libs/amap-search-9.7.1-nocore.jar`，见 `app/libs/README-amap-search.md`），**仅当用户填写了 Key 并在设置/Key 面板开启「首页地址解析」同意开关（`map_privacy/geocode_v1`）时调用**，每坐标一次、失败 10 分钟冷却，结果写回 `home_location` 缓存（`address` / `addressAt` / `fetchedAt`）；Key 无效错误（1001/1002/1008/1009）抛 `GeocodeKeyException` 供 UI 提示。不申请手机定位权限，未开启时地址解析不联网。

## 9. 桌面小组件

- `WidgetCommandService` 接收按钮点击，控制类操作（开锁/空调/发动机等）需二次点击确认，防桌面误触。
- 小组件刷新依赖账号会话；不同车型/平台只展示有状态证据的按钮（`WidgetCustomization`）。
- 未自定义时使用「状态总览卡」布局（W1）：`widget_dynamic.xml`（4×2 / 4×3）与 `widget_dynamic_small.xml`（2×2）；背景改用 XML 渐变 `widget_background.xml`（`setImageViewResource`，不再生成 0.7–0.9 MB 位图，避免逼近 RemoteViews 1 MB 传输上限），`WidgetArtwork.chargeBar()` 绘制静态电量进度条位图（`RemoteViews` 不能运行动画），`WidgetArtwork.vehicleBitmap()` / `vehicleBitmapFromAssets()` 按 118×68dp 降采样车辆素材并内存缓存。`WidgetCustomization.defaults()` 随卡片规格给出默认按钮（完整/宽卡 4 个，小卡 2 个）。已自定义的小组件继续走原布局与样式。
- W1 主区规则（0.6.19）：`WidgetDesign.dense(style,count,showHero,w1)` —— W1 只在按钮数 > 6 时收起「电量 + 车图」，不再套用旧版 `WidgetDesign.plan().showHero` 的高度阈值（此前 4 键 4×3 在高度 < 约 227dp 时会整块隐藏主区）；自定义组件仍沿用旧阈值。`WidgetDesign.w1Hero(...)` 决定主区可见性（0.6.22 起 0 个按钮的纯展示卡也保留主区）。W1 主区车图与首页同源：开启 360° 车模且没有自定义照片时取 `assets/car360/<Car360.color>/<DEFAULT_INDEX+1>.webp`，否则 `studio_t2`（捷途）/`studio_suv`；自定义 PNG 贴纸码优先；2×2 不放车图，仅保留「充电中」标记与电量进度条。
- W1 判定（0.6.22）：配置页保存时总会写入非空 `designCode`，因此 `customized` 改为「设计码非空且不属于默认外观」——`WidgetDesign.isDefaultAppearance()` 认定等于 `WidgetDesign.defaults()` 或仅被 `validate()` 自动收紧（`compact`、字号 ≤ 10、间距 ≤ 2、圆角 ≤ 24）的默认外观仍为 W1；同时要求 `backgroundOpacity == 100` 且非 2×2。用户改动主题、车况项、贴纸位置、背景色等则仍走自定义分支。
- 状态卡 / 经典样式（0.6.23）：`WidgetDesign.mode`（默认 `status`，`classic` 为旧行为，仅非默认时写入 JSON，旧数据缺字段按 `status` 解析）。`status` 下 `VehicleWidgetProvider` 始终显示 `widget_hero` 主区（电量 + 续航 + 进度条 + 车图），外观只换皮：背景非默认色/圆角时用 `WidgetArtwork.bounded()`（长边 ≤ 200px），文字用 `design.legible()`，非默认背景时 `tinted()` 着色刷新/齿轮图标；车况项作为 `widget_climate` 附加行显示在续航下方（仅 4×3）；贴纸位置/大小只在 `classic` 生效，状态卡车图来源取 `r.sticker`（`auto` 跟随首页车模或 `studio_t2`/`studio_suv`，`car`/`suv`/`custom`，自定义 PNG 经 `WidgetStickerImage.widgetBitmap()` 降采样缓存）。按钮上限 `WidgetDesign.statusCapacity()`（4×3=6、4×2/2×2=4），配置页在加满时可一键切到经典样式；`statusFits()` 用于保存前校验与提示。整卡与标题点击通过 `PendingIntent` 打开 `MainActivity`（`studioTab=home`，`onNewIntent` 复用已开实例），头部 `widget_edit` 齿轮才进入 `WidgetConfigureActivity`。
- `previewLayout/initialLayout` 为对应 W1 静态预览（`vehicle_widget*.xml`）。

## 9.1 首页充电动态与轮询

- 仅默认首页现有电量位置：`studioHome()` 顶部电量槽与 `legacyDashboard()/hero()` 电量进度条在 `chargeStatus == "1"` 时改用 `ChargeBarView`（`ValueAnimator` 流动高光 + 末端呼吸光点），电量数值与「电量 · 充电中」标签高亮，状态行显示「⚡ 充电中」或「已插枪」；自定义画布卡片（`HomeCanvas`）不改。
- `MainActivity.scheduleChargeRefresh()` / `chargeRefresh`：前台、默认首页、无弹窗、非编辑布局且车况充电中时，每 15 秒经 `VehicleExecution.execute` 静默调用 `gateway.state(vin)` 并 `acceptSnapshot` + `render()`；不置 `busy`、不显示 loading；离开首页/切后台/弹窗/编辑或 `chargeStatus != 1` 即停止。

## 9.2 首页一屏布局（0.6.19）

- `studioHome()` 车况卡（默认 8 格 + 进度条）、一键场景与三个主操作大圆保持不变；车图区 `StudioCarView` 改为 `LinearLayout.LayoutParams(-1, 0, 1f)` + `minimumHeight = 150dp` 占满剩余高度并居中（`RefreshScrollView` 的 `isFillViewport` 使内容不满一屏时按视口高度测量，小屏则回落到最小 150dp 可滚动），不再用 `screenHeightDp - 590` 经验值。
- 内置车图 `studio_t2.webp` / `studio_suv.webp` / `studio_suv_light.webp` 去掉透明留白（内容框外留 8px）并转 WebP。
- 胎压标签定位（0.6.21）：`StudioCarLayout` 提供纯几何计算——`imageRect()` 求车图 `FIT_CENTER` 后的实际显示矩形（宽高比：默认图取 drawable 固有尺寸，360 车模取 `Car360View.FRAME_WIDTH/FRAME_HEIGHT` = 960×411，自定义照片取 bitmap 尺寸），`badgeTopLeft()` 以“标签中心在车图显示矩形内的比例”定位并夹在矩形内侧留 8dp。默认锚点为四角：前左→右上、前右→右下、后左→左上、后右→左下（`DEFAULT_ANCHORS`）。拖动校准保存到 `studio_wheel_anchors_v2`（旧键作废）。
- 快捷坞：`HomeDock.defaults()` 改为 3 项不重复入口（`page:tailgate` 尾门 / `page:sunroof` 天窗 / `page:controls` 全部控制）；`HomeDock.normalize()` 把仍是旧默认 6 项（或旧默认逗号串）的已保存数据迁移为新默认，手动改过的保留；磁贴一行 3 格（> 6 个时 4 列紧凑）；删去常驻「自定义下方按钮」行，改为长按磁贴/坞区进入 `openHomeDockEditor()`（非长按动作的磁贴长按进入编辑，危险动作保留长按执行）；底部提示仅在蓝牙会话就绪时显示。
- 更新横幅压成单行（版本 + 大小 + 更新药丸）；充电高亮色统一为 `ui.ready`（深色 `#34D399` / 浅色 `#17A866`）。

## 10. 线程与安全边界

- 蓝牙读写全部在 `jetour-ble-worker` 单线程串行执行；PEPS/RSSI 在 `jetour-ble-tick` 定时线程；UI 通过 `Handler(Looper.getMainLooper())` 回调。
- 协议密钥仅在内存中参与运算；日志只记录状态与 RSSI 等诊断信息。
- 所有对外请求仅发往官方捷途云端，均为 HTTPS；应用不再包含自建后端配置，也不允许明文流量（`usesCleartextTraffic` 已移除）。
