# 蓝牙钥匙材料说明

> ⚠️ 钥匙材料等同于车钥匙。本文只说明**格式与安全使用方式**，**不提供**任何提取工具、脚本或抓包数据。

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

也可以只提供**离线原始字段**，由应用在本地派生（见第 3 节）：`sk`、`vck`、`eDF`、`cloudVckinfo`（或字段名 `vckinfoCloud`）。

> 本仓库**不包含**上述任何字段的真实取值；测试用例只使用合成数据（如 `LTESTV0N000000001` 与重复字节）。

## 2. 如何合法取得本车材料

本项目**不提供**任何自动提取、抓取官方 App 数据、绕过登录/滑块/设备校验的工具或脚本。合法途径只有：

1. **你本人所拥有的车辆 + 你本人账号的官方 App / 官方渠道**中，属于你本人的授权数据；
2. 你自行研究并实现了合法的互操作方案（本仓库只提供客户端侧的协议与导入能力）；
3. 自行部署的兼容后端为你下发的材料。

请遵守你所在地区的法律法规与官方用户协议，自行承担使用风险。**不要**向他人索要、购买或分享车钥匙材料；也不要用本应用操作非本人账号/车辆。

## 3. 导入格式

在「蓝牙数字钥匙」页 → 右上角设置 → **导入本车钥匙材料（JSON）**，粘贴以下任一种格式（只在本机解析，不联网）：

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

### 3.3 校验规则（`KeyMaterialImport.kt`）

- 自动判断格式：JSON 顶层含 `vckKey` / `df` / `vckinfo` 之一按「已派生材料」处理，否则按「离线原始字段」走 `VckProto.deriveKeyMaterial(sk, vck, eDF, cloudVckinfo, vin)` 本地派生；
- `vckKey / df / eDF / sk / vck` 必须 64 位十六进制；`vckinfo` 必须为十六进制且长度 ≥ 16；
- `bleMac` 必须符合 `AA:BB:CC:DD:EE:FF`；`bleName` 会转为大写保存；
- 省略 `vin` 时使用设置里的 VIN（从车辆页进入会自动填入当前选中的车辆）；
- 错误提示只说明「哪个字段不合法」，**不会回显密钥内容**；
- 解析成功后写入 Android Keystore AES-256-GCM 加密的 `SecurePrefs`，界面仅显示 `VIN 尾号 · 蓝牙名 · MAC`。

### 3.4 车机蓝牙匹配信息

每辆车的 BLE 广播名/MAC 可能不同。导入材料后，在「钥匙与高级设置」中可按需填写：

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
| [`KeyMaterialImportTest.kt`](../android/app/src/test/java/io/github/cherycontrol/KeyMaterialImportTest.kt) | 使用合成数据的单元测试 |
