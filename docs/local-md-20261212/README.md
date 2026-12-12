# 本地规范快照 2026-12-12

> 用途：记录本地 Windows（WIN-8IPP01P2BR2）`D:\Samsung-weather` 下开发规范文档在 2026-12-12 的同步结果，作为「云主机为主副本」的取证，不覆盖仓库任何主文档。

## 1. 来源与结论

| 项 | 值 |
| --- | --- |
| 来源设备 | WIN-8IPP01P2BR2（Windows） |
| 来源目录 | `D:\Samsung-weather` |
| 抓取时间 | 2026-12-12（UTC+8） |
| 文件数 | 5 个 Markdown |
| 校验结果 | 与 `docs/local-md-20261208/` 同名文件逐字节一致（SHA-256 全部相同） |

结论：本地规范自 2026-12-08 归档后未再变更；本次同步无需新增内容，仅留档核对结果。本地 `DEVELOPMENT.md`（13,002 B）为旧版，主文档以仓库根目录 `DEVELOPMENT.md` 为准。

## 2. 文件清单与 SHA-256

| 文件 | 字节 | SHA-256 |
| --- | --- | --- |
| `DEVELOPMENT.md` | 13,002 | `39a592024086feaa7c5bf0ce8c22e631f94301f90f332ccf8ab401636ad7d905` |
| `AI-COLLABORATION.md` | 6,663 | `79c93135ce7ac8bb6f9281e8b5544bf3349fd79c9627c8d158bc0e70cb4518b7` |
| `CONTEXT-MANAGEMENT.md` | 7,799 | `5427dc07a59f4024ccd73789e1fc5cceb4d78ca212c9ad4c6e4461b943a2216c` |
| `TESTING.md` | 6,714 | `98815991aef18d3aae643d9b7f80be0020af12717ee1b681e95b13c9668b55e8` |
| `docs/vm.md` | 9,134 | `1230f6509fe3e9fa9452a983e752254cea40915963d17bf082ea5fa71bc06694` |

## 3. 与主文档的关系

- 本目录只做历史留档，**不作为任何规范的现行依据**。
- 现行规范：`DEVELOPMENT.md`（根目录）、`docs/cloud-host.md`、`docs/env.md`、`docs/toolchain.md`、`docs/vm.md`。
- 本地 `AI-COLLABORATION.md`、`CONTEXT-MANAGEMENT.md`、`TESTING.md` 的内容已并入 `DEVELOPMENT.md` §14「多 agent 协作规范」与「上下文治理（强制）」，不单独维护。
