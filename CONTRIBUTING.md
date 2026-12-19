# 贡献指南 / CONTRIBUTING

欢迎参与改进！提交前请花两分钟阅读以下规则。

## 基本要求

1. **只在本人合法持有的车辆和账号上测试**，不要提供云控账号/密码/车控密码给他人代测。
2. **绝对不要提交任何敏感信息**：真实 VIN、手机号、车控密码、token、蓝牙 MAC、钥匙材料、后端地址、内网 IP、抓包文件、含上述内容的日志或截图。提交前请运行：

   ```bash
   python tools/privacy_scan.py
   ```

3. 代码与文档使用简体中文或英文均可；新增/修改文案请保持中性、准确，不夸大兼容性。
4. 不要提交构建产物（`build/`、`*.apk`）、IDE 配置、签名文件、`local.properties`、`vck_vectors.json`。
5. 不要新增统计/广告/崩溃上报类第三方 SDK；不要加入任何「提取官方 App 数据 / 绕过验证」的自动化代码。

## 开发流程

```bash
# 1. 准备环境：JDK 17 + Android SDK 35，android/local.properties 写入 sdk.dir
# 2. 运行单测与构建
cd android
./gradlew :jetour-ble:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug
# 3. 提交前隐私扫描
python tools/privacy_scan.py
```

- 新增协议/状态逻辑时，请尽量把纯逻辑放进无 Android 依赖的对象（如 `jetour-ble`、`VehiclePresentation`、`WidgetEngine`、`KeyMaterialImport`），并补充 JUnit 测试（只使用合成数据，不使用真实抓包）。
- 涉及车辆控制的行为变更，请说明实车验证范围（车型、年款、平台）与结果；未实测的要在 PR 中明确标注。
- 涉及界面文案的修改，请更新 `CHANGELOG.md` 的 Unreleased 或下一版本小节。

## Commit / PR

- 提交信息建议采用 `feat(scope): …` / `fix(scope): …` / `docs: …` / `chore: …` 形式；
- PR 描述请包含：改了什么、为什么、如何验证、是否存在风险或破坏性变更；
- 不要在 PR 标题/正文中粘贴未经脱敏的日志或车辆信息。

## 报告问题

- 功能缺陷/兼容性问题：使用 Issue 模板，附上**脱敏后**的版本、机型、Android 版本、现象；日志请先自行删除 VIN/手机号/密钥/坐标。
- 安全问题：不要公开 Issue，按 [SECURITY.md](SECURITY.md) 私密报告。

## 许可

提交贡献即视为你同意你的贡献以 MIT 许可证（与 [LICENSE](LICENSE) 一致）发布。
