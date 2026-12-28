import { chromium, expect } from "@playwright/test";
import assert from "node:assert/strict";

const base = process.env.SHOP_URL;
if (
  process.env.KKSHOP_TEST_RUN !== "isolated" ||
  !/^http:\/\/127\.0\.0\.1:\d+$/.test(base)
)
  throw Error("Start with npm test");
const browser = await chromium.launch({
  channel: process.platform === "win32" ? "msedge" : undefined,
  headless: true,
});
const errors = [];
const button = (p, name) => p.getByRole("button", { name, exact: true });
async function open(login, width) {
  const session = await fetch(base + "/api/session/demo", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ login }),
  });
  assert.equal(session.status, 200);
  const { token } = await session.json();
  const p = await browser.newPage({ viewport: { width, height: 900 } });
  await p.addInitScript((t) => (sessionStorage.token = t), token);
  p.setDefaultTimeout(7000);
  p.on("pageerror", (e) => errors.push(e.message));
  await p.goto(base);
  return p;
}
async function snapshot(p, name) {
  assert(
    await p.evaluate(() => document.documentElement.scrollWidth <= innerWidth),
    "horizontal overflow on " + name,
  );
  if (process.env.SHOTS)
    await p.screenshot({ path: process.env.SHOTS + "/" + name + ".png" });
}
const catalog = async () => await (await fetch(base + "/api/catalog")).json();
try {
  const seller = await open("seller", 1320);
  await button(seller, "限时购").click();
  await seller.getByLabel("商品与规格").selectOption("3");
  await seller.getByLabel("活动价（元）").fill("168");
  await seller.getByLabel("限量（件）").fill("4");
  await button(seller, "发布限时购").click();
  await seller.getByText("进行中 · 2").waitFor();
  const [offer] = (await catalog()).flashSales;
  assert.equal(offer.sid, 3);
  await seller.getByText("限时购已发布").waitFor({ state: "hidden" });
  await snapshot(seller, "sales");
  const buyer = await open("buyer", 390);
  await button(buyer, "立即抢购").click();
  await buyer.getByPlaceholder("请填写虚构的收件人和地址").fill("模拟路 17 号");
  await expect(buyer.getByRole("dialog")).toContainText("合计 ¥168");
  await snapshot(buyer, "sale-phone");
  const response = buyer.waitForResponse(
    (r) => r.url() === base + "/api/orders" && r.request().method() === "POST",
  );
  await button(buyer, "确认抢购").click();
  const { id } = await (await response).json();
  assert.equal((await catalog()).flashSales[0].remaining, 3);
  const card = buyer.locator('[data-order="' + id + '"]');
  await expect(card).toContainText("限时购");
  await expect(card).toContainText("¥168");
  await button(card, "取消订单").click();
  await button(buyer, "确认").click();
  await expect(card).toContainText("已取消");
  assert.equal((await catalog()).flashSales[0].remaining, 4);
  const match = buyer
    .locator("dialog .line")
    .filter({ hasText: id.slice(0, 8) })
    .filter({ hasText: "已取消" });
  await expect
    .poll(
      async () => {
        await button(buyer, "订单通知").click();
        const found = await match.count();
        if (!found) await button(buyer, "关闭通知").click();
        return found;
      },
      { timeout: 15000 },
    )
    .toBe(1);
  await buyer.locator(".toast").waitFor({ state: "hidden" });
  await snapshot(buyer, "notices");
  await match.click();
  await expect(buyer.getByRole("searchbox")).toHaveValue(id);
  await expect(buyer.locator(".order-card")).toHaveCount(1);
  await snapshot(buyer, "sale-order");
  await button(seller, "提前停止").first().click();
  await button(seller, "确认停止活动").click();
  await seller.getByText("进行中 · 1").waitFor();
  assert.equal(
    (await catalog()).flashSales.some((f) => f.id === offer.id),
    false,
  );
  assert.deepEqual(errors, []);
  console.log(
    "PASS seller offer → mobile checkout → release → inbox navigation → stop",
  );
} finally {
  await browser.close();
}
