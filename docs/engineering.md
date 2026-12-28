# 工程与验收

## 数据路径

单个 Spring Boot 进程同时提供静态站点和 JSON 接口。控制器检查登录与角色，交易服务通过 JDBC 在同一数据库事务中修改订单、库存、优惠券和事件。Vite 生成的前端放入 `src/main/resources/static`，所以打包前应先构建前端。

```mermaid
erDiagram
  MEMBER ||--o{ TICKET : holds
  MEMBER ||--o{ PURCHASE : places
  MEMBER ||--o{ CLOSED_CHECKOUT : closes
  MEMBER ||--o{ PREFERENCE : selects
  CATEGORY ||--o{ PRODUCT : groups
  PRODUCT ||--|{ SKU : offers
  SKU ||--o| STOCK_ORIGIN : reconciles
  SKU ||--o{ INVENTORY_LOG : tracks
  SKU ||--o{ LINE_ITEM : identifies
  PURCHASE ||--|{ LINE_ITEM : contains
  PURCHASE ||--|{ HISTORY : records
  SKU ||--o{ FLASH_SALE : offers
  FLASH_SALE o|--o{ PURCHASE : discounts
  FLASH_SALE ||--o{ SALE_CLAIM : allocates
  PURCHASE ||--o| SALE_CLAIM : reserves
  HISTORY ||--o| ORDER_NOTICE : delivers
  LINE_ITEM ||--o| FEEDBACK : receives
  MEMBER ||--o{ VOUCHER : owns
  CAMPAIGN ||--o{ VOUCHER : grants
```

## 交易约束

- 金额单位为分。服务端复查上架状态、价格、库存、领券归属和门槛。同一用户的结算串行处理，商品按规格 ID 排序后锁定，扣减还需满足库存条件。任何一项失败都会回滚。
- 同一买家用同一个 `Idempotency-Key` 重试相同请求时返回原订单号。地址、优惠券、活动或商品清单变更会被拒绝。商品名称、价格、图号和规格随订单保存。
- 待支付可转为已支付、已取消或超时关闭。已支付可发货，已发货可确认收货。已支付、已发货或已完成均可申请全单退款。卖家拒绝时恢复原状态，接受后返还库存、撤销销量、释放优惠券。
- 每 30 秒扫描最多 100 笔超时订单。支付时另行检查时限。卖家确认退货代表模拟验收入库。每次变更写入订单历史，列表中的明细和进度采用批量查询。
- 成交图按下单日统计当前待发货、待收货和已完成订单。退款率为已退款笔数除以全部订单数。此口径用于演示，不做财务结算。

## 配置

| 变量 | 默认行为 |
| --- | --- |
| PORT / BIND | 4180 / 127.0.0.1 |
| DB_URL / DB_USER / DB_PASSWORD | 进程内 H2。若接入 MySQL 8.4 请使用新库，保持应用和数据库时区一致 |
| DEMO | true，首次在空用户表中插入 4 个账号、9 笔订单、1 个领券活动与 1 个限时购活动 |
| KKSHOP_AI_PROVIDER | offline。可选 qwen 或 ollama，详见[导购配置](shopping-guide.md) |
| KKSHOP_AI_MODEL / KKSHOP_AI_KEY | 模型名可选，百炼密钥只在服务器进程环境中提供。Ollama 模式不转发密钥 |
| KKSHOP_AI_DAILY | 30。单进程按 UTC 日计，0 关闭模型。仅登录买家勾选后可发起模型请求 |
| LAB | true，只有 DEMO 同时开启时实验室才可用，仅管理员可操作。运行监测独立于实验开关 |
| BOOTSTRAP_ADMIN_PASSWORD | 默认留空。关闭演示模式后可一次性初始化管理员，见[部署说明](operations.md) |
| ORDER_MINUTES | 30，使用正整数 |
| CHECKOUT_CAPACITY | 12。单应用实例允许同时进行的结算事务数，需为正整数。没有可用名额时返回 429 |
| CACHE | false。本地分类缓存 3 秒。设为 true 时额外启用 Redis，TTL 45 秒，事务提交后失效，连接失败时读数据库 |
| EVENTS | false。启用时使用 SPRING_RABBITMQ_HOST、SPRING_RABBITMQ_USERNAME 和 SPRING_RABBITMQ_PASSWORD 配置连接 |

默认异步任务直接在数据库中生成通知，无需其他服务。开启 RabbitMQ 后改为传递历史事件编号，代理确认后标记已发布。通知表主键确保同一事件只生成一条通知。详见[部署、重试和恢复](operations.md)。

## 如何复测

运行 `mvn test` 使用隔离的 H2。先构建前端可生成 OpenAPI 文档，未构建时会跳过接口路由对照测试。若设置 `TEST_DB_URL`、`TEST_DB_USER` 和 `TEST_DB_PASSWORD` 则改用专门的**一次性空测试库**。该测试会写订单和账号，不能对日常运行库执行。Windows 的 `scripts/mysql-test.ps1` 可从本地 MySQL 8.4 解压目录启动临时数据库，需要 PowerShell 7、`-Bin` 指向 MySQL bin 目录、`-Scratch` 指向已存在的纯英文临时目录。结束后关闭该实例并保留测试目录以便排错。

| 本地验收 | 预期与实测 |
| --- | --- |
| H2 与 MySQL 8.4.10 | 完整构建后两轮各通过 54 项 JUnit 测试，含数据库集成、代理确认模拟与 37 个 HTTP 操作核对。实验引擎在两轮中均用独立 H2 |
| 经营概览 | 跨闰日窗口、空日期补零、退款与发货状态、会员游标翻页、角色隔离、按需加载 |
| 布局与结算 | 屏宽 320 至 1392 像素的代表性页面、后退与刷新、整套预算和运费边界、卖家改价后买家重新勾选 |
| 智能导购 | 32 条固定验收样例、游客最简请求、模型开关缺省和空值、模拟模型服务的协议与异常回退、同款去重、价格和库存过滤、商品规格与游客登录续接 |
| 卖家备货 | 两个相邻时间窗口的边界值、退款排除、隐藏商品排除、调整时定位相应规格 |
| 交易实验室 | 三种策略分别运行四个场景，验证库存、回滚、响应重试与通知唯一性。另测并发准入、取消、跨账号访问和记录淘汰 |
| 运行监测 | 验证 60 秒窗口、过期数据清理和监测自身、实验室流量排除 |
| 限时购 | 60 个买家争抢 7 份名额，成功 7 单，拒绝 53 单。活动价、限购、停止、过期、退款和回补均有断言 |
| 消息 | 同一事件并发投递 12 次生成 1 条通知，重复投递保持已读。模拟拒绝与退回时保留待投递标记 |
| HTTP 并发 | 24 个买家争抢 12 个名额、3,000 次读取及取消回补见[验收数据](http-load.md) |
| 升级 | 临时 H2 文件分别从 RC1、RC2、1.0.0、1.2.0、1.5.0、1.6.0、1.6.1、1.7.0 启动并升级到 1.8.0，另测 1.8.0 到 1.8.1，验证重复请求、存量订单、取消和旧体验令牌 |
| 库存并发 | 100 位买家、20 个工作线程争抢 10 件库存，成功 10 笔，剩余 0 |
| [断网与卖家冲突](checkout-recovery.md) | 12 轮并发核对、下单前后分别断网、刷新重试、隔离买家、库存冲突与下架过滤 |
| 重复操作 | 同一请求提交 16 次产生 1 单，8 次并发取消仅 1 次生效 |
| 交易回滚 | 多规格中一项无货时整单回滚，超时和退款只释放一次 |
| 界面 | Edge 无头模式，桌面及 360、390 像素宽的手机视口，手机为布局模拟 |
| 接口 | 校验 108 张本地图片、角色隔离、改密撤销、重试、发货、评价、拒绝及同意退款 |

### 运行整套验收

从根目录执行，需 JDK 21、Maven 3.9、Node.js 22.12 或更高版本。Windows 默认使用已安装的 Edge，Linux 在安装前端依赖后先进入 web 运行 `npx playwright install --with-deps chromium`，再回到根目录。

```sh
npm ci --prefix web
npm run build --prefix web
mvn -B -ntp verify
npm test --prefix web
```

最后一条命令会在本机随机端口依次启动演示和非演示进程，自动跑完[32 条导购用例](guide-evaluation.json)、页面、接口、[201 笔新增订单回归](order-reliability.md)、活动通知、[交易回放和离线核对](trade-lab.md)、运行监测与管理员初始化，结束后关闭进程。[分页基准](benchmark.md)与 [旧版升级演练](operations.md)可单独运行。日志与测试截图留在 `target`。在 web 目录中设置 `SHOTS=../docs` 可更新展示截图。[导购验收数据](guide-evaluation.json)由脚本生成，CI 对照新结果检查是否同步。GitHub Actions 配置见 [verify.yml](../.github/workflows/verify.yml)。[Docker、Redis、RabbitMQ 与 k6 集成结果](https://github.com/kk55225/KKShop/actions/workflows/compose.yml)来自 GitHub 托管环境。
