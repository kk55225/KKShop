// Only pass a trusted, locally built RC1, RC2, 1.0.0, 1.2.0, 1.5.0, 1.6.0, 1.6.1, 1.7.0 or 1.8.0 JAR. Both versions share a fresh file in target/.
import { execFileSync, spawn } from "node:child_process";
import { randomUUID } from "node:crypto";
import { once } from "node:events";
import { mkdtempSync, readFileSync } from "node:fs";
import { join, resolve } from "node:path";
import { setTimeout as delay } from "node:timers/promises";
import assert from "node:assert/strict";

if (!process.argv[2])
  throw Error("Usage: node scripts/check-upgrade.mjs path/to/previous.jar");
const cwd = mkdtempSync(resolve("target/upgrade-"));
const java = process.env.JAVA_HOME
  ? join(process.env.JAVA_HOME, "bin", "java")
  : "java";
// RC1 predates the version field on GET /status. Verify the source JAR before boot.
const jarTool = process.env.JAVA_HOME
  ? join(process.env.JAVA_HOME, "bin", "jar")
  : "jar";
execFileSync(
  jarTool,
  ["xf", resolve(process.argv[2]), "META-INF/MANIFEST.MF"],
  { cwd, windowsHide: true },
);
const previous = readFileSync(join(cwd, "META-INF/MANIFEST.MF"), "utf8").match(
  /^Implementation-Version: (\S+)/m,
)?.[1];
assert(
  [
    "1.0.0-RC1",
    "1.0.0-RC2",
    "1.0.0",
    "1.2.0",
    "1.5.0",
    "1.6.0",
    "1.6.1",
    "1.7.0",
    "1.8.0",
  ].includes(previous),
  "Unsupported previous JAR",
);
const key = randomUUID();
let base, token;

async function call(path, body, status = 200) {
  const res = await fetch(base + path, {
    method: body ? "POST" : "GET",
    headers: {
      "Content-Type": "application/json",
      "Idempotency-Key": key,
      Authorization: "Bearer " + (token || ""),
    },
    body: JSON.stringify(body),
  });
  assert.equal(res.status, status, path);
  return res.json().catch(() => null);
}

async function run(jar, demo, test) {
  let log = "";
  const child = spawn(
    java,
    [
      "-jar",
      resolve(jar),
      "--server.port=0",
      "--server.address=127.0.0.1",
      "--spring.config.location=classpath:/application.properties",
      "--spring.datasource.url=jdbc:h2:file:./upgrade;MODE=MySQL;DATABASE_TO_LOWER=TRUE;WRITE_DELAY=0",
      "--spring.datasource.username=sa",
      "--spring.datasource.password=",
      "--shop.demo=" + demo,
      "--shop.lab=true",
      "--shop.redis=false",
      "--shop.rabbit=false",
      "--shop.timeout=30",
      "--shop.bootstrap-password=",
    ],
    { cwd, windowsHide: true, stdio: ["ignore", "pipe", "pipe"] },
  );
  const done = once(child, "exit");
  for (const stream of [child.stdout, child.stderr])
    stream.on("data", (data) => (log += data));
  try {
    for (let n = 0; n < 240; n++) {
      if (child.exitCode !== null) throw Error(log.slice(-1600));
      const port = log.match(/Tomcat started on port (\d+)/)?.[1];
      if (port && log.includes("Started Shop in")) {
        base = "http://127.0.0.1:" + port + "/api/";
        const state = await call("status");
        if (
          state.ready ||
          (jar === process.argv[2] &&
            previous.includes("-RC") &&
            (await call("catalog")).coupons.length)
        ) {
          await test(state);
          return;
        }
      }
      await delay(250);
    }
    throw Error("Timeout during migration");
  } finally {
    child.kill();
    await done;
  }
}
let order, cart, initial;
const stock = async () =>
  (await call("catalog")).goods.find((g) => g.sid === 3).stock;
await run(process.argv[2], true, async (state) => {
  assert.equal(state.version, previous === "1.0.0-RC1" ? undefined : previous);
  token = (await call("session/demo", { login: "buyer" })).token;
  initial = await stock();
  cart = {
    address: "Upgrade QA",
    coupon: null,
    items: [{ sid: 3, qty: 1, cents: 27900 }],
  };
  order = (await call("orders", cart)).id;
  assert.equal(await stock(), initial - 1);
});
const next = "target/kkshop.jar";
await run(next, true, async (state) => {
  assert.equal(state.version, "1.8.1");
  assert.equal(state.lab, true);
  assert.deepEqual(await call("orders/resolve", {}), {
    outcome: "FOUND",
    id: order,
    amount: 27900,
  });
  assert.equal((await call("orders", cart)).id, order);
  assert.equal(await stock(), initial - 1);
  const rows = (await call("orders/page?q=" + order)).rows;
  assert.equal(rows.length, 1);
  assert.equal(rows[0].amount, 27900);
  assert.equal(rows[0].saleId, null);
  await call("orders/" + order + "/cancel", { note: "" });
  assert.equal(await stock(), initial);
});
await run(next, false, async (state) => {
  assert.equal(state.lab, false);
  await call("me", undefined, 401);
  await call("session/demo", { login: "seller" }, 403);
});
console.log(
  "PASS " +
    previous +
    " → current: recovered receipt, original idempotency key, amount, stock, cancellation and demo session isolation",
);
