# HTTP 接口速查

统一前缀为 `/api`，请求体使用 JSON。登录返回 `token` 和 `user`，后续请求使用 `Authorization: Bearer <token>`。价格与金额使用整数分。业务冲突通常返回 409，未登录返回 401，角色不符返回 403，错误信息见 `error`。

| 方法和路径 | 角色 | 用途 |
| --- | --- | --- |
| GET /status | 公开 | 返回演示开关和运行状态 |
| POST /session/register | 公开 | login、password、nickname |
| POST /session/login | 公开 | login、password |
| POST /session/demo | 仅演示 | login 取 buyer、visitor、seller 或 staff |
| GET /me · PUT /me | 登录 | 资料读取或提交 nickname、address，可传 oldPass、newPass |
| POST /logout | 登录 | 撤销当前令牌 |
| GET /catalog | 公开 | categories、goods、coupons。卖家传 ?seller=true 包含下架商品 |
| GET /reviews/{pid} | 公开 | 最近 30 条评价 |
| GET /bag · PUT /bag/{sid} | 买家 | 购物车、收藏和券。更新传 qty、saved |
| POST /claim/{cid} | 买家 | 领取活动券，每人一次 |
| POST /orders | 买家 | 必传 Idempotency-Key，返回 id |
| GET /orders | 买家或卖家 | 买家仅看本人，卖家传 ?seller=true。最多 200 单，含 items 与 events |
| POST /orders/{id}/{action} | 按动作 | body 传 note，见下表 |
| POST /review/{id}/{sid} | 买家 | 完成后提交 stars 和 body，每订单规格一次 |
| GET /management | 卖家 | 销量、统计、流水与审计。仅管理员返回会员列表 |
| PUT /goods | 卖家 | id、version、name、detail、cid、art、visible、featured、variants。新建商品 id 和 version 填 0 |
| POST /offers | 管理员 | name、threshold、discount、count、days |
| POST /categories | 管理员 | id、name，新增时 id 填 0 |
| PUT /member/{id} | 管理员 | enabled、kind。修改后撤销会话 |

## 提交订单

请求头 `Idempotency-Key` 长度 12 至 80，允许字母、数字、下划线和短横线。下例以初始商品数据、不使用优惠券为例，实际价格请从目录读取。

```json
{
  "address": "演示收件人 示例路 8 号",
  "coupon": null,
  "items": [{"sid": 1, "qty": 1, "cents": 45900}]
}
```

| 动作 | 操作者 | note |
| --- | --- | --- |
| pay、cancel、finish | 买家 | 空串 |
| refund | 买家 | 申请理由 |
| ship | 卖家 | 物流单号 |
| accept | 卖家 | 空串 |
| reject | 卖家 | 拒绝理由 |

卖家指 STAFF 或 ADMIN。商品 variants 数组的每项包含 sid、spec、cents、stock、original。新增规格 sid 与 original 填 0，编辑时 original 为读取时的库存。完整请求示例见 [接口验收脚本](../web/api-test.mjs)。
