import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";
import { chromium, expect } from "@playwright/test";
const base = process.env.SHOP_URL;
if (
  process.env.KKSHOP_TEST_RUN !== "isolated" ||
  !/^http:\/\/127\.0\.0\.1:\d+$/.test(base)
)
  throw Error("Isolated test only");
async function api(
  path,
  token = "",
  body,
  method = body ? "POST" : "GET",
  key = randomUUID(),
  code = 200,
) {
  const res = await fetch(base + "/api/" + path, {
    method,
    headers: {
      "Content-Type": "application/json",
      Authorization: "Bearer " + token,
      "Idempotency-Key": key,
    },
    body: JSON.stringify(body),
  });
  assert.equal(res.status, code, path + " " + res.status);
  return res.json().catch(() => null);
}
const { token, user } = await api("session/register", "", {
  login: "lost_" + randomUUID().replaceAll("-", ""),
  nickname: "核对演示",
  password: randomUUID(),
});
const admin = (await api("session/demo", "", { login: "seller" })).token;
await api("orders/resolve", "", {}, "POST", randomUUID(), 401);
await api("orders/resolve", admin, {}, "POST", randomUUID(), 403);
const goods = async () => (await api("catalog", token)).goods;
const product = (await goods()).find(
  (g) => g.name.includes("方格本") && g.stock > 2,
);
assert(product);
const stock = async () =>
  (await goods()).find((g) => g.sid === product.sid).stock;
const putBag = () =>
  api("bag/" + product.sid, token, { qty: 1, saved: false }, "PUT");
const browser = await chromium.launch({
  channel: process.platform === "win32" ? "msedge" : undefined,
  headless: true,
});
const page = await browser.newPage({ viewport: { width: 390, height: 844 } });
page.setDefaultTimeout(8000);
const errors = [];
page.on("pageerror", (e) => errors.push(e.message));
const btn = (name) => page.getByRole("button", { name, exact: true });
const shot = async (name) => {
  await page.evaluate(() => document.fonts.ready);
  assert(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
    "Overflow: " + name,
  );
  if (process.env.SHOTS)
    await page.screenshot({
      path: process.env.SHOTS + "/" + name + ".png",
      animations: "disabled",
    });
};
const enter = async (t, path = "") => {
  await page.evaluate((t) => (sessionStorage.token = t), t);
  await page.goto(base + "/" + path);
};
const address = "回包测试路 630 号";
const submit = async () => {
  await btn("购物袋").click();
  await page.getByLabel("收货信息", { exact: true }).fill(address);
  await page.getByRole("button", { name: /提交订单/ }).click();
  await btn("核对下单结果").waitFor();
  await expect(btn("请先核对上次下单结果")).toBeDisabled();
};
try {
  await putBag();
  await page.goto(base);
  await enter(token);
  let calls = 0,
    id,
    key,
    body;
  await page.route("**/api/orders", async (route) => {
    calls++;
    key = route.request().headers()["idempotency-key"];
    body = route.request().postDataJSON();
    if (calls === 1) {
      const committed = await route.fetch();
      assert.equal(committed.status(), 200);
      id = (await committed.json()).id;
    }
    await route.abort("failed");
  });
  await submit();
  assert(id);
  assert.equal(await stock(), product.stock - 1);
  const stored = await page.evaluate(() => JSON.stringify(sessionStorage));
  assert(!stored.includes(address) && stored.includes(key));
  assert.equal(
    await page.evaluate(
      (uid) => sessionStorage.getItem("kkshop:pending:" + uid),
      user.id,
    ),
    key,
  );
  await shot("checkout-recovery");
  await page.reload();
  await page.route("**/api/orders/resolve", (r) => r.abort(), { times: 1 });
  await btn("核对下单结果").click();
  await page.getByText(/连接中断/).waitFor();
  await btn("核对下单结果").click();
  await expect(page.getByLabel("搜索订单")).toHaveValue(id);
  await expect(page.locator(".order-card")).toHaveCount(1);
  await expect(page.locator(".order-card")).toContainText("#" + id.slice(0, 8));
  assert.equal(calls, 1);
  assert.equal((await api("orders/page", token)).rows.length, 1);
  assert.equal(await stock(), product.stock - 1);
  await putBag();
  await page.reload();
  await submit();
  await btn("核对下单结果").click();
  await page.getByText(/本次未成单/).waitFor();
  await expect(page.getByRole("button", { name: /提交订单/ })).toBeEnabled();
  await api("orders", token, body, "POST", key, 409);
  assert.deepEqual(await api("orders/resolve", token, {}, "POST", key), {
    outcome: "CLOSED",
    id: null,
    amount: null,
  });
  assert.equal(calls, 2);
  assert.equal(await stock(), product.stock - 1);
  assert.equal((await api("orders/page", token)).rows.length, 1);
  await enter(admin, "seller?panel=products");
  const row = page.locator(".productRow").filter({ hasText: product.name });
  await page.getByPlaceholder("商品、规格或 #编号").fill("#" + product.sid);
  await row.getByRole("button", { name: "编辑" }).click();
  const dialog = page.getByRole("dialog", { name: "商品资料" });
  const draft = dialog.getByPlaceholder("商品名称");
  await draft.fill("还未保存的商品草稿");
  const updated = {
    ...product,
    stock: 1,
    cents: 2900,
    original: await stock(),
  };
  await api("goods", admin, { ...product, variants: [updated] }, "PUT");
  await btn("保存商品").click();
  await expect(dialog.getByRole("alert")).toContainText("库存 1 件");
  await expect(draft).toHaveValue("还未保存的商品草稿");
  await expect(btn("保存商品")).toBeDisabled();
  await expect(dialog.getByRole("alert")).toBeFocused();
  await expect(btn("放弃草稿，载入最新数据")).toBeInViewport({ ratio: 0.99 });
  await shot("seller-conflict");
  await btn("放弃草稿，载入最新数据").click();
  await expect(draft).toHaveValue(product.name);
  await expect(dialog.getByLabel(product.spec + "库存")).toHaveValue("1");
  await dialog.getByRole("button", { name: "关闭", exact: true }).click();
  await page.getByLabel("商品状态").selectOption("低库存");
  await expect(row).toContainText("¥29");
  await expect(row).toContainText(product.spec + " 1 件");
  const latest = (await goods()).find((g) => g.sid === product.sid);
  await api(
    "goods",
    admin,
    {
      ...latest,
      visible: false,
      variants: [{ ...latest, original: latest.stock }],
    },
    "PUT",
  );
  await btn("刷新数据").click();
  await expect(row).toHaveCount(0);
  await page.getByLabel("商品状态").selectOption("下架");
  await expect(row).toContainText("已下架");
  assert.deepEqual(errors, []);
  console.log(
    "PASS lost checkout after commit and before delivery, failed lookup, reload, no duplicate, late replay fenced, buyer-only receipt, seller conflict and low stock",
  );
} catch (e) {
  console.log(
    page.url(),
    (await page.locator("body").innerText()).slice(0, 520),
    errors,
  );
  await page.screenshot({ path: "../target/recovery-error.png" });
  throw e;
} finally {
  await browser.close();
}
