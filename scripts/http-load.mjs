// Launch only through scripts/mysql-test.ps1 -HttpLoad or the dedicated CI service.
import { spawn } from "node:child_process";
import { once } from "node:events";
import { randomUUID } from "node:crypto";
import { setTimeout as sleep } from "node:timers/promises";
import { writeFileSync } from "node:fs";
import { join, resolve } from "node:path";
import assert from "node:assert/strict";
import { performance } from "node:perf_hooks";

const env = process.env;
if (
  env.KKSHOP_LOAD !== "disposable" ||
  !/^jdbc:mysql:\/\/127\.0\.0\.1:\d+\/kkshop_test\?/.test(env.TEST_DB_URL || "")
)
  throw Error("Use the dedicated throwaway MySQL wrapper.");
const jar = resolve("target/kkshop.jar");
const proc = spawn(
  join(env.JAVA_HOME, "bin", "java"),
  [
    "-jar",
    jar,
    "--spring.config.location=classpath:/application.properties",
    "--server.address=127.0.0.1",
    "--server.port=0",
    "--shop.demo=true",
    "--shop.redis=false",
    "--shop.rabbit=false",
    "--shop.timeout=30",
    "--shop.checkout-capacity=12",
  ],
  {
    windowsHide: true,
    stdio: ["ignore", "pipe", "pipe"],
    env: {
      ...env,
      SPRING_DATASOURCE_URL: env.TEST_DB_URL,
      SPRING_DATASOURCE_USERNAME: env.TEST_DB_USER,
      SPRING_DATASOURCE_PASSWORD: env.TEST_DB_PASSWORD,
    },
  },
);
let logs = "",
  base;
const closed = once(proc, "exit");
for (const stream of [proc.stdout, proc.stderr])
  stream.on("data", (b) => (logs += b));
const report = { database: "MySQL", slots: 12, reads: [] };
async function request(path, token, body, key) {
  const start = performance.now();
  const resp = await fetch(base + path, {
    method: body ? "POST" : "GET",
    signal: AbortSignal.timeout(12000),
    headers: {
      "Content-Type": "application/json",
      Authorization: "Bearer " + (token || ""),
      ...(key ? { "Idempotency-Key": key } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  });
  const text = await resp.text();
  return {
    code: resp.status,
    bytes: Buffer.byteLength(text),
    data: text ? JSON.parse(text) : null,
    ms: performance.now() - start,
  };
}
async function ok(...args) {
  const r = await request(...args);
  assert.equal(r.code, 200, args[0] + " returned " + r.code);
  return r.data;
}
async function workers(count, concurrency, fn) {
  let n = 0;
  const result = [];
  const jobs = Array.from({ length: concurrency }, async () => {
    while (n < count) {
      const i = n++;
      result[i] = await fn(i);
    }
  });
  await Promise.all(jobs);
  return result;
}
function stats(data) {
  const sorted = data.map((r) => r.ms).sort((a, b) => a - b);
  const pct = (q) =>
    Number(sorted[Math.ceil(sorted.length * q) - 1].toFixed(2));
  return {
    requests: sorted.length,
    p50ms: pct(0.5),
    p95ms: pct(0.95),
    p99ms: pct(0.99),
    unexpected: data.filter((r) => r.code !== 200).length,
  };
}
try {
  for (let i = 0; i < 240; i++) {
    if (proc.exitCode !== null)
      throw Error("Load process stopped before becoming ready.");
    const port = logs.match(/Tomcat started on port (\d+)/)?.[1];
    if (port && logs.includes("Started Shop in")) {
      base = "http://127.0.0.1:" + port + "/api/";
      const state = await ok("status");
      if (state.ready) {
        report.version = state.version;
        break;
      }
    }
    await sleep(250);
  }
  assert(report.version);
  assert.match(
    logs,
    /Database: jdbc:mysql:\/\/127\.0\.0\.1:\d+\/kkshop_test/,
    "Expected a disposable MySQL instance",
  );
  const admin = (await ok("session/demo", null, { login: "seller" })).token;
  const users = await workers(
    24,
    4,
    async (i) =>
      (
        await ok("session/register", null, {
          login: "load_" + i,
          nickname: "QA",
          password: randomUUID(),
        })
      ).token,
  );
  const catalog = await ok("catalog");
  const sale = catalog.flashSales[0];
  assert.equal(sale.remaining, 12);
  const checkout = {
    saleId: sale.id,
    items: [{ sid: sale.sid, cents: sale.cents, qty: 1 }],
    address: "Load QA",
  };
  const attempts = [];
  const keys = users.map(() => randomUUID());
  const orders = await workers(72, 24, async (i) => {
    const k = i % 24;
    for (let retry = 0; retry < 12; retry++) {
      const r = await request("orders", users[k], checkout, keys[k]);
      attempts.push(r);
      if (r.code === 429) {
        await sleep(20 * (retry + 1));
        continue;
      }
      if (r.code === 409) {
        assert.match(r.data.error, /售罄/);
        return null;
      }
      assert.equal(r.code, 200);
      return r.data.id;
    }
    throw Error("Retry budget exhausted");
  });
  for (let n = 0; n < 24; n++)
    assert.equal(new Set([orders[n], orders[n + 24], orders[n + 48]]).size, 1);
  const winners = new Set(orders.filter(Boolean));
  assert.equal(winners.size, 12);
  assert.equal(orders.filter(Boolean).length, 36);
  const after = (await ok("catalog")).flashSales[0];
  assert.equal(after.remaining, 0);
  assert.equal(after.stock, sale.stock - 12);
  report.checkout = {
    buyers: 24,
    concurrency: 24,
    submissions: 72,
    attempts: attempts.length,
    throttled: attempts.filter((r) => r.code === 429).length,
    uniqueOrders: winners.size,
    remaining: after.remaining,
  };
  const readOrder = "orders/page?seller=true&size=20";
  const dashboard = "operations/overview";
  // Same seeded shop at the same checkout stage. Compare the report JSON only.
  const legacy = await request("management", admin);
  const overview = await request(dashboard, admin);
  assert.equal(legacy.code, 200);
  assert.equal(overview.code, 200);
  assert.equal(
    overview.data.summary.orders,
    legacy.data.sales.reduce((sum, row) => sum + row.orders_count, 0),
  );
  report.reportBytes = { legacy: legacy.bytes, overview: overview.bytes };
  for (const path of ["catalog", readOrder, dashboard]) {
    await workers(80, 8, () => ok(path, admin));
    for (const concurrency of [4, 16]) {
      const start = performance.now();
      const data = await workers(500, concurrency, async () => {
        const r = await request(path, admin);
        assert.equal(r.code, 200);
        if (path === "catalog") assert.equal(r.data.goods.length, 72);
        else if (path === dashboard) {
          assert.equal(r.data.trend.length, 60);
          assert.equal(r.data.summary.orders, overview.data.summary.orders);
          assert(!("members" in r.data));
        } else assert.equal(r.data.rows.length, 20);
        return { code: r.code, ms: r.ms };
      });
      report.reads.push({
        path,
        concurrency,
        ...stats(data),
        rps: Math.round((data.length * 1000) / (performance.now() - start)),
      });
    }
  }
  for (const id of winners)
    await ok("orders/" + id + "/cancel", users[orders.indexOf(id)], {
      note: "",
    });
  const restored = (await ok("catalog")).flashSales[0];
  assert.equal(restored.remaining, sale.remaining);
  assert.equal(restored.stock, sale.stock);
  const audit = await ok("operations/report", admin);
  assert.deepEqual(
    audit.checks.filter((c) => c.errors > 0),
    [],
  );
  report.checkout.restored = restored.remaining;
  report.balanced = audit.checks.length;
  writeFileSync(
    "target/http-load.json",
    JSON.stringify(report, null, 2) + "\n",
  );
  console.log(JSON.stringify(report));
} finally {
  proc.kill();
  await closed;
  writeFileSync("target/http-load.log", logs);
}
