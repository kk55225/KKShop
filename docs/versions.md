# KKShop 迭代记录

[项目首页](../README.md) · [逐版变更](../CHANGELOG.md) · [发布步骤](release.md) · [跨版本验收](operations.md)

以 **v1.8.1** 作为当前展示版本。历史标签保存在本地完整仓库中，GitHub 上可按提交短号查看旧版。RC1 和 RC2 是从历史提交补标的候选版，标签日期不代表当时曾向公众发布。

| 版本 | 代码定位 | 当时解决的问题 | 如何验证 |
| --- | --- | --- | --- |
| v1.0.0-RC1 | `c7d95c1` | 从商品选择到下单、发货和售后，库存和优惠券怎样跟随订单变化？ | 下单再取消，检查库存与用券状态 |
| v1.0.0-RC2 | `cd5e8a2` | 出现 201 笔新订单后，卖家还能找到旧订单并发货吗？ | [翻页与发货回归记录](order-reliability.md) |
| v1.0.0 | `48f3b11` | 多人抢同一场限时购时，如何同时保证库存、活动名额和个人限购？ | [限时购测试](../src/test/java/shop/FlashSaleTest.java) |
| v1.2.0 | `a18a224` | 交易完成后，怎么找出账目差异和未送达的消息？ | [六项核对](operations.png) · [HTTP 并发实测](http-load.md) |
| v1.5.0 | `8c61384` | 怎样看到每一笔扣库、重试和版本冲突，并独立检查结果？ | [交易实验室](trade-lab.md) · [原始回放](lab-sample.json) · [运行监测](runtime.png) |
| v1.6.0 | `e21d0c8` | 如何把自然语言需求变成能买到的商品，并在规格变化时提醒差价？ | [导购评测](shopping-guide.md) · [备货建议](restock.png) |
| v1.6.1 | `bae7b31` | 游客仅提交一句选购需求，如何保证默认走离线检索？ | [接口约定](API.md) · [游客回归](../web/guide-test.mjs) |
| v1.7.0 | `f8d65d6` | 卖家如何从概览直达业务，买家如何核算整套预算并发现改价？ | [设计核对](review-1.7.md) · [布局回归](../web/layout-test.mjs) |
| v1.8.0 | `209db00` | 断网后如何找回唯一订单或拦住迟到的请求？卖家如何发现编辑冲突？ | [并发设计](checkout-recovery.md) · [浏览器故障回归](../web/recovery-test.mjs) |
| v1.8.1 | `v1.8.1` | Redis 换址后缓存能否恢复命中？ | [容器回归](https://github.com/kk55225/KKShop/actions/workflows/compose.yml) |

## 对照源码

在带完整历史和标签的仓库里运行下列命令。第一条检查各个版本指向，第二条列出最近两版间的提交，第三条只比较业务代码和测试。

```sh
git log --oneline --decorate --tags --no-walk
git log --oneline v1.8.0..v1.8.1
git diff --stat v1.8.0 v1.8.1 -- web src/main/java src/test/java
```

要并排查看旧版，可执行 `git worktree add --detach ../KKShop-review-1.2 v1.2.0`。旧版本依赖与运行方式见各自的 README。使用独立演示数据库，避免多个版本操作同一数据目录。

## 归档与发布

- 源码 ZIP 保存当前版本快照。完整历史可以用 `git bundle create ../KKShop-1.8.1-history.bundle main --tags` 另存，执行 `git bundle verify ../KKShop-1.8.1-history.bundle` 检查引用与对象。
- 在上级目录执行 `git clone -b main KKShop-1.8.1-history.bundle KKShop-restored` 可恢复本地副本。恢复后 `origin` 指向该文件，上传前需重新设置远端地址。
- GitHub 的 Release 是单独的发布记录。建议先推送主分支和 v1.8.1，等自动检查通过后审阅发布草稿。保留本页即可展示历史。需要在远端展示旧标签时，可逐个推送并检查对应工作流。v1.2.0、v1.5.0、v1.6.0、v1.6.1 和 v1.7.0 含自己的发布工作流，推送标签可能另外产生草稿。
- 若为旧版补建 Release，说明补录时间和对应提交，两个 RC 标作预发布，保留 1.8.1 为最新版本。不要移动已有标签或将旧版本标为通过了新版检查。
