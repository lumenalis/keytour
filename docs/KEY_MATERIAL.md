# 蓝牙钥匙材料说明

> ⚠️ 钥匙材料等同于车钥匙。本文只说明**格式与安全使用方式**，**不提供**任何提取工具、脚本或抓包数据。
>
> **普通用户看这里：** 打开「钥途」→ 登录本人捷途账号 → 车辆页「蓝牙数字钥匙」→「① 一键领取本车钥匙」即可，无需手工准备 JSON；再点「② 扫描车机蓝牙」选择本车车机即可完成配置。

## 1. 它是什么

捷途部分车型的 BLE 数字钥匙使用 Lion / vck 通道。车辆与手机建立加密会话前，手机需要持有属于**本车**的一组密钥材料：

| 字段 | 含义 | 格式要求 |
|---|---|---|
| `vin` | 车辆识别代号 | 17 位，不含 `I / O / Q` |
| `vckKey` | 派生的车辆钥匙密钥 | 64 位十六进制（32 字节） |
| `df` | 派生参数 | 64 位十六进制 |
| `eDF` | 加密后的派生参数 | 64 位十六进制 |
| `vckinfo` | 车辆钥匙信息 | 十六进制字符串，≥ 16 位 |
| `keyId` | 可选，材料标识 | 任意字符串 |
| `bleName` | 可选，车机 BLE 广播名（或其前缀） | 字符串 |
| `bleMac` | 可选，车机 BLE 硬件地址 | `AA:BB:CC:DD:EE:FF` |

也可以只提供**离线原始字段**，由应用在本地派生（见第 3 节）：`sk`、`vck`、`eDF`、`cloudVckinfo`（或字段名 `vckinfoCloud`）；官方云端 `getPullOfflineVk` 响应的 `sk / vck / eDF / vckinfo / key_id` 也可直接导入。

> 本仓库**不包含**上述任何字段的真实取值；测试用例只使用合成数据（如 `LTESTV0N000000001` 与重复字节）。

## 2. 如何合法取得本车材料

本项目**不提供**任何抓取官方 App 本地数据、绕过登录/滑块/设备校验的工具或脚本。合法途径只有：

1. **应用内「一键领取」（推荐）**：用你本人登录后的会话访问官方云端同名接口 `/app-btkey/v1/kdc/getPullOfflineVk`，只领取**当前账号名下车辆**的材料，并在本机派生与加密保存；不经过任何第三方中转。该接口与官方 App 同源、并非公开开放接口，可能因官方调整而失效，是否使用请自行评估并遵守官方用户协议；
2. **你本人所拥有的车辆 + 你本人账号的官方 App / 官方渠道**中，属于你本人的授权数据（导出/整理成第 3 节格式手动导入）；
3. 自行研究并实现合法的互操作方案，或自行部署的兼容后端为你下发的材料。

请遵守你所在地区的法律法规与官方用户协议，自行承担使用风险。**不要**向他人索要、购买或分享车钥匙材料；也不要用本应用操作非本人账号/车辆。

## 3. 导入格式

在「蓝牙数字钥匙」页 → 右上角设置 → **导入本车钥匙材料（JSON）**，粘贴以下任一种格式（只在本机解析，不联网；一般用户直接用「一键领取」即可，无需本节）：

### 3.1 已派生材料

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

### 3.2 离线原始字段（应用内本地派生）

```json
{
  "vin": "你的17位VIN",
  "sk": "64位十六进制",
  "vck": "64位十六进制",
  "eDF": "64位十六进制",
  "cloudVckinfo": "十六进制字符串（也接受 vckinfoCloud 字段名）"
}
```

### 3.3 官方云端 `getPullOfflineVk` 响应原样

```json
{
  "key_id": "可选",
  "sk": "64位十六进制",
  "vck": "64位十六进制",
  "eDF": "64位十六进制",
  "vckinfo": "十六进制字符串（云端 vckinfo）",
  "vin": "你的17位VIN（可省略，使用设置里的 VIN）"
}
```

同时含 `sk` 与 `vck` 时会按「离线原始字段」走本地派生（即使字段名是 `vckinfo` 而不是 `cloudVckinfo`），`key_id` 会作为 `keyId` 保存。

### 3.4 校验规则（`KeyMaterialImport.kt`）

- 自动判断格式：JSON 顶层含 `vckKey` / `df`，或含 `vckinfo` 但不同时含 `sk`+`vck` 时按「已派生材料」处理；否则按「离线原始字段」走 `VckProto.deriveKeyMaterial(sk, vck, eDF, cloudVckinfo, vin)` 本地派生；
- `vckKey / df / eDF / sk / vck` 必须 64 位十六进制；`vckinfo` 必须为十六进制且长度 ≥ 16；
- `bleMac` 必须符合 `AA:BB:CC:DD:EE:FF`；`bleName` 会转为大写保存；
- 省略 `vin` 时使用设置里的 VIN（从车辆页进入会自动填入当前选中的车辆）；
- 错误提示只说明「哪个字段不合法」，**不会回显密钥内容**；
- 解析成功后写入 Android Keystore AES-256-GCM 加密的 `SecurePrefs`，界面仅显示 `VIN 尾号 · 蓝牙名 · MAC`。

### 3.5 车机蓝牙匹配信息

每辆车的 BLE 广播名/MAC 可能不同。推荐在数字钥匙页点「② 扫描车机蓝牙」：App 扫描约 8 秒列出附近有名称的 BLE 设备（带「疑似本车」标记的优先，即广播了本车数字钥匙服务 UUID 的设备；其余按 RSSI 由强到弱），点选后自动写入蓝牙名与 MAC。也可以手动填写：

- **车机蓝牙名 / 前缀**：扫描时匹配广播名的设备；留空则取材料里的 `bleName` 前 3 位；
- **车机蓝牙 MAC**：填写后低功耗待机可用硬件地址过滤与系统 `autoConnect`，连接更快更稳。

两者都为空时不会启动连接（避免误连其他设备）。

## 4. 安全使用建议

- **只保存在本机**：材料通过 Android Keystore 加密存储，不随系统备份（`allowBackup=false`）。
- **不要截图、不要贴日志、不要发给任何人**，包括 Issue / PR / 群聊 / 所谓「代激活」。
- **换手机或清除应用数据**后需要重新导入。
- **材料泄露或车辆转卖**：请尽快通过官方渠道/授权服务使旧钥匙失效或重新生成；本应用没有远程吊销能力。
- **他人车辆**：严禁导入非本人账号/车辆的钥匙材料。
- 若怀疑仓库或发布物误含真实材料，请按 [SECURITY.md](../SECURITY.md) 私下报告。

## 5. 相关源码

| 文件 | 作用 |
|---|---|
| [`KeyMaterialImport.kt`](../android/app/src/main/java/io/github/cherycontrol/KeyMaterialImport.kt) | 导入校验与离线派生 |
| [`VckProto.kt`](../android/jetour-ble/src/main/java/io/github/cherycontrol/jetourble/VckProto.kt) | `deriveKeyMaterial` 与握手帧运算 |
| [`BlePrefs.kt`](../android/jetour-ble/src/main/java/io/github/cherycontrol/jetourble/BlePrefs.kt) | 加密存储与配置项 |
| [`KeyManager.kt`](../android/jetour-ble/src/main/java/io/github/cherycontrol/jetourble/KeyManager.kt) | 材料下发/清除、连接与无感状态机 |
| [`BleDiscovery.kt`](../android/jetour-ble/src/main/java/io/github/cherycontrol/jetourble/BleDiscovery.kt) | 附近 BLE 设备扫描（供选择车机蓝牙） |
| [`JetourSTSP.kt`](../sdk/chery-vehicle-sdk/android/src/main/kotlin/io/github/cheryvehiclesdk/JetourSTSP.kt) | `pullOfflineVk` 云端领取本车离线钥匙 |
| [`KeyMaterialImportTest.kt`](../android/app/src/test/java/io/github/cherycontrol/KeyMaterialImportTest.kt) | 使用合成数据的单元测试 |
