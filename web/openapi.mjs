// Generate offline Swagger UI and a versioned contract before Vite runs.
import { copyFileSync, mkdirSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import SwaggerParser from "@apidevtools/swagger-parser";
import pkg from "./package.json" with { type: "json" };
const { version } = pkg;

const str = { type: "string" },
  int = { type: "integer", format: "int64" },
  bool = { type: "boolean" },
  timestamp = { type: "string", format: "date-time" };
const obj = (properties, required = Object.keys(properties)) => ({
  type: "object",
  properties,
  ...(required.length ? { required } : {}),
});
const array = (items) => ({ type: "array", items }),
  ref = (name) => ({ $ref: "#/components/schemas/" + name });
const choice = (...values) => ({ ...str, enum: values });
const states = choice(
  "PENDING",
  "PAID",
  "SHIPPED",
  "DONE",
  "CANCELLED",
  "EXPIRED",
  "REQUESTED",
  "REFUNDED",
);
const text = (maxLength) => ({ ...str, maxLength });
const schemas = {
  Error: obj({ error: str }),
  Profile: obj({
    id: int,
    login: str,
    nickname: str,
    address: str,
    kind: choice("BUYER", "STAFF", "ADMIN"),
  }),
  Session: obj({ user: ref("Profile"), token: str }),
  Line: obj({
    sid: int,
    qty: { ...int, minimum: 1, maximum: 99 },
    cents: { ...int, minimum: 1 },
  }),
  Checkout: {
    ...obj(
      {
        address: text(255),
        items: { ...array(ref("Line")), minItems: 1, maxItems: 80 },
        coupon: { ...int, nullable: true },
        saleId: { ...int, nullable: true },
      },
      ["address", "items"],
    ),
    example: {
      address: "演示路 12 号",
      items: [{ sid: 1, qty: 1, cents: 45900 }],
    },
  },
  Variant: obj({
    sid: int,
    spec: text(32),
    stock: int,
    cents: int,
    original: int,
  }),
  Product: obj({
    id: int,
    version: int,
    name: text(60),
    detail: text(500),
    art: int,
    cid: int,
    visible: bool,
    featured: int,
    variants: array(ref("Variant")),
  }),
  Offer: obj({
    id: int,
    sid: int,
    name: str,
    spec: str,
    art: int,
    cents: int,
    quota: int,
    remaining: int,
    regular: int,
    stock: int,
    ends_ms: int,
  }),
  Order: obj({
    id: str,
    state: states,
    created: timestamp,
    address: str,
    subtotal: int,
    discount: int,
    freight: int,
    amount: int,
    tracking: str,
    reason: str,
    saleId: { ...int, nullable: true },
    items: array(
      obj({ sid: int, name: str, spec: str, art: int, cents: int, qty: int }),
    ),
    events: array(obj({ state: states, created: timestamp, note: str })),
  }),
  Notice: obj({
    event_id: int,
    oid: str,
    state: states,
    seen: bool,
    created: timestamp,
  }),
  Report: obj({
    checkedAt: timestamp,
    orders: int,
    skus: int,
    campaigns: int,
    transport: choice("LOCAL", "RabbitMQ"),
    checks: array(
      obj({ code: str, label: str, errors: int, examples: array(str) }),
    ),
    delivery: obj({
      pending: int,
      inFlight: int,
      overdue: int,
      received: int,
      missing: array(
        obj({ id: int, oid: str, state: states, sent: timestamp }),
      ),
    }),
    cache: obj({
      redis: bool,
      memoryHits: int,
      redisHits: int,
      databaseReads: int,
      errors: int,
    }),
  }),
};
const paths = {};
const content = (schema) => ({ "application/json": { schema } });
const param = (name, schema, where = "query") => ({
  name,
  in: where,
  required: where !== "query",
  schema,
});
function route(
  method,
  path,
  tag,
  summary,
  role,
  { input, result, params = [], details = "", ids = {} } = {},
) {
  const p = (paths[path] ??= {});
  const publicRoute = role === "公开";
  const responses = {
    200: {
      description: "操作成功",
      ...(result ? { content: content(result) } : {}),
    },
  };
  for (const [code, description] of Object.entries({
    400: "格式错误",
    401: "登录失效",
    403: "权限不足",
    404: "记录不存在",
    409: "业务冲突",
    429: "请求过多",
  })) {
    responses[code] = { description, content: content(ref("Error")) };
  }
  p[method] = {
    tags: [tag],
    summary,
    description: "权限 · " + role + "。" + details,
    security:
      path === "/catalog" || path === "/guide"
        ? [{ bearer: [] }, {}]
        : publicRoute
          ? []
          : [{ bearer: [] }],
    operationId:
      method + "_" + path.replace(/[{}]/g, "").split("/").slice(1).join("_"),
    parameters: [
      ...Array.from(path.matchAll(/\{(\w+)\}/g), (m) =>
        param(m[1], ids[m[1]] ?? int, "path"),
      ),
      ...params,
    ],
    ...(input
      ? { requestBody: { required: true, content: content(input) } }
      : {}),
    responses,
  };
}
const auth = "账号与会话",
  goods = "商品与营销",
  trade = "下单与履约",
  ops = "卖家与运维";
route("get", "/status", auth, "服务就绪状态", "公开", {
  result: obj({
    version: str,
    status: str,
    ready: bool,
    demo: bool,
    lab: bool,
    guide: choice("offline", "qwen", "ollama"),
  }),
});
route("post", "/session/{mode}", auth, "登录、注册或演示登录", "公开", {
  ids: { mode: choice("demo", "login", "register") },
  input: {
    ...obj(
      { login: str, password: { ...str, format: "password" }, nickname: str },
      ["login"],
    ),
    example: { login: "buyer" },
  },
  result: ref("Session"),
  details:
    "demo 传 buyer 或 seller，需开启演示。login 需要密码，register 还需要 nickname。",
});
route("post", "/logout", auth, "撤销当前会话", "已登录");
route("get", "/me", auth, "查询账户信息", "已登录", { result: ref("Profile") });
route("put", "/me", auth, "编辑资料或修改密码", "已登录", {
  input: obj(
    { nickname: text(32), address: text(255), oldPass: str, newPass: str },
    ["nickname"],
  ),
  details: "改密后所有票据撤销。",
});
const seller = param("seller", bool);
const list = array(obj({}, []));
route("post", "/guide", goods, "按场景、规格和预算检索在售商品", "公开", {
  details:
    "useModel 默认关闭。开启时仅登录买家可以请求模型辅助。模型不可用时回退离线检索。商品价格和库存由服务器读取。",
  input: obj(
    {
      query: { ...str, minLength: 1, maxLength: 140 },
      maxCents: { ...int, nullable: true, minimum: 0 },
      useModel: { ...bool, nullable: true, default: false },
    },
    ["query"],
  ),
  result: obj({
    mode: choice("offline", "qwen", "ollama"),
    topic: str,
    minCents: { ...int, nullable: true },
    maxCents: { ...int, nullable: true },
    fallback: bool,
    picks: array(obj({ sid: int, cents: int, stock: int, reason: str })),
  }),
});
route(
  "get",
  "/operations/restock",
  "运营",
  "按近两周成交估算备货缺口",
  "卖家",
  {
    params: [
      param("days", { ...int, minimum: 1, maximum: 60, default: 14 }, "query"),
    ],
    result: array(
      obj({
        sid: int,
        stock: int,
        recent: int,
        previous: int,
        target: int,
        gap: int,
      }),
    ),
  },
);
route("get", "/catalog", goods, "商品、规格、分类和活动", "公开", {
  params: [seller],
  details: "seller=true 时需卖家会话，包含下架商品。",
  result: obj({
    serverNow: int,
    goods: list,
    categories: list,
    coupons: list,
    flashSales: array(ref("Offer")),
  }),
});
route("get", "/reviews/{pid}", goods, "最近 30 条评价", "公开", {
  result: list,
});
route("get", "/bag", trade, "购物袋、收藏和优惠券", "买家", {
  result: obj({ rows: list, claimed: array(int), owned: array(int) }),
});
route("put", "/bag/{sid}", trade, "更改购物袋或收藏", "买家", {
  input: obj({ qty: int, saved: bool }),
});
route("post", "/claim/{cid}", trade, "领取优惠券", "买家");
const requestKey = param(
  "Idempotency-Key",
  { type: "string", pattern: "^[a-zA-Z0-9_-]{12,80}$" },
  "header",
);
route(
  "post",
  "/orders/resolve",
  trade,
  "核对下单结果并关闭未成单请求",
  "买家",
  {
    params: [requestKey],
    result: obj({
      outcome: choice("FOUND", "CLOSED"),
      id: { ...str, nullable: true },
      amount: { ...int, nullable: true },
    }),
    details:
      "只使用原请求号。FOUND 返回原单号与金额（分），保留订单当前状态。CLOSED 表示未成单且已拦截同号的迟到请求。可重复核对。",
  },
);
route("post", "/orders", trade, "幂等下单", "买家", {
  input: ref("Checkout"),
  params: [requestKey],
  result: obj({ id: str }),
  details:
    "重试沿用请求号和原始内容。限时购提供 saleId，单件单规格，不可用券。繁忙返回 429。",
});
const params = [
  seller,
  param("q", text(80)),
  param("state", states),
  param("after", text(40)),
  param("size", { ...int, minimum: 1, maximum: 200 }),
];
route("get", "/orders/page", trade, "按游标查看订单", "买家或卖家", {
  params,
  result: obj({
    rows: array(ref("Order")),
    nextCursor: { ...str, nullable: true },
  }),
  details: "卖家须传 seller=true。下一页将 nextCursor 传入 after。",
});
route("get", "/orders", trade, "订单数组兼容接口", "买家或卖家", {
  params,
  result: array(ref("Order")),
});
route(
  "post",
  "/orders/{id}/{action}",
  trade,
  "支付、发货、取消、收货和退款",
  "按动作校验",
  {
    ids: {
      id: str,
      action: choice(
        "pay",
        "ship",
        "cancel",
        "finish",
        "refund",
        "accept",
        "reject",
      ),
    },
    input: obj({ note: text(200) }),
    details:
      "卖家负责 ship、accept、reject。发货传单号，退款或拒绝传理由，其他操作传空字符串。",
  },
);
route("post", "/review/{id}/{sid}", trade, "评价已完成订单", "买家", {
  ids: { id: str },
  input: obj({ stars: { ...int, minimum: 1, maximum: 5 }, body: text(300) }),
});
route("get", "/notices", trade, "最近 20 条订单通知", "买家", {
  result: array(ref("Notice")),
});
route("put", "/notices/{id}/seen", trade, "标记本人通知已读", "买家");
route("put", "/goods", goods, "发布或编辑商品", "卖家", {
  input: ref("Product"),
  details: "新规格 sid 和 original 为 0，已有规格的 original 为读到的库存。",
});
route("post", "/offers", goods, "发放优惠券", "管理员", {
  input: obj({
    name: text(48),
    threshold: int,
    discount: int,
    count: int,
    days: int,
  }),
});
route("post", "/categories", goods, "创建或重命名分类", "管理员", {
  input: obj({ id: int, name: text(24) }),
});
route("post", "/flash-sales", goods, "发布限时购", "管理员", {
  input: obj({ sid: int, cents: int, quota: int, minutes: int }),
});
route("post", "/flash-sales/{id}/stop", goods, "提前结束活动", "管理员");
route(
  "get",
  "/operations/overview",
  ops,
  "经营概览与最近 60 个自然日的成交数据",
  "卖家",
  {
    result: obj({
      today: str,
      summary: obj({
        orders: int,
        amount: int,
        refunded: int,
        awaitingShipment: int,
        awaitingRefund: int,
      }),
      trend: array(obj({ date: str, amount: int, orders: int })),
      rank: array(obj({ name: str, art: int, units: int })),
    }),
    details: "金额单位为分。按下单日期和当前状态统计，空白日期补零。",
  },
);
route(
  "get",
  "/management/log/{section}",
  ops,
  "按需读取库存流水或操作记录",
  "卖家",
  { ids: { section: choice("stock", "audit") }, result: list },
);
route("get", "/management/members", ops, "分页读取会员权限", "管理员", {
  params: [param("after", { ...int, minimum: 0 })],
  result: obj({ rows: list, next: { ...int, nullable: true } }),
});
route("get", "/management", ops, "经营汇总、库存和审计记录", "卖家", {
  result: obj({
    members: list,
    audit: list,
    stock: list,
    sales: list,
    today: str,
    rank: list,
  }),
});
route("put", "/member/{id}", ops, "更改角色和启用状态", "管理员", {
  input: obj({ kind: choice("BUYER", "STAFF", "ADMIN"), enabled: bool }),
});
route("get", "/operations/report", ops, "交易核对与投递监测", "管理员", {
  result: ref("Report"),
});
route("post", "/operations/notices/{id}/retry", ops, "补发超时通知", "管理员", {
  details: "只接受已发布满 60 秒、仍未送达的事件编号，写入审计日志。",
});
const lab = "交易实验室";
schemas.LabPlan = obj({
  buyers: { ...int, minimum: 1, maximum: 1000 },
  stock: { ...int, minimum: 1, maximum: 1000 },
  parallelism: { ...int, minimum: 1, maximum: 32 },
  scenario: choice("NORMAL", "ROLLBACK", "RETRY", "REDELIVER"),
  strategies: {
    ...array(choice("CONDITIONAL", "LOCK", "VERSION")),
    minItems: 1,
    maxItems: 3,
    uniqueItems: true,
  },
});
schemas.LabSale = obj({
  sequence: int,
  buyer: int,
  remaining: int,
  elapsedUs: int,
  latencyUs: int,
  conflicts: int,
  rolledBack: bool,
  retried: bool,
  duplicates: int,
});
schemas.LabResult = obj({
  strategy: str,
  orders: int,
  stock: int,
  rejected: int,
  notices: int,
  rollbacks: int,
  replays: int,
  duplicates: int,
  conflicts: int,
  durationUs: int,
  p50Us: int,
  p95Us: int,
  p99Us: int,
  balanced: bool,
  sales: array(ref("LabSale")),
});
const summary = {
  id: str,
  started: timestamp,
  plan: ref("LabPlan"),
  state: choice("RUNNING", "DONE", "FAILED", "CANCELLED"),
};
schemas.LabRun = obj({
  ...summary,
  completed: int,
  message: str,
  results: array(ref("LabResult")),
});
route("get", "/lab/runs", lab, "最近八次实验中的本人记录", "演示管理员", {
  result: array(obj(summary)),
});
route("post", "/lab/runs", lab, "在独立 H2 库启动实验", "演示管理员", {
  details:
    "并发数不得超过买家数。每次最多三组，60 秒超时，已有任务时返回 429。",
  input: ref("LabPlan"),
  result: ref("LabRun"),
});
route("get", "/lab/runs/{id}", lab, "读取实验进度与实测结果", "演示管理员", {
  ids: { id: str },
  result: ref("LabRun"),
});
route("post", "/lab/runs/{id}/cancel", lab, "请求停止实验", "演示管理员", {
  ids: { id: str },
});
const sample = {
  requests: int,
  throttled: int,
  failures: int,
  totalUs: int,
  maxUs: int,
};
route(
  "get",
  "/operations/runtime",
  ops,
  "查看最近 60 秒流量和 JVM、数据库连接池快照",
  "管理员",
  {
    result: obj({
      sampledAt: timestamp,
      uptimeSeconds: int,
      heapBytes: int,
      maxHeapBytes: int,
      dbActive: int,
      dbIdle: int,
      dbWaiting: int,
      dbCapacity: int,
      traffic: obj({
        ...sample,
        active: int,
        series: array(obj({ ...sample, second: int })),
      }),
    }),
  },
);
const doc = {
  openapi: "3.0.3",
  info: {
    title: "KKShop API",
    version,
    description:
      "金额单位为分。演示登录取得 token 后，点 Authorize 填入令牌即可操作。写请求会修改当前实例的数据。",
  },
  servers: [{ url: "/api" }],
  paths,
  components: {
    schemas,
    securitySchemes: { bearer: { type: "http", scheme: "bearer" } },
  },
};
await SwaggerParser.validate(structuredClone(doc));
const dir = "public/reference";
mkdirSync(dir, { recursive: true });
for (const file of [
  "swagger-ui-bundle.js",
  "swagger-ui-bundle.js.LICENSE.txt",
  "swagger-ui.css",
  "LICENSE",
  "NOTICE",
]) {
  copyFileSync(join("node_modules/swagger-ui-dist", file), join(dir, file));
}
writeFileSync(dir + "/openapi.json", JSON.stringify(doc, null, 2));
writeFileSync(
  dir + "/init.js",
  'SwaggerUIBundle({url:"/reference/openapi.json",dom_id:"#swagger-ui",validatorUrl:null,persistAuthorization:false,docExpansion:"list",deepLinking:true,queryConfigEnabled:false});',
);
console.log(
  "Validated OpenAPI",
  version,
  Object.values(paths).flatMap(Object.keys).length,
  "operations",
);
