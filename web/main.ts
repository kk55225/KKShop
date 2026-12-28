import { createApp, ref } from "vue";
import { createPinia, defineStore } from "pinia";
import App from "./App.vue";
import "./style.css";

export type Row = Record<string, any>;
export type Sale = {
  id: number;
  sid: number;
  cents: number;
  quota: number;
  remaining: number;
  ends_ms: number;
  name: string;
  art: number;
  spec: string;
  stock: number;
  regular: number;
};
export type Item = {
  id: number;
  name: string;
  detail: string;
  cid: number;
  category: string;
  art: number;
  sid: number;
  cents: number;
  spec: string;
  stock: number;
  sold: number;
  featured: number;
  visible: boolean;
  version: number;
};
export const price = (n: number) =>
  "¥" + (n / 100).toLocaleString("zh-CN", { maximumFractionDigits: 2 });
export const photo = (id: number, k = 0) => `/goods/${id}-${k}.webp`;
export const status: Record<string, string> = {
  PENDING: "待支付",
  PAID: "待发货",
  SHIPPED: "待收货",
  DONE: "已完成",
  CANCELLED: "已取消",
  EXPIRED: "超时关闭",
  REQUESTED: "退款处理中",
  REFUNDED: "已退款",
};
export const stamp = (s: string) =>
  new Date(s).toLocaleString("sv-SE", { hour12: false });
export const toast = ref("");
let timer: number;
export function say(text: string) {
  toast.value = text;
  clearTimeout(timer);
  timer = window.setTimeout(() => (toast.value = ""), 3400);
}
export async function api(
  path: string,
  body?: unknown,
  method = body === undefined ? "GET" : "POST",
  key = "",
) {
  let res: Response;
  try {
    res = await fetch("/api/" + path, {
      method,
      headers: {
        "Content-Type": "application/json",
        Authorization: "Bearer " + (sessionStorage.token || ""),
        ...(key ? { "Idempotency-Key": key } : {}),
      },
      body: JSON.stringify(body),
    });
  } catch {
    throw Error("连接中断，请检查网络后重试");
  }
  const data = await res.json().catch(() => null);
  if (!res.ok) {
    if (res.status === 401 && !path.startsWith("session/")) {
      sessionStorage.removeItem("token");
      location.reload();
    }
    throw Error(data?.error || "操作失败，请检查输入或刷新数据");
  }
  return data;
}
export const useStore = defineStore("app", () => {
  const user = ref<Row>(),
    goods = ref<Item[]>([]),
    sales = ref<Sale[]>([]),
    clockOffset = ref(0),
    cats = ref<Row[]>([]),
    coupons = ref<Row[]>([]),
    bag = ref<Row[]>([]),
    claimed = ref<number[]>([]),
    owned = ref<number[]>([]),
    manage = ref<Row>({}),
    lab = ref(false),
    guide = ref("offline"),
    initError = ref(""),
    demo = ref(false),
    loading = ref(true);
  async function refresh() {
    const admin = user.value && user.value.kind !== "BUYER";
    const c = await api("catalog?seller=" + !!admin);
    goods.value = c.goods;
    sales.value = c.flashSales;
    clockOffset.value = c.serverNow - Date.now();
    cats.value = c.categories;
    coupons.value = c.coupons;
    if (user.value) {
      if (admin) manage.value = await api("management");
      else {
        const b = await api("bag");
        bag.value = b.rows;
        owned.value = b.owned;
        claimed.value = b.claimed;
      }
    }
  }
  async function init() {
    loading.value = true;
    initError.value = "";
    try {
      const status = await api("status");
      guide.value = status.guide || "offline";
      demo.value = status.demo;
      lab.value = status.lab;
      if (sessionStorage.token) user.value = await api("me");
      await refresh();
    } catch (e) {
      initError.value = (e as Error).message;
    } finally {
      loading.value = false;
    }
  }
  return {
    user,
    guide,
    initError,
    goods,
    cats,
    sales,
    clockOffset,
    coupons,
    bag,
    owned,
    claimed,
    manage,
    demo,
    lab,
    loading,
    refresh,
    init,
  };
});
const app = createApp(App);
app.use(createPinia());
app.config.errorHandler = (e) => say((e as Error).message || "请重试");
app.mount("#app");
