import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";

const base = process.env.SHOP_URL || "http://127.0.0.1:4180";
if (!/^http:\/\/(127\.0\.0\.1|localhost):\d+$/.test(base))
  throw Error("Local demos only");
async function call(
  path,
  token = "",
  body,
  expected = 200,
  method = body ? "POST" : "GET",
  key = randomUUID(),
) {
  const result = await fetch(base + "/api/" + path, {
    method,
    headers: {
      "Content-Type": "application/json",
      Authorization: "Bearer " + token,
      "Idempotency-Key": key,
    },
    body: JSON.stringify(body),
  });
  assert.equal(result.status, expected, path + " returned " + result.status);
  return result.json().catch(() => null);
}
assert.equal((await call("status")).demo, true);
assert.equal((await fetch(base + "/seller")).status, 200);
const { goods, categories } = await call("catalog");
assert.equal(goods.length, 72);
assert.equal(categories.length, 6);
assert.equal(new Set(goods.map((p) => p.id)).size, 36);
for (const p of goods.filter((_, i) => i % 2 === 0)) {
  for (let i = 0; i < 3; i++) {
    const r = await fetch(base + "/goods/" + p.art + "-" + i + ".webp");
    assert.equal(r.status, 200);
    assert.equal(r.headers.get("content-type"), "image/webp");
    assert.ok((await r.arrayBuffer()).byteLength > 128);
  }
}
const login = "qa_" + randomUUID().replaceAll("-", "");
const password = randomUUID();
const { token } = await call("session/register", "", {
  login,
  password,
  nickname: "测试用户",
});
await call("management", token, undefined, 403);
await call("management", "", undefined, 401);
await call(
  "me",
  token,
  {
    nickname: "测试用户",
    address: "演示地址",
    oldPass: password,
    newPass: password + "x",
  },
  200,
  "PUT",
);
await call("me", token, undefined, 401);
const { token: buyer } = await call("session/login", "", {
  login,
  password: password + "x",
});
const { token: seller } = await call("session/demo", "", { login: "seller" });
const { token: staff } = await call("session/demo", "", { login: "staff" });
const { token: other } = await call("session/demo", "", { login: "visitor" });
await call(
  "flash-sales",
  staff,
  { sid: 3, cents: 10, quota: 1, minutes: 3 },
  403,
);
await call("flash-sales/1/stop", buyer, {}, 403);
await call("notices", seller, undefined, 403);
await call("notices", "", undefined, 401);
await call("categories", staff, { id: 0, name: "权限测试" }, 403);
for (const path of [
  "operations/overview",
  "management/log/audit",
  "management/log/stock",
  "management/members",
]) {
  await call(path, "", undefined, 401);
  await call(path, buyer, undefined, 403);
}
await call("management/members", staff, undefined, 403);
await call("management/log/members", staff, undefined, 400);
await call("management/members?after=-1", seller, undefined, 400);
const users = await call("management/members", seller);
assert(users.rows.length > 0 && users.rows.length <= 50);
assert(users.rows.every((m) => !("passhash" in m) && !("address" in m)));
const report = await call("operations/overview", staff);
assert.equal(report.trend.length, 60);
assert.equal(report.trend.at(-1).date, report.today);
assert(!("members" in report || "audit" in report || "stock" in report));
const info = await call("management", seller);
assert.equal(
  report.summary.orders,
  info.sales.reduce((n, r) => n + r.orders_count, 0),
);
assert.equal(
  report.summary.amount,
  info.sales
    .filter((r) => ["PAID", "DONE", "SHIPPED"].includes(r.state))
    .reduce((n, r) => n + r.total, 0),
);
for (const log of ["stock", "audit"])
  assert.deepEqual(await call("management/log/" + log, staff), info[log]);
assert(info.sales.some((row) => row.dt === info.today));
const p = goods.find((row) => row.stock >= 2 && row.cents >= 19900);
const { sid, cents } = p;
const offer = (await call("catalog")).coupons[0];
await call("claim/" + offer.id, buyer, {});
await call("claim/" + offer.id, buyer, {}, 409);
const cart = {
  address: "演示地址",
  coupon: offer.id,
  items: [{ sid, cents, qty: 1 }],
};
const key = randomUUID();
const { id } = await call("orders", buyer, cart, 200, "POST", key);
assert.equal((await call("orders", buyer, cart, 200, "POST", key)).id, id);
assert.equal((await call("orders", buyer))[0].amount, cents - offer.discount);
const change = (who, action, code = 200) =>
  call("orders/" + id + "/" + action, who, { note: "QA" }, code);
await change(other, "pay", 403);
await change(buyer, "pay");
await change(buyer, "ship", 403);
await change(staff, "ship");
await change(buyer, "finish");
await call("review/" + id + "/" + sid, buyer, { stars: 5, body: "验收通过" });
await change(buyer, "refund");
await change(seller, "reject");
await change(buyer, "refund");
await change(seller, "accept");
await change(seller, "accept", 409);
assert.equal(
  (await call("catalog")).goods.find((row) => row.sid === sid).stock,
  p.stock,
);
assert((await call("bag", buyer)).owned.includes(offer.id));
const draft = {
  id: 0,
  version: 0,
  name: "验收草稿",
  detail: "本地测试",
  cid: 1,
  art: 1,
  visible: false,
  featured: 0,
  variants: [{ sid: 0, spec: "标准", cents: 2000, stock: 5, original: 0 }],
};
await call("goods", staff, draft, 200, "PUT");
assert(
  (await call("catalog?seller=true", staff)).goods.some(
    (row) => row.name === draft.name,
  ),
);
assert(!(await call("catalog")).goods.some((row) => row.name === draft.name));
await call("logout", buyer, {});
await call("me", buyer, undefined, 401);
console.log(
  "PASS 108 images, accounts, permissions, analytics, coupon, retry, sale, review, refund and recovery",
);
