# KKShop

[English](README_EN.md) · [技术选型与路线](docs/architecture.md) · [订单回归实录](docs/order-reliability.md) · [接口速查](docs/API.md) · [架构与测试](docs/engineering.md) · [素材来源](THIRD_PARTY.md) · [安全说明](SECURITY.md)

一套能在本机走完整个交易流程的中文商城。你可以在买家端领券、选规格、提交订单，再去卖家端发货、处理售后，最后对照库存流水与成交趋势核对结果。

**Java 21 · Spring Boot 4 · Vue 3 · TypeScript · MySQL 8.4 / H2 · MIT**

**1.0.0-RC2**　卖家可以从「待发货」直达处理列表，按订单号、商品名和状态搜索全部历史订单。回归测试在目标订单后再新增 201 笔，核对卖家发货、买家查单与看板统计。

![商城首页，含自绘商品插画与分类筛选](docs/shop.png)

## 快速体验

只需 Java 21 即可运行已构建的 JAR。若从源码开始，请准备 JDK 21、Maven 3.9 和 Node.js 22.12+，在仓库根目录运行以下命令。

```sh
npm ci --prefix web
npm run build --prefix web
mvn -B -ntp verify
java -jar target/kkshop.jar
```

打开 [买家首页](http://127.0.0.1:4180/)，点击右上角登录，选择「体验买家」。另开一个独立标签页访问 [卖家中心](http://127.0.0.1:4180/seller)，选择「体验卖家」。会话按标签页保存，若新页继承了登录状态，可使用隐私窗口。

> 默认只监听本机。演示入口允许直接取得管理员身份。请填写虚构资料，勿暴露到公网。支付、退款与物流均为模拟操作。默认 H2 数据随进程退出而清空。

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
| 结算 | 服务端计算金额，满 99 元免运费。提交时核价、锁库存、绑定优惠券并保存商品快照 |
| 异常恢复 | 重复提交返回原订单。取消、超时和同意退款时回库并释放券，已过期的券无法再使用 |
| 店铺管理 | 新建商品、上下架、修改规格、推荐位、库存调整、发券、分类、操作记录和角色管理 |
| 工程验证 | 并发抢购与重试测试、接口验收、桌面与窄屏浏览器测试、数据库迁移、Docker 和 GitHub Actions 配置 |

## 验证关键路径

完成构建后，在根目录执行 `npm test --prefix web`。测试会临时启动一个隔离实例，在浏览器中下单和发货，然后跨页检查订单。Windows 使用 Edge，Linux 的浏览器安装方式见[工程说明](docs/engineering.md)。

| 需要验证的行为 | 可运行的证据 |
| --- | --- |
| 重复提交与库存争抢 | [CheckoutTest](src/test/java/shop/CheckoutTest.java) |
| 同一时间的多笔订单、同日汇总、查看权限 | [OrderQueryTest](src/test/java/shop/OrderQueryTest.java) |
| 较早的待发货订单可以被搜到并处理 | [浏览器和接口回归](web/order-regression.mjs) |

## 保留演示数据

安装 Docker Compose v2 后在根目录执行 `docker compose up -d --build`。先停止占用 4180 的本地 JAR。数据库在内部网络，首次运行将随机凭据与数据存入独立命名卷。`docker compose down` 停止服务并保留卷。不要单独删除凭据卷。

也可以为 JAR 配置 `DB_URL`、`DB_USER`、`DB_PASSWORD`，连接一个**空的独立 MySQL 库**。应用会自动执行 Flyway 迁移。请勿连接旧版商城或业务库。这里使用新表结构，未包含旧版数据迁移。

## 开发入口

- `web/App.vue` 负责买家界面，`web/Admin.vue` 负责后台，`web/Orders.vue` 共用订单视图。开发时保持后端运行，另执行 `npm run dev --prefix web`。
- `src/main/java/shop` 包含会话、目录、交易、缓存与事件发布。`src/main/resources/db/migration` 保存数据库版本。
- [工程说明](docs/engineering.md) 包含数据关系、状态流转、环境变量、验收命令和限制。
- [贡献指南](CONTRIBUTING.md) · [更新记录](CHANGELOG.md) · [许可](LICENSE)

本项目适用于学习、作品展示和本地二次开发。部署真实店铺前，请阅读[安全说明](SECURITY.md)。
