# HTTP 接口速查

运行服务后访问 `/api-docs.html` 可离线浏览和试用接口。`/reference/openapi.json` 提供 OpenAPI 3.0.3 合同，构建时校验格式，并由 [ApiContractTest](../src/test/java/shop/ApiContractTest.java) 与 Spring 注册的 HTTP 方法和路径对照。写请求会实际修改当前实例的数据。

统一前缀为 `/api`，请求体使用 JSON。登录返回 `token` 和 `user`，后续请求使用 `Authorization: Bearer <token>`。价格与金额使用整数分。业务冲突通常返回 409，未登录返回 401，角色不符返回 403，错误信息见 `error`。

| 方法和路径 | 角色 | 用途 |
| --- | --- | --- |
| GET /status | 公开 | 返回 demo、lab、guide、ready、status 与 version，初始化完成后 ready 为 true |
| POST /session/register | 公开 | login、password、nickname |
| POST /session/login | 公开 | login、password |
| POST /session/demo | 仅演示 | login 取 buyer、visitor、seller 或 staff |
| GET /me · PUT /me | 登录 | 资料读取或提交 nickname、address，可传 oldPass、newPass |
| POST /logout | 登录 | 撤销当前令牌 |
| GET /catalog | 公开 | categories、goods、coupons、flashSales 与服务器毫秒时间 serverNow。卖家传 ?seller=true 包含下架商品 |
| GET /reviews/{pid} | 公开 | 最近 30 条评价 |
| GET /bag · PUT /bag/{sid} | 买家 | 购物车、收藏和券。更新传 qty、saved |
| POST /claim/{cid} | 买家 | 领取活动券，每人一次 |
| POST /flash-sales | 管理员 | sid、cents、quota、minutes，立即开始。同规格同时只能有一个活动 |
| POST /flash-sales/{id}/stop | 管理员 | 提前停止，保留既有订单 |
| GET /notices | 买家 | 最近 20 条本人通知，返回 event_id、oid、state、created、seen |
| PUT /notices/{id}/seen | 买家 | 按事件编号标记已读，非本人通知返回 404 |
| POST /orders | 买家 | 必传 Idempotency-Key，返回 id |
| POST /orders/resolve | 买家 | 传原 Idempotency-Key，无需请求体。找回原订单或关闭未成单的请求 |
| GET /orders/page | 买家或卖家 | 新版分页，返回 rows 与 nextCursor。买家仅看本人，卖家传 ?seller=true |
| GET /orders | 买家或卖家 | 兼容 RC1 数组返回格式，支持相同查询参数。每次最多 200 笔，以最后一笔 ID 继续 |
| POST /orders/{id}/{action} | 按动作 | body 传 note，见下表 |
| POST /review/{id}/{sid} | 买家 | 完成后提交 stars 和 body，每订单规格一次 |
| POST /guide | 本地检索公开，模型辅助限买家 | 当前需求 query 最长 140 字符，maxCents 可省略，useModel 省略或为 null 时按 false 处理。每个商品只返回一项在售规格 |
| GET /operations/restock | 卖家 | days 为 1 至 60 的整数，默认 14。返回在售规格的两周需求、目标库存和缺口 |
| GET /operations/runtime | 管理员 | 当前 JVM、数据库池与最近 60 秒业务请求统计 |
| GET /lab/runs | 演示模式下的管理员 | 当前进程最近八次实验中本人可见的记录 |
| POST /lab/runs | 演示模式下的管理员 | 启动独立实验，返回带 id 的快照。已有实验时返回 429 |
| GET /lab/runs/{id} | 创建者 | 取得状态、进度、结果与回放明细。无权访问或已淘汰时返回 404 |
| POST /lab/runs/{id}/cancel | 创建者 | 请求停止，轮询快照确认最终状态 |
| GET /operations/report | 管理员 | 只读核对，返回 checks、delivery、cache、transport、checkedAt 和记录数 |
| POST /operations/notices/{id}/retry | 管理员 | 按历史事件编号补发已发布满 60 秒且未送达的通知，不改变订单状态。重复或不符合条件返回 409 |
| GET /operations/overview | 卖家 | 近 60 个自然日的趋势、累计指标、待处理数、销量排行。金额为分，不返回会员和日志 |
| GET /management/log/{section} | 卖家 | stock 为最近 200 条库存流水，audit 为最近 100 条操作记录。其他值返回 400 |
| GET /management/members?after=0 | 管理员 | 会员按 ID 升序，每页至多 50 人，将 next 原样传入 after，next 为空表示结束 |
| GET /management | 卖家 | 兼容旧客户端，返回销量、统计、流水与审计。仅管理员返回会员列表 |
| PUT /goods | 卖家 | id、version、name、detail、cid、art、visible、featured、variants。新建商品 id 和 version 填 0 |
| POST /offers | 管理员 | name、threshold、discount、count、days |
| POST /categories | 管理员 | id、name，新增时 id 填 0 |
| PUT /member/{id} | 管理员 | enabled、kind。修改后撤销会话 |

## 按页查订单

示例请求 `GET /api/orders/page?seller=true&state=PAID&size=10`。请求头携带卖家会话。第二页保留原筛选并附加 `after=<上页 nextCursor>`。结果为 `{"rows":[],"nextCursor":null}` 时没有匹配。只要 nextCursor 为 null 就已到末页。

| 参数 | 约定 |
| --- | --- |
| seller | 默认 false。买家不能切换至卖家范围 |
| state | 留空表示全部，或使用 PENDING、PAID、SHIPPED、DONE、CANCELLED、EXPIRED、REQUESTED、REFUNDED |
| q | 搜索订单编号或下单时的商品名称，最多 80 个字符，URL 编码，% 和 _ 按普通字符处理 |
| size | 1 到 200。新版默认 20，旧接口默认 200，网页默认 10 |
| after | 前一页末笔订单的完整 ID。首屏省略，筛选条件改变后清空，买家不可使用他人的订单定位 |

每笔订单包含 items、events 与 saleId，普通订单的 saleId 为空，不返回总页数。游标无效或分页参数越界返回 400。排序和读写并发边界见[修复记录](order-reliability.md)。

## 提交订单

并发结算名额已满时返回 429，请保留原请求号与请求内容，短暂退避重试。409 表示业务冲突，应先检查响应内容。

请求头 `Idempotency-Key` 长度 12 至 80，允许字母、数字、下划线和短横线。下例以初始商品数据、不使用优惠券为例，实际价格请从目录读取。

```json
{
  "address": "演示收件人 示例路 8 号",
  "coupon": null,
  "items": [{"sid": 1, "qty": 1, "cents": 45900}]
}
```

限时购在同一接口传 `saleId`，从 `catalog.flashSales` 读取该活动的 `id`、`sid` 和 `cents`。只允许一件且不能用券。下例仅适用于新演示库、首场活动仍在进行时。

```json
{
  "address": "演示路 18 号",
  "saleId": 1,
  "coupon": null,
  "items": [{"sid": 5, "qty": 1, "cents": 29900}]
}
```

同一买家用相同请求号重试相同载荷会返回原订单号。改变活动编号、价格或地址需使用新请求号。名额售罄、价格变化、限购或用券冲突返回 409。

## 核对下单结果

在结果未知且买家希望结束等待时，用原会话或同账号新会话向 `POST /api/orders/resolve` 传原请求头 `Idempotency-Key`。此操作会关闭尚未成单的请求。不要把它用于只读轮询。

- `{"outcome":"FOUND","id":"原订单号","amount":3900}` 表示已成单。金额单位为分，状态另查订单。
- `{"outcome":"CLOSED","id":null,"amount":null}` 表示本次未成单。同号提交将返回 409，重新购买应经用户确认并使用新请求号。
- 网络故障、429 或 5xx 时仍待核对，稍后可重复核对。详见[事务与恢复](checkout-recovery.md)。

## 选购和备货

`POST /api/guide` 使用 JSON 请求体。游客可以只传 `{"query":"自习"}`，默认离线。额外指定单件预算的例子为 `{"query":"图书馆自习，不要耳机","maxCents":30000,"useModel":false}`。返回 `topic`、`mode`、`fallback`、`minCents`、`maxCents` 和 `picks`，每项含 `sid`、`cents`、`stock` 和 `reason`。没有合适商品时返回空数组。`useModel=true` 需要买家令牌。`GET /api/status` 的 `guide` 表示配置模式，具体请求实际采用的路径以结果中的 `mode` 为准。

`GET /api/operations/restock?days=14` 返回 `sid`、`stock`、`recent`、`previous`、`target`、`gap`。两周区间和计算方法见[导购与备货说明](shopping-guide.md)。

## 启动交易实验

`POST /api/lab/runs` 示例。须同时开启 `DEMO` 和 `LAB`，关闭时所有实验接口均返回 403。策略数组允许 1 至 3 个不同枚举，按给定顺序执行。详见[实验边界](trade-lab.md)。

```json
{
  "buyers": 240,
  "stock": 80,
  "parallelism": 12,
  "scenario": "RETRY",
  "strategies": ["CONDITIONAL", "LOCK", "VERSION"]
}
```

`scenario` 可选 `NORMAL`、`ROLLBACK`、`RETRY` 或 `REDELIVER`。启动后用返回的 `id` 查询。`completed` 的目标为买家数乘以策略数，状态由 `RUNNING` 变为 `DONE`、`CANCELLED` 或 `FAILED`。只有完成的实验可在页面导出。时间字段后缀 `Us` 表示微秒。

## 操作订单

| 动作 | 操作者 | note |
| --- | --- | --- |
| pay、cancel、finish | 买家 | 空串 |
| refund | 买家 | 申请理由 |
| ship | 卖家 | 物流单号 |
| accept | 卖家 | 空串 |
| reject | 卖家 | 拒绝理由 |

卖家指 STAFF 或 ADMIN。商品 variants 数组的每项包含 sid、spec、cents、stock、original。新增规格 sid 与 original 填 0，编辑时 original 为读取时的库存。完整请求示例见 [接口验收脚本](../web/api-test.mjs)。
