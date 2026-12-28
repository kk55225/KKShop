import { chromium, expect } from "@playwright/test";
import assert from "node:assert/strict";
const base = process.env.SHOP_URL;
if (
  process.env.KKSHOP_TEST_RUN !== "isolated" ||
  !/^http:\/\/127\.0\.0\.1:\d+$/.test(base)
)
  throw Error("Use npm test");
const session = async (login) =>
  (
    await (
      await fetch(base + "/api/session/demo", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ login }),
      })
    ).json()
  ).token;
const request = (path, token, method = "GET") =>
  fetch(base + "/api/" + path, {
    method,
    headers: { Authorization: "Bearer " + token },
  });
const path = "operations/report";
const retry = "operations/notices/1/retry";
for (const role of ["buyer", "staff"]) {
  const token = await session(role);
  assert.equal((await request(path, token)).status, 403);
  assert.equal((await request(retry, token, "POST")).status, 403);
}
assert.equal((await request(path, "")).status, 401);
const admin = await session("seller");
assert.equal((await request(retry, admin, "POST")).status, 409);
const report = await (await request(path, admin)).json();
assert.equal(report.checks.length, 6);
assert.deepEqual(
  report.checks.filter((c) => c.errors),
  [],
);
assert(report.orders >= 213);
assert(report.cache.databaseReads > 0);
const info = await (await fetch(base + "/api/status")).json();
const doc = await (await fetch(base + "/reference/openapi.json")).json();
assert.equal(doc.info.version, info.version);
const browser = await chromium.launch({
  channel: process.platform === "win32" ? "msedge" : undefined,
  headless: true,
});
const errors = [];
try {
  const page = await browser.newPage({
    viewport: { width: 1360, height: 940 },
  });
  page.setDefaultTimeout(9000);
  page.on("pageerror", (e) => errors.push(e.message));
  page.on("request", (r) => {
    if (!r.url().startsWith(base + "/") && !r.url().startsWith("data:"))
      errors.push("External " + r.url());
  });
  await page.addInitScript((t) => (sessionStorage.token = t), admin);
  await page.goto(base + "/seller");
  await page.getByRole("button", { name: "交易核对" }).click();
  await page.getByText("全部 6 项账目一致").waitFor();
  await page.getByRole("button", { name: "重新核对" }).click();
  await expect(page.locator(".ops .ok")).toHaveCount(6);
  await expect(page.getByRole("button", { name: "重新核对" })).toBeEnabled();
  if (process.env.SHOTS)
    await page.screenshot({ path: process.env.SHOTS + "/operations.png" });
  for (const width of [390, 360]) {
    await page.setViewportSize({ width, height: 844 });
    assert(await page.evaluate(() => document.body.scrollWidth <= innerWidth));
  }
  await page.setViewportSize({ width: 1360, height: 900 });
  await page.goto(base + "/api-docs.html");
  await page.getByText("KKShop API", { exact: false }).first().waitFor();
  await page.locator(".swagger-ui .opblock").first().waitFor();
  assert.equal(
    await page.locator(".opblock").count(),
    Object.values(doc.paths).flatMap(Object.keys).length,
  );
  if (process.env.SHOTS)
    await page.screenshot({ path: process.env.SHOTS + "/api-docs.png" });
  assert.deepEqual(errors, []);
  console.log(
    "PASS admin report, 6 reconciliations, mobile layout, permission boundaries, offline Swagger UI",
  );
} finally {
  await browser.close();
}
