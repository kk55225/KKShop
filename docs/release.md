# 发布 KKShop

[项目首页](../README.md) · [迭代记录](versions.md) · [变更记录](../CHANGELOG.md) · [发布工作流](../.github/workflows/release.yml)

## 版本 1.6.1

推荐的 GitHub 项目简介

> Java 21 + Vue 3 双端商城。离线中文导购，可选千问或 Ollama。可视化对照三种库存扣减策略，复现回滚、幂等重试与通知重投。

可选主题为 `java`、`spring-boot`、`vue3`、`typescript`、`mysql`、`redis`、`rabbitmq`、`ecommerce`、`playwright`。

### 1. 选择发布源

优先使用带 Git 历史的本地仓库。打包目录中的 Windows 体验包、JAR、测试数据库、临时日志与凭据都不进入 Git。源码 ZIP 适合下载阅读或从零构建，不携带本机仓库配置与提交历史。

创建一个空 GitHub 仓库，按需要选择公开范围。第一次关联时用实际地址替换下方的占位符。已有远端时先核对 `git remote -v`，不要覆盖已有仓库。

```sh
git status --short --branch
git remote -v
git remote add origin https://github.com/OWNER/KKShop.git
git push -u origin main
```

主分支会携带已有提交。旧版本可通过[迭代记录](versions.md)查看，保留已有历史，不为缺失的版本号补造提交。下文只推送当前正式标签，避免同时触发其他版本的工作流。

### 2. 检查 Actions

| 工作流 | 检查内容 |
| --- | --- |
| Verify | 前端锁文件安装、npm 高危依赖检查、OpenAPI 生成、JUnit、独立 MySQL、并发 HTTP 测试、浏览器验收、导出文件复核 |
| Compose integration | 容器启动、缓存键、消息队列、应用重启、Redis 与 RabbitMQ 停机和恢复、k6 读取验收 |
| Prepare release | 版本和标签一致性、复用前两项工作流、Windows 打包、校验哈希、生成草稿 |

在 main 上先看前两项的实际结果。项目支持直接启动 JAR，容器测试独立运行。若工作流失败，查看具体步骤，修复并重新验证。不要通过移除检查来获取通过状态。

### 3. 创建发布草稿

确认 `git rev-parse HEAD` 与 `git rev-list -n 1 v1.6.1` 相同，且该提交通过检查。推送本地标签会触发同一提交的全套检查。远端如果已存在同名标签，先核对指向，勿强制覆盖。

```sh
git push origin v1.6.1
```

工作流仅在最后的草稿任务申请仓库内容写权限。两个验收工作流成功后，它会取出经过验证的 JAR，在 Windows runner 生成两个 ZIP 和 SHA-256 清单，再通过 GitHub CLI 创建 **Draft Release**。手动触发 Prepare release 时需要选择对应版本标签。

发布者在 GitHub Releases 里检查草稿、附件和版本说明，确认后点 Publish release。代码的公开范围由 GitHub 仓库可见性决定，即使 Release 仍是草稿，已推送到公开仓库的源码与历史也公开可见。

### 4. 验证附件

| 文件 | 用途 |
| --- | --- |
| KKShop-1.6.1-source.zip | Git 提交导出的完整源码 |
| KKShop-1.6.1-Windows.zip | Java 21 环境下运行。解压后双击 KKShop-start.cmd |
| KKShop-1.6.1-SHA256SUMS.txt | 两个 ZIP 与解压出的 JAR 的 SHA-256 |

将三个文件放在同一目录并解压 Windows 包。Linux 可执行 `sha256sum -c KKShop-1.6.1-SHA256SUMS.txt`。PowerShell 可逐个运行 `Get-FileHash -Algorithm SHA256 文件名` 对照清单。不同 runner 的打包时间与构建环境会影响字节，校验时使用同一批附件。

## 版本说明

1.6.1 的草稿正文来自源码包中的 [RELEASE-v1.6.1.md](RELEASE-v1.6.1.md)。将来若没有对应版本的说明文件，工作流使用自动生成的说明。

### 发布前复核

- 在 `/?view=guide` 测试自然语言筛选和变体对比，核对离线模式无需密钥。卖家后台可按周期查看备货建议。
- 在 `/lab` 选择「体验卖家」，对照三种扣库策略。四个场景使用独立 H2，支持回放、JSON 与 CSV 导出。
- 使用 `node scripts/check-lab.mjs docs/lab-sample.json` 离线核对每笔成交。在卖家中心查看最近 60 秒 API、堆内存和连接池情况。
- 延续此前交易功能。卖家管理员可以按需检查库存、销量、金额、优惠券、活动名额和订单状态。
- 超时未送达的通知可受控补发。重复操作受约束，补发写入操作记录。
- 提供结算并发保护、两级分类缓存、离线 Swagger UI 和 HTTP 压力测试脚本。
- Windows 快捷启动使用 4196，JAR 和 Compose 默认使用 4180。旧库升级前先备份，见[部署说明](operations.md)。
- 仅用于本机演示与学习。支付、退款和物流均为模拟，禁止将演示管理员入口暴露到公网。
