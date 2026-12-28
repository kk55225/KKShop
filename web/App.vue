<script setup lang="ts">
import { ref, computed, onMounted, watch, defineAsyncComponent } from "vue";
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
} from "./main";
import Orders from "./Orders.vue";
import SaleStrip from "./SaleStrip.vue";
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
  pending = ref(false);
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
const goods = computed(() => {
  let list = all.value.filter(
    (p) =>
      (!category.value || p.cid === category.value) &&
      (!ceiling.value || p.cents <= ceiling.value * 100) &&
      (!inStock.value || s.goods.some((i) => i.id === p.id && i.stock > 0)) &&
      (page.value !== "saved" || liked(p.id)) &&
      (p.name + p.category + p.detail).includes(query.value.trim()),
  );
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
  recent = ref<number[]>(JSON.parse(localStorage.kkseen || "[]"));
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
const freight = computed(() =>
  subtotal.value >= 9900 || !subtotal.value ? 0 : 800,
);
const offers = computed(() =>
  s.coupons.filter(
    (o) => s.owned.includes(o.id) && subtotal.value >= o.threshold_cents,
  ),
);
const discount = computed(
  () => offers.value.find((o) => o.id === coupon.value)?.discount || 0,
);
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
  modal.value = "login";
  return false;
}
function go(p: string) {
  if (p !== "shop" && !auth()) return;
  page.value = p;
  reset();
  modal.value = "";
  window.scrollTo(0, 0);
  if (p === "profile") profile.value = { ...s.user };
  if (p === "cart") {
    checked.value = cart.value.map((x) => x.sid);
    coupon.value = null;
    address.value = s.user?.address || "";
  }
}
async function open(item: Item) {
  selected.value = item;
  pic.value = 0;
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
  location.href =
    location.pathname === "/lab" && data.user.kind === "ADMIN" && s.lab
      ? "/lab"
      : "/";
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
  await api("bag/" + p.sid, { qty: n, saved: save }, "PUT");
  s.bag = s.bag.filter((b) => b.sid !== p.sid);
  s.bag.push({ sid: p.sid, qty: n, saved: save });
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
async function submitOrder(body: Row) {
  if (pending.value) return;
  pending.value = true;
  const json = JSON.stringify(body),
    last = JSON.parse(sessionStorage.checkout || "{}");
  const key = last.json === json ? last.key : crypto.randomUUID();
  sessionStorage.checkout = JSON.stringify({ json, key });
  try {
    await api("orders", body, "POST", key);
    sessionStorage.removeItem("checkout");
  } catch (e) {
    await s.refresh().catch(() => {});
    throw e;
  } finally {
    pending.value = false;
  }
  go("orders");
  say("订单已提交");
  await s.refresh().catch(() => say("订单已提交，请刷新查看最新库存"));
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
  <Admin v-else-if="seller" @logout="logout" />
  <template v-else>
    <header>
      <div class="wrap flex nav">
        <button class="brand" @click="go('shop')"><span>kk</span>KKSHOP</button>
        <nav class="flex">
          <button :class="{ active: page === 'shop' }" @click="go('shop')">
            商城首页</button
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
            list="suggest"
            @focus="page = 'shop'"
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
      <template v-if="['shop', 'saved'].includes(page)">
        <section
          class="hero"
          v-if="page === 'shop' && hero && !query && !category"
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
          v-if="page === 'shop' && !query && !category && s.sales.length"
          :pending="pending"
          :submit="submitOrder"
          @login="auth"
        />
        <div
          class="flex promos"
          v-if="s.coupons.length && page === 'shop' && !query && !category"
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
        <div class="flex between title">
          <h2>
            {{
              page === "saved" ? "我的收藏" : query ? "搜索结果" : "日常好物"
            }}
            <sup>{{ goods.length }}</sup>
          </h2>
          <div class="flex">
            <label><input type="checkbox" v-model="inStock" /> 仅看有货</label
            ><select v-model="sort">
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
        <div class="flex cats">
          <button :class="{ on: !category }" @click="category = 0">全部</button
          ><button
            v-for="c in s.cats"
            :class="{ on: category === c.id }"
            @click="category = c.id"
          >
            {{ c.name }}
          </button>
          <label class="flex max"
            ><SlidersHorizontal :size="16" /><input
              type="number"
              v-model.number="ceiling"
              min="0"
              placeholder="最高价 ¥"
          /></label>
        </div>
        <div class="grid">
          <article v-for="p in goods.slice(0, limit)" :key="p.id">
            <div class="cover">
              <button class="full" @click="open(p)">
                <img :src="photo(p.art)" :alt="p.name" loading="lazy" />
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
                  {{ p.name }}</button><strong>{{ price(p.cents) }}</strong>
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
          暂无匹配商品 <button @click="go('shop')">查看全部</button>
        </div>
        <button v-if="goods.length > limit" class="more" @click="limit += 12">
          查看更多商品
        </button>
        <div v-if="recent.length" class="title">
          <h3>最近浏览</h3>
          <div class="flex cats">
            <button
              v-for="p in all.filter((v) => recent.includes(v.id))"
              @click="open(p)"
            >
              {{ p.name }}
            </button>
          </div>
        </div>
      </template>
      <template v-if="page === 'cart'">
        <h2>购物袋 · {{ count }}</h2>
        <div v-if="!cart.length" class="empty">
          购物袋还是空的 <button @click="go('shop')">去逛逛</button>
        </div>
        <div class="split" v-else>
          <div>
            <div v-for="p in cart" class="flex line">
              <input type="checkbox" v-model="checked" :value="p.sid" /><img
                :src="photo(p.art)"
                width="72"
              />
              <div class="grow">
                {{ p.name }} · {{ p.spec }}<strong>{{ price(p.cents) }}</strong>
              </div>
              <div class="flex">
                <button
                  @click="pref(p, prefs(p.sid).qty - 1, prefs(p.sid).saved)"
                >
                  <Minus /></button
                >{{ prefs(p.sid).qty
                }}<button
                  @click="pref(p, prefs(p.sid).qty + 1, prefs(p.sid).saved)"
                >
                  <Plus />
                </button>
              </div>
              <button aria-label="移除" @click="pref(p, 0, prefs(p.sid).saved)">
                <X />
              </button>
            </div>
          </div>
          <div class="panel stack">
            <h3>确认结算</h3>
            <textarea
              v-model="address"
              placeholder="收件人、联系方式、地址（请用虚构信息）"
              maxlength="255"
            ></textarea
            ><select v-model="coupon">
              <option :value="null">不使用优惠券</option>
              <option v-for="o in offers" :value="o.id">
                {{ o.name }} · 减 {{ price(o.discount) }}
              </option>
            </select>
            <p>
              商品 {{ price(subtotal) }}　运费 {{ price(freight) }}　优惠
              {{ price(discount) }}
            </p>
            <button
              class="primary"
              :disabled="pending || !lines.length"
              @click="checkout"
            >
              提交订单 {{ price(subtotal + freight - discount) }}
            </button>
          </div>
        </div>
      </template>
      <Orders v-if="page === 'orders'" :seller="false" />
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
                <button v-for="i in [0, 1, 2]" @click="pic = i">
                  <img class="thumb" width="60" :src="photo(selected.art, i)" />
                </button>
              </div>
            </div>
            <div class="stack">
              <small>{{ selected.category }}</small>
              <h2>{{ selected.name }}</h2>
              <h2>{{ price(selected.cents) }}</h2>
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
                <button :disabled="qty <= 1" @click="qty--"><Minus /></button
                >{{ qty
                }}<button
                  :disabled="qty >= Math.min(99, selected.stock)"
                  @click="qty++"
                >
                  <Plus /></button
                ><small>库存 {{ selected.stock }} 件</small>
              </div>
              <button
                class="primary"
                @click="add(selected)"
                :disabled="!selected.stock"
              >
                <ShoppingCart :size="18" />
                {{ selected.stock ? "加入购物袋" : "暂时售罄" }}
              </button>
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
