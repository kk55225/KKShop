// CI runs this twice with the same request key, on either side of an app restart.
import assert from "node:assert/strict";
import { setTimeout as delay } from "node:timers/promises";

const origin = "http://127.0.0.1:4180/api/";
if (process.env.KKSHOP_TEST_RUN !== "isolated")
  throw Error("Requires a throwaway Compose stack");
async function until(fn, message) {
  for (let n = 0; n < 120; n++) {
    if (await fn()) return;
    await delay(1000);
  }
  throw Error(message);
}
await until(async () => {
  try {
    const info = await (await fetch(origin + "status")).json();
    return info.demo && info.ready;
  } catch {
    return false;
  }
}, "Shop did not become ready");
const offline = process.argv[2] === "--offline",
  restored = process.argv[2] === "--restored";
const expected = restored ? process.argv[3] : process.argv[2];
let token = "";
async function api(path, body) {
  const reply = await fetch(origin + path, {
    method: body ? "POST" : "GET",
    headers: {
      "Content-Type": "application/json",
      "Idempotency-Key":
        offline || restored ? "compose-recovery-test" : "compose-restart-test",
      Authorization: "Bearer " + token,
    },
    body: JSON.stringify(body),
  });
  assert.equal(reply.status, 200, path);
  return reply.json();
}
const admin = (await api("session/demo", { login: "seller" })).token;
token = (await api("session/demo", { login: "buyer" })).token;
const { goods, categories } = await api("catalog");
assert.equal(categories.length, 6);
const { sid, cents } = goods.find((item) => item.sid === 3);
const { id } = await api("orders", {
  address: "Compose QA",
  items: [{ sid, cents, qty: 1 }],
});
if (offline) {
  const list = await api("notices");
  assert(!list.some((n) => n.oid === id));
  token = admin;
  const report = await api("operations/report");
  assert.equal(report.transport, "RabbitMQ");
  assert(report.delivery.pending > 0);
  assert(report.cache.errors > 0);
  assert(report.checks.every((c) => c.errors === 0));
  console.log(id);
} else {
  if (expected)
    assert.equal(id, expected, "Order did not survive restart or outage");
  await until(
    async () => (await api("notices")).filter((n) => n.oid === id).length === 1,
    "Expected a single order notification",
  );
  token = admin;
  const report = await api("operations/report");
  assert(report.checks.every((c) => c.errors === 0));
  if (restored) {
    const hitsBefore = report.cache.redisHits;
    await until(async () => {
      await api("catalog");
      const metrics = await api("operations/report");
      return (
        metrics.delivery.pending === 0 && metrics.cache.redisHits > hitsBefore
      );
    }, "Cache and broker failed to recover");
  }
  console.log(id);
}
