# Samsung-weather

三星 Galaxy Watch 4 Classic（LTE）天气组件（Weather 1.1.30.47）魔改项目：把天气组件从「依赖手机蓝牙转发数据」改造为「手表自行联网查询天气」，数据源使用和风天气（QWeather），保持原厂桌面卡片与详情页外观，实现脱离手机独立可用。

## 目标基线

| 项目 | 取值 |
| --- | --- |
| 机型 | 三星 Galaxy Watch 4 Classic（4c）LTE 版 |
| 系统 | Wear OS 6 / One UI 8 Watch（官方版本线，已确认） |
| 目标组件 | 三星天气组件 1.1.30.47 |
| 数据源 | 和风天气 QWeather |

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
