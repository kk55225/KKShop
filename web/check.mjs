// Run acceptance checks against a fresh process and in-memory database only.
import { spawn } from "node:child_process";
import { setTimeout as delay } from "node:timers/promises";
import { fileURLToPath } from "node:url";
import { join } from "node:path";
import { writeFileSync } from "node:fs";
import assert from "node:assert/strict";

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
    "--shop.demo=true",
    "--shop.redis=false",
    "--shop.rabbit=false",
    "--shop.timeout=30",
  ],
  { cwd, windowsHide: true, stdio: ["ignore", "pipe", "pipe"] },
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
  for (let n = 0; n < 80; n++) {
    const catalog = await (await fetch(base + "/api/catalog")).json();
    if (catalog.coupons.length > 0) break;
    if (n === 79) throw Error("Demo initialization timed out");
    await delay(250);
  }
  for (const test of ["smoke.mjs", "api-test.mjs", "order-regression.mjs"]) {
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
} finally {
  server.kill();
  writeFileSync(join(cwd, "../target/acceptance.log"), log);
}
