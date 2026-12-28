// Run acceptance checks against a fresh process and in-memory database only.
import { spawn } from "node:child_process";
import { setTimeout as delay } from "node:timers/promises";
import { fileURLToPath } from "node:url";
import { join } from "node:path";
import { writeFileSync } from "node:fs";
import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";

const demo = !process.argv.includes("--no-demo");
const password = randomUUID();

const java = process.env.JAVA_HOME
  ? join(
      process.env.JAVA_HOME,
      "bin",
      process.platform === "win32" ? "java.exe" : "java",
    )
  : "java";
const cwd = fileURLToPath(new URL(".", import.meta.url));
const jar = fileURLToPath(new URL("../target/kkshop.jar", import.meta.url));
const server = spawn(
  java,
  [
    "-jar",
    jar,
    "--server.address=127.0.0.1",
    "--server.port=0",
    "--spring.config.location=classpath:/application.properties",
    "--spring.datasource.url=jdbc:h2:mem:acceptance;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "--spring.datasource.username=sa",
    "--spring.datasource.password=",
    "--shop.demo=" + demo,
    "--shop.redis=false",
    "--shop.rabbit=false",
    "--shop.timeout=30",
    "--shop.lab=true",
    "--shop.guide.provider=offline",
    "--shop.checkout-capacity=12",
  ],
  {
    cwd,
    windowsHide: true,
    env: { ...process.env, BOOTSTRAP_ADMIN_PASSWORD: demo ? "" : password },
    stdio: ["ignore", "pipe", "pipe"],
  },
);
let log = "";
server.stdout.on("data", (b) => {
  log += b;
});
server.stderr.on("data", (b) => {
  log += b;
});
process.once("SIGINT", () => {
  server.kill();
  process.exit(130);
});
try {
  let port;
  for (let n = 0; n < 240; n++) {
    if (server.exitCode !== null) throw Error("Server exited during startup");
    port = log.match(/Tomcat started on port (\d+)/)?.[1];
    if (port && log.includes("Started Shop in")) break;
    await delay(250);
  }
  assert(
    port && log.includes("Started Shop in"),
    "Timed out. Verify Java 21 and ../target/kkshop.jar",
  );
  const base = "http://127.0.0.1:" + port;
  for (let i = 0; i < 120; i++) {
    const state = await (await fetch(base + "/api/status")).json();
    if (state.ready) break;
    if (i === 119) throw Error("Application not ready");
    await delay(250);
  }
  if (!demo) {
    const login = async (mode, login, pw) =>
      fetch(base + "/api/session/" + mode, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ login, password: pw, nickname: "QA" }),
      });
    assert.equal(
      (await (await fetch(base + "/api/status")).json()).demo,
      false,
    );
    assert.equal((await login("demo", "seller")).status, 403);
    assert.equal((await (await fetch(base + "/api/status")).json()).lab, false);
    assert.equal((await login("register", "admin", password)).status, 409);
    assert.equal((await login("login", "admin", randomUUID())).status, 401);
    const session = await login("login", "admin", password);
    assert.equal(session.status, 200);
    const { user, token } = await session.json();
    assert.equal(user.kind, "ADMIN");
    const admin = await fetch(base + "/api/management", {
      headers: { Authorization: "Bearer " + token },
    });
    const data = await admin.json();
    assert.equal(
      (
        await fetch(base + "/api/lab/runs", {
          headers: { Authorization: "Bearer " + token },
        })
      ).status,
      403,
    );
    assert.equal(data.members.length, 1);
    assert.equal(data.sales.length, 0);
    console.log(
      "PASS demo disabled, protected admin bootstrap and empty order history",
    );
  } else {
    for (const test of process.argv.includes("--evaluate")
      ? ["../scripts/evaluate-guide.mjs"]
      : process.argv.includes("--recovery")
        ? ["recovery-test.mjs"]
        : process.argv.includes("--layout")
          ? ["layout-test.mjs"]
          : process.argv.includes("--guide-only")
            ? ["guide-test.mjs"]
            : process.argv.includes("--lab-only")
              ? ["lab-test.mjs"]
              : [
                  "../scripts/evaluate-guide.mjs",
                  "layout-test.mjs",
                  "smoke.mjs",
                  "api-test.mjs",
                  "order-regression.mjs",
                  "sale-test.mjs",
                  "operations-test.mjs",
                  "lab-test.mjs",
                  "guide-test.mjs",
                  "recovery-test.mjs",
                ]) {
      await new Promise((resolve, reject) => {
        const task = spawn(process.execPath, [test], {
          cwd,
          windowsHide: true,
          stdio: "inherit",
          env: { ...process.env, SHOP_URL: base, KKSHOP_TEST_RUN: "isolated" },
        });
        task.on("error", reject);
        task.on("exit", (code) =>
          code === 0 ? resolve() : reject(Error(test + " failed")),
        );
      });
    }
  }
} finally {
  server.kill();
  writeFileSync(
    join(cwd, demo ? "../target/acceptance.log" : "../target/no-demo.log"),
    log,
  );
}
