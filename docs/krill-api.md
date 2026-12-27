# Krill 中转接口与监控数据来源

本文依据 Superba 上游源码的固定版本 [`3ecc0db00f0b536ee070d6cb1c56e01566b3115a`](https://github.com/krill-lab/superba/tree/3ecc0db00f0b536ee070d6cb1c56e01566b3115a) 整理，是客户端使用方式的记录，不是服务端协议保证。末尾记录了实际只读联调结果；权限与统计归属仍需以服务端契约为准。

> 五个标签使用下文的官网接口。「我的」各子页见[服务中心契约](#我的与服务中心2026-12-27-复核)。后文保留历史接口研究、旧版客户端行为与联调结果。实际可用功能见 [README](../README.md)。账号接口需要账号会话，不能用 API Key 代替。

## 个人中心与系统公告（2026-12-27 复核）

对照 [个人中心](https://www.krill-code.com/app)、[系统公告](https://www.krill-code.com/app/announcements) 当日发布的 [API 包装](https://www.krill-code.com/assets/api-32Yh6QFR.js)、[概览](https://www.krill-code.com/assets/DashboardPage-BgTjFqli.js)、[公告页](https://www.krill-code.com/assets/AnnouncementsPage-BsQpuyra.js) 与 [入口及验证流程](https://www.krill-code.com/assets/index-Bb-zgERn.js)。下列路径相对 `https://www.krill-code.com`，成功包为 `{"success":true,"code":0,"data":…}`。本次只读取公开资源和匿名 GET，未登录、未提交任何真实写操作。账号字段依据官网调用方和下文历史只读联调，未证明所有字段始终存在。金额接受十进制字符串或数值。

### 概览读取

| 请求 | 使用的 data 字段与语义 |
| --- | --- |
| `GET /api/auth/me` | `id`、`name`、`email`、`tos_accepted`、`credit_balance_usd`。以登录或恢复时确认的身份绑定会话，刷新时复核身份。 |
| `GET /api/subscription` | `subscriptions[]`、`request_count_quota`、`credit_balance_usd`、`welfare_balance_usd`。每项含 `subscription_id`、`status`、`refund_hold`、`subscription_start_at`、`subscription_end_at`、`plan`、`quota` 及下述总额。 |
| `GET /api/endpoint-settings/me` | 用 `routes[].key` 将 `plan.entry_route_keys[]` 映射为 `routes[].name`，无映射时保留原键。官网[名称替换](https://www.krill-code.com/assets/i18n-DZSQauVb.js)将海外线路、三网 CDN 分别显示为全球线路、优化 CDN。 |
| `GET /api/credits` | 通用赠金为 `welfare_balance_usd` 限制在 0 到 `max(balance_usd, 0)` 之间的金额。主余额从 `balance_usd` 扣除此项。不可退赠金另计 `channel_credits[].balance_usd` 中的正数。官网充值入口为 [商城余额页](https://www.krill-code.com/app/shop?tab=balance)。 |
| `POST /api/request-logs/stats` | `total_cost_usd`、`total_requests`、`success_requests`、`failed_requests`、`channel_cache_rates[]`（`channel_id`、`channel_name`、`cache_rate` 为比例）。[总体缓存率](https://www.krill-code.com/assets/cacheRate-DJk4OOFt.js)优先用 `cache_rate_read_tokens / cache_rate_eligible_tokens`，这对字段不齐时用 `cache_read_input_tokens / (input_tokens + cache_creation_input_tokens + cache_read_input_tokens)`。 |
| `POST /api/request-logs/quota-summary` | 套餐消费为 `same_day_quota_charged_usd + carryover_quota_charged_usd`，余额消费取 `total_credit_cost_usd`。这两项由独立接口提供。 |

官网概览按[北京时间](https://www.krill-code.com/assets/DateRangePicker-BRLAv8bl.js)从当日零点查到当前分钟。Android 概览使用北京时间完整自然日，概览的两个统计接口共用 `{"start_time":"2026-12-27T00:00:00","end_time":"2026-12-27T23:59:59"}`。日志查询在开始时固定结束时间，详见下文。概览统计按会话及北京时间日期缓存 5 分钟，手动刷新仍受 429 冷却约束。缺少必要运算字段或分母无效则显示「—」。

客户端按接口保留冷却，跨日期、翻页和重新打开表单都不提前解除。支持整数秒以及未来 HTTP 日期形式的 `Retry-After`，日期形式优先与服务端 `Date` 比较。缺少有效建议时仅在本机防重 60 秒。刷新失败保留同会话、同日的成功结果，标注缓存。重置卡和邀请成功写入后先更新对应卡片，再重新读取列表。

- `plan.name`、`plan.billing_type`、`plan.duration_days` 决定展示。周卡 `usd_weekly` 用 `max(quota.daily_limit_usd - quota.used_usd, 0)`，周期为 `quota.window_start_at` 至 `quota.window_reset_at - 1s`，若重置与 `subscription_end_at` 是同一时刻则保留该时刻。至少 14 天另展示 `total_remaining_usd / total_limit_usd`。月卡 `usd_monthly` 用上述 quota 窗口字段，日卡 `usd_daily` 用订阅顶层 `total_limit_usd` 与 `total_used_usd`。
- Credits 由 `plan.total_credits` 或 `quota.limit_credits` 识别，读取 `quota.remaining_credits / quota.limit_credits`。美元与 Credits 进度均为剩余比例。`request_count` 用响应顶层 `request_count_quota` 的 `used_5h / limit_5h`、`used_weekly / limit_weekly`、`used_monthly / limit_monthly`，缺少该对象时官网仅列 `plan.rate_limit_5h`、`rate_limit_weekly`、`rate_limit_monthly`。未知类型不推算美元。

### 资产工具

| 操作 | 请求与 JSON 正文 | 官网读取的 data |
| --- | --- | --- |
| 套餐码、额度码 | `POST /api/redeem`，`{"code":"去除首尾空白后的原码"}` | `code_type == "plan"` 对应套餐，其余有值分支显示额度。个人中心统一使用此入口。 |
| 重置卡列表 | `GET /api/reset-cards` | `items[]` 含 `id, plan_name, cap_usd, status, expired, expires_at, used_at, granted_usd, note`。0 且未过期为未使用，1 已使用，2 作废。可选目标仅取 `usable_subscriptions[]`，字段有 `subscription_id, plan_name, quota_date, window_used_usd, window_limit_usd`。 |
| 使用预览 | `GET /api/reset-cards/{id}/preview?subscription_id={subscription_id}` | `used_before, grant_usd, remaining_after`。仅预览成功且 `grant_usd > 0` 时允许确认。 |
| 确认使用 | `POST /api/reset-cards/{id}/apply`，`{"subscription_id":123}` | `grant_usd`。恢复仅限该订阅本周，不可撤销。 |
| 好友体验卡 | `GET /api/gift-trial/vouchers` | `enabled`、`gift_plan`（`name, quota_usd, billing_type, duration_days`）、`purchase_grant[]`（`plan_id, plan_name, count`）、`items[]`（`id, source_subscription_id, status, recipient_email, claimed_user_masked, claimed_at`）。按来源订阅分组，`unassigned` 可送，`pending` 可改或撤回，`claimed` 已领取，`expired/revoked` 失效。 |
| 首次发送或修改收件人 | `POST /api/gift-trial/vouchers/{id}/assign`，`{"email":"friend@example.org"}` | 返回更新后的单张卡，`email_sent` 标记邮件是否发出。官网要求未注册邮箱，不支持加号别名。 |
| 撤回 | `POST /api/gift-trial/vouchers/{id}/unassign`，`{}` | 返回更新后的单张卡。 |

体验卡接口都带安装级随机 UUID 请求头 `X-Device-Id`。发放与改邮箱还调用官网 Turnstile 流程，携带 `X-Turnstile-Token`。本次匿名 [auth-settings](https://www.krill-code.com/api/public/auth-settings) 返回 `turnstile_enforced=true` 且配置了站点密钥。配置了验证、强制验证或设置无法确认时交由官网个人中心完成，应用不传递登录态、邮箱或验证码到 URL。撤回不需要该验证。以上四个 POST 的路径与正文可由前端确认，真实成功回包与业务拒绝分支仍待授权联调，尤其是非套餐 `code_type` 的具体枚举值。只发送一次，超时不自动重试。

### 公告与未读

匿名实测 [精简列表](https://www.krill-code.com/api/public/announcements?lean=1) 和 [完整列表](https://www.krill-code.com/api/public/announcements) 均为 `GET`，返回 `data.items[]`，每项有 `id, title, content, summary, created_at, updated_at`。精简版 `content` 为空，适合铃铛。完整版是 HTML，含内嵌图片，本次约 3.9 MiB，单独使用 8 MiB 匿名上限。未见标签字段，按标题或正文在本机归类。官网按 `updated_at` 倒序，以首项更新时间标记已读。应用用 DataStore 保存已打开的最新时间戳，不调用账号强制公告的已读接口。

## 线路与鉴权

三条内置线路的 origin 分别是国内优化 `https://api-slb.kbsfdxc.net`、海外 `https://api.kbsfdxc.net`、三网优化 CDN `https://api.kbsfdxc.com`。接口路径拼接到选定的 origin；账户及用量接口使用 `Authorization: Bearer <key>`。不要将 Key 写入日志、URL 或文档。[线路定义](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-core/src/catalog.rs#L26-L41)、[鉴权和接口概览](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-core/src/usage.rs#L1-L15)。

以下接口均为只读 GET；响应字段为原始 JSON 的关键字段，可能缺失。源码没有发现列出全部 Key 的调用，也不能证明返回数据按每个 Key 隔离：组织级用量及账单可能反映更大范围，不能将其标记为单 Key 精确消费。

## 账户与用量接口

| 接口 | 参数与响应关键字段 | 用途和注意事项 |
| --- | --- | --- |
| `/v1/user-auth-credential/whoami` | `chatgpt_user_id`、`chatgpt_account_id`、`chatgpt_plan_type`、`chatgpt_account_is_fedramp`；`email` 可选 | 身份和 Key 检查。源码指出 Krill 的 `chatgpt_plan_type` 是为 Codex 提供的常量，不能视为实际套餐。[解析](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-net/src/classify.rs#L271-L310) |
| `/v1/dashboard/billing/subscription` | `object`、`hard_limit_usd`、`soft_limit_usd`、`system_hard_limit_usd`、`access_until`、`has_payment_method`、`plan.title` / `id` | 限额以美元计；`access_until` 为 Unix 秒，0 表示无到期时间。实际套餐以此接口提供的 plan 为准，缺失则未知。`hard_limit_usd` 缺失时客户端可取 `system_hard_limit_usd`；不小于 100,000,000 美元视为 unlimited 标记。缺失时回退到 `/dashboard/billing/subscription`。[字段和解析](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-net/src/account.rs#L1-L23)、[限额回退](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-net/src/account.rs#L104-L138) |
| `/v1/dashboard/billing/usage` | `start_date=YYYY-MM-DD&end_date=YYYY-MM-DD`；`object`、`total_usage` | `total_usage` 是**美分**，除以 100 才是美元；日期为 UTC 左闭右开区间，源码说明最多 100 天。客户端查询当月 UTC 月初至明日零点，含今天；缺失时回退到 `/dashboard/billing/usage`。[协议](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-net/src/account.rs#L7-L20)、[日期计算](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-net/src/account.rs#L142-L162) |
| `/v1/organization/costs` | `start_time`、`end_time`（Unix 秒）、`bucket_width=1d`、`limit`，分页时 `page`；`data[].start_time`、`end_time`、`results[].amount.value`、`amount.currency`、`line_item`、`project_id`，以及 `has_more`、`next_page` | 日费用，`amount.value` 是美元；客户端只汇总 USD，忽略其他明确标明的币种。[响应](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-net/src/org.rs#L1-L10)、[币种处理](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-net/src/org.rs#L117-L134) |
| `/v1/organization/usage/completions` | 上述时间、桶宽、limit、page 参数，另加 `group_by=model`；`data[].results[]` 中有 `model`、`input_tokens`、`input_cached_tokens`、`output_tokens`、`num_model_requests`、`cost_usd` | 按模型汇总 token、请求及费用；`cost_usd` 是 Krill 扩展，单位美元。成本接口不可用时可按日合计此字段，但字段缺失不能当作零。[响应](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-net/src/org.rs#L1-L16)、[费用来源选择](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-net/src/org.rs#L168-L176) |

账单解析也接受数值字符串及 `data` 对象包装。两个 billing 路径各自只有在路径缺失时才尝试无 `/v1` 版本，usage 优先使用 subscription 成功的路径族。[解析](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-net/src/account.rs#L16-L20)、[请求和回退](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-net/src/fetch.rs#L160-L221)。

剩余额度是 `max(限额 − 当月费用, 0)` 的推导值，不是钱包余额；限额或当月费用缺失时，剩余额度也未知。[计算依据](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-core/src/usage.rs#L192-L197)。

组织接口查询以 UTC 天为单位，时间区间为 `[start_time, end_time)`；Superba 将 `limit` 设为查询天数，根据 `has_more` 和 `next_page` 传入 `page`。每个接口最多追踪 3 页、查询最多 31 天，这是 **Superba 客户端限制**，不是已证实的服务端限制；达到页数上限仍有后续页时结果可能不完整。[查询](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-net/src/fetch.rs#L355-L400)、[参数](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-net/src/fetch.rs#L419-L447)、[天数限制和区间](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-core/src/usage.rs#L275-L328)。源码称用量接口按用户限制为每小时 10 次请求；一次完整刷新要分别请求 costs 和 usage，分页的每次请求另计，不应理解为每小时可完整刷新 10 次。[限流说明](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-net/src/org.rs#L12-L16)、[分页计数](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-net/src/fetch.rs#L25-L28)。

Superba 对 HTTP 429 记录限流提示，仅解析 `Retry-After` 的整数秒形式；刷新遇限流或其他失败时，有旧缓存就返回旧数据并附提示，无缓存时如果另一端点成功则返回带提示的部分结果，否则返回错误。普通用量缓存有效期为 600 秒，手动刷新有 60 秒去抖；本文第一版的 30 分钟是更保守的目标，并非上游现有 TTL。[429 和 Retry-After](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-net/src/fetch.rs#L60-L62)、[结果和缓存](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-net/src/fetch.rs#L450-L499)、[上游缓存期限](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-core/src/usage.rs#L286-L294)。

## 可选能力探测

以下路径均相对于所选线路 origin；PAT 或 Key 鉴权按所选模式使用。`<base>` 是推理基址，例如 `/backend-api/codex` 或 API Key 模式的 `/codex/v1`，将它替换进下表后得到完整路径。这些探测不等价于实际推理可用。[端点定义](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-core/src/site.rs#L166-L178)、[基址说明](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-net/src/probe.rs#L265)。

| 方法与路径 | 探测 |
| --- | --- |
| `GET /v1/models` | 无鉴权线路探测，源码期望 401 |
| `GET /backend-api/wham/accounts/check` | PAT 账户检查 |
| `GET /backend-api/codex/models` | 鉴权模型列表 |
| `GET /codex/v1/models` | 备用路径的鉴权模型列表 |
| `POST <base>/responses`，即 `POST /backend-api/codex/responses` 或 `POST /codex/v1/responses` | 真实模型的 Responses 探测，可能计费 |
| `POST <base>/responses/compact`，即 `POST /backend-api/codex/responses/compact` 或 `POST /codex/v1/responses/compact` | 真实模型的 compact 探测，可能计费 |
| `GET <base>/responses`，即 `GET /backend-api/codex/responses` 或 `GET /codex/v1/responses` | WebSocket Upgrade 握手，成功即关闭 |
| `POST <base>/responses`，即 `POST /backend-api/codex/responses` 或 `POST /codex/v1/responses` | 使用普通、zstd 和伪装普通 JSON 的无效请求比较响应，探测 zstd |

Responses/compact 使用真实模型请求，可能消耗 token 和产生费用；WebSocket 握手和无效 zstd 请求在源码设计中不启动计费轮次，但不能据此保证所有服务端都不会收费；传输探测结果也可能未知。[请求体](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-net/src/responses.rs#L1-L43)、[传输探测](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-net/src/transports.rs#L1-L18)。

## 本地 router 与指标来源

Superba router 的 `/_superba/v1/` 是**本地管理接口**，不是上述远端账单接口。除 health 外均使用实例 admin token，见 [路由实现及鉴权](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-router/src/admin.rs#L44-L138)：

| 方法与完整路径 | 用途 |
| --- | --- |
| `GET /_superba/v1/health` | 存活检查，无鉴权 |
| `GET /_superba/v1/status` | router 状态 |
| `GET /_superba/v1/catalog` | 合并模型目录 |
| `POST /_superba/v1/catalog/test` | 测试模型 |
| `POST /_superba/v1/probe` | 探测各线路 |
| `POST /_superba/v1/reload` | 重载配置与密钥 |
| `POST /_superba/v1/shutdown` | 关闭 router |
| `GET /_superba/v1/requests?after_id=&limit=` | 最近请求记录 |
| `GET /_superba/v1/requests/active` | 进行中的请求 |
| `POST /_superba/v1/requests/clear` | 清除记录 |

逐请求记录只覆盖经过本地 router 的流量，不能代表账户所有历史请求。TTFT 等时间点来自本地 router 的单调时钟；TPS 按输出 token 除以首事件至结束时长计算，窗口不足 200 ms 或输出不足 10 token 时不可用。[时间和计算](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/crates/superba-core/src/requests.rs#L1143-L1185)。

| 监控指标 | 来源 | 限制 |
| --- | --- | --- |
| 账户身份 | whoami 的 email、账户与用户 ID | 可缺失；不证明 Key 隔离 |
| 套餐、限额、到期 | billing subscription | plan 或到期可缺失；unlimited 为标记 |
| 当月费用、剩余额度 | billing usage 的美分转美元；结合限额推导剩余 | UTC 当月；不是钱包余额 |
| 每日费用 | organization costs；不可用时 usage 的 `cost_usd` | 区分数据来源；缺失、非 USD 或截断可能造成不完整 |
| 模型用量排行 | organization usage completions，按 model 汇总 | 组织范围和 Key 隔离未证实；字段可能缺失 |
| 线路状态 | 对三条 origin 的请求/探测结果 | 只反映探测时的网络和接口状态 |
| 逐请求日志、TTFT、TPS | 本地 Superba router | 仅经过该 router 的流量；部分时间或 TPS 可能不可用 |

## 早期版本范围（历史记录）

早期版本提供概览、用量、线路、设置和账号登录，曾清理旧版 Key 登录记录。此前的 Android 客户端也曾提供 API Key 管理和加密本地 Key 库。

## 账号登录与联调记录

Superba 将已有的 Krill Key 当作 PAT 或 API Key 使用，并未实现 Krill 网页账号登录；其中“官方登录”指 ChatGPT。[认证方式说明](https://github.com/krill-lab/superba/blob/3ecc0db00f0b536ee070d6cb1c56e01566b3115a/README.zh-CN.md#L33-L36)。旧版客户端曾独立接入官网邮箱密码与 TOTP 登录；账号接口只使用 JWT，不能用 API Key 替代。

2026-11-08 使用用户授权的 Key 进行只读联调，未将真实 Key 或原始身份信息写入文件：whoami 与最近 7 天 usage/completions 返回 200；subscription（含备用路径）、billing usage、costs 返回 520；三线路 /v1/models 不带 Key 返回 401。用量结果包含请求数、输入/缓存/输出 Token、cost_usd，还出现 input_cache_write_tokens 等扩展字段；api_key_id 未提供有效值，因此仍无法证明按单 Key 隔离。OPTIONS 预检返回 204，允许 GET 与 Authorization；这次验证不保证未来所有线路和来源都同样可用。

## 官网接口排查：费用与订阅提示

用户授权检查已登录的 `https://www.krill-code.com/app/logs` 后，确认官网使用相对该 origin 的 `/api/...` 接口。公开的 [client-CP18vIxS.js](https://www.krill-code.com/assets/client-CP18vIxS.js) 从 `krill_jwt` 读取登录 JWT 并设置 Bearer，同名 cookie 也用于会话；不应复制浏览器登录态到应用配置或仓库。

| 官网请求 | 核心返回字段 | 验证情况 |
| --- | --- | --- |
| `GET /api/auth/me` | 用户资料、`credit_balance_usd` | 登录会话返回 200 |
| `GET /api/subscription` | `subscriptions[]`、`summary`、`credit_balance_usd`、`welfare_balance_usd` | 登录会话 200；仅带 API Key 且不带 cookie 时 401 |
| `GET /api/credits` | `balance_usd`、`welfare_balance_usd` | 登录会话 200；仅 API Key 时 401 |
| `POST /api/request-logs/stats` | `total_cost_usd`、请求成功/失败数、输入/输出/缓存/推理 Token、`overall_tps`、`trend` 等 | 登录会话及日期筛选返回 200 |
| `POST /api/request-logs/model-stats` | `items[].model`、`request_count`、`total_cost_usd`、`total_tokens` | 登录会话与日期筛选返回 200；账号模式排行来源 |
| `POST /api/request-logs` | `items`、`total`、`page` | Android 日志分页与筛选，返回还包含 `page_size` |
| `GET /api/tokens` | Key 的 ID、前缀、名称、撤销及配置字段 | Android 管理入口使用；实际列表响应的 `data` 为数组，无分页参数 |

日志及统计的筛选包括 `start_time`、`end_time`、`model`、`token_id`、`charge_type`、`method`，列表另带 `page`、`page_size`。官网日期组件按 UTC+8 构造不带时区的字符串，例如 `2026-11-08T00:00` 至 `2026-11-08T23:59:59`；当前 Android 查询范围见下文「统计」部分。契约见 [api-DGSdnat1.js](https://www.krill-code.com/assets/api-DGSdnat1.js)、[RequestLogsPage-BjsuDGOn.js](https://www.krill-code.com/assets/RequestLogsPage-BjsuDGOn.js)、[DateRangePicker-Ik74vWFD.js](https://www.krill-code.com/assets/DateRangePicker-Ik74vWFD.js)。

官网每份订阅包含 `plan.name`、`plan.billing_type`、起止时间、`quota` 及总额度字段。计费类型可能按日、周、月或请求数；赠金与现金钱包单独计算。字段名 `quota.daily_limit_usd` 在官网也被用于部分周/月窗口，不能仅凭名字推断周期。App 的旧账单“限额减月消费”只是一种推导值，不能替代这些套餐或钱包数据。见 [DashboardPage-B2R9hxwY.js](https://www.krill-code.com/assets/DashboardPage-B2R9hxwY.js)。

三线路复核中，海外和 CDN 的旧订阅接口返回 JSON HTTP 520，带 `Retry-After: 60`；国内线路返回 200、`application/octet-stream`，内容不是可解析的账单 JSON。因此“200”也不意味着支持该接口。响应不足以定位服务端内部的 520 根因，不能断言账户没有套餐或所有线路永久不支持。

客户端修正：订阅失败保留安全的 HTTP/格式原因；成功响应中未提供可选套餐名或到期时间时保留未知，不统一报“不完整”；`access_until=0` 单独表示未设置到期。独立费用接口失败但 `cost_usd` 足够时正常展示汇总费用，以中性说明标注来源并缓存，避免将成功回退误报为整份报告失败。只有真正缺失或截断的数据继续显示警告。

官网公开登录契约包含密码、邮箱验证码、TOTP、Google/GitHub/Linux Do 流程。旧版客户端支持邮箱验证码、密码和 TOTP，不调用第三方回调或接受条款接口；额外邮箱绑定与安全验证要求提示到官网处理。此前只读调查未导出网页登录 JWT。

## 账号模式实现约定

- `POST /api/auth/login` 发送 `{email,password}`；`data` 为 `{token,user}` 或 `{requires_totp:true,pending_token}`。
- 二次验证使用 `POST /api/auth/login/totp`，发送 `{pending_token,totp_code}`；动态验证码为 6 位数字。密码仅存在于当前登录表单，请求结束后清空。
- 邮箱验证码：先 `GET /api/public/auth-settings` 检查 `turnstile_enforced`；强制或无法确认时停止发送并引导官网。每次申请均重新读取设置。
- `POST /api/auth/login/send-code` 只发送 `{email}`；`data.resend_after_seconds` 为服务端重发秒数。缺失或无效时按规范化邮箱在当前客户端保留申请记录，编辑邮箱或重建面板不解除同邮箱保护；可先检查邮箱或到官网重新申请。成功请求不等于确认邮件已经送达。发送使用互斥保护，重复点击不会并发发邮件。
- `POST /api/auth/login/verify` 发送 `{email,verification_code}`，响应同密码登录，可继续 TOTP。官网输入上限 6 位但未证明必须为 6 位数字，本客户端对去除首尾空白后 1～6 位的验证码提交给服务端校验。邮件码与 TOTP 使用不同字段和接口，均不持久化。
- 记住登录仅保存 JWT；恢复后先查询 `/api/auth/me`。收到 401 立即移除本应用保存的会话并清空旧账户数据，退出登录也执行本地清除；官网未提供公开 logout 包装，不影响其他客户端会话。
- 账号读请求使用 Bearer JWT，忽略浏览器 Cookie；每次查询先验证身份。概览统计缓存 5 分钟，按会话和北京时间日期隔离；手动刷新跳过未过期缓存，但不绕过限流冷却。可选接口失败保留已知数据并明确标为缓存或未知。
- `stats.trend[]` 每桶为 `bucket_start`、`request_count`、`total_cost_usd`、`total_tokens`。实测 `bucket_start` 以 UTC 的 `Z` 时间返回，北京时间零点为前一日 UTC 16 点，因此先转成北京时间再归日，不能截取原始日期。模型排行使用 `model-stats`，不下载所有日志或伪造细分输入/输出 Token；细分 Token 来自统计汇总。
- `request_count` 与 Credits 套餐保留各自单位，未知计费类型不推算美元额度。
- 套餐显示对齐官网：周剩余为 `max(daily_limit_usd - used_usd, 0)`，缺字段不当零；周套餐 `duration_days >= 14` 时额外显示“月额度”，其剩余直接读取 `total_remaining_usd`，不能用累计 `total_used_usd` 推算。美元/Credits 环图按剩余计算，请求次数按已用计算。
- 页面日期显示北京时间 UTC+8 并保留秒。周窗口从 `window_start_at` 到官网包含最后一秒的结束时刻：通常为 `window_reset_at - 1 秒`，最后一个窗口若等于套餐到期则保留到期时刻；不修改实际重置或到期数据。

## 统计（2026-12-27 复核）

对照官网公开的[用量分析页](https://www.krill-code.com/assets/ActivityPage-CzSTwpGs.js)、[日志页](https://www.krill-code.com/assets/RequestLogsPage-Cv5w2wwh.js)、[日志筛选和列表组件](https://www.krill-code.com/assets/RequestLogsFilterBar-DbfT57da.js)及 [API 包装](https://www.krill-code.com/assets/api-32Yh6QFR.js)。本次使用公开资源、MockEngine 和模拟数据验证，未读取真实账号日志。

### 用量分析

[官网用量分析](https://www.krill-code.com/app/activity)的周期为滚动 24 小时、7 天或 30 天。Android 在查询开始时取一次当前时间，精确到秒。以下四个 POST 共用带 UTC 标记的 `start_time` 和 `end_time`。

| 路径 | 字段和口径 |
| --- | --- |
| `/api/request-logs/stats` | 花费 `total_cost_usd`、请求数 `total_requests`、总量 `total_tokens`，`reasoning_tokens` 作为子项单列。趋势使用 `trend[]`。 |
| `/api/request-logs/quota-summary` | 扣减总计为 `total_plan_cost_usd + total_credit_cost_usd`。明细分别取 `same_day_quota_charged_usd`、`carryover_quota_charged_usd` 和 `total_credit_cost_usd`。缺套餐总计时仅在两项额度齐全的情况下相加。 |
| `/api/request-logs/model-stats` | `items[]` 按 `request_count` 降序，显示其请求占比、`total_tokens`、`total_cost_usd`。下钻保留 `model` 全名和整个分析区间。 |
| `/api/subscription/quota-usage` | `items[]` 含 `subscription_id`、`plan_name`、`used_usd`、`limit_usd`。进度为已用金额占限额的比例。 |

趋势先把 UTC 的 `bucket_start` 转成 UTC+8。24 小时按整点汇总，7 天和 30 天按自然日汇总。每个桶分别合计费用、请求数、Tokens。滚动区间两端可能各占一个不完整的桶，下钻时截取与所选范围的交集。整小时截止到该小时的 59 分 59 秒，整日截止到 23:59:59。

### 请求日志

[官网日志页](https://www.krill-code.com/app/logs)将列表与汇总分开查询。Android 先调用 `GET /api/auth/me`，再对 `POST /api/request-logs` 与 `POST /api/request-logs/stats` 使用相同的筛选。仅列表附加从 1 开始的 `page` 和 `page_size=20`。翻页复用同次查询成功取得的汇总。汇总不可用时保留列表。

- 日期时间为 UTC+8 的本地字符串，精确到秒。今日、近 7 天及近 30 天从首日零点开始，结束时间固定在查询时刻。自定义时间可选到分钟，选择结束分钟时包含最后一秒。跨过北京时间午夜翻页不改变范围。下拉刷新或重新应用相对时间会更新范围。
- `GET /api/models` 返回模型名数组，密钥选项从 `GET /api/tokens` 的列表中仅提取 `id` 和 `name`。同一会话内缓存 5 分钟，写入密钥后重新读取列表。筛选发送 `model` 和数字 `token_id`。密钥页跳转不读取密钥明文。
- `charge_type` 可选 `plan` 或 `balance`。移动端的 `status` 数字筛选值为 1 成功、0 异常、400 参数错误、451 审核拦截、102 连接中。列表按原始 HTTP 状态着色。
- `method` 编号 1 至 7 依次为 Anthropic、Completion、Responses、远程压缩、OpenAI 生图、OpenAI 图生图、视频生成。9 至 15 依次为联网搜索、语音合成、语音转写、实时通话、上下文管理、后台压缩、音效生成。未知协议保留编号。传输方式 `transport=2` 标为 WS，`reasoning_effort=6` 对应 Max。
- 输入、输出、缓存读、缓存写和思考分别取 `input_tokens`、`output_tokens`、`cache_read_input_tokens`、`cache_creation_input_tokens` 和 `reasoning_tokens`。整体 TPS 取 `overall_tps`。单条优先取 `tps`，缺失时按官网规则用输出量与首字后的耗时计算，退回总耗时时以 ≈ 标记。
- 记录读取 `request_time`、`model`、`channel_name`、`host`、`first_token_time_ms`、`total_time_ms` 等。费用来自 `cost_usd`、`plan_cost_usd` 和 `credit_cost_usd`，说明来自 `charge_source_summary`。单次费用最多显示六位小数，小于显示精度的正数标为 `<$0.000001`。
- 日志响应上限 2 MiB。日志页仅在当前账号内存保留一页，不存储原始响应、请求内容或令牌。切换筛选清空旧页，离开日志取消请求，退出和更换账号销毁旧状态。

历史登录联调记录。`POST /api/auth/login` 返回 HTTP 429、`data.type=rate_limit_error`，固定消息为 `account temporarily locked due to too many failed attempts`；没有 `Retry-After` 或解锁时间。此响应尚未验证密码对错或取得会话，未继续重复登录、发送验证码、重置密码或修改账号安全设置。文档不记录账号和密码。

客户端将已确认的锁定响应映射为明确中文提示；普通 429 无时间头时不显示“60 秒后重试”。内部默认 60 秒仅防重复请求，不是服务端解锁承诺；有有效 Retry-After 时标为服务端重试建议。密码、验证码发送和验证码校验分别保留本地冷却，避免客户端将一个入口的限制强加到另一入口；这不代表服务端允许绕过锁定。官网未公开锁定持续时间。

## API Keys 与本机保存（2026-12-27 复核）

核对[官网密钥页](https://www.krill-code.com/app/keys)发布的 [TokensPage](https://www.krill-code.com/assets/TokensPage-D4K8c0JF.js)、[TokenDetailPage](https://www.krill-code.com/assets/TokenDetailPage-cnzcq1NB.js)、[统计卡片](https://www.krill-code.com/assets/RequestLogsStatsOverview-TVWMcoAj.js)和 [API 包装](https://www.krill-code.com/assets/api-32Yh6QFR.js)。本次只读取公开前端资源，没有使用真实账号或提交写请求。以下为个人账号 JWT 接口。历史授权联调曾确认创建返回 HTTP 200、正整数 `item.id`、`allow_balance_fallback=true` 和 `ip_whitelist_disabled=false`，其他默认值与业务拒绝条件以服务端为准。

### 列表与时间窗口

- `GET /api/tokens` 无时间范围或分页参数。个人版 `listTokens()` 不传参，可选的企业参数只影响请求头。响应 `data` 为数组，含 `id, name, token_prefix, created_at, last_used_at, revoked_at` 和下述配置字段。
- `POST /api/request-logs/token-usage` 的 JSON 正文为 `{"window":"all"}`。全部、近 30 天、近 7 天、今日分别传 `all`、`30d`、`7d`、`today`，时间边界由服务端决定。切换窗口只需更新用量。
- `data.items[]` 按 `token_id` 与列表 ID 对齐，使用 `cost_usd, request_count, total_tokens`。官网以完整列表长度作为总 Key 数，遍历列表合计三项用量，包含已撤销项，不随本机搜索改变。成功返回的用量列表里未出现的 Key 计零，查询失败时显示未知或明确标注同一窗口的旧数据。

### 写入与高级配置

| 操作 | 请求与语义 |
| --- | --- |
| 创建 | `POST /api/tokens`，`{"name":"CI"}`，去空白后空名传 `null`。返回 `data.{item, token}`，明文只返回一次。 |
| 轮换 | `POST /api/tokens/{id}/rotate`，空正文，返回同创建，旧值立即失效。 |
| 重命名 | `PUT /api/tokens/{id}`，只传 `name`，空名传 `null`。返回更新后的列表项。 |
| 撤销、永久删除 | 分别为 `DELETE /api/tokens/{id}`、`DELETE /api/tokens/{id}/destroy`。不依赖返回的 data。 |
| 渠道 | `GET /api/my/channels` 返回数组，使用 `id, name, default_routed, billing_multiplier`。已有 Key 用 `GET /api/tokens/{id}/channels` 读取 `data.channel_ids`，空数组回显默认渠道。保存用 `PUT /api/tokens/{id}/channels`，正文为 `{"provider_ids":[101,102]}`。允许空数组，不能据此认定禁用全部渠道。 |
| 余额与 IP | 编辑时 `PUT /api/tokens/{id}` 携带原 `name`、布尔 `allow_balance_fallback` 和 `ip_whitelist_disabled`。仅改动白名单时传 `ip_whitelist`。网页新建后设置发送名称、余额开关和白名单，渠道单独保存。 |
| 消费限额 | 未撤销、无 `enterprise_id` 的个人 Key 有变动时单独 `PUT /api/tokens/{id}/spend-limits`，同时发送 `daily_limit_usd` 和 `monthly_limit_usd`，如 `{"daily_limit_usd":"1.50","monthly_limit_usd":null}`。留空传 `null`，其余为大于 0 且不超过 1,000,000 的美元十进制字符串。列表项的 `daily_spend_usd, monthly_spend_usd` 为已用。按 UTC+8 自然日、自然月合计套餐与余额消费，达限后拒绝新请求。 |

官网新增勾选时若与已选项冲突，拒绝新增并提示先取消已有选项。精确名称分两组，第一组为「国产模型官渠」「阿里云直连」，第二组为「Max 官渠」「Kiro 渠道」「Max 官渠高可用」「Anthropic 官key」。读取时保留现有冲突和目录外的已选 ID，取消勾选不受限。

白名单用逗号分隔 IPv4、IPv6 或 CIDR，去重并以逗号和空格连接后最多 200 字符。普通 Key 留空不限。`ip_whitelist_grey=true` 时，未开启「允许任意 IP」必须填白名单，关闭保护需二次确认，写入 `ip_whitelist_disabled=true`。不主动清空已存的地址。

### 单 Key 详情

- `/app/keys/:id` 从列表按 ID 读取名称和前缀。官网默认从北京时间当前时刻往前 24 小时所在分钟至当日 23:59:59。模型、接入点与日志页共用来源。
- `POST /api/request-logs` 与 `POST /api/request-logs/stats` 均固定数字 `token_id`，使用相同的 `start_time, end_time, model, status, method` 筛选。只有列表带 `page, page_size=20`。汇总直接读取 `total_requests, success_requests, failed_requests, rpm, tpm, total_tokens, total_cost_usd`，速率不从本页条数估算。
- 活跃订阅每日消耗来自独立的 `GET /api/subscription/daily-quota/active`，属于整个账号，不传 Key 或日志筛选。按 `data.subscriptions[].subscription_id, plan_name` 分组，`items[]` 按 `date` 排序，每个额度日的消耗为 `used_usd + forwarded_used_usd`（含结转），无结转时按 0 计。官网默认展示最近 5 个日期，可查看更早数据。Android 卡片显示最近额度日合计与最近 5 个日期的趋势，点按查看全部逐日、逐订阅明细。

### Android 安全流程

创建和轮换复用一次性 POST，关闭 OkHttp 连接重试，禁止重放空正文及非空正文。超时或无法确认结果时先刷新列表核对。保存失败时仅在当前会话内存中保留临时加密的待保存值，重试不重复发送 POST。轮换前隔离旧密文，只有服务端明确拒绝时才恢复本次隔离的副本。撤销或永久删除成功后移除对应的本机副本。成功保存后再进入渠道设置，「保存并查看 Key」和「跳过并查看 Key」均需重新认证。配置写入相互独立，某一步失败时可能已有部分设置生效。

Android 14+ 本机保险库按已验证的用户 ID 和 Key ID 隔离。AES-256-GCM 数据密钥由 Android Keystore RSA-OAEP 公钥封装，必须由 `BiometricPrompt.CryptoObject` 认证过的私钥解包。每次查看、复制独立认证，取消不披露。退到后台取消认证并清空可见明文。会话和保险库密文位于 `noBackupFilesDir`，退出账号保留已保存密文。

## 状态与模型广场（2026-12-27 匿名复核）

三个子页对访客和已登录用户使用同一组匿名 GET。使用独立连接池，禁用重定向和 Cookie，不带账号 JWT、API Key、安装标识或企业信息。搜索、筛选和试算均在本机完成。下列官网路径相对 `https://www.krill-code.com`。

### 模型广场的数据来源

[官网模型广场](https://www.krill-code.com/app/pricing)的[API 包装](https://www.krill-code.com/assets/api-32Yh6QFR.js)将 `publicListModelPricing()` 与 `listModelPricing()` 分开。匿名实测 [GET /api/public/model-pricing](https://www.krill-code.com/api/public/model-pricing) 返回 200，无参数、无分页，响应为 `{"success":true,"code":0,"data":[…]}`。**data 本身就是价格行数组**。本次有 111 行，其中 44 行是附属视频分辨率，合并后共 67 个模型、7 家供应商。数量随目录变化，统计包括所有速度档位。Android 使用 2 MiB 响应上限和 5 分钟内存缓存，支持下拉刷新。`1¥ = 1$` 是页面的计价提示。

对照[官网页面调用方](https://www.krill-code.com/assets/PricingPage-DmlUc2Ju.js)，账号版还读取下表中的数据。前四项匿名 GET 均为 HTTP 401。Android 状态页不请求这些路径，也不复用密钥页的渠道缓存。

| 官网账号路径 | 页面使用的字段 |
| --- | --- |
| `/api/model-pricing` | 账号可见的模型价格行 |
| `/api/endpoint-settings/me` | `routes[].key, name, url`，按线路键匹配价格行 |
| `/api/my/channels` | 数组元素含 `id, name, billing_multiplier` |
| `/api/my/model-routes` | 数组按 `model_name` 与 `provider_id` 关联渠道 ID，不能用供应商文本替代这个 ID |
| `/api/my/dedicated-models` | 可选专属定价，按模型、渠道和 `route_key` 选择，空线路键为回退 |

官网账号版会将线路倍率与选中渠道倍率相乘，多渠道未指定时优先用最高渠道倍率，专属定价另算。**公开数组没有渠道 ID、渠道倍率、模型路由或专属价。** Android 参照[公开渠道分组](https://www.krill-code.com/api/public/channel-status?hours=24)、[官方教程](https://www.krill-code.com/assets/tutorialRoutes-DMYCElSm.js)与[显示名称](https://www.krill-code.com/assets/i18n-DZSQauVb.js)，按供应商归为 OpenAI 官渠、Max 官渠高可用（Claude）、Grok 官渠、精选模型官渠（原“国产模型官渠”，DeepSeek、GLM、Kimi）和视觉创作（Doubao）。这是本地浏览分组，无法据此判断账号权限或实际路由。独立试算倍率 `×0.50 / ×1.00 / ×2.083` 来自本批次需求，不绑定具体渠道。默认值为 1，切换分组只筛选模型。

### 公开价格行 schema

| JSON 字段 | 类型与含义 |
| --- | --- |
| `model_name`、`provider` | 字符串，复制完整原名（含路径前缀、速度后缀）。样本供应商为 OpenAI、Claude、Doubao、Grok、DeepSeek、GLM、Kimi。 |
| `model_type`、`modalities` | 前者为 `text / image / video`，用于类型筛选。后者是逗号分隔的模态字符串，可含 `audio`。两者都不能单独决定计价方式。 |
| `billing_mode` | `token` 每百万 Tokens、`request` 每次、`duration` 每秒。 |
| `context_window`、`max_output_tokens` | 整数，分别为上下文容量与最大输出 Tokens，0 或缺失时不标具体容量。 |
| `enabled`、`is_plan_available`、`is_balance_available` | 布尔，分别表示启用、套餐可用、余额可用。后两项不表示用户实际拥有相应权益。 |
| `created_at`、`updated_at` | 带时区的时间字符串。 |
| `route_multipliers` | 线路键到十进制倍率的对象，可能为 `{}`。某线路无键时按 1 计算，缺键不用于排除模型。 |
| `input_token_price`、`output_token_price`、`cache_read_input_token_price` | 十进制美元单价，依次为输入、输出、缓存读取，每百万 Tokens。 |
| `cache_creation_token_price`、`cache_creation_5m_token_price`、`cache_creation_1h_token_price` | 通用缓存写入及可空的 5 分钟、1 小时写入价。分档齐全时分开展示，否则保留通用写入价。 |
| `request_price_usd` | 按次或按秒的美元单价。Token 行中的 0 占位不用于计算。 |
| `high_context_rule` | 可空对象。含 `enabled`、`input_tokens_threshold`、上述六个 Token 单价及创建、更新时间。启用且输入超过阈值时读取该组价格。 |
| `time_window_rules` | 数组。每项含 `id, label, enabled, start_minute, end_minute`、上述六个 Token 单价及创建、更新时间。只展示启用项。 |

[线路常量](https://www.krill-code.com/assets/tutorialRoutes-DMYCElSm.js)与 [i18n 显示替换](https://www.krill-code.com/assets/i18n-DZSQauVb.js)确认下列映射。注意“直连”指全球线路。接入点选择只切换报价，不保证该模型在该接入点可以调用。

| 接入点 | 线路键 | BASE_URL |
| --- | --- | --- |
| 全球线路（原海外线路，默认） | `直连` | `https://api.kbsfdxc.net` |
| 极速（国内优化） | `均衡` | `https://api-slb.kbsfdxc.net` |
| 优化 CDN | `cdn` | `https://api.kbsfdxc.com` |

### 档位与计费示例

- [速度和价格函数](https://www.krill-code.com/assets/speedTier-OIh3I8rh.js)按名称末尾的 `-ultrafast`、`-fast`、其他识别 Ultrafast、Fast、Standard。中间的 `-fast-260128` 不算 Fast。每档都有独立价格行，无需再乘速度倍数。供应商角标按当前搜索、档位、类型和渠道分组计数。
- 价格为十进制字符串，也接受 JSON 数值。公开线路价 = 行单价 × 对应线路倍率，试算价再乘所选试算倍率。保留显式 0，缺价显示未知。例 `gpt-6.3-astra` 输入价 4，全球线路 0.20，得到 $0.80/M。[官网原价标注](https://www.krill-code.com/assets/officialPrice-xh4hq9c4.js)对这一系列的参考原价另有换算，不应再次折减公开单价。
- 谷时窗口取北京时间零点起的分钟数，按请求完成时刻计价。开始大于结束时跨到次日。例 `deepseek-v4.1-flash` 的 720–840 和 1080–540 分别对应 12:00–14:00、18:00–次日 09:00，谷时输入、缓存读、输出分别为 $1、$0.02、$4 每百万 Tokens。公开响应没有说明谷时和长上下文规则重叠时的优先级，客户端分别列出。
- 图片 `gpt-image-2` 为 `image + request`，$0.04/request。`gpt-image-2.6-flare` 为 `image + token`，按 Token 展示。音效 `gpt-sound` 实测为 `model_type=image, modalities=audio, billing_mode=duration`，单价 $0.02/秒，归入图片筛选。
- [视频合并规则](https://www.krill-code.com/assets/api-32Yh6QFR.js)只合并有同名基型的 `video` 行。名称为 `<基型>-<分辨率>` 表示不含参考视频，末尾再带 `-video` 表示含参考视频，按 480p、720p、1080p、4k 排列。每档使用该行自己的线路倍率和单价，`token` 取 `output_token_price`，其余按 `billing_mode` 取 `request_price_usd`。例如 `doubao-seedance-2-0-260128-1080p` 为 $51/M，带 `-video` 为 $31/M。缺档不补零，保留 `hw/` 等前缀，图片名中的 `-4k` 不折叠。

### 公开渠道状态

[官网渠道状态](https://www.krill-code.com/app/status)匿名 `GET /api/public/channel-status?hours={24|72|168}`。实测三种时段均返回成功包。Android 分区间各缓存 60 秒，共享 429 冷却，失败时仅可回退到同区间的上次成功结果并标注缓存。响应上限 8 MiB。

- `data.channels[]` 包含 `channel_key, channel, model_name, display_name, provider, current_status, fixed_status?, history[]`。按 `channel` 分组，非空 `fixed_status` 覆盖当前状态和整条历史。1 正常、2 波动、0 异常，其他未知。异常筛选依据当前状态。
- `history[].ts` 无时区时按 UTC 处理，`s` 是状态。以本次快照时间为右端点，24、72、168 小时分别按 1、3、6 小时分为 24、24、28 格。格子左闭右开，最后一格包含截止时刻。格内按异常、波动、正常取最差已知状态，无有效样本为灰色。
- `data.perf[]` 按 `channel_key` 关联。仅用 `throughput_p50_tps` 展示 P50（tok/s），不拿 `throughput_avg_tps` 代替。缓存率 `cache_rate` 乘 100，平均生图耗时 `avg_image_time_ms` 除以 1000 得秒。[网页面板](https://www.krill-code.com/assets/ChannelStatusPanel-Dt2JcJrK.js)将 `ttft_p99_ms` 标为 P90，无法确认实际分位数，Android 省略此项。

### 匿名线路测速

三条线路并发 `GET <BASE_URL>/v1/models`，本次匿名实测均为 HTTP 401。只计请求至响应头的单调时钟耗时，每条线路独立超时 6 秒。200 与预期的 401 可参与推荐，其他 HTTP 状态仍展示，超时和网络错误独立处理。不发起模型推理，401 不影响登录会话。本机 HTTP 往返耗时 ≠ 模型推理首字延迟。复制 HTTPS origin，不含探测路径。仅将本轮最快可达线路的键写入本机 site DataStore 的 `fastest_relay_key`，全部失败保留上次成功选择。「我的」配置助手读取 `SitePreferences.fastestLine`，只接受内置线路或空值。

## 我的与服务中心（2026-12-27 复核）

依据官网[路由入口](https://www.krill-code.com/assets/index-Bb-zgERn.js)、[请求包装](https://www.krill-code.com/assets/api-32Yh6QFR.js)和下列各页面实际调用方。复核只读公开发布物与匿名设置，未用真实账号发码、修改资料或交易。以下是官网客户端使用的契约，业务权限、写入成功回包和地区限制仍需授权联调。相对路径均在 `https://www.krill-code.com`，除 public 外用个人会话 Bearer。只列应用实际需要的字段，响应统一解 `success/code/data`。应用不会把会话、Key、邮件地址或验证码附到 Custom Tabs 链接。

### [账号设置](https://www.krill-code.com/assets/AccountPage-CjNISQ6W.js)

| 操作 | 官网契约 |
| --- | --- |
| 个人资料、安全 | `GET /api/auth/me` 的 `id, name, email, linux_do_email, totp_enabled`。Linux.do 绑定看非空 linux_do_email，[中继邮箱](https://www.krill-code.com/assets/email-B6WlirR4.js)后缀为 @privaterelay.linux.do，需先换绑才能改密。 |
| 换绑邮箱 | `POST /api/auth/change-email/send-code` 传 `{"email":"new@example.org"}`。确认用 `POST /api/auth/change-email` 传 email 和字符串 verification_code，成功重读 me。与登录绑定流程 email-binding 不同。 |
| 改密 | `POST /api/auth/change-password/send-code` 传 `{}`。确认用 `POST /api/auth/change-password`，new_password 至少 6 字符，另带 verification_code 或 old_password 二选一。 |
| 开启两步验证 | `POST /api/auth/totp/setup` 空正文，data.secret 可手动录入验证器，官网还用 otpauth_uri 生成二维码。输入 6 位数字后 `POST /api/auth/totp/enable` 传 `{"totp_code":"012345"}` 并重读 me。关闭交给官网安全页。 |
| 余额告警 | `GET /api/balance-alert` 读取 method、amount、url 和可选 webhook_fail_count、webhook_paused、webhook_last_error。`PUT /api/balance-alert` 传 `{"method":1,"amount":"10.5","url":null}`，返回更新后的设置。method 是整数，0 关闭、1 邮件、2 飞书 / Lark、3 企业微信 / WeCom、4 钉钉 / DingTalk。amount 是非负十进制美元字符串，邮件 url 为空传 null 使用登录邮箱，Webhook 必须 HTTPS。切换渠道清空地址，关闭固定发送 amount="0"、url=null。 |

[匿名设置](https://www.krill-code.com/api/public/auth-settings) 实测 email_verification_required 和 turnstile_enforced 均为 true。两个发码操作经官网 Turnstile，配置站点密钥、强制验证或配置未知时到 `/app/account` 或 `?tab=security` 获取验证码。应用不生成验证令牌。验证码按 6 位数字字符串提交，保留前导零。余额告警可直达 `?tab=alerts`。

### [工单中心](https://www.krill-code.com/assets/TicketsPage-vRd03C3x.js)

- `GET /api/ticket-portal/status` 读取 closed、notice、group_url、group_hint。官网在北京时间 00–08 点限制提交，入口关闭时特殊退款工单由官网处理。
- `GET /api/tickets?page=1&page_size=100`，可选 status、search。items 每项含 id、subject、last_message_at、latest_message_preview、status、unread_user_count。状态为 open、processing、answered、closed。
- `GET /api/tickets/{id}` 返回 ticket 和按时间排列的 messages。消息字段为 id、sender_type（user 为本人）、created_at、body_text、image_data、image_name、recalled_at。官网另有 `GET /api/tickets/{id}/messages/delta?after_id={消息ID}`。
- 新建 `POST /api/tickets` 传 `{"subject":"标题","body_text":"说明","image_data":null,"image_name":null}`，回复 `POST /api/tickets/{id}/messages` 去掉 subject。二者返回线程。文本和单张图片至少一项。官网用 FileReader 生成内联 `data:image/...;base64,...`，页面未调用独立上传接口或 multipart。Android 使用系统照片选择器，不申请存储权限，不向外部图片地址发送请求。单张附件限制 2 MiB，包含附件的工单响应最多 8 MiB，均为本机限制。

### [订单](https://www.krill-code.com/assets/OrdersPage-Diw0vKjE.js)、[拼团大厅](https://www.krill-code.com/assets/GroupBuyHallPage-CtMYrsXD.js)与开票

列表均用 GET，page 从 1 起，page_size 为每页条数，data 返回 items、total。订单和发票[按人民币显示](https://www.krill-code.com/assets/format-D0smw-bc.js)，额度按美元显示。

| 路径 | 关键字段与口径 |
| --- | --- |
| `/api/shop/orders?page=1&page_size=20` | 顶层 total_pay_amount 为累计实付，不能用本页求和替代。项目含 order_no、item_name、status、created_at、original_amount、discount_amount、pay_amount、payment_method、payment_mode、paid_at、fulfilled_at、invoiceable。官网直接展开列表行。 |
| `/api/shop/orders/{order_no}` | 单个订单对象。官网继续支付时另查详情和支付状态，Android 不打开响应中的 pay_url。支付方式有 balance、alipay、wxpay、cloudpay、bank，payment_mode=balance 优先。 |
| `/api/shop/invoices?page=1&page_size=20` | id、title、invoice_no、order_nos、total_invoice_amount、created_at、sent_at、cancelled_at、state（pending / issued / sent / cancelled）。可开票订单跳转 `/app/invoice?order_nos=...`，批量选择从 `/app/orders?tab=orders` 进入。 |
| `/api/shop/group-buys?scope=all&page=1&page_size=20` | role（leader / member）、participated_at、created_at、plan_name、status（open / settled / expired / cancelled）、join_code、member_count、target_member_count、current_effective_quota_usd、next_effective_quota_usd、expires_at。 |
| `/api/shop/group-buys/hall?page=1&page_size=20` | 同一组进度和额度字段，另有 base_quota_usd。参团直达 `/app/group-buys/join/{join_code}`。 |
| `/api/shop/group-buys/{join_code}` | [拼团结果](https://www.krill-code.com/assets/GroupResultPage-DOekTktw.js)中 participants 按 user_id 匹配本人，实际解锁取 actual_effective_quota_usd，不将预计值作为个人结算。 |

### [家庭](https://www.krill-code.com/assets/FamilyPage-JqnH_G1l.js)、[推广返利](https://www.krill-code.com/assets/RebatePage-BbXEb50Y.js)与[摇摇卡](https://www.krill-code.com/assets/LuckyWheelPage-CqvX9JJy.js)

- `GET /api/user/family` 无组时 data 为 null。组含 id、name、my_role、max_people、members、pending_invitations。人数包含待接受邀请。创建 `POST /api/user/family` 传 name。成员含 user_id、email、role、day_spend_usd、week_spend_usd、month_spend_usd。owner 用 `PUT /api/enterprise/members/{user_id}`，只在这次请求带 `X-Enterprise-Id: 家庭组id`，同时传 daily_limit_usd、weekly_limit_usd、monthly_limit_usd，均为 JSON 数字或 null（不限）。官网邀请使用 `POST /api/enterprise/invitations/batch`，含 invites、role 与 Turnstile 流程，交给 /app/family。
- `GET /api/invite/stats` 读取 invite_code、has_inviter、invited_count、total_rebate_usd，推广链接为 `/register?invite={编码后的邀请码}`。未绑定时 `POST /api/invite/bind` 传 `{"invite_code":"..."}`。`GET /api/rebate/balance` 四项为 available_usd、pending_usd、frozen_usd、withdrawn_usd。
- `GET /api/rebate/records?page=1&page_size=10` 读取 items、total，含 amount_usd、tx_type、source_user_email、status、mature_at。`GET /api/withdrawals?page=1&page_size=10` 含 amount_usd、fee_usd、payout_usd、status、created_at。实名提现只从 /app/rebate 发起。
- `GET /api/wheel/summary` 读取 enabled、ticket_count、base_quota_per_spin、tickets（source、expires_at）、progress（bucket 为 plan 或 balance、threshold_usd、accumulated_usd、awarded_tickets）。本轮进度为累积值除以正阈值的余数。`GET /api/wheel/records?page=1&page_size=10` 返回 items、total，含 created_at、prize_key、base_quota_usd、prize_quota_usd、status。抽奖和 pending_reset_choice 领奖交给 /app/wheel。

### [配置助手](https://www.krill-code.com/assets/TutorialPage-DDJjVwWY.js)与外链

登录后以 `GET /api/my/channels` 的 id、name 和 `GET /api/my/model-routes` 的 provider_id、model_name 关联渠道。[教程规则](https://www.krill-code.com/assets/tutorialRoutes-DMYCElSm.js)中 OpenAI 的 Anthropic / OpenAI 兼容地址分别追加 /codex、/codex/v1，国产模型追加 /coding、/coding/v1，其他文本渠道使用根路径、/v1。国产模型仅用全球线路或优化 CDN。配置只用占位 Key，测速推荐取本机 fastest_relay_key。访客目录来自公开价格行的文本模型，按上文公共渠道分组展示。已登录目录只使用实际关联的渠道和模型，排除 codex-auto-review 与媒体模型。

| 客户端 | 地址规则 |
| --- | --- |
| Claude Code、Codex、dsh、Grok Build | Claude Code 使用 Anthropic 基址，后三者使用对应渠道的 /v1 基址。 |
| OpenCode、OpenClaw、Hermes、Cherry Studio | OpenCode 的 Anthropic 供应商也需追加 /v1。其余按渠道的 Anthropic 或 OpenAI 协议选择基址。 |
| Cursor、TRAE SOLO、ZCode、WorkBuddy | Cursor 使用 OpenAI 基址，TRAE SOLO 与 ZCode 的 Max 高可用和 Kiro 使用 Anthropic 基址，WorkBuddy 附加 /chat/completions。 |
| Read Frog、Kiss Translator、沉浸式翻译 | 仅展示国产模型与 Gemini 教程。Read Frog 使用 OpenAI 基址，后两者使用完整 /v1/messages 路径。 |

[商店](https://www.krill-code.com/assets/ShopPage-Bv50WrSB.js)与[商品映射](https://www.krill-code.com/assets/GoodsRenewalPaidNotice-8TjUM5o1.js)确认家宽 IP 为 /app/shop?tab=residential-ip，视觉创作为 /app/draw。官网通知中心的社群入口为 Telegram @krill_ai_service_bot，用户自行联系。支付、开票、实名提现和未确认的写操作都留在浏览器。
