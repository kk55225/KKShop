import { chromium, expect } from "@playwright/test";
import { checkLab } from "../scripts/check-lab.mjs";
import assert from "node:assert/strict";
import { readFileSync, writeFileSync } from "node:fs";
const base = process.env.SHOP_URL;
if (
  process.env.KKSHOP_TEST_RUN !== "isolated" ||
  !/^http:\/\/127\.0\.0\.1:\d+$/.test(base)
)
  throw Error("Use npm test");
function request(path, token = "", data) {
  return fetch(base + "/api/" + path, {
    method: data ? "POST" : "GET",
    headers: {
      "Content-Type": "application/json",
      ...(token ? { Authorization: "Bearer " + token } : {}),
    },
    body: data ? JSON.stringify(data) : undefined,
  });
}
async function login(login) {
  const res = await request("session/demo", "", { login });
  assert.equal(res.status, 200);
  return (await res.json()).token;
}
const plan = {
  buyers: 240,
  stock: 80,
  parallelism: 12,
  scenario: "RETRY",
  strategies: ["CONDITIONAL", "LOCK", "VERSION"],
};
const runs = "lab/runs";
assert.equal((await (await request("status")).json()).lab, true);
assert.equal((await request(runs)).status, 401);
for (const role of ["buyer", "staff"]) {
  const token = await login(role);
  for (const response of [
    await request(runs, token),
    await request(runs, token, plan),
    await request("operations/runtime", token),
  ])
    assert.equal(response.status, 403);
}
const admin = await login("seller");
assert.equal(
  (await request(runs, admin, { ...plan, parallelism: 33 })).status,
  400,
);
const snapshot = async () => {
  const report = await (await request("operations/report", admin)).json();
  const catalog = await (await request("catalog")).json();
  return {
    orders: report.orders,
    checks: report.checks,
    goods: catalog.goods,
    offers: catalog.flashSales,
  };
};
const before = await snapshot();
const browser = await chromium.launch({
  channel: process.platform === "win32" ? "msedge" : undefined,
  headless: true,
});
const page = await browser.newPage({ viewport: { width: 1440, height: 1060 } });
const errors = [];
page.on("pageerror", (e) => errors.push(e.message));
page.setDefaultTimeout(15000);
const button = (name) => page.getByRole("button", { name, exact: true });
const rest = page.locator("[data-rest]");
const pass = page.locator(".lab .pass");
const shot = async (name) => {
  if (!process.env.SHOTS) return;
  await page.evaluate(() => window.scrollTo(0, 0));
  await page.screenshot({
    path: process.env.SHOTS + "/" + name + ".png",
    fullPage: true,
    animations: "disabled",
  });
};
async function checkWidth() {
  for (const width of [360, 390]) {
    await page.setViewportSize({ width, height: 844 });
    assert(
      await page.evaluate(
        () => document.documentElement.scrollWidth <= innerWidth,
      ),
      "Horizontal overflow at " + width,
    );
  }
}
async function download(name) {
  const wait = page.waitForEvent("download");
  await button(name).click();
  const dl = await wait;
  assert(dl.suggestedFilename().endsWith("." + name.toLowerCase()));
  return readFileSync(await dl.path(), "utf8");
}
try {
  await page.goto(base + "/lab");
  await button("体验卖家").click();
  await button("响应丢失").click();
  await button("开始实验").click();
  await expect(pass).toBeVisible({ timeout: 30000 });
  await expect(page.locator(".lab .result")).toHaveCount(3);
  const data = JSON.parse(await download("JSON"));
  assert.deepEqual(data.plan, plan);
  assert.equal(data.completed, 720);
  assert.equal(data.engine, "H2");
  assert.equal(data.results.length, 3);
  for (const r of data.results) {
    assert(r.balanced);
    assert.equal(r.orders, 80);
    assert.equal(r.replays, 80);
    assert.equal(r.notices, 80);
    assert.equal(r.rejected, 160);
    assert.equal(r.sales.length, 80);
    r.sales.forEach((s, i) => {
      assert.equal(s.remaining, 79 - i);
      assert.equal(s.sequence, i + 1);
      assert(s.retried);
    });
  }
  checkLab(data);
  const damaged = structuredClone(data);
  damaged.results[0].sales[3].remaining++;
  assert.throws(() => checkLab(damaged), /Stock mismatch/);
  const repeated = structuredClone(data);
  repeated.results[1].sales[1].buyer = repeated.results[1].sales[0].buyer;
  assert.throws(() => checkLab(repeated), /Duplicate buyer/);
  writeFileSync(
    "../target/lab-sample.json",
    JSON.stringify(data, null, 2) + "\n",
  );
  const rows = (await download("CSV")).trim().split(/\r?\n/);
  assert.equal(rows.length, 241);
  assert(rows[0].startsWith("strategy,sequence,"));
  assert(rows.at(-1).startsWith("VERSION,80,"));
  await page.locator(".lab .result").filter({ hasText: "乐观锁" }).click();
  await button("上一笔").click();
  await expect(rest).toHaveText("1 / 80");
  await button("回到起点").click();
  await expect(rest).toHaveText("80 / 80");
  await button("播放回放").click();
  await expect(rest).not.toHaveText("80 / 80");
  await button("暂停回放").click();
  await page.getByLabel("成交序号").evaluate((e) => {
    e.value = "53";
    e.dispatchEvent(new Event("input", { bubbles: true }));
  });
  await expect(rest).toHaveText("27 / 80");
  await shot("lab");
  await checkWidth();
  await shot("lab-phone");
  await button("消息重投").click();
  await page.getByLabel("扣减策略").selectOption("LOCK");
  await page.getByLabel("初始库存").fill("7");
  await button("开始实验").click();
  await expect(page.locator(".lab .result")).toHaveCount(1);
  await expect(pass).toBeVisible();
  const redelivery = JSON.parse(await download("JSON"));
  checkLab(redelivery);
  assert.equal(redelivery.results[0].duplicates, 14);
  await page.reload();
  await expect(rest).toHaveText("0 / 7");
  await button("实验记录").click();
  await page.locator("dialog .record").filter({ hasText: "响应丢失" }).click();
  await expect(rest).toHaveText("0 / 80");
  await page.setViewportSize({ width: 1360, height: 940 });
  await button("运行监测").click();
  await expect(page.locator(".bars i")).toHaveCount(60);
  await button("暂停刷新").click();
  await shot("runtime");
  await checkWidth();
  await button("恢复刷新").click();
  assert.deepEqual(await snapshot(), before);
  assert.deepEqual(errors, []);
  console.log(
    "PASS lab roles, replay, recovery, JSON/CSV, history, independent commerce state, runtime and mobile layout",
  );
} catch (e) {
  await page
    .screenshot({ path: "../target/lab-error.png", fullPage: true })
    .catch(() => {});
  throw e;
} finally {
  await browser.close();
}
