import { chromium, expect } from "@playwright/test";
import assert from "node:assert/strict";
const base = process.env.SHOP_URL;
if (
  process.env.KKSHOP_TEST_RUN !== "isolated" ||
  !/^http:\/\/127\.0\.0\.1:\d+$/.test(base)
)
  throw Error("Use node web/check.mjs --layout");
const browser = await chromium.launch({
  channel: process.platform === "win32" ? "msedge" : undefined,
});
const page = await browser.newPage({ viewport: { width: 1392, height: 1000 } });
page.setDefaultTimeout(8000);
const errors = [],
  reads = [];
page.on("pageerror", (e) => errors.push(e.message));
page.on("request", (r) => {
  if (r.url().includes("/api/")) reads.push(new URL(r.url()).pathname);
});
const button = (name) => page.getByRole("button", { name, exact: true });
const shot = async (name) => {
  if (process.env.SHOTS)
    await page.screenshot({
      path: process.env.SHOTS + "/" + name + ".png",
      animations: "disabled",
    });
};
const check = async (label, width, height = 844) => {
  await page.setViewportSize({ width, height });
  if (["trend", "overview", "phone"].includes(label))
    await expect
      .poll(
        () =>
          page
            .locator(".plot")
            .evaluate((el) =>
              Math.abs(el.clientWidth - el.querySelector("canvas").clientWidth),
            ),
        { timeout: 3000 },
      )
      .toBeLessThanOrEqual(1);
  const overflow = await page.evaluate(() => {
    const width = document.documentElement.clientWidth;
    if (document.documentElement.scrollWidth <= width + 1) return [];
    return [
      document.documentElement.scrollWidth,
      ...[...document.querySelectorAll("main *")]
        .filter((el) => el.getBoundingClientRect().right > width + 1)
        .slice(0, 6)
        .map((el) => el.tagName + "." + el.className),
    ];
  });
  assert.deepEqual(
    overflow,
    [],
    label + " at " + width + " overflow " + overflow.join(" "),
  );
};
try {
  await page.goto(base + "/?view=guide");
  await button("300 元以内的自习好物").click();
  await page.getByText("帮我配一套", { exact: true }).click();
  const budget = page.getByLabel("整套预算（含运费）");
  const plan = page.locator(".planResult");
  await expect(plan).toContainText("合计 ¥187");
  await shot("bundle");
  await budget.fill("95.99");
  await page.getByText("预算内无法搭配两件", { exact: false }).waitFor();
  await budget.fill("96");
  await expect(plan).toContainText("运费 ¥8");
  await expect(plan).toContainText("合计 ¥96");
  for (const w of [320, 390, 768, 820, 1024, 1366]) await check("guide", w);
  await page.getByLabel("必选商品").selectOption("13");
  await expect(plan).toHaveCount(0);
  await budget.fill("338");
  await expect(plan).toContainText("合计 ¥338");
  await button("对比这套搭配").click();
  await page.getByLabel("折臂阅读灯的规格").selectOption({ index: 1 });
  await page.getByText("整套超出 ¥5").waitFor();
  await check("compare", 320);
  await page.goto(base + "/seller?panel=restock");
  await button("体验卖家").click();
  await page.locator(".stockItem").first().waitFor();
  await button("全部菜单").click();
  await check("menu", 320);
  await button("经营概览").click();
  await page.locator("canvas").waitFor();
  await button("近 30 天").click();
  await expect(button("近 30 天")).toHaveAttribute("aria-pressed", "true");
  await page.getByText("每日明细与统计口径").click();
  await expect(page.locator("table tbody tr")).toHaveCount(30);
  await check("trend", 320);
  await page.getByText("每日明细与统计口径").click();
  for (const w of [320, 360, 390, 768, 801, 820, 1000, 1101, 1366])
    await check("overview", w);
  await check("phone", 390);
  await page.evaluate(() => window.scrollTo(0, 0));
  await shot("seller-phone");
  await button("去审核 →").click();
  await expect(page.getByLabel("订单状态")).toHaveValue("REQUESTED");
  await page.reload();
  await expect(page.getByLabel("订单状态")).toHaveValue("REQUESTED");
  await page.goBack();
  await button("去查看 →").click();
  await page.locator(".stockItem").first().waitFor();
  const catalog = await (await fetch(base + "/api/catalog")).json();
  await expect(page.locator(".stockItem")).toHaveCount(
    catalog.goods.filter((p) => p.stock <= 5).length,
  );
  await page.getByText(/在售库存 ≤ 5 件/).waitFor();
  assert(!reads.some((p) => p.includes("/management")));
  await check("restock", 320);
  await check("desktop", 1392, 980);
  for (const panel of [
    "库存流水",
    "操作记录",
    "用户权限",
    "商品管理",
    "营销与分类",
    "限时购",
  ]) {
    await button(panel).click();
    await page
      .getByRole("heading", { name: new RegExp(panel) })
      .first()
      .waitFor();
    if (panel === "用户权限") await page.getByText(/第 1 页/).waitFor();
    if (["库存流水", "操作记录"].includes(panel))
      await page.getByText(/按时间倒序|暂无记录/).waitFor();
    for (const w of [320, 390, 820, 1366]) await check(panel, w);
  }
  assert(
    reads.includes("/api/management/members") &&
      reads.includes("/api/management/log/audit"),
  );
  assert(!reads.includes("/api/management"));
  assert.deepEqual(errors, []);
  console.log(
    "PASS bundle shipping threshold, required SKU, repricing, seller navigation, 30-day table, isolated data reads and responsive layout",
  );
} catch (e) {
  console.log(
    page.url(),
    errors,
    (await page.locator("body").innerText()).slice(0, 380),
  );
  await page.screenshot({ path: "../target/layout-error.png" });
  throw e;
} finally {
  await browser.close();
}
