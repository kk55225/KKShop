import assert from "node:assert/strict";
import { writeFileSync } from "node:fs";
const base = process.env.SHOP_URL;
if (
  process.env.KKSHOP_TEST_RUN !== "isolated" ||
  !/^http:\/\/127\.0\.0\.1:\d+$/.test(base)
)
  throw Error(
    "Run node web/check.mjs --evaluate against a fresh temporary shop.",
  );
// Hand-labelled acceptance cases for the bundled catalog, not accuracy on live traffic.
// Each tuple contains the request, expected substring (null for no matches),
// and optional constraints independent of those inferred by the API.
const cases = [
  ["去自习，不要阅读灯和方格本", "座钟", { exclude: ["阅读灯", "方格本"] }],
  [
    "图书馆自习，排除折臂阅读灯、笔记本和座钟",
    "笔筒",
    { exclude: ["阅读灯", "方格本", "座钟"] },
  ],
  ["至少100元的自习用品", "阅读灯", { min: 10000 }],
  ["想买100元以上的耳机", "耳机", { min: 10000 }],
  ["想要不低于39元、不高于49元的自习用品", "方格本", { min: 3900, max: 4900 }],
  [
    "不要阅读灯，只要方格本，价格不要超过39元",
    "方格本",
    { max: 3900, exclude: "阅读灯" },
  ],
  ["高于39元的方格本，最多39.99元", null, { min: 3901, max: 3999 }],
  ["想要台灯，最低一百元，最高三百元", "阅读灯", { min: 10000, max: 30000 }],
  ["去图书馆自习，三百元以内", "阅读灯", { max: 30000 }],
  ["工位办公，想改造一下桌面", "键盘"],
  ["周末和朋友去野餐，最多200元", "提灯", { max: 20000 }],
  ["上下班通勤，预算不超过150元", "随行瓶", { max: 15000 }],
  ["健身训练，排除哑铃", "跳绳", { exclude: "哑铃" }],
  ["在家喝茶，找点居家好物", "陶杯"],
  ["喜欢听歌，预算500元", "耳机", { max: 50000 }],
  ["送同学生日礼物，一百块以内", "陶杯", { max: 10000 }],
  ["深绿台灯", "阅读灯", { spec: "深绿" }],
  ["通勤书包", "双肩包"],
  ["200元以内的充电器", "充电头", { max: 20000 }],
  ["日历", "翻页历"],
  ["耳机 米白", "耳机", { spec: "米白" }],
  [
    "露营，不要提灯，100到250元",
    "收纳箱",
    { min: 10000, max: 25000, exclude: "提灯" },
  ],
  ["预算 300 的阅读灯", "阅读灯", { max: 30000 }],
  ["100到170元的运动装备", "瑜伽垫", { min: 10000, max: 17000 }],
  ["三十九块钱买方格本", "方格本", { max: 3900 }],
  ["商品价格低于39元", null],
  ["1元以内的耳机", null],
  ["一台电冰箱", null],
  ["想找笔记本电脑", null],
  ["帮我挑围巾", null],
  ["帮我挑个台灯，预算500元", null, { limit: 10000 }],
  ["露营，预算两百五十元", "提灯", { limit: 18000, max: 18000 }],
];
const catalog = await (await fetch(base + "/api/catalog")).json();
const byId = new Map(catalog.goods.map((g) => [g.sid, g]));
const results = [];
for (const [query, expected, rule = {}] of cases) {
  const res = await fetch(base + "/api/guide", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      query,
      maxCents: rule.limit ?? null,
      useModel: false,
    }),
  });
  assert.equal(res.status, 200, query);
  const data = await res.json();
  assert.equal(data.mode, "offline");
  if (rule.min !== undefined) assert.equal(data.minCents, rule.min, query);
  if (rule.max !== undefined) assert.equal(data.maxCents, rule.max, query);
  const ids = new Set(),
    names = [];
  for (const pick of data.picks) {
    const g = byId.get(pick.sid);
    assert(
      g &&
        g.visible &&
        g.stock > 0 &&
        g.stock === pick.stock &&
        g.cents === pick.cents &&
        !ids.has(g.id),
      query,
    );
    ids.add(g.id);
    names.push(g.name);
    if (rule.max !== undefined) assert(pick.cents <= rule.max, query);
    if (rule.min !== undefined) assert(pick.cents >= rule.min, query);
    if (rule.exclude)
      for (const word of [rule.exclude].flat())
        assert(!g.name.includes(word), query);
    if (rule.spec) assert.equal(g.spec, rule.spec, query);
  }
  const pass =
    expected === null
      ? names.length === 0
      : names.some((name) => name.includes(expected));
  results.push({ query, expected, rule, results: names, pass });
}
const failed = results.filter((t) => !t.pass);
const output = {
  version: (await (await fetch(base + "/api/status")).json()).version,
  engine: "offline",
  passed: cases.length - failed.length,
  total: cases.length,
  results,
};
writeFileSync(
  new URL("../target/guide-evaluation.json", import.meta.url),
  JSON.stringify(output, null, 2) + "\n",
);
assert.deepEqual(failed, []);
console.log(
  "PASS",
  output.passed,
  "labelled shopping queries on fresh catalog; price, visibility, stock, unique products, exclusions and abstention",
);
