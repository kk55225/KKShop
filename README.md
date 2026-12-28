# KKShop

[English](README_EN.md) · [发布指南](docs/release.md) · [HTTP 实测](docs/http-load.md) · [技术选型与路线](docs/architecture.md) · [订单回归实录](docs/order-reliability.md) · [接口速查](docs/API.md) · [架构与测试](docs/engineering.md) · [素材来源](THIRD_PARTY.md) · [安全说明](SECURITY.md)

一套能在本机走完整个交易流程的中文商城。你可以在买家端领券、选规格、提交订单，再去卖家端发货、处理售后，最后对照库存流水与成交趋势核对结果。

**Java 21 · Spring Boot 4 · Vue 3 · TypeScript · MySQL 8.4 / H2 · MIT**

**v1.2.0**　买家可独立结算限时购，卖家可检查六项交易数据、追踪未送达通知和发起补发。一个 JAR 包含商城、卖家中心与离线 Swagger UI。

| 可以复现的问题 | 本地验证结果 |
| --- | --- |
| [24 个真实 HTTP 会话重复提交](docs/http-load.md) | 72 次逻辑提交生成 12 笔有效订单，取消后库存与名额全部恢复 |
| [交易账目被改错](src/test/java/shop/ReconciliationTest.java) | 测试主动写入六类不一致，均能定位。仅报告差异，业务记录保持原样 |
| [60 位买家抢 7 份活动名额](src/test/java/shop/FlashSaleTest.java) | 成功 7 单，库存减少 7 件，活动名额归零 |
| [同一事件并发投递 12 次](src/test/java/shop/OrderInboxTest.java) | 只生成一条通知，再次投递保留已读状态 |
| [5 万单中的深分页](docs/benchmark.md) | 从第 45,001 笔开始读取 20 个订单号，MySQL 本机中位耗时从 6.656 ms 降至 1.054 ms |
| [订单落到第 200 笔之后](docs/order-reliability.md) | 卖家仍可搜索、发货，买家可核对运单 |

![商城首页，含自绘商品插画与分类筛选](docs/shop.png)

## 快速体验

**Windows 体验包**　准备 Java 21，解压后双击 `KKShop-start.cmd`。脚本使用 4188 端口，打开[买家首页](http://127.0.0.1:4188/)、[卖家中心](http://127.0.0.1:4188/seller)或[离线接口文档](http://127.0.0.1:4188/api-docs.html)。

**从源码运行**　默认端口为 4180。请准备 JDK 21、Maven 3.9 和 Node.js 22.12+，在仓库根目录运行以下命令。

```sh
npm ci --prefix web
npm run build --prefix web
mvn -B -ntp verify
java -jar target/kkshop.jar
```

打开 [买家首页](http://127.0.0.1:4180/)，点击右上角登录，选择「体验买家」。另开一个独立标签页访问 [卖家中心](http://127.0.0.1:4180/seller)，选择「体验卖家」。会话按标签页保存，若新页继承了登录状态，可使用隐私窗口。

> 默认只监听本机。演示入口允许直接取得管理员身份。请填写虚构资料，勿暴露到公网。支付、退款与物流均为模拟操作。默认 H2 数据随进程退出而清空。

### 在卖家端核对账目

选择「体验卖家」→「交易核对」。页面会在同一数据库快照中逐项检查库存流水、成交件数、订单金额、限购名额、优惠券占用和最新订单状态。默认不会改写交易数据。管理员可为发布超过 60 秒且仍未送达的通知发起补发。

![交易核对与通知投递](docs/operations.png)

[离线接口文档截图](docs/api-docs.png) · [接口参数](docs/API.md) · [补发与核对口径](docs/operations.md)

### 两分钟体验限时购

1. 在新演示库用「体验买家」登录，首页选择双色迷你键盘的「立即抢购」。普通售价 369 元，活动价 299 元，免运费。
2. 填写虚构地址并确认。订单会标为「限时购」。在「我的订单」取消，回首页核对名额恢复。打开「通知」可以定位到刚才的订单。
3. 在另一会话以「体验卖家」进入「限时购」，选择尚未参与的商品规格，设置价格、总量和持续时间。发布后刷新买家首页，尝试购买或提前停止活动。

[手机结算](docs/sale-phone.png) · [订单通知](docs/notices.png) · [通知定位](docs/sale-order.png) · [活动管理](docs/sales.png) · [交易约束与消息恢复](docs/operations.md)

### 一次能核对金额的演示

1. 领取新客礼遇券，选购一件雾绿的弧形降噪耳机，加入购物袋。
2. 在购物袋填写示例地址，选择满 199 减 20 的券。商品 459 元，免运费，实付应为 **439 元**。
3. 提交订单并模拟支付。卖家点击「经营概览」中的「去发货」，凭订单号找到这笔订单，填写演示运单号。
4. 买家刷新「我的订单」，确认收货并评价。也可申请退款，卖家确认退货后，在「库存流水」中核对数量恢复。

[商品详情](docs/detail.png) · [手机首页](docs/phone.png) · [订单处理](docs/orders.png) · [手机发货](docs/fulfillment-phone.png)

![卖家可查看近 7 天或 30 天的成交、销量排行与库存预警](docs/seller.png)

## 它解决了什么

| 场景 | 实现 |
| --- | --- |
| 商品体验 | 6 类、36 件商品、72 个规格与 108 张本地插画。可按价格、库存、销量筛选，支持收藏、最近浏览与规格切换 |
| 限时购 | 每个活动每人一件，独立结算。活动名额与商品库存分别校验，失败整单回滚 |
| 订单通知 | 买家查看最近 20 条动态，点击定位并标记已读。消息中只传历史事件编号 |
| 结算 | 服务端计算金额，满 99 元免运费。提交时核价、锁库存、绑定优惠券并保存商品快照 |
| 异常恢复 | 重复提交返回原订单。取消、超时和同意退款时回库并释放券，已过期的券无法再使用 |
| 店铺管理 | 新建商品、上下架、修改规格、推荐位、库存调整、发券、分类、操作记录和角色管理 |
| 工程验证 | 并发抢购与重试测试、接口验收、桌面与窄屏浏览器测试、数据库迁移、Docker 和 GitHub Actions 配置 |

## 验证关键路径

完成构建后，在根目录执行 `npm test --prefix web`。测试会临时启动一个隔离实例，在浏览器中下单和发货，然后跨页检查订单。Windows 使用 Edge，Linux 的浏览器安装方式见[工程说明](docs/engineering.md)。

| 需要验证的行为 | 可运行的证据 |
| --- | --- |
| 限时购、通知与移动端 | [浏览器验收](web/sale-test.mjs) · [投递确认测试](src/test/java/shop/OrderRelayTest.java) |
| 演示开关与跨版本升级 | [身份边界](src/test/java/shop/AccountPolicyTest.java) · [RC2 升级脚本](scripts/check-upgrade.mjs) |
| 重复提交与库存争抢 | [CheckoutTest](src/test/java/shop/CheckoutTest.java) |
| 同一时间的多笔订单、同日汇总、查看权限 | [OrderQueryTest](src/test/java/shop/OrderQueryTest.java) |
| 较早的待发货订单可以被搜到并处理 | [浏览器和接口回归](web/order-regression.mjs) |

## 保留演示数据

安装 Docker Compose v2 后在根目录执行 `docker compose up -d --build`。先停止占用 4180 的本地 JAR。数据库在内部网络，首次运行将随机凭据与数据存入独立命名卷。`docker compose down` 停止服务并保留卷。不要单独删除凭据卷。

非演示账号初始化、RC2 与 1.0.0 升级、可选中间件与验证边界见[部署和恢复说明](docs/operations.md)。本地已完成双库回归和浏览器验收，Docker 全栈及远端 Actions 结果需在具备相应服务的环境核验。

也可以为 JAR 配置 `DB_URL`、`DB_USER`、`DB_PASSWORD`，连接一个**空的独立 MySQL 库**。应用会自动执行 Flyway 迁移。从 RC2 或 1.0.0 升级请先在备份副本演练。早期不同表结构的商城不在迁移范围内，切勿直接连接业务库。

## 开发入口

- `web/App.vue` 负责买家界面，`web/Admin.vue` 负责后台，`web/Orders.vue` 共用订单视图。开发时保持后端运行，另执行 `npm run dev --prefix web`。
- `src/main/java/shop` 包含会话、目录、交易、缓存与事件发布。`src/main/resources/db/migration` 保存数据库版本。
- [工程说明](docs/engineering.md) 包含数据关系、状态流转、环境变量、验收命令和限制。
- [发布工作流与草稿检查](docs/release.md) · [并发验收原始结果](docs/http-load.json)
- [贡献指南](CONTRIBUTING.md) · [更新记录](CHANGELOG.md) · [许可](LICENSE)

本项目适用于学习、作品展示和本地二次开发。部署真实店铺前，请阅读[安全说明](SECURITY.md)。
