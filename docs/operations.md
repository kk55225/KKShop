# 部署、升级和通知恢复

[项目首页](../README.md) · [接口](API.md) · [安全边界](../SECURITY.md)

## 选择运行方式

| 目的 | 启动方式 | 数据位置 |
| --- | --- | --- |
| 快速演示 | Java 21 运行 `java -jar target/kkshop.jar`，或双击解压后的 Windows 启动脚本 | 进程内 H2，退出清空 |
| 观察持久化 | `docker compose up -d --build` | MySQL 8.4 命名卷 |
| 观察异步通知 | 按下文叠加 `compose.events.yaml` | MySQL、RabbitMQ 各用独立卷，Redis 仅作短期缓存 |

默认端口为 4180。等待 `GET /api/status` 返回 `ready: true` 再开始操作。该标记代表应用初始化完成，不检查中间件健康。Windows 快捷脚本明确选择回环地址、内存库和演示模式。自定义配置请直接运行 JAR。

### 初始化非演示账号

使用全新独立 MySQL 库。通过运行环境设置 `DB_URL`、`DB_USER` 和 `DB_PASSWORD`。将 `DEMO` 设为 `false`，首次启动时可以通过私有环境变量 `BOOTSTRAP_ADMIN_PASSWORD` 注入随机密码，至少 12 个字符，UTF-8 不超过 72 字节。请勿将真实值写到仓库、命令行参数或日志里。

- 没有非演示管理员时，提供密码将创建 `admin`。首次登录后从运行配置移除引导密码。后续启动不会重置已有管理员。未提供该变量时，不会自动创建管理员。
- 公开注册只创建买家。演示账号不能登录或使用旧票据。普通账号不受演示开关影响。
- 若历史库中已有名为 `admin` 的普通账号，请先在有权限的受控环境检查冲突。初始化不会将该账号提升为管理员。
- 演示库和非演示库分开保管。关闭演示模式不会清除既有数据。所有版本均只模拟支付、物流和退款。

### 从 RC2 升级

先备份数据库和配置，并在副本做演练。停止旧实例，再使新 JAR 连接副本。保留 V1 至 V3，Flyway 新增 V4 的活动与限购记录和 V5 的通知表。已有普通订单的 `sale_id` 为空。已有演示库不会重新插入商品或限时购，可由管理员自行发布。旧版若已经把历史事件标为已发布，升级后不再自动为那些事件创建通知。需要回退时，使用原 JAR 和对应的升级前备份。

可用 `node scripts/check-upgrade.mjs <可信的RC2.jar路径>` 在已构建的仓库根目录复测。脚本在 `target` 内建立临时 H2 文件，依次用 RC2、当前版本和关闭演示模式的当前版本启动。检查旧请求重试仍返回原 ID 和金额、无多扣库存、取消回补、旧令牌失效。此项使用 H2 文件库。MySQL 验收使用独立空库执行 V1 至 V5。

## 限时购的交易规则

管理员为在售规格设置低于当前售价的活动价、名额和 1 至 10,080 分钟的时长。发布即开始。每个规格同时允许一个有效活动。活动与普通订单共享实物库存，首页展示可购买数为剩余名额与库存两者的较小值。

1. 同一买家先串行检查请求号，核对地址、商品、价格、数量、优惠券与活动 ID。相同请求重试直接返回原单，即使活动已结束。
2. 锁定商品规格，核对上架状态和价格。活动订单只接受一件、一个规格且不使用优惠券。条件更新核对活动 ID、规格、活动价、时间、停止标记和剩余名额。
3. 库存、活动名额、买家占用记录、价格快照、订单和历史在同一个数据库事务里写入。任一步失败全部回滚。活动结算保留购物袋中的原商品。
4. `sale_claim` 以活动和买家为联合主键。取消、超时关闭或同意退款时释放占用并回补名额，活动有效期内可再次参与。已支付、已完成和退款申请中的订单仍占用名额。停止活动不会修改已有订单。

## 可选 Redis 和 RabbitMQ

在本地运行环境为 `KK_REDIS_PASSWORD` 和 `KK_RABBIT_PASSWORD` 分别设置不同的随机值。RabbitMQ 复用数据卷时，请保留首次创建的凭据。默认 Compose 不需要这两个变量。

```sh
docker compose -f compose.yaml -f compose.events.yaml up -d --build
docker compose -f compose.yaml -f compose.events.yaml ps
docker compose -f compose.yaml -f compose.events.yaml exec rabbit rabbitmqctl list_queues name messages consumers
docker compose -f compose.yaml -f compose.events.yaml down
```

最后一条命令用于停止整套服务并保留数据卷。MySQL、Redis 和 RabbitMQ 均不向宿主机开放端口。访问 [本地商城](http://127.0.0.1:4180/) 后，可以核对分类缓存键 `kkshop:v1:categories`。分类缓存 45 秒，事务提交后清除，访问失败时读数据库。缓存不参与库存和金额判断。

### 投递与故障恢复

`history` 同时记录订单进度和待投递事件。每轮最多处理 100 条，轮次之间间隔 1.5 秒。默认模式直接写入 `order_notice`。开启 `EVENTS` 时，向持久队列 `kkshop.notices.v1` 发送事件编号。代理确认且没有退回时才标记已发布。若连接中断或未确认，后续轮次会重试。发布完成与消费成功分别记录，发布标记不能代表买家已收到通知。

消费者按事件 ID 回查数据库确定买家。通知表以事件 ID 为主键，重复投递保留已读状态。主队列消费失败后最多再试 3 次，耗尽后进入 `kkshop.notices.v1.dead`。只重放来源明确的事件，先修复故障、核对订单与通知记录，再由管理员将对应的原始事件编号作为文本消息重新投递到主队列。应在核实送达后确认对应死信。不要清空整个队列。

```sql
SELECT COUNT(*) AS pending FROM history WHERE published = FALSE;
SELECT h.id, h.state, h.created FROM history h
LEFT JOIN order_notice n ON n.event_id = h.id
WHERE h.published = TRUE AND n.event_id IS NULL
ORDER BY h.id LIMIT 50;
```

第二条查询也会看到传输中的事件和旧版已发布记录。结合队列状态与时间判断。多个实例可能重复发布，本项目保证同一事件只产生一条可见通知。演示模式默认单实例。异步投递允许短暂延迟，订单详情中的进度可立即查看。

### 验证边界

本地运行了 H2、MySQL 8.4.10、Edge 浏览器和跨版本 H2 回归。模拟了代理拒绝及消息退回。可选全栈由 [Compose 验收工作流](../.github/workflows/compose.yml) 检查缓存键、队列、通知和应用重启后的同键重试。当前机器没有 Docker，远端结果仍待验证。
