import { ref } from "vue";
import { defineStore } from "pinia";
import { api } from "./api";
export { api };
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
    lab = ref(false),
    guide = ref("offline"),
    initError = ref(""),
    demo = ref(false),
    loading = ref(true);
  let revision = 0;
  async function refresh() {
    const run = ++revision;
    const admin = user.value && user.value.kind !== "BUYER";
    const [c, b] = await Promise.all([
      api("catalog?seller=" + !!admin),
      user.value && !admin ? api("bag") : null,
    ]);
    if (run !== revision) return;
    goods.value = c.goods;
    sales.value = c.flashSales;
    clockOffset.value = c.serverNow - Date.now();
    cats.value = c.categories;
    coupons.value = c.coupons;
    if (b) {
      bag.value = b.rows;
      owned.value = b.owned;
      claimed.value = b.claimed;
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
    demo,
    lab,
    loading,
    refresh,
    init,
  };
});
