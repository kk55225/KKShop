export const strategies = {
  CONDITIONAL: {
    name: "条件更新",
    short: "UPDATE",
    note: "把余量校验和扣减放在同一条 SQL 中，影响 0 行代表售罄。",
    sql: "UPDATE inventory SET available = available - 1, rev = rev + 1 WHERE id = 1 AND available > 0",
  },
  LOCK: {
    name: "悲观锁",
    short: "FOR UPDATE",
    note: "先锁定这一行再判断库存。其他买家需要等待当前事务结束。",
    sql: "SELECT available, rev FROM inventory WHERE id = 1 FOR UPDATE",
  },
  VERSION: {
    name: "乐观锁",
    short: "CAS",
    note: "读到旧版本时，条件更新会影响 0 行。回滚后重读，直到成功或确认售罄。",
    sql: "UPDATE inventory SET available = available - 1, rev = rev + 1 WHERE id = 1 AND available > 0 AND rev = ?",
  },
};
export const scenarios = {
  NORMAL: {
    name: "并发抢购",
    hint: "同一批买家争抢一个规格，每人最多买一件。观察不同策略的延迟与版本冲突。",
  },
  ROLLBACK: {
    name: "扣库回滚",
    hint: "每位买家第一次扣减成功后立即回滚，再尝试购买。回滚事务不应占用库存。",
  },
  RETRY: {
    name: "响应丢失",
    hint: "每笔订单提交后，模拟丢失响应，使用相同买家编号再次提交。重试应返回原单。",
  },
  REDELIVER: {
    name: "消息重投",
    hint: "每笔成交向本地通知表投递三次，检查唯一约束能否拦下两次重复写入。",
  },
};
export type Strategy = keyof typeof strategies;
export type Scenario = keyof typeof scenarios;
export type Plan = {
  buyers: number;
  stock: number;
  parallelism: number;
  scenario: Scenario;
  strategies: Strategy[];
};
export type Sale = {
  sequence: number;
  buyer: number;
  remaining: number;
  elapsedUs: number;
  latencyUs: number;
  conflicts: number;
  rolledBack: boolean;
  retried: boolean;
  duplicates: number;
};
export type Result = {
  strategy: Strategy;
  orders: number;
  stock: number;
  rejected: number;
  notices: number;
  rollbacks: number;
  replays: number;
  duplicates: number;
  conflicts: number;
  durationUs: number;
  p50Us: number;
  p95Us: number;
  p99Us: number;
  balanced: boolean;
  sales: Sale[];
};
export type Summary = {
  id: string;
  started: string;
  plan: Plan;
  state: "RUNNING" | "DONE" | "FAILED" | "CANCELLED";
};
export type Run = Summary & {
  completed: number;
  message: string;
  results: Result[];
};
export const ms = (us: number) => (us / 1000).toFixed(us < 10000 ? 2 : 1);
export const states = {
  RUNNING: "运行中",
  DONE: "已完成",
  FAILED: "失败",
  CANCELLED: "已停止",
};
export function download(run: Run, csv: boolean) {
  const columns = [
    "strategy",
    "sequence",
    "buyer",
    "remaining",
    "elapsedUs",
    "latencyUs",
    "conflicts",
    "rolledBack",
    "retried",
    "duplicates",
  ];
  const data = csv
    ? "\ufeff" +
      [
        columns.join(","),
        ...run.results.flatMap((r) =>
          r.sales.map((s) =>
            [
              r.strategy,
              s.sequence,
              s.buyer,
              s.remaining,
              s.elapsedUs,
              s.latencyUs,
              s.conflicts,
              s.rolledBack,
              s.retried,
              s.duplicates,
            ].join(","),
          ),
        ),
      ].join("\r\n")
    : JSON.stringify(
        { engine: "H2", isolation: "READ_COMMITTED", formatVersion: 1, ...run },
        null,
        2,
      );
  const url = URL.createObjectURL(
    new Blob([data], {
      type: csv ? "text/csv;charset=utf-8" : "application/json",
    }),
  );
  const link = document.createElement("a");
  link.href = url;
  link.download = "KKShop-lab-" + run.id.slice(0, 8) + (csv ? ".csv" : ".json");
  link.click();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}
