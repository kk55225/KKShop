# 订单翻到第 45,001 笔时，数据库读取多少条索引记录？

[项目首页](../README.md) · [基准源码](../src/test/java/shop/PaginationBenchmark.java) · [实际查询](../src/main/java/shop/OrderQuery.java)

## 结果

| 同一买家，按时间及编号倒序取 20 个订单号 | 中位数 | P95 | 主分页查询实际扫描的索引记录 |
| --- | ---: | ---: | ---: |
| 跳过 45,000 笔的 OFFSET | 6.656 ms | 7.837 ms | 45,020 |
| 给定上一页末笔 ID 的游标 | 1.054 ms | 1.662 ms | 20 |

测试使用 Windows、Intel Core i7-13650HX、JDK 21.0.11 和本机 MySQL 8.4.10。计时包含 JDBC 往返和结果列表构造。游标方案还包含通过 ID 查询锚点时间的往返。右侧扫描行数取自分页 SQL 的 EXPLAIN ANALYZE，未计入锚点点查。

## 怎样保证比较公平

1. 为独立买家创建 50,000 笔测试订单，使用确定的 UUID 和时间，每 10 笔共享时间。所有测试行在结束时随事务回滚。
2. 两种查询使用同一份数据、同一个 `purchase_by_member(uid, created, id)` 索引，排序均为 `created DESC, id DESC`。
3. 预先找出上一页末笔 ID，模拟用户已经看过上一页。此准备动作不计时。每轮交替先测哪种查询，分别预热 10 次，再各采样 60 次。每次校验列表的全部编号和顺序。
4. 样本排序后取第 30、31 个值的平均数作为中位数，第 57 个值作为 P95。

执行计划摘录，保留主要节点和实测行数。

```text
Limit/Offset: 20/45000 row(s)
  Covering index lookup on purchase using purchase_by_member (reverse)
  actual time=0.0222..9.69 rows=45020 loops=1

Limit: 20 row(s)
  Filter: uid, created and id
  Covering index range scan on purchase using purchase_by_member (reverse)
  actual time=0.0293..0.0318 rows=20 loops=1
```

OFFSET 需要读取并丢弃前面的结果。游标给出复合索引的范围边界，能从锚点之后开始读取。时间相同时，再通过订单号确定先后。这个设计适合上一页和下一页，随机跳到任意页仍需额外的定位信息。

## 复测

在 PowerShell 7 中运行下面的命令。将示例路径换成本机 MySQL 8.4 的 bin 目录和一个已经存在、路径全英文的临时目录。

```powershell
./scripts/mysql-test.ps1 -Bin C:\mysql\bin -Scratch C:\temp -Benchmark
```

也可设置 `TEST_DB_URL`、`TEST_DB_USER` 和 `TEST_DB_PASSWORD` 指向一次性空 MySQL 测试库，再执行 `mvn -B -ntp test -Dtest=PaginationBenchmark`。本次 URL 启用了 `rewriteBatchedStatements=true` 加速造数。程序初始化表和演示数据，勿使用日常业务库。

**适用边界**　本次结果来自单机单线程、同一事务的热数据。仅计选取订单编号，没有测搜索、订单详情、网络 HTTP、整页渲染、多用户压力或吞吐量。正式 API 还会多取一条判断是否有下一页，并批量查询明细和历史。跨机器的耗时会变化，优先核对返回结果与执行计划。
