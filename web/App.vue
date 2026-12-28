<script setup lang="ts">
import {
  ref,
  computed,
  onMounted,
  watch,
  defineAsyncComponent,
  nextTick,
} from "vue";
import {
  Search,
  ShoppingBag,
  Heart,
  UserRound,
  ArrowUpRight,
  ChevronLeft,
  ChevronRight,
  Plus,
  Minus,
  X,
  Store,
  Check,
  Package,
  ShoppingCart,
  SlidersHorizontal,
  Sparkles,
  Scale,
  Link2,
  CheckCheck,
} from "@lucide/vue";
import {
  useStore,
  api,
  photo,
  price,
  say,
  toast,
  type Row,
  type Item,
} from "./store";
import Orders from "./Orders.vue";
import { useCheckout } from "./useCheckout";
import { delivery, freeShipping } from "./pricing";
import SaleStrip from "./SaleStrip.vue";
const Guide = defineAsyncComponent(() => import("./Guide.vue"));
const Compare = defineAsyncComponent(() => import("./Compare.vue"));
const Admin = defineAsyncComponent(() => import("./Admin.vue"));
const labRoute = location.pathname === "/lab";
const s = useStore(),
  page = ref("shop"),
  modal = ref(""),
  query = ref(""),
  category = ref(0),
  slide = ref(0),
  sort = ref("默认排序"),
  inStock = ref(false),
  limit = ref(12),
  ceiling = ref<number>(),
  receipt = ref("");
const {
  pending,
  unresolved,
  problem: receiptProblem,
  submitOrder,
  resolve,
} = useCheckout(
  (id) => {
    go("orders");
    receipt.value = id || "";
  },
  async () => {
    if (page.value === "cart") await refreshCart();
    else await s.refresh().catch(() => say("请刷新查看最新库存"));
  },
);
const seller = computed(() => s.user && s.user.kind !== "BUYER");
const all = computed(() => {
  const products = new Map<number, Item>();
  for (const item of s.goods) {
    const current = products.get(item.id);
    if (!current) {
      products.set(item.id, { ...item });
      continue;
    }
    const better =
      (item.stock && !current.stock) ||
      (!!item.stock === !!current.stock && item.cents < current.cents);
    products.set(item.id, {
      ...(better ? item : current),
      sold: current.sold + item.sold,
    });
  }
  return Array.from(products.values());
});
const banners = computed(() =>
  all.value
    .filter((p) => p.featured && p.stock)
    .sort((a, b) => a.featured - b.featured),
);
const hero = computed(() => banners.value[slide.value % banners.value.length]);
const themes = ["#dce9df", "#f7e5d5", "#f7edca", "#dbe6eb"];
const themesText = [
  "听见片刻安静",
  "慢慢喝一杯",
  "点亮阅读时光",
  "带上周末出发",
];
const prefs = (sid: number) =>
  s.bag.find((i) => i.sid === sid) || { qty: 0, saved: false };
const liked = (id: number) =>
  s.goods.some((p) => p.id === id && prefs(p.sid).saved);
function listFrom(storage: Storage, key: string): number[] {
  try {
    const stored = JSON.parse(storage.getItem(key) || "[]");
    return Array.isArray(stored) ? stored.filter(Number.isSafeInteger) : [];
  } catch {
    return [];
  }
}
const compareIds = ref(listFrom(sessionStorage, "kkcompare").slice(0, 3));
const compared = computed(() =>
  compareIds.value.flatMap((id) => s.goods.filter((g) => g.sid === id)),
);
const backPage = ref("shop");
const guideBudget = ref<number | null>(null);
const activeBudget = computed(() => {
  const origin = page.value === "compare" ? backPage.value : page.value;
  if (origin === "guide") return guideBudget.value;
  return typeof ceiling.value === "number"
    ? Math.round(ceiling.value * 100)
    : null;
});
function choose(p: Item) {
  const existing = compared.value.find((g) => g.id === p.id);
  if (existing?.sid === p.sid)
    compareIds.value = compareIds.value.filter((id) => id !== p.sid);
  else if (existing) replaceChoice(existing.sid, p.sid);
  else if (compared.value.length >= 3)
    return say("最多对比三款商品，请先移除一款");
  else compareIds.value = [...compared.value.map((g) => g.sid), p.sid];
  if (page.value === "compare" && !compared.value.length) go(backPage.value);
}
function replaceChoice(before: number, after: number) {
  compareIds.value = compareIds.value.map((id) => (id === before ? after : id));
}
watch(compareIds, (ids) => {
  sessionStorage.kkcompare = JSON.stringify(ids);
});
const bundleCap = ref<number | null>(null);
function compareBundle(products: Item[], cap: number) {
  compareIds.value = products.map((p) => p.sid);
  showCompare();
  bundleCap.value = cap;
}
function showCompare() {
  bundleCap.value = null;
  backPage.value = page.value;
  page.value = "compare";
  modal.value = "";
  window.scrollTo(0, 0);
}
const filtered = computed(
  () =>
    !!(
      query.value.trim() ||
      category.value ||
      inStock.value ||
      typeof ceiling.value === "number"
    ),
);
const normalized = (v: string) => v.normalize("NFKC").toLowerCase().trim();
const goods = computed(() => {
  const words = normalized(query.value).split(/\s+/).filter(Boolean);
  const matches = (p: Item) =>
    words.every((w) =>
      normalized(
        p.name + " " + p.spec + " " + p.detail + " " + p.category,
      ).includes(w),
    ) &&
    (typeof ceiling.value !== "number" ||
      p.cents <= Math.round(ceiling.value * 100)) &&
    (!inStock.value || p.stock > 0);
  let list = all.value.flatMap((p) => {
    if (
      (category.value && p.cid !== category.value) ||
      (page.value === "saved" && !liked(p.id))
    )
      return [];
    if (matches(p)) return [p];
    const other = s.goods
      .filter((v) => v.id === p.id && matches(v))
      .sort(
        (a, b) =>
          Number(b.stock > 0) - Number(a.stock > 0) || a.cents - b.cents,
      )[0];
    return other ? [{ ...other, sold: p.sold }] : [];
  });
  if (sort.value === "价格升序") list.sort((a, b) => a.cents - b.cents);
  if (sort.value === "价格降序") list.sort((a, b) => b.cents - a.cents);
  if (sort.value === "新品优先") list.reverse();
  if (sort.value === "销量优先") list.sort((a, b) => b.sold - a.sold);
  return list;
});
watch([category, query, sort, inStock, ceiling], () => (limit.value = 12));
const selected = ref<Item>(),
  pic = ref(0),
  qty = ref(1),
  reviews = ref<Row[]>([]),
  recent = ref<number[]>(listFrom(localStorage, "kkseen").slice(0, 6));
const variants = computed(() =>
  s.goods.filter((p) => p.id === selected.value?.id),
);
const login = ref({ login: "", password: "", nickname: "" }),
  register = ref(false);
const address = ref(""),
  coupon = ref<number | null>(null),
  checked = ref<number[]>([]),
  profile = ref<Row>({});
const cart = computed(() => s.goods.filter((p) => prefs(p.sid).qty > 0));
const count = computed(() =>
  cart.value.reduce((a, i) => a + prefs(i.sid).qty, 0),
);
const lines = computed(() =>
  cart.value.filter((p) => checked.value.includes(p.sid)),
);
const subtotal = computed(() =>
  lines.value.reduce((a, i) => a + i.cents * prefs(i.sid).qty, 0),
);
const freight = computed(() => delivery(subtotal.value));
const offers = computed(() =>
  s.coupons.filter(
    (o) => s.owned.includes(o.id) && subtotal.value >= o.threshold_cents,
  ),
);
const discount = computed(
  () => offers.value.find((o) => o.id === coupon.value)?.discount || 0,
);
const bestCoupon = computed(
  () => [...offers.value].sort((a, b) => b.discount - a.discount)[0],
);
const blocked = computed(() =>
  lines.value.some((p) => p.stock < prefs(p.sid).qty),
);
const changing = ref(new Set<number>());
const flash = ref<InstanceType<typeof SaleStrip>>(),
  resumeSale = ref(0);
const resumePage = ref(""),
  resumeItem = ref(0);
function localStorageClear() {
  localStorage.removeItem("kkseen");
}
function variantPic(item: Item) {
  return (
    Math.max(
      0,
      s.goods
        .filter((v) => v.id === item.id)
        .findIndex((v) => v.sid === item.sid),
    ) % 2
  );
}
function linkFor(item: Item) {
  return location.origin + "/?sku=" + item.sid;
}
async function share(item: Item) {
  try {
    await navigator.clipboard.writeText(linkFor(item));
    say("已复制当前规格链接");
  } catch {
    window.prompt("复制商品链接", linkFor(item));
  }
}
watch([page, modal, () => selected.value?.sid], () => {
  if (seller.value || !s.goods.length || location.pathname !== "/") return;
  const path =
    modal.value === "detail" && selected.value
      ? "/?sku=" + selected.value.sid
      : page.value === "guide"
        ? "/?view=guide"
        : "/";
  if (location.pathname + location.search !== path)
    history.replaceState(null, "", path);
});
let previousFocus: HTMLElement | null = null;
const modalBox = ref<HTMLElement>();
watch(modal, async (next, prev) => {
  if (!prev && next) previousFocus = document.activeElement as HTMLElement;
  await nextTick();
  if (next) {
    modalBox.value?.focus({ preventScroll: true });
  } else {
    resumePage.value = "";
    resumeSale.value = 0;
    resumeItem.value = 0;
    previousFocus?.focus({ preventScroll: true });
  }
});
function trap(e: KeyboardEvent) {
  const focusable = modalBox.value?.querySelectorAll<HTMLElement>(
    "button:not(:disabled),input,select,textarea,summary",
  );
  if (!focusable?.length) return;
  const first = focusable[0],
    last = focusable[focusable.length - 1];
  if (
    e.shiftKey &&
    (document.activeElement === first ||
      document.activeElement === modalBox.value)
  ) {
    e.preventDefault();
    last.focus();
  } else if (!e.shiftKey && document.activeElement === last) {
    e.preventDefault();
    first.focus();
  }
}
function reset() {
  category.value = 0;
  query.value = "";
  ceiling.value = undefined;
  inStock.value = false;
  sort.value = "默认排序";
  limit.value = 12;
}
function auth() {
  if (s.user) return true;
  resumeItem.value = modal.value === "detail" ? selected.value?.sid || 0 : 0;
  modal.value = "login";
  return false;
}
const cartLoading = ref(false),
  cartError = ref(""),
  cartUpdates = ref<string[]>([]);
async function refreshCart() {
  if (cartLoading.value || pending.value || changing.value.size) return;
  const snapshot = cart.value.map((p) => ({
    sid: p.sid,
    name: p.name + " · " + p.spec,
    cents: p.cents,
    qty: prefs(p.sid).qty,
  }));
  cartLoading.value = true;
  cartError.value = "";
  cartUpdates.value = [];
  try {
    await s.refresh();
    if (page.value !== "cart") return;
    for (const p of snapshot) {
      const current = cart.value.find((g) => g.sid === p.sid);
      if (!current) {
        cartUpdates.value.push(p.name + " 已下架或已移出购物袋");
        continue;
      }
      if (current.cents !== p.cents)
        cartUpdates.value.push(
          p.name +
            " 单价从 " +
            price(p.cents) +
            " 变为 " +
            price(current.cents),
        );
      if (p.qty !== prefs(p.sid).qty)
        cartUpdates.value.push(
          p.name + " 数量变为 " + prefs(p.sid).qty + " 件",
        );
    }
    checked.value = cart.value
      .filter(
        (p) =>
          p.stock >= prefs(p.sid).qty &&
          snapshot.some(
            (old) =>
              old.sid === p.sid &&
              old.cents === p.cents &&
              old.qty === prefs(p.sid).qty,
          ),
      )
      .map((p) => p.sid);
    if (!snapshot.length)
      checked.value = cart.value
        .filter((p) => p.stock >= prefs(p.sid).qty)
        .map((p) => p.sid);
  } catch (e) {
    cartError.value = (e as Error).message;
  } finally {
    cartLoading.value = false;
  }
}
function go(p: string) {
  if (!["shop", "guide"].includes(p) && !s.user) {
    resumePage.value = p === "profile" ? "" : p;
    auth();
    return;
  }
  receipt.value = "";
  page.value = p;
  if (p === "shop" || p === "saved") reset();
  modal.value = "";
  window.scrollTo(0, 0);
  if (p === "profile") profile.value = { ...s.user };
  if (p === "cart") {
    coupon.value = null;
    address.value = s.user?.address || "";
    if (changing.value.size) {
      cartError.value = "正在保存购物袋，请稍后重试";
      return;
    }
    void refreshCart();
  }
}
async function open(item: Item) {
  selected.value = item;
  pic.value = variantPic(item);
  qty.value = 1;
  modal.value = "detail";
  reviews.value = [];
  recent.value = [item.id, ...recent.value.filter((x) => x !== item.id)].slice(
    0,
    6,
  );
  localStorage.kkseen = JSON.stringify(recent.value);
  const result = await api("reviews/" + item.id);
  if (selected.value?.id === item.id) reviews.value = result;
}
async function session(name?: string) {
  const data = await api(
    "session/" + (name ? "demo" : register.value ? "register" : "login"),
    name ? { login: name } : login.value,
  );
  sessionStorage.token = data.token;
  login.value = { login: "", password: "", nickname: "" };
  register.value = false;
  if (data.user.kind !== "BUYER") {
    location.href =
      labRoute && data.user.kind === "ADMIN" && s.lab
        ? "/lab"
        : location.pathname === "/seller"
          ? "/seller" + location.search
          : "/seller";
    return;
  }
  const target = resumeItem.value,
    units = qty.value,
    destination = resumePage.value,
    offer = resumeSale.value;
  resumeItem.value = 0;
  resumePage.value = "";
  modal.value = "";
  if (location.pathname !== "/") history.replaceState(null, "", "/");
  s.user = data.user;
  await s.refresh();
  if (target) {
    const item = s.goods.find((p) => p.sid === target);
    if (item) {
      await open(item);
      qty.value = Math.max(1, Math.min(units, item.stock));
      say("已保留所选规格和数量，请确认后加入购物袋");
    } else say("该商品暂时无法购买");
  } else if (offer) {
    await nextTick();
    if (!flash.value?.resume(offer)) say("限时购已结束或库存不足，请重新选择");
  } else if (destination) go(destination);
}
async function logout() {
  await api("logout", {});
  sessionStorage.removeItem("token");
  sessionStorage.removeItem("checkout");
  location.href = "/";
}
async function pref(p: Item, n: number, save: boolean) {
  if (!auth()) return;
  if (n > p.stock && n > prefs(p.sid).qty) return say("库存不足");
  if (changing.value.has(p.sid)) return;
  changing.value.add(p.sid);
  try {
    await api("bag/" + p.sid, { qty: n, saved: save }, "PUT");
    s.bag = s.bag.filter((b) => b.sid !== p.sid);
    s.bag.push({ sid: p.sid, qty: n, saved: save });
  } finally {
    changing.value.delete(p.sid);
  }
}
async function like(p: Item) {
  const f = s.goods.find((i) => i.id === p.id && prefs(i.sid).saved) || p;
  await pref(f, prefs(f.sid).qty, !liked(f.id));
}
async function add(p: Item) {
  if (!auth()) return;
  let n = qty.value + prefs(p.sid).qty;
  if (n > p.stock) return say("购物袋中已有同款，库存不足");
  await pref(p, n, prefs(p.sid).saved);
  modal.value = "";
  say("已加入购物袋");
}
async function checkout() {
  if (cartLoading.value || cartError.value) return;
  if (blocked.value || changing.value.size) return say("请检查商品数量与库存");
  if (!address.value.trim() || !lines.value.length)
    return say("请选择商品并填写收货信息");
  if (pending.value) return;
  const body = {
    address: address.value,
    coupon: discount.value ? coupon.value : null,
    items: lines.value.map((p) => ({
      sid: p.sid,
      cents: p.cents,
      qty: prefs(p.sid).qty,
    })),
  };
  await submitOrder(body);
}
async function edit() {
  await api("me", profile.value, "PUT");
  if (profile.value.newPass) {
    sessionStorage.removeItem("token");
    location.reload();
    return;
  }
  s.user = await api("me");
  say("已保存");
}
async function claim(id: number) {
  if (auth()) {
    await api("claim/" + id, {});
    await s.refresh();
    say("优惠券已领取");
  }
}
function turn(n: number) {
  slide.value = (slide.value + n + banners.value.length) % banners.value.length;
}
onMounted(async () => {
  await s.init();
  if (location.pathname === "/" && !seller.value) {
    const params = new URLSearchParams(location.search);
    if (params.get("view") === "guide") page.value = "guide";
    if (params.has("sku")) {
      const item = s.goods.find((p) => p.sid === Number(params.get("sku")));
      if (item) await open(item);
      else say("此商品已下架或规格不存在");
    }
  }
  if (location.pathname === "/seller" && !seller.value) modal.value = "login";
  if (location.pathname === "/lab") {
    if (!s.lab) say("当前实例未启用交易实验室");
    else if (!s.user) modal.value = "login";
    else if (s.user.kind !== "ADMIN") say("请使用体验卖家进入交易实验室");
  }
});
</script>
<template>
  <div v-if="toast" role="status" class="toast">{{ toast }}</div>
  <div v-if="s.loading" class="empty">KKSHOP · 正在打开</div>
  <div class="empty" v-else-if="s.initError" role="alert">
    {{ s.initError }} <button @click="s.init()">重新加载</button>
  </div>
  <Admin v-else-if="seller" @logout="logout" />
  <template v-else>
    <header>
      <div class="wrap flex nav">
        <button class="brand" @click="go('shop')"><span>kk</span>KKSHOP</button>
        <nav class="flex">
          <button :class="{ active: page === 'shop' }" @click="go('shop')">
            商城首页</button
          ><button
            class="flex guideLink"
            @click="go('guide')"
            :class="{ active: page === 'guide' }"
          >
            <Sparkles :size="16" />智能导购</button
          ><button @click="go('saved')" :class="{ active: page === 'saved' }">
            我的收藏</button
          ><button @click="go('orders')" :class="{ active: page === 'orders' }">
            我的订单
          </button>
        </nav>
        <label class="search flex"
          ><Search :size="18" /><input
            v-model="query"
            placeholder="搜索商品"
            aria-label="搜索商品或颜色"
            list="suggest"
            @input="page !== 'saved' && (page = 'shop')"
          /><datalist id="suggest">
            <option v-for="p in all" :key="p.id">{{ p.name }}</option>
          </datalist></label
        >
        <button
          class="flex user"
          :aria-label="s.user?.nickname || '登录'"
          @click="go('profile')"
        >
          <UserRound /><span>{{ s.user?.nickname || "登录" }}</span>
        </button>
        <button class="flex cartbtn" aria-label="购物袋" @click="go('cart')">
          <ShoppingBag /><b>{{ count }}</b>
        </button>
      </div>
    </header>
    <main class="wrap">
      <section
        v-if="unresolved"
        class="receipt flex between wrapline"
        role="alert"
      >
        <div class="grow">
          <strong>上次下单结果待确认</strong>
          <p>
            已下单会找回原订单，未成单会关闭这次请求。核对不会重新下单或取消已有订单。
          </p>
          <b v-if="receiptProblem">{{ receiptProblem }}</b>
        </div>
        <button class="primary" :disabled="pending" @click="resolve">
          {{ pending ? "正在核对…" : "核对下单结果" }}
        </button>
      </section>
      <KeepAlive
        ><Guide
          v-if="page === 'guide'"
          :selected="compareIds"
          @budget="guideBudget = $event"
          @toggle="choose"
          @compare="compareBundle"
          @open="open"
          @login="auth"
          @shop="go('shop')"
      /></KeepAlive>
      <Compare
        v-if="page === 'compare'"
        :products="compared"
        :budget="activeBudget"
        :cap="bundleCap"
        @change="replaceChoice"
        @open="open"
        @remove="choose"
        @back="page = backPage"
      />
      <template v-if="['shop', 'saved'].includes(page)">
        <section
          class="hero"
          v-if="page === 'shop' && hero && !filtered"
          :style="{ background: themes[hero.featured - 1] }"
        >
          <div class="heroText">
            <small>KKSHOP　/　编辑精选</small>
            <h1>{{ themesText[hero.featured - 1] }}</h1>
            <p>{{ hero.name }}　{{ price(hero.cents) }}</p>
            <button class="primary" @click="open(hero)">
              探索商品 <ArrowUpRight :size="17" />
            </button>
          </div>
          <div class="halo"></div>
          <img :src="photo(hero.art)" :alt="hero.name" @click="open(hero)" />
          <div class="flex dots">
            <button
              v-for="(p, i) in banners"
              :key="p.id"
              :aria-label="p.name"
              :class="{ current: p.id === hero.id }"
              @click="slide = i"
            ></button>
          </div>
          <div class="flex arrows">
            <button aria-label="上一个" @click="turn(-1)">
              <ChevronLeft /></button
            ><button aria-label="下一个" @click="turn(1)">
              <ChevronRight />
            </button>
          </div>
        </section>
        <SaleStrip
          ref="flash"
          v-if="page === 'shop' && !filtered && s.sales.length"
          :pending="pending || !!unresolved"
          :submit="submitOrder"
          @login="
            (id) => {
              resumeSale = id;
              auth();
            }
          "
        />
        <div
          class="flex promos"
          v-if="s.coupons.length && page === 'shop' && !filtered"
        >
          <span><Package :size="18" /> 商品满 ¥99 免运费</span>
          <button
            v-for="o in s.coupons"
            :key="o.id"
            :disabled="s.claimed.includes(o.id) || o.remaining === 0"
            @click="claim(o.id)"
          >
            {{ o.name }} · 满 {{ price(o.threshold_cents) }} 减
            {{ price(o.discount) }}　{{
              s.owned.includes(o.id)
                ? "已领取"
                : s.claimed.includes(o.id)
                  ? "已使用"
                  : o.remaining
                    ? "领取"
                    : "已领完"
            }}
          </button>
        </div>
        <button
          v-if="page === 'shop' && !filtered"
          class="guideEntry flex"
          @click="go('guide')"
        >
          <Sparkles :size="18" /><b>不知道怎么选？</b
          ><span>告诉我场景和预算，帮你挑出合适的现货</span
          ><strong>试试智能导购 <ArrowUpRight :size="16" /></strong>
        </button>
        <div class="flex between title">
          <h2>
            {{
              page === "saved" ? "我的收藏" : query ? "搜索结果" : "日常好物"
            }}
            <sup>{{ goods.length }}</sup>
          </h2>
          <div class="flex">
            <label><input type="checkbox" v-model="inStock" /> 仅看有货</label
            ><select aria-label="商品排序" v-model="sort">
              <option
                v-for="v in [
                  '默认排序',
                  '销量优先',
                  '新品优先',
                  '价格升序',
                  '价格降序',
                ]"
              >
                {{ v }}
              </option>
            </select>
          </div>
        </div>
        <div class="filters flex between">
          <div class="flex cats">
            <button :class="{ on: !category }" @click="category = 0">
              全部</button
            ><button
              v-for="c in s.cats"
              :class="{ on: category === c.id }"
              @click="category = c.id"
            >
              {{ c.name }}
            </button>
          </div>
          <div class="filterRow flex">
            <button v-if="filtered" @click="reset()">清除筛选</button>
            <label class="flex max"
              ><SlidersHorizontal :size="16" /><input
                type="number"
                v-model.number="ceiling"
                min="0"
                step=".01"
                aria-label="单件最高价"
                placeholder="最高价 ¥"
            /></label>
          </div>
        </div>
        <div class="grid">
          <article v-for="p in goods.slice(0, limit)" :key="p.id">
            <div class="cover">
              <button class="full" @click="open(p)">
                <img
                  :src="photo(p.art, variantPic(p))"
                  :alt="p.name"
                  loading="lazy"
                />
              </button>
              <button
                class="pickCompare flex"
                :aria-label="'对比' + p.name"
                :aria-pressed="compareIds.includes(p.sid)"
                @click="choose(p)"
              >
                <Check v-if="compareIds.includes(p.sid)" :size="14" /><Scale
                  v-else
                  :size="14"
                />{{ compareIds.includes(p.sid) ? "已选" : "对比" }}
              </button>
              <button class="heart" @click="like(p)" aria-label="收藏">
                <Heart :size="19" :fill="liked(p.id) ? '#e78263' : 'none'" />
              </button>
              <small v-if="!p.stock || p.stock <= 5" class="tag">{{
                p.stock ? "余 " + p.stock + " 件" : "已售罄"
              }}</small>
            </div>
            <div class="flex between pad">
              <div>
                <button class="name" @click="open(p)">
                  {{ p.name }}</button><strong
                  >{{ price(p.cents) }}
                  <small v-if="query">{{ p.spec }}</small></strong
                >
              </div>
              <button
                class="circle"
                @click="open(p)"
                :aria-label="'选择' + p.name"
              >
                <Plus :size="19" />
              </button>
            </div>
          </article>
        </div>
        <div v-if="!goods.length" class="empty">
          {{
            page === "saved" && !filtered
              ? "还没有收藏，点击商品上的爱心即可收藏"
              : "暂无匹配商品"
          }}
          <button @click="go('shop')">查看全部</button>　<button
            @click="go('guide')"
          >
            让导购帮我找
          </button>
        </div>
        <button v-if="goods.length > limit" class="more" @click="limit += 12">
          查看更多商品
        </button>
        <div v-if="recent.length" class="title">
          <button
            class="clearSeen"
            @click="
              recent = [];
              localStorageClear();
            "
          >
            清空记录
          </button>
          <h3>最近浏览</h3>
          <div class="flex cats">
            <button
              v-for="p in recent.flatMap((id) =>
                all.filter((v) => v.id === id),
              )"
              @click="open(p)"
            >
              {{ p.name }}
            </button>
          </div>
        </div>
      </template>
      <template v-if="page === 'cart'">
        <div class="flex between wrapline">
          <h2>购物袋 · {{ count }}</h2>
          <button class="soft" @click="go('shop')">继续选购</button>
        </div>
        <div v-if="cartUpdates.length" class="cartUpdates" role="status">
          <b>购物袋有变化，请重新确认</b>
          <div v-for="msg in cartUpdates">{{ msg }}</div>
        </div>
        <div v-if="cartLoading" class="empty" role="status">
          正在核对库存、价格和优惠…
        </div>
        <div v-else-if="cartError" class="empty" role="alert">
          {{ cartError }}
          <button class="soft" @click="refreshCart">重新核对</button>
        </div>
        <div v-else-if="!cart.length" class="empty">
          购物袋还是空的 <button @click="go('shop')">去逛逛</button>
        </div>
        <div class="split" v-else>
          <div>
            <label class="flex cartAll"
              ><input
                type="checkbox"
                aria-label="全选商品"
                :checked="lines.length === cart.length"
                @change="
                  checked =
                    lines.length === cart.length ? [] : cart.map((p) => p.sid)
                "
              />全选 · 已选 {{ lines.length }} 个规格</label
            >
            <div v-for="p in cart" class="flex line cartLine">
              <input
                type="checkbox"
                :aria-label="'选择' + p.name + p.spec"
                v-model="checked"
                :value="p.sid"
              /><img :src="photo(p.art)" width="72" :alt="p.name" />
              <div class="grow">
                {{ p.name }} · {{ p.spec }}<strong>{{ price(p.cents) }}</strong
                ><small v-if="p.stock < prefs(p.sid).qty" class="warn"
                  >库存仅剩 {{ p.stock }} 件，请减少数量或移除</small
                >
              </div>
              <div class="flex">
                <button
                  aria-label="减少数量"
                  :disabled="changing.has(p.sid) || prefs(p.sid).qty <= 1"
                  @click="pref(p, prefs(p.sid).qty - 1, prefs(p.sid).saved)"
                >
                  <Minus /></button
                >{{ prefs(p.sid).qty
                }}<button
                  aria-label="增加数量"
                  :disabled="
                    changing.has(p.sid) ||
                    prefs(p.sid).qty >= Math.min(p.stock, 99)
                  "
                  @click="pref(p, prefs(p.sid).qty + 1, prefs(p.sid).saved)"
                >
                  <Plus />
                </button>
              </div>
              <button
                :disabled="changing.has(p.sid)"
                aria-label="移除"
                @click="pref(p, 0, prefs(p.sid).saved)"
              >
                <X />
              </button>
            </div>
          </div>
          <div class="panel stack cartTotals">
            <h3>确认结算</h3>
            <div class="shipping" v-if="subtotal">
              <div class="flex between wrapline">
                <b>{{
                  freight
                    ? "再选 " + price(freeShipping - subtotal) + " 免运费"
                    : "已享受免运费"
                }}</b><small>满 ¥99 免运费</small>
              </div>
              <progress
                :value="Math.min(subtotal, freeShipping)"
                :max="freeShipping"
              ></progress>
            </div>
            <textarea
              v-model="address"
              aria-label="收货信息"
              placeholder="收件人、联系方式、地址（请用虚构信息）"
              maxlength="255"
            ></textarea
            ><select v-model="coupon" aria-label="优惠券">
              <option :value="null">不使用优惠券</option>
              <option v-for="o in offers" :value="o.id">
                {{ o.name }} · 减 {{ price(o.discount) }}
              </option>
            </select>
            <button
              class="flex bestOffer"
              v-if="bestCoupon && bestCoupon.discount > discount"
              @click="coupon = bestCoupon.id"
            >
              <CheckCheck :size="16" />使用最优券 · 立省
              {{ price(bestCoupon.discount - discount) }}
            </button>
            <div class="breakdown" aria-live="polite">
              <div>
                商品小计 <span>{{ price(subtotal) }}</span>
              </div>
              <div>
                运费 <span>{{ price(freight) }}</span>
              </div>
              <div v-if="discount">
                优惠券 <span>−{{ price(discount) }}</span>
              </div>
              <div>
                应付合计
                <strong>{{ price(subtotal + freight - discount) }}</strong>
              </div>
            </div>
            <button
              class="primary"
              :disabled="
                pending ||
                !!unresolved ||
                !lines.length ||
                blocked ||
                !!changing.size
              "
              @click="checkout"
            >
              {{
                unresolved
                  ? "请先核对上次下单结果"
                  : pending
                    ? "正在提交…"
                    : "提交订单 " + price(subtotal + freight - discount)
              }}
            </button>
          </div>
        </div>
      </template>
      <Orders
        v-if="page === 'orders'"
        :key="receipt"
        :initial-query="receipt"
        :seller="false"
      />
      <div v-if="page === 'profile'" class="panel stack narrow">
        <h2>个人中心</h2>
        <small>账号 {{ s.user?.login }}</small>
        <label>昵称<input v-model="profile.nickname" /></label
        ><label
          >默认收货信息<textarea
            placeholder="请使用虚构的联系方式与地址"
            v-model="profile.address"
          />
        </label>
        <details>
          <summary>修改密码</summary>
          <input
            type="password"
            placeholder="原密码"
            v-model="profile.oldPass"
          /><input
            type="password"
            placeholder="新密码"
            v-model="profile.newPass"
          />
        </details>
        <button class="primary" @click="edit">保存资料</button
        ><button @click="logout">退出登录</button>
      </div>
    </main>
    <div
      v-if="compared.length && ['shop', 'guide', 'saved'].includes(page)"
      class="compareDock flex"
      aria-label="对比清单"
    >
      <div class="flex dockThumbs">
        <img
          v-for="p in compared"
          :src="photo(p.art, variantPic(p))"
          :alt="p.name"
        />
      </div>
      <span>{{ compared.length }} / 3 款</span>
      <button @click="compareIds = []">清空</button>
      <button class="primary" @click="showCompare">
        <Scale :size="17" />查看对比
      </button>
    </div>
    <footer class="wrap flex between">
      <span
        >KKSHOP　/　{{
          s.demo ? "本地演示 · 请使用虚构资料" : "模拟交易"
        }}</span
      ><button @click="s.user ? say('请先退出买家账号') : (modal = 'login')">
        <Store :size="17" /> 卖家中心
      </button>
    </footer>
    <div
      class="mask"
      v-if="modal"
      @click.self="modal = ''"
      @keydown.esc="modal = ''"
    >
      <div
        class="box"
        :class="{ narrow: modal === 'login' }"
        ref="modalBox"
        tabindex="-1"
        @keydown.tab="trap"
        :aria-label="modal === 'login' ? '账号登录' : selected?.name"
        role="dialog"
        aria-modal="true"
      >
        <button class="close" aria-label="关闭" @click="modal = ''">
          <X />
        </button>
        <form
          class="stack"
          v-if="modal === 'login'"
          @submit.prevent="session()"
        >
          <h2>{{ register ? "注册买家账号" : "欢迎回来" }}</h2>
          <p v-if="s.lab && labRoute && !register">
            请选择「体验卖家」进入交易实验室。实验数据独立于商城。
          </p>
          <div v-if="s.demo" class="stack">
            <small>演示账号共享数据，请使用虚构信息</small>
            <div class="flex">
              <button type="button" class="soft grow" @click="session('buyer')">
                体验买家</button
              ><button
                type="button"
                class="soft grow"
                @click="session('seller')"
              >
                体验卖家
              </button>
            </div>
          </div>
          <input
            required
            v-model="login.login"
            placeholder="账号（字母或数字）"
            autocomplete="username"
          /><input
            v-if="register"
            required
            v-model="login.nickname"
            placeholder="昵称"
          /><input
            type="password"
            required
            minlength="8"
            v-model="login.password"
            placeholder="密码（至少 8 位）"
            autocomplete="current-password"
          />
          <button class="primary">
            {{ register ? "注册并登录" : "登录" }}</button><button
            type="button"
            @click="register = !register"
          >
            {{ register ? "已有账号，去登录" : "创建新账号" }}
          </button>
        </form>
        <template v-else-if="selected">
          <div class="split">
            <div>
              <img
                class="big"
                :src="photo(selected.art, pic)"
                :alt="selected.name"
              />
              <div class="flex">
                <button
                  :aria-label="'商品图' + (i + 1)"
                  v-for="i in [0, 1, 2]"
                  @click="pic = i"
                >
                  <img class="thumb" width="60" :src="photo(selected.art, i)" />
                </button>
              </div>
            </div>
            <div class="stack">
              <small>{{ selected.category }}</small>
              <h2>{{ selected.name }}</h2>
              <h2>{{ price(selected.cents) }}</h2>
              <small
                v-if="activeBudget !== null && selected.cents > activeBudget"
                class="warn"
                role="status"
                >此规格超预算
                {{ price(selected.cents - activeBudget) }}，你的单件上限为
                {{ price(activeBudget) }}</small
              >
              <p>{{ selected.detail }}</p>
              <div class="flex cats">
                <button
                  v-for="(v, i) in variants"
                  :class="{ on: v.sid === selected.sid }"
                  @click="
                    selected = v;
                    pic = i % 2;
                    qty = 1;
                  "
                >
                  {{ v.spec }}
                </button>
              </div>
              <div class="flex">
                <button
                  aria-label="减少购买数量"
                  :disabled="qty <= 1"
                  @click="qty--"
                >
                  <Minus /></button
                >{{ qty
                }}<button
                  aria-label="增加购买数量"
                  :disabled="qty >= Math.min(99, selected.stock)"
                  @click="qty++"
                >
                  <Plus /></button
                ><small>库存 {{ selected.stock }} 件</small>
              </div>
              <button
                class="primary"
                @click="add(selected)"
                :disabled="!selected.stock || changing.has(selected.sid)"
              >
                <ShoppingCart :size="18" />
                {{ selected.stock ? "加入购物袋" : "暂时售罄" }}
              </button>
              <div class="flex wrapline">
                <button
                  class="soft"
                  :aria-pressed="compareIds.includes(selected.sid)"
                  @click="choose(selected)"
                >
                  <Scale :size="16" />{{
                    compareIds.includes(selected.sid) ? "移出对比" : "加入对比"
                  }}</button
                ><button class="flex" @click="share(selected)">
                  <Link2 :size="16" />复制链接
                </button>
              </div>
              <details>
                <summary>买家评价 · {{ reviews.length }}</summary>
                <p v-for="v in reviews">
                  {{ "★".repeat(v.stars) }}　{{ v.body }}
                </p>
              </details>
            </div>
          </div>
        </template>
      </div>
    </div>
  </template>
</template>
