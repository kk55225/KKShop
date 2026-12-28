// Smoke test for the throwaway Compose demo on the runner's loopback.
import http from "k6/http";
import { check, fail } from "k6";

const base = "http://127.0.0.1:4180/api";
export const options = {
  scenarios: {
    reads: {
      executor: "shared-iterations",
      vus: 8,
      iterations: 400,
      maxDuration: "2m",
    },
  },
  thresholds: { http_req_failed: ["rate==0"], checks: ["rate==1"] },
  summaryTrendStats: ["med", "p(95)", "p(99)", "max"],
};
export function setup() {
  if (__ENV.KKSHOP_TEST_RUN !== "isolated")
    fail("Use a disposable local Compose stack");
  const state = http.get(base + "/status").json();
  if (!state.ready || !state.demo) fail("Expected a ready demo");
  const auth = http.post(
    base + "/session/demo",
    JSON.stringify({ login: "seller" }),
    {
      headers: { "Content-Type": "application/json" },
    },
  );
  if (auth.status !== 200 || !auth.json("token")) fail("Demo login failed");
  return auth.json("token");
}
export default function (token) {
  const catalog = http.get(base + "/catalog");
  check(catalog, {
    "populated catalog": (r) =>
      r.status === 200 && r.json("goods").length === 72,
  });
  const orders = http.get(base + "/orders/page?seller=true&size=20", {
    headers: { Authorization: "Bearer " + token },
  });
  check(orders, {
    "seller order page": (r) => r.status === 200 && r.json("rows").length > 0,
  });
}
