import { chromium } from "@playwright/test";
import assert from "node:assert/strict";
const base = process.env.SHOP_URL || "http://127.0.0.1:4180";
if (!/^http:\/\/(127\.0\.0\.1|localhost):\d+$/.test(base))
  throw Error("Local demos only");
const browser = await chromium.launch({
  channel: process.platform === "win32" ? "msedge" : undefined,
  headless: true,
});
const errors = [];
const page = await browser.newPage({ viewport: { width: 1392, height: 1000 } });
page.setDefaultTimeout(6000);
page.on("pageerror", (e) => errors.push(e.message));
page.on("console", (c) => {
  if (c.type() === "error") console.log(c.text().slice(0, 120));
});
const btn = (name, p = page) => p.getByRole("button", { name, exact: true });
const shot = async (name) => {
  if (process.env.SHOTS)
    await page.screenshot({ path: process.env.SHOTS + "/" + name + ".png" });
};
async function login(role) {
  await btn("登录").click();
  await btn(role).click();
  await page.waitForURL(base + (role === "体验卖家" ? "/seller" : "/"), {
    waitUntil: "load",
  });
}
try {
  await page.goto(base);
  await page.evaluate(() => document.fonts.ready);
  await btn("弧形降噪耳机").last().waitFor();
  await page.locator(".hero img").evaluate((i) => i.decode());
  await shot("shop");
  await page.setViewportSize({ width: 390, height: 844 });
  await shot("phone");
  assert(
    await page
      .locator(".cats button")
      .evaluateAll((btns) =>
        btns.every((el) => el.scrollWidth <= el.clientWidth + 1),
      ),
  );
  assert(
    await page.evaluate(() => document.body.scrollWidth <= window.innerWidth),
  );
  await page.setViewportSize({ width: 1392, height: 1000 });
  await login("体验买家");
  await btn("小林").waitFor();
  await page.getByText("领取", { exact: false }).first().click();
  await page.getByText("已领取", { exact: false }).first().waitFor();
  await btn("探索商品").click();
  await page
    .getByText("优惠券已领取", { exact: true })
    .waitFor({ state: "hidden" });
  await shot("detail");
  await btn("加入购物袋").click();
  await page.locator(".cartbtn b").getByText("1", { exact: true }).waitFor();
  await btn("购物袋").click();
  await page.locator("textarea").fill("演示路 17 号");
  await page.getByRole("button", { name: /使用最优券/ }).click();
  await btn("提交订单 ¥439").waitFor();
  await shot("checkout");
  await page.locator("main select").selectOption({ index: 0 });
  await btn("提交订单 ¥459").waitFor();
  await page.locator("main select").selectOption({ index: 1 });
  await page.getByRole("button", { name: /提交订单/ }).click();
  await page.getByText("订单已提交").waitFor();
  await btn("模拟支付").first().click();
  await btn("确认").click();
  await page.getByText("操作成功").waitFor();
  await page.screenshot({ path: "../target/orders.png" });
  await btn("小林").click();
  await btn("退出登录").click();
  await login("体验卖家");
  await page.getByText("成交趋势").waitFor();
  await page.locator("canvas").waitFor();
  await page.waitForTimeout(1200);
  assert(Number(await page.locator(".metrics h2").nth(1).innerText()) > 0);
  await shot("seller");
  await btn("订单售后").click();
  await btn("填写单号并发货").first().waitFor();
  await shot("orders");
  await btn("填写单号并发货").first().click();
  await page.locator("textarea").fill("TEST-123");
  await btn("确认").click();
  await page.getByText("操作成功").waitFor();
  await btn("商品管理").click();
  await btn("编辑").first().click();
  await btn("保存商品").click();
  await page.locator(".mask").waitFor({ state: "hidden" });
  await btn("发布商品").click();
  await page
    .getByPlaceholder("商品名称", { exact: true })
    .fill("浏览器测试草稿");
  await page.getByPlaceholder("商品描述").fill("未上架");
  await page.getByPlaceholder("规格", { exact: true }).fill("常规");
  await btn("保存商品").click();
  await page.getByText("浏览器测试草稿", { exact: false }).first().waitFor();
  await page.locator(".mask").waitFor({ state: "hidden" });
  assert.deepEqual(errors, []);
  console.log(
    "PASS desktop, mobile, buyer, coupon, cart, pay, seller, shipment, product",
  );
} catch (e) {
  console.log(errors, (await page.locator("body").innerText()).slice(0, 490));
  await page.screenshot({ path: "../target/error.png" });
  throw e;
} finally {
  await browser.close();
}
