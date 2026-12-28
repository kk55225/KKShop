// Offline cross-check of the public replay. No server, browser, or npm modules needed.
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { pathToFileURL } from "node:url";

function natural(n, max = Number.MAX_SAFE_INTEGER, min = 0) {
  assert(
    Number.isSafeInteger(n) && n >= min && n <= max,
    "Unexpected counter: " + n,
  );
  return n;
}

export function checkLab(run) {
  assert.equal(run.formatVersion, 1);
  assert.equal(run.engine, "H2");
  assert.equal(run.isolation, "READ_COMMITTED");
  assert.equal(run.state, "DONE");
  const { buyers, stock, parallelism, scenario, strategies } = run.plan;
  natural(buyers, 1000, 1);
  natural(stock, 1000, 1);
  natural(parallelism, Math.min(32, buyers), 1);
  assert(["NORMAL", "ROLLBACK", "RETRY", "REDELIVER"].includes(scenario));
  assert(Array.isArray(strategies));
  natural(strategies.length, 3, 1);
  assert.equal(new Set(strategies).size, strategies.length);
  assert.deepEqual(
    run.results.map((r) => r.strategy),
    strategies,
  );
  assert.equal(run.completed, buyers * strategies.length);
  const sold = Math.min(stock, buyers);
  const retry = scenario === "RETRY",
    rollback = scenario === "ROLLBACK";
  const duplicates = scenario === "REDELIVER" ? 2 : 0;
  for (const r of run.results) {
    assert(["CONDITIONAL", "LOCK", "VERSION"].includes(r.strategy));
    assert(Array.isArray(r.sales));
    assert.equal(r.sales.length, sold);
    assert.equal(r.orders, sold);
    assert.equal(r.stock, stock - sold);
    assert.equal(r.notices, sold);
    assert.equal(r.rejected, buyers - sold);
    assert.equal(r.replays, retry ? sold : 0);
    assert.equal(r.duplicates, duplicates * sold);
    // A buyer may roll back, then lose the race. These attempts have no sale row.
    natural(r.rollbacks, rollback ? buyers : 0, rollback ? sold : 0);
    natural(r.durationUs);
    natural(r.p50Us, r.p95Us);
    natural(r.p95Us, r.p99Us);
    natural(r.p99Us, r.durationUs);
    const winners = new Set();
    let conflicts = 0;
    for (const [i, s] of r.sales.entries()) {
      assert.equal(s.sequence, i + 1, "Unexpected sequence");
      assert.equal(
        s.remaining,
        stock - i - 1,
        "Stock mismatch at sequence " + s.sequence,
      );
      winners.add(natural(s.buyer, buyers, 1));
      assert.equal(s.retried, retry);
      assert.equal(s.rolledBack, rollback);
      assert.equal(s.duplicates, duplicates);
      natural(s.elapsedUs, r.durationUs);
      natural(s.latencyUs, s.elapsedUs);
      conflicts += natural(s.conflicts);
    }
    assert.equal(winners.size, sold, "Duplicate buyer");
    const cas = r.strategy === "VERSION" && parallelism > 1;
    natural(r.conflicts, cas ? Number.MAX_SAFE_INTEGER : 0, conflicts);
    if (sold === buyers) assert.equal(r.conflicts, conflicts);
    assert.equal(r.balanced, true);
  }
  return run.results.map((r) => ({
    strategy: r.strategy,
    orders: r.orders,
    stock: r.stock,
    conflicts: r.conflicts,
    p95Ms: r.p95Us / 1000,
    totalMs: r.durationUs / 1000,
  }));
}

if (
  process.argv[1] &&
  pathToFileURL(process.argv[1]).href === import.meta.url
) {
  try {
    if (!process.argv[2])
      throw Error("Usage: node scripts/check-lab.mjs docs/lab-sample.json");
    const run = JSON.parse(readFileSync(process.argv[2], "utf8"));
    console.table(checkLab(run));
    console.log("PASS", run.plan.scenario, run.completed, "buyer outcomes");
  } catch (error) {
    console.error("FAIL", error.message);
    process.exitCode = 1;
  }
}
