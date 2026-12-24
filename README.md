# Samsung-weather

三星 Galaxy Watch 4 Classic（LTE）天气组件（Weather 1.1.30.47）魔改项目：把天气组件从「依赖手机蓝牙转发数据」改造为「手表自行联网查询天气」，数据源使用和风天气（QWeather），保持原厂桌面卡片与详情页外观，实现脱离手机独立可用。

## 目标基线

| 项目 | 取值 |
| --- | --- |
| 机型 | 三星 Galaxy Watch 4 Classic（4c）LTE 版 |
| 系统 | Wear OS 6 / One UI 8 Watch（官方版本线，已确认） |
| 目标组件 | 三星天气组件 1.1.30.47 |
| 数据源 | 和风天气 QWeather |

## 当前改造版本

- 最新产物：`build/Weather-1.1.30.60-mod.18.apk`（29,026,050 B，SHA-256 `18ca56ef51d2c023da3f05ed71bef86db4a235b53b297c4ffe95f6a2b75b0845`，versionCode `113060018`，v3 签名）。
- 详情页能力：日月升落/月相、生活指数（UV/湿度/风/露点/气压/能见度）、空气（AQI/PM2.5/PM10，CN 策略仅展示 AQI+PM2.5）、气象预警卡片、**AI 洞察卡片**（28 型离线确定性中文模板：预警/雨雪雷/紫外线/空气/温差/大风/兜底分支）；数据经手表独立联网获取，不依赖手机蓝牙。
- 设置页能力：官方原生设置页；mod.18 修复真机「点设置瞬间退回添加界面」根因（`privacy_policy_agreement=0` 时官方 `Nav.AddLocation` 重定向：`navToAddLocation()` 改 no-op），保留 mod.17 的 IsKidsMode/空值/渲染多层兜底；底部 `MOD_INFO` 区 3 条说明项经运行时反射填充真正显示——刷新方式（每 30 分钟 · 手动）、版本（`1.1.30.60-mod.18`）、说明（独立联网版：不依赖手机与蓝牙）。
- 真机部署与验收清单：`docs/deploy.md`、`docs/verify.md` §15；变更明细见 `docs/CHANGELOG.md`。

## 快速开始

完整流程、阶段 0–8、环境分工、逆向/重编译规范、虚拟机测试规范、视觉识别验收规范与断点恢复 SOP 一律以 [DEVELOPMENT.md](./DEVELOPMENT.md) 为准。

- 环境与工具链版本：`docs/env.md`
- 云主机使用规范（磁盘 / 缓存 / 安装 / 文档主副本）：`docs/cloud-host.md`
- 原始 APK 来源与哈希：`docs/artifact.md`
- 逆向分析记录：`docs/reverse-notes.md`
- 改造设计：`docs/design.md`
- 部署步骤：`docs/deploy.md`
- 视觉识别验收记录：`docs/verify.md`
- 虚拟机与快照清单：`docs/vm.md`
- 阶段变更日志：`docs/CHANGELOG.md`

## 目录结构

见 `DEVELOPMENT.md` §10。

## 说明

本项目仅供自用与研究，原始 APK 与改造包不公开分发（见 `DEVELOPMENT.md` §12）。
