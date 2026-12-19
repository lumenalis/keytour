## 改了什么

<!-- 简要说明本 PR 的目的与改动范围 -->

## 关联 Issue

<!-- 例如 Closes #12；没有可留空 -->

## 自测情况

- [ ] 已在本地执行 `python tools/privacy_scan.py` 且通过
- [ ] 已在本地执行 `cd android && ./gradlew :jetour-ble:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug` 且通过
- [ ] 涉及蓝牙/车控逻辑的改动已在实车验证，或已注明未验证及原因
- [ ] 新增/修改的界面或协议行为已在说明中写明

## 隐私与合规检查（必须勾选）

- [ ] 本 PR 不包含任何真实 VIN、手机号、token、车控密码、车机蓝牙 MAC/广播名、钥匙材料、抓包向量、后端地址或未脱敏日志/截图
- [ ] 新增依赖或素材的许可证与来源已写入 `THIRD_PARTY_NOTICES.txt`（如适用）
- [ ] 改动未引入绕过安全验证、批量控车、他人车辆控制等违规能力

## 说明（可选）

<!-- 破坏性变更、需要维护者注意的点、后续待办等 -->
