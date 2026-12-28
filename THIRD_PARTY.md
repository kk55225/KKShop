# 商品与依赖来源

## 项目自制内容

本版本的商品名称、文案、定价、规格与库存为演示数据。图形通过 [art.mjs](web/art.mjs) 以基础几何形状、渐变、旋转和阴影组合，使用 Sharp 导出 800 × 800 的 WebP。没有引用原项目的商品照片、品牌图标、第三方商品详情或远端图片链接。首页推荐位直接使用本地商品图，截图由本项目的浏览器测试生成。

[商品清单](web/catalog.json) 与脚本一起定义 36 件商品。`web/public/goods/{编号}-0.webp` 是主图，后缀 1 和 2 分别是替代配色和局部放大图。项目自制代码与图形按仓库 [MIT 条款](LICENSE) 提供。KKShop 是项目工作名称，未进行商标检索或外观权利清查。公开运营前需按目标市场复核名称和外观。

在独立工作副本执行 `npm run art --prefix web` 可重新生成图片和 V2 种子脚本。该操作会覆盖生成文件。已有数据库请保留 V2 原样，后续变更追加新迁移。

## 外部软件

| 用途 | 来源与版本记录 |
| --- | --- |
| 前端 | Vue、Pinia、Element Plus、Apache ECharts、Lucide (`@lucide/vue`) 等见 [锁文件](web/package-lock.json) |
| API 文档 | Swagger UI 5.36.0，构建时从锁定的 npm 包复制本地静态文件及 LICENSE、NOTICE、swagger-ui-bundle.js.LICENSE.txt，位于 JAR 内 static/reference/ |
| 后端 | Spring Boot、Spring Security、Flyway、H2、MySQL Connector/J、Redis 与 AMQP 客户端等见 [pom.xml](pom.xml) |
| 开发和测试 | Sharp、Vite、Playwright、JUnit 及其依赖由包管理器安装 |

各依赖按其自身许可提供。前端生产构建会生成 `THIRD-PARTY.md`，启动后可从站点根目录查看。Windows 包中的 `java-dependencies.sha256` 列出 JAR 内 BOOT-INF/lib 各组件文件名和校验值。后端可用 `mvn dependency:tree` 核对传递依赖，并查阅对应版本包内的许可和声明。对外分发二进制文件或容器前，需单独核对所捆绑组件的再分发条件，尤其是数据库驱动与镜像。
