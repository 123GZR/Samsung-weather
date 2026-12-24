# mod.18 验收线日志

- 日期：2026-12-25
- 结论：**运行期 PASS**（复现 → 修复后验证闭环）；真机待用户复测项见下。

## 1. 验收对照

| 验收项 | 结果 | 证据 |
|---|---|---|
| mod.17 可复现重定向（privacy=0） | PASS | `mod17-logcat.txt`：`Nav$AddLocation` 后 `SettingsPrefFragment ON_PAUSE/ON_DESTROY` + `AddLocationViewModel`；`mod17-06-settings-tap.png` |
| mod.18 `navToAddLocation` 为 no-op | PASS | `docs/logs/mod18-dexdump-nav.txt`：仅 `0000: return-void`；selfcheck 283 PASS |
| `Nav$AddLocation` 仍发出但不再跳转 | PASS | `mod18-settings-entry-logcat.txt`：00:29:21.429 Nav$AddLocation，随后仅 ON_CREATE/ON_START/ON_RESUME，无 DESTROY/AddLocation |
| 设置连续进出 ≥3 次均停留 | PASS | `mod18-04/05/06-settings-enter*.png`，三次均显示设置首屏 |
| MOD_INFO 3 条文案可见 | PASS | `mod18-11-ui.xml` 精确文本 + `mod18-12-rotary-up.png` 完整同屏 |
| 表圈滚动/聚焦 | PASS（模拟注入） | `virtio_input_rotary /dev/input/event13`，`mod18-12/13-rotary-*.png` 可双向滚动 |
| 「单位」子页 + 返回 | PASS | `mod18-15-units-page.png`、`mod18-16-settings-after-units-back.png` |
| 返回详情 | PASS | `mod18-17-detail-after-settings-back.png` |
| 版本可辨识 | PASS | 设备 `dumpsys` versionCode=113060018；versionName=1.1.30.60；APK badging 同 |
| 保留 mod.17 补丁 | PASS | selfcheck 283/0（覆盖 mod.17 全部断言） |
| AI 洞察卡片回归 | PASS（测试环境联网刷新后） | DB 洞察行 type=28/天气提醒；`mod18-32-insight-card.png`；`mod18-refresh-logcat.txt` |
| 详情其余卡片回归 | PASS | 空气质量、风/日出日落、紫外线/湿度/风、更新时间/按钮截图；无 FATAL |
| 崩溃/ANR（应用逻辑） | PASS | `mod18-logcat.txt` / `mod18-settings-entry-logcat.txt` 无 FATAL Exception |

## 2. 门禁

- selfcheck：283 PASS / 0 FAIL
- check-index-schema：14/28 + 9 + 13 PASS
- check-keys：0 missing / 0 extra
- test-icon-map：59/59 PASS
- APK：`build/Weather-1.1.30.60-mod.18.apk`，29,026,050 B，SHA-256 `18ca56ef51d2c023da3f05ed71bef86db4a235b53b297c4ffe95f6a2b75b0845`，v3 签名 Verify OK

## 3. 遗留风险与真机待复测

1. 真机不同点：真机可能无城市数据时点设置会停在「添加」空态页而不是天气页；mod.18 已切断唯一官方重定向，预期均停留设置页。需用户真机覆盖安装 mod.18 后确认「设置页停留 + 版本显示 mod.18」。
2. 真机三星账号/家庭/儿童态链路（mod.17 修复）仍未被真机复测；本版仅保证不再因 privacyPolicyAgreement=0 重定向。
3. 真机表圈物理旋转与 30 分钟后台刷新功耗未测（模拟器仅注入 REL_WHEEL）。
4. 模拟器联网验证需测试环境额外挂载私有 CA + 写入城市 prefs，属于测试夹具，不进入 APK；真机正常网络与真实 QWeather 配置下无需此步骤。
5. OBS-MOD17-01：ModSettingsSupport 反射渲染在极端 ROM 差异下个别条目可能空白但不再崩溃；本次模拟器三条均正常。
