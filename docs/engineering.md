# 工程与验收

## 数据路径

单个 Spring Boot 进程同时提供静态站点和 JSON 接口。控制器检查登录与角色，交易服务通过 JDBC 在同一数据库事务中修改订单、库存、优惠券和事件。Vite 生成的前端放入 `src/main/resources/static`，所以打包前应先构建前端。

```mermaid
erDiagram
  MEMBER ||--o{ TICKET : holds
  MEMBER ||--o{ PURCHASE : places
  MEMBER ||--o{ PREFERENCE : selects
  CATEGORY ||--o{ PRODUCT : groups
  PRODUCT ||--|{ SKU : offers
  SKU ||--o{ INVENTORY_LOG : tracks
  SKU ||--o{ LINE_ITEM : identifies
  PURCHASE ||--|{ LINE_ITEM : contains
  PURCHASE ||--|{ HISTORY : records
  LINE_ITEM ||--o| FEEDBACK : receives
  MEMBER ||--o{ VOUCHER : owns
  CAMPAIGN ||--o{ VOUCHER : grants
```

## 交易约束

- 金额单位为分。服务端复查上架状态、价格、库存、领券归属和门槛。同一用户的结算串行处理，商品按规格 ID 排序后锁定，扣减还需满足库存条件。任何一项失败都会回滚。
- 同一买家用同一个 `Idempotency-Key` 重试相同请求时返回原订单号。地址、优惠券或商品清单变更会被拒绝。商品名称、价格、图号和规格随订单保存。
- 待支付可转为已支付、已取消或超时关闭。已支付可发货，已发货可确认收货。已支付、已发货或已完成均可申请全单退款。卖家拒绝时恢复原状态，接受后返还库存、撤销销量、释放优惠券。
- 每 30 秒扫描最多 100 笔超时订单。支付时另行检查时限。卖家确认退货代表模拟验收入库。每次变更写入订单历史，列表中的明细和进度采用批量查询。
- 成交图按下单日统计当前待发货、待收货和已完成订单。退款率为已退款笔数除以全部订单数。此口径用于演示，不做财务结算。

## 配置

| 变量 | 默认行为 |
| --- | --- |
| PORT / BIND | 4180 / 127.0.0.1 |
| DB_URL / DB_USER / DB_PASSWORD | 进程内 H2。若接入 MySQL 8.4 请使用新库，保持应用和数据库时区一致 |
| DEMO | true，首次在空用户表中插入 4 个账号、9 笔订单和 1 个领券活动 |
| ORDER_MINUTES | 30，使用正整数 |
| CACHE | false。启用时通过 SPRING_DATA_REDIS_HOST 等配置连接，分类缓存 45 秒，事务提交后失效，连接错误时回查数据库 |
| EVENTS | false。启用时使用 SPRING_RABBITMQ_HOST、SPRING_RABBITMQ_USERNAME 和 SPRING_RABBITMQ_PASSWORD 配置连接 |

RabbitMQ 发布任务每 5 秒尝试发送至持久队列 `kkshop.order.v1`，每批最多 50 条。收到确认后才标记已发送。重试可能导致重复，外接消费者需按 history.id 去重。首次启用也会发送历史未发布记录。默认 Compose 只启动商城和 MySQL，未包含消息消费者。

## 如何复测

运行 `mvn test` 使用隔离的 H2。若设置 `TEST_DB_URL`、`TEST_DB_USER` 和 `TEST_DB_PASSWORD` 则改用专门的**一次性空测试库**。该测试会写订单和账号，不能对日常运行库执行。Windows 的 `scripts/mysql-test.ps1` 可从本地 MySQL 8.4 解压目录启动临时数据库，需要 PowerShell 7、`-Bin` 指向 MySQL bin 目录、`-Scratch` 指向已存在的纯英文临时目录。结束后关闭该实例并保留测试目录以便排错。

| 本地验收 | 预期与实测 |
| --- | --- |
| H2 与 MySQL 8.4.10 | 各通过 9 个 JUnit 测试，含 4 项订单查询与看板回归 |
| 库存并发 | 100 位买家、20 个工作线程争抢 10 件库存，成功 10 笔，剩余 0 |
| 重复操作 | 同一请求提交 16 次产生 1 单，8 次并发取消仅 1 次生效 |
| 交易回滚 | 多规格中一项无货时整单回滚，超时和退款只释放一次 |
| 界面 | Edge 无头模式，1392 × 1000 桌面及 390 × 844 手机视口，手机为布局模拟 |
| 接口 | 校验 108 张本地图片、角色隔离、改密撤销、重试、发货、评价、拒绝及同意退款 |

### 运行整套验收

从根目录执行，需 JDK 21、Maven 3.9、Node.js 22.12 或更高版本。Windows 默认使用已安装的 Edge，Linux 在安装前端依赖后先进入 web 运行 `npx playwright install --with-deps chromium`，再回到根目录。

```sh
npm ci --prefix web
npm run build --prefix web
mvn -B -ntp verify
npm test --prefix web
```

最后一条命令会在单独的随机本机端口启动 H2 演示进程，自动跑完页面、接口和 [201 笔新增订单回归](order-reliability.md)，退出时关闭该进程。日志与测试截图留在 `target`。在 web 目录中设置 `SHOTS=../docs` 可更新展示截图。GitHub Actions 配置见 [verify.yml](../.github/workflows/verify.yml)。本机未运行 Docker、远程 Actions、Redis 或 RabbitMQ 联调。
