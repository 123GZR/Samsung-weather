# 数据源接入记录（QWeather / 和风天气）

> 依据 DEVELOPMENT.md §3（数据源规范）、§12（安全合规）。本文件只记录接口、字段、错误码与降级策略，**不出现 Key / Host 明文**（一律写「见 local.properties / Secrets QWEATHER_KEY / QWEATHER_HOST」）。
> 维护线：文档线。更新时间：2026-12-04。

## 1. 凭据与配置（不写值）

| 项 | 说明 |
| --- | --- |
| 本地文件 | `/home/user/samsung-weather/local.properties`（chmod 600，已被 `.gitignore` 忽略） |
| 键名 | `qweather.api.key`、`qweather.api.host` |
| 代码读取顺序 | BuildConfig（来自 `local.properties`）→ 环境变量 `QWEATHER_KEY` / `QWEATHER_HOST`；两者都缺失时进入降级分支，不崩溃 |
| CI 注入 | GitHub Actions Secrets：`QWEATHER_KEY`、`QWEATHER_HOST`（均已注入，2026-12-04） |
| 保密等级 | API Host 与 Key 同等级保密，禁止写入任何入库文件 / 文档 / 脚本 / 日志 |

## 2. 联调状态（已通过，2026-12-04）

- 用专属 API Host 实测三接口均 `HTTP 200` / `code 200`：`/v7/weather/now`、`/v7/weather/24h`、`/v7/weather/7d`（`location=101280800` 佛山）。
- 原始返回样例：`work/qweather-samples/{now,24h,7d}.json`（`work/` 已 gitignore）；字段映射以样例为准，无需重复请求。
- 旧公共域名 `api.qweather.com` / `devapi.qweather.com` 实测 403 `invalid-host`（2026 年起逐步停用）；实现中**不得**保留这些旧域名的硬编码回退。

## 3. 接口清单与字段映射

请求公共参数：`key`、`location`（佛山 `101280800`，后续按组件实际定位/城市替换）、`host` 为账号专属域名（见 local.properties / Secrets）。

### 3.1 实时天气 `GET /v7/weather/now`

| QWeather 字段 | 类型 | 含义 | 组件字段（阶段 2 确定） |
| --- | --- | --- | --- |
| `code` | str | `200`=成功 | — |
| `now.obsTime` | ISO8601 | 观测时间 | 更新时间 |
| `now.temp` | str | 气温（℃），如 `23` | 温度 |
| `now.text` | str | 天气现象，如 `多云` | 天气文本 |
| `now.icon` | str | 图标编码，如 `151` | 天气图标 |
| `now.windDir` | str | 风向，如 `东南风` | 风向 |
| `now.windScale` | str | 风力等级 | 风力 |
| `now.humidity` | str | 相对湿度 % | 湿度 |
| `now.pressure` | str | 气压 hPa | 气压 |
| `now.feelsLike` | str | 体感温度 | 体感 |
| `now.precip` | str | 降水量 | — |
| `now.vis` | str | 能见度 | — |

### 3.2 逐小时预报 `GET /v7/weather/24h`

| QWeather 字段 | 含义 | 组件字段（阶段 2 确定） |
| --- | --- | --- |
| `hourly[].fxTime` | 预报时间 | 逐时时间 |
| `hourly[].temp` | 气温 | 温度 |
| `hourly[].text` / `icon` | 天气现象 / 图标 | 文本 / 图标 |
| `hourly[].windDir` / `windScale` | 风向 / 风力 | 风况 |
| `hourly[].humidity` | 湿度 | 湿度 |
| `hourly[].precip` / `pop` | 降水量 / 降水概率 | 降水 |

### 3.3 多日预报 `GET /v7/weather/7d`

| QWeather 字段 | 含义 | 组件字段（阶段 2 确定） |
| --- | --- | --- |
| `daily[].fxDate` | 预报日期 | 日期 |
| `daily[].tempMax` / `tempMin` | 最高 / 最低温 | 高低温 |
| `daily[].iconDay` / `textDay` / `iconNight` / `textNight` | 昼夜图标 / 文本 | 图标 / 文本 |
| `daily[].windDirDay` / `windScaleDay` | 日间风况 | 风况 |
| `daily[].humidity` | 湿度 | 湿度 |
| `daily[].uvIndex` | 紫外线指数 | 紫外线 |
| `daily[].sunrise` / `sunset` | 日出 / 日落 | 日出日落 |

> 右侧「组件字段」待阶段 2 逆向分析明确组件原有展示项后回填，并按 §3「按组件原有展示项裁剪」，不盲目全量接入。

## 4. 错误码与降级策略

- `code=200`：正常，更新缓存与更新时间。
- 以下任一情况进入降级分支：网络错误、超时、Key/Host 缺失、`403 invalid-host`、`code!=200`。
- 降级行为：显示最近一次缓存数据并标记「数据已过期」；不崩溃、不白屏、不显示 0℃ 占位（§3 强制）。
- Key/Host 缺失（BuildConfig 与环境变量都为空）时直接走降级，不发起请求。

## 5. 状态

- [x] 联调三接口通过，样例落盘 `work/qweather-samples/`
- [x] Secrets `QWEATHER_KEY` / `QWEATHER_HOST` 注入
- [x] `docs/env.md` 记录密钥存放位置（仅路径 / 变量名）
- [ ] 阶段 2/3：按组件展示项回填字段映射，编写网络层封装 + mock / 降级实现
