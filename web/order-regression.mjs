// Use check.mjs so all orders live in a throwaway H2 instance.
import { chromium } from "@playwright/test";
import { randomUUID } from "node:crypto";
import { setTimeout as delay } from "node:timers/promises";
import assert from "node:assert/strict";

const base = process.env.SHOP_URL;
assert(
  process.env.KKSHOP_TEST_RUN === "isolated" &&
    /^http:\/\/127\.0\.0\.1:\d+$/.test(base),
  "Use npm test",
);
async function call(path, token, body, expected = 200) {
  const r = await fetch(base + "/api/" + path, {
    method: body ? "POST" : "GET",
    redirect: "error",
    signal: AbortSignal.timeout(10000),
    headers: {
      "Content-Type": "application/json",
      "Idempotency-Key": randomUUID(),
      ...(token ? { Authorization: "Bearer " + token } : {}),
    },
    body: JSON.stringify(body),
  });
  assert.equal(r.status, expected, path);
  const data = await r.text();
  return data ? JSON.parse(data) : null;
}
const login = async (login) =>
  (await call("session/demo", null, { login })).token;
const seller = await login("seller"),
  buyer = await login("buyer"),
  other = await login("visitor");
const { sid, cents, name } = (await call("catalog")).goods.find(
  (item) => item.stock >= 3,
);
const create = (token) =>
  call("orders", token, {
    address: "分页测试 · 虚构地址",
    items: [{ sid, cents, qty: 1 }],
    coupon: null,
  });
const target = (await create(buyer)).id;
await call("orders/" + target + "/pay", buyer, {});
const dashboard = async () => {
  const data = await call("management", seller);
  assert(data.sales.every((x) => /^\d{4}-\d{2}-\d{2}$/.test(x.dt)));
  return data.sales
    .filter((x) => x.state === "PAID")
    .reduce((n, r) => n + r.orders_count, 0);
};
const pendingBefore = await dashboard();
const pageUrl = "orders/page?seller=true";
await call(pageUrl, buyer, undefined, 403);
await call("orders/page?after=" + target, other, undefined, 400);
await call(pageUrl + "&size=201", seller, undefined, 400);
await delay(1100);
for (let n = 1; n <= 201; n++) {
  const { id } = await create(other);
  await call("orders/" + id + "/cancel", other, {});
  if (n === 1) await delay(1100);
  if ([2, 199, 200, 201].includes(n)) {
    assert.equal(await dashboard(), pendingBefore);
    const filtered = await call(pageUrl + "&state=PAID&size=10", seller);
    assert(filtered.rows.some((o) => o.id === target));
    console.log(
      "PASS newer orders=" + n + ", dashboard OK, paid order reachable",
    );
  }
}
const result = await call(
  pageUrl + "&q=" + encodeURIComponent(name) + "&state=PAID",
  seller,
);
assert(result.rows.some((o) => o.id === target));
assert.equal(
  (await call("orders?seller=true&q=" + target, seller))[0].id,
  target,
);
assert.equal((await call("orders/page?q=" + target, other)).rows.length, 0);
const ids = new Set();
let cursor = "";
do {
  const page = await call(pageUrl + "&size=17&after=" + cursor, seller);
  for (const row of page.rows) {
    assert(!ids.has(row.id));
    ids.add(row.id);
  }
  cursor = page.nextCursor;
} while (cursor);
const { sales } = await call("management", seller);
assert.equal(
  ids.size,
  sales.reduce((sum, row) => sum + row.orders_count, 0),
);
assert(ids.has(target) && ids.size > 201);

const browser = await chromium.launch({
  channel: process.platform === "win32" ? "msedge" : undefined,
});
const page = await browser.newPage({ viewport: { width: 1380, height: 960 } });
page.setDefaultTimeout(8000);
const button = (name) => page.getByRole("button", { name, exact: true });
const match = page.locator('[data-order="' + target + '"]');
try {
  await page.goto(base + "/seller");
  await button("体验卖家").click();
  await button("去发货 →").click();
  await match.waitFor();
  await page.screenshot({ path: "../target/fulfillment.png" });
  assert.equal(await page.getByLabel("订单状态").inputValue(), "PAID");
  await button("清除筛选").click();
  await page.getByText("第 1 页 · 本页 10 笔").waitFor();
  await button("下一页").click();
  await page.getByText("第 2 页 · 本页 10 笔").waitFor();
  await button("上一页").click();
  await page.getByText("第 1 页 · 本页 10 笔").waitFor();
  const search = page.getByLabel("搜索订单");
  await search.fill("无此订单");
  await page.getByText("没有符合条件的订单").waitFor();
  await search.fill(target);
  await match.waitFor();
  await page.getByLabel("订单状态").selectOption("PAID");
  await match.waitFor();
  await search.blur();
  await page.screenshot({ path: "../target/lookup.png" });
  await page.setViewportSize({ width: 390, height: 844 });
  assert(
    await page
      .locator("aside nav button")
      .evaluateAll((buttons) =>
        buttons.every((b) => b.scrollWidth <= b.clientWidth + 1),
      ),
  );
  assert(
    await page.evaluate(() => document.body.scrollWidth <= window.innerWidth),
  );
  await page.screenshot({ path: "../target/lookup-phone.png" });
  await match.getByRole("button", { name: "填写单号并发货" }).click();
  await page.locator("textarea").fill("QA-OLDER-ORDER");
  await button("确认").click();
  await page.getByText("没有符合条件的订单").waitFor();
  assert.equal(await dashboard(), pendingBefore - 1);
  const customer = await call("orders/page?q=" + target, buyer);
  assert.equal(customer.rows[0].state, "SHIPPED");
  assert.equal(customer.rows[0].tracking, "QA-OLDER-ORDER");
  console.log(
    "PASS page traversal (" +
      ids.size +
      " unique), filters, role isolation, desktop, mobile, shipment and buyer tracking",
  );
} catch (error) {
  await page.screenshot({ path: "../target/regression-error.png" });
  throw error;
} finally {
  await browser.close();
}
