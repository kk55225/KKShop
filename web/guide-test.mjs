import assert from "node:assert/strict";
import { chromium, expect } from "@playwright/test";
const base = process.env.SHOP_URL;
if (
  process.env.KKSHOP_TEST_RUN !== "isolated" ||
  !/^http:\/\/127\.0\.0\.1:\d+$/.test(base)
)
  throw Error("Isolated test only");
const call = (path, body, token = "") =>
  fetch(base + "/api/" + path, {
    method: body ? "POST" : "GET",
    headers: {
      "Content-Type": "application/json",
      Authorization: "Bearer " + token,
    },
    body: JSON.stringify(body),
  });
async function login(login) {
  const result = await call("session/demo", { login });
  assert.equal(result.status, 200);
  return (await result.json()).token;
}
const buyer = await login("buyer"),
  admin = await login("seller");
const shop = await (await call("catalog")).json();
const guest = await call("guide", { query: "三百元以内适合自习的好物" });
assert.equal(guest.status, 200);
const defaults = await guest.json();
assert.equal(defaults.mode, "offline");
assert.equal(defaults.fallback, false);
assert.equal(defaults.maxCents, 30000);
assert(defaults.picks.length > 0);
assert(defaults.picks.every((p) => p.cents <= defaults.maxCents));
const input = { query: "周末露营，预算 250 元", useModel: true };
assert.equal((await call("guide", input)).status, 401);
assert.equal((await call("guide", input, admin)).status, 403);
assert.equal((await call("guide", { query: " " })).status, 400);
assert.equal(
  (await call("guide", { query: "台灯", maxCents: -1 })).status,
  400,
);
const results = await (await call("guide", input, buyer)).json();
assert(results.fallback);
assert.equal(results.mode, "offline");
assert(results.picks.length >= 2);
assert.equal(results.maxCents, 25000);
for (const p of results.picks) {
  const sku = shop.goods.find((g) => g.sid === p.sid);
  assert(
    sku &&
      sku.stock === p.stock &&
      sku.stock > 0 &&
      p.cents === sku.cents &&
      p.cents <= 25000,
  );
}
assert.equal((await call("operations/restock", undefined, buyer)).status, 403);
assert.equal(
  (await call("operations/restock?days=61", undefined, admin)).status,
  400,
);
const rows = await (
  await call("operations/restock?days=7", undefined, admin)
).json();
assert.equal(rows.length, shop.goods.length);
for (const r of rows)
  assert.equal(
    r.gap,
    Math.max(
      0,
      Math.max(5, Math.ceil((2 * r.recent + r.previous) / 3)) - r.stock,
    ),
  );
const browser = await chromium.launch({
  channel: process.platform === "win32" ? "msedge" : undefined,
  headless: true,
});
const page = await browser.newPage({ viewport: { width: 1392, height: 1020 } });
const errors = [];
page.on("pageerror", (e) => errors.push(e.message));
page.on("request", (r) => {
  if (!r.url().startsWith(base + "/") && !r.url().startsWith("data:"))
    errors.push("External request");
});
page.setDefaultTimeout(8000);
const btn = (name) => page.getByRole("button", { name, exact: true });
const shot = async (name) => {
  if (process.env.SHOTS) {
    await page.evaluate(() => window.scrollTo(0, 0));
    await page.screenshot({
      path: process.env.SHOTS + "/" + name + ".png",
      animations: "disabled",
    });
  }
};
const fit = async (width, height = 844) => {
  await page.setViewportSize({ width, height });
  await page.evaluate(() => document.fonts.ready);
  assert(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
    "Overflow at " + width,
  );
};
try {
  await page.goto(base);
  await btn("智能导购").waitFor();
  const flash = await browser.newPage({
    viewport: { width: 390, height: 844 },
  });
  await flash.goto(base);
  await flash.getByRole("button", { name: "立即抢购" }).click();
  await flash.getByRole("button", { name: "体验买家" }).click();
  await expect(flash.getByRole("dialog", { name: "限时购结算" })).toBeVisible();
  await flash.close();
  for (const w of [320, 360, 390, 820, 960, 1200, 1392]) await fit(w, 1020);
  await btn("智能导购").click();
  await btn("300 元以内的自习好物").click();
  await expect(page.locator(".choices article")).toHaveCount(4);
  await shot("guide");
  await btn("对比折臂阅读灯").click();
  await btn("对比布面方格本").click();
  await btn("查看对比").click();
  await expect(page.locator(".comparison .product")).toHaveCount(2);
  await page.getByLabel("折臂阅读灯的规格").selectOption({ index: 1 });
  await page.getByText("超预算 ¥4").waitFor();
  await shot("compare");
  await btn("查看折臂阅读灯").click();
  await expect(page.locator(".box .warn")).toContainText("此规格超预算 ¥4");
  await page.keyboard.press("Escape");
  await expect(page.locator(".mask")).toHaveCount(0);
  for (const w of [320, 360, 390]) await fit(w);
  await btn("继续挑选").click();
  await expect(page.locator(".choices article")).toHaveCount(4);
  await btn("清空").click();
  await shot("guide-phone");
  await page.getByLabel("单件最高价").fill("1");
  await btn("帮我挑").click();
  await page.getByText("暂时没找到符合条件的现货").waitFor();
  await btn("商城首页").click();
  await page.getByLabel("搜索商品或颜色").fill("耳机 米白");
  await expect(page.locator(".grid article")).toHaveCount(1);
  await page.locator(".grid .name").click();
  await expect(page.locator(".box .cats .on")).toHaveText("米白");
  assert(new URL(page.url()).searchParams.has("sku"));
  await page.reload();
  await expect(page.locator(".box .cats .on")).toHaveText("米白");
  await btn("增加购买数量").click();
  await btn("加入购物袋").click();
  await btn("体验买家").click();
  await expect(page.locator(".box .cats .on")).toHaveText("米白");
  const qty = page
    .locator(".box .flex")
    .filter({ has: btn("增加购买数量") })
    .last();
  await expect(qty).toContainText("2");
  await btn("加入购物袋").click();
  await expect(page.locator(".mask")).toHaveCount(0);
  await btn("购物袋").click();
  await page.getByText("已享受免运费").waitFor();
  await fit(360);
  await page.getByLabel("全选商品").uncheck();
  await expect(page.getByRole("button", { name: /提交订单/ })).toBeDisabled();
  // Seller reprices the SKU in a different session. Require a fresh selection on return.
  await btn("商城首页").click();
  const choice = shop.goods.find(
    (g) => g.spec === "米白" && g.name.includes("耳机"),
  );
  const changed = await fetch(base + "/api/goods", {
    method: "PUT",
    headers: {
      "Content-Type": "application/json",
      Authorization: "Bearer " + admin,
    },
    body: JSON.stringify({
      ...choice,
      variants: [
        { ...choice, cents: choice.cents + 100, original: choice.stock },
      ],
    }),
  });
  assert.equal(changed.status, 200);
  await btn("购物袋").click();
  await expect(page.locator(".cartUpdates")).toContainText("单价从");
  await expect(
    page.getByLabel("选择" + choice.name + choice.spec),
  ).not.toBeChecked();
  await fit(320);
  await fit(1392, 970);
  await page.evaluate((t) => (sessionStorage.token = t), admin);
  await page.goto(base + "/seller");
  await btn("备货建议").click();
  await page.locator(".stockItem").first().waitFor();
  await page.getByLabel("备货周期").selectOption("30");
  await page.getByText("未来 30 天", { exact: false }).first().waitFor();
  await expect(page.locator(".stockItem")).toHaveCount(rows.length);
  await shot("restock");
  await fit(360);
  await page.getByPlaceholder("商品或规格").fill("米白");
  await page.locator(".stockItem button").first().click();
  await btn("保存商品").waitFor();
  await expect(page.locator(".mask")).toBeVisible();
  assert.deepEqual(errors, []);
  console.log(
    "PASS offline shopping, model opt-in, inventory and budget, variant deep links, guest resume, mobile checkout, compare, seller demand and access",
  );
} catch (e) {
  console.log((await page.locator("body").innerText()).slice(0, 550), errors);
  await page.screenshot({ path: "../target/guide-error.png" });
  throw e;
} finally {
  await browser.close();
}
