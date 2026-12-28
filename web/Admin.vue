<script setup lang="ts">
import { ref, computed, defineAsyncComponent, watch } from "vue";
import { Menu, LogOut, X } from "@lucide/vue";
import { useSellerNavigation } from "./sellerNavigation";
import { ElSwitch } from "element-plus";
import "element-plus/es/components/switch/style/css";
import "element-plus/theme-chalk/base.css";
import {
  stamp,
  api,
  say,
  useStore,
  price,
  photo,
  type Row,
  type Item,
} from "./store";
import { ApiError } from "./api";
import Orders from "./Orders.vue";
import Operations from "./Operations.vue";
import SaleEditor from "./SaleEditor.vue";
const Restock = defineAsyncComponent(() => import("./Restock.vue"));
const Lab = defineAsyncComponent(() => import("./Lab.vue"));
const RuntimePanel = defineAsyncComponent(() => import("./RuntimePanel.vue"));
const Overview = defineAsyncComponent(() => import("./Overview.vue"));
defineEmits(["logout"]);
const s = useStore();
const admin = computed(() => s.user?.kind === "ADMIN");
const { panel, groups, current, expanded, navigate, orderFilter, orderState } =
  useSellerNavigation(admin.value, s.lab);
const records = ref<Row[]>([]),
  busy = ref(false),
  failure = ref(""),
  cursors = ref([0]),
  more = ref<number | null>(null);
let request = 0;
const recordPanel = computed(() =>
  ["members", "stock", "audit"].includes(current.value),
);
async function loadRecords(path = cursors.value) {
  const run = ++request;
  busy.value = true;
  failure.value = "";
  try {
    const members = current.value === "members";
    const result = await api(
      members
        ? "management/members?after=" + path.at(-1)
        : "management/log/" + current.value,
    );
    if (request !== run) return;
    records.value = members ? result.rows : result;
    more.value = members ? result.next : null;
    cursors.value = path;
  } catch (e) {
    if (request === run) failure.value = (e as Error).message;
  } finally {
    if (request === run) busy.value = false;
  }
}
function refresh() {
  return recordPanel.value ? loadRecords() : s.refresh();
}
const filter = ref("全部"),
  search = ref(""),
  edit = ref<Row>(),
  cat = ref({ name: "", id: 0 });
const offer = ref({
  name: "",
  threshold: 199,
  discount: 20,
  count: 100,
  days: 30,
});
const groupsByProduct = computed(() => {
  const index = new Map<number, Item[]>();
  for (const item of s.goods) {
    const variants = index.get(item.id);
    if (variants) variants.push(item);
    else index.set(item.id, [item]);
  }
  return index;
});
const table = computed(() => {
  const term = search.value.trim().toLowerCase();
  return Array.from(groupsByProduct.value.values()).flatMap((variants) => {
    const item = variants[0];
    if (
      !variants.some((v) =>
        (v.name + " " + v.spec + " #" + v.sid).toLowerCase().includes(term),
      )
    )
      return [];
    const low = variants.filter((v) => v.stock <= 5);
    if (filter.value === "低库存" && (!item.visible || !low.length)) return [];
    if (
      (filter.value === "上架" && !item.visible) ||
      (filter.value === "下架" && item.visible)
    )
      return [];
    const prices = variants.map((v) => v.cents);
    const min = Math.min(...prices),
      max = Math.max(...prices);
    return [
      {
        item,
        low,
        range: min === max ? price(min) : price(min) + " – " + price(max),
        count: variants.length,
        units: variants.reduce((n, v) => n + v.stock, 0),
      },
    ];
  });
});
const saving = ref(false),
  saveError = ref("");
const conflict = ref<Item[]>([]);
const saveNotice = ref<HTMLElement>();
watch(
  saving,
  (active) => {
    if (!active && saveError.value && saveNotice.value) {
      saveNotice.value.focus({ preventScroll: true });
      saveNotice.value.scrollIntoView({ block: "center" });
    }
  },
  { flush: "post" },
);
function start(p?: Item) {
  saveError.value = "";
  conflict.value = [];
  edit.value = p
    ? {
        ...p,
        variants: s.goods
          .filter((x) => x.id === p.id)
          .map((x) => ({ ...x, original: x.stock, unit: x.cents / 100 })),
      }
    : {
        id: 0,
        version: 0,
        name: "",
        detail: "",
        art: 1,
        cid: 1,
        visible: false,
        featured: 0,
        variants: [variant()],
      };
}
const variant = () => ({ sid: 0, spec: "", unit: 99, stock: 5, original: 0 });
async function apply(path: string, body: Row, method = "POST") {
  await api(path, body, method);
  edit.value = undefined;
  cat.value = { name: "", id: 0 };
  await refresh();
  say("已更新");
}
async function save() {
  if (saving.value || conflict.value.length) return;
  const draft = edit.value!;
  saving.value = true;
  saveError.value = "";
  try {
    await api(
      "goods",
      {
        ...draft,
        variants: draft.variants.map((v: Row) => ({
          ...v,
          cents: Math.round(v.unit * 100),
        })),
      },
      "PUT",
    );
    if (edit.value === draft) edit.value = undefined;
    say("已更新");
    await s.refresh().catch(() => say("已保存，请刷新查看最新数据"));
  } catch (e) {
    if (edit.value !== draft) return;
    saveError.value = (e as Error).message;
    if (e instanceof ApiError && e.status === 409 && draft.id) {
      try {
        await s.refresh();
        if (edit.value !== draft) return;
        const latest = groupsByProduct.value.get(draft.id) || [];
        if (
          latest.some(
            (v) =>
              v.version !== draft.version ||
              !draft.variants.some(
                (d: Row) => d.sid === v.sid && d.original === v.stock,
              ),
          )
        ) {
          conflict.value = latest;
          saveError.value =
            "商品或库存有变化。本次未保存，你的填写内容仍在上方。";
        }
      } catch {
        saveError.value = "无法读取最新商品，已保留填写内容，请稍后重试";
      }
    }
  } finally {
    saving.value = false;
  }
}
watch(
  current,
  () => {
    ++request;
    edit.value = undefined;
    records.value = [];
    failure.value = "";
    busy.value = false;
    more.value = null;
    cursors.value = [0];
    if (recordPanel.value) loadRecords();
  },
  { immediate: true },
);
</script>
<template>
  <div class="admin">
    <aside @keydown.esc="expanded = false">
      <div class="brand"><span>kk</span> KKSHOP</div>
      <small>卖家中心　/　{{ s.user?.nickname }}</small>
      <button
        class="toggleNav"
        aria-controls="seller-menu"
        :aria-expanded="expanded"
        @click="expanded = !expanded"
      >
        <component :is="expanded ? X : Menu" :size="18" />{{
          expanded ? "收起菜单" : "全部菜单"
        }}
      </button>
      <nav id="seller-menu" :class="{ expanded }" aria-label="卖家中心">
        <div v-for="g in groups" :key="g.group">
          <div class="navLabel">{{ g.group }}</div>
          <button
            v-for="entry in g.items"
            :key="entry.id"
            :aria-current="current === entry.id ? 'page' : undefined"
            :class="{
              active: current === entry.id,
              labNav: entry.id === 'lab',
            }"
            :aria-label="entry.label"
            @click="navigate(entry.id)"
          >
            <component :is="entry.icon" :size="17" aria-hidden="true" />{{
              entry.label
            }}
          </button>
        </div>
      </nav>
      <button class="exitSeller" @click="$emit('logout')">
        <LogOut :size="16" />退出登录
      </button>
    </aside>
    <main>
      <Overview
        v-if="current === 'overview'"
        @navigate="navigate"
        @edit="start"
      />
      <Lab v-else-if="panel === '交易实验室' && admin && s.lab" />
      <Restock
        v-else-if="panel === '备货建议'"
        :low="orderFilter === 'low'"
        @all="navigate('restock')"
        @edit="start"
      />
      <RuntimePanel v-else-if="panel === '运行监测' && admin" />
      <Operations v-else-if="panel === '交易核对' && admin" />
      <div v-else-if="panel !== '订单售后'" class="flex between">
        <h2>{{ panel }}</h2>
        <button class="soft" :disabled="busy" @click="refresh">刷新数据</button>
      </div>
      <div v-if="recordPanel && failure" role="alert" class="empty">
        {{ failure }} <button @click="refresh">重试</button>
      </div>
      <div v-else-if="recordPanel && busy" role="status" class="empty">
        正在获取记录…
      </div>
      <div v-else-if="recordPanel && !records.length" class="empty">
        暂无记录
      </div>
      <Orders
        v-if="panel === '订单售后'"
        :seller="true"
        :initial-state="orderFilter"
        @state="orderState"
      />
      <template v-if="panel === '商品管理'"
        ><div class="flex wrapline spaced">
          <input
            v-model="search"
            aria-label="搜索商品"
            placeholder="商品、规格或 #编号"
          /><select v-model="filter" aria-label="商品状态">
            <option v-for="v in ['全部', '上架', '下架', '低库存']">
              {{ v }}
            </option></select
          ><button class="primary" @click="start()">发布商品</button>
        </div>
        <div class="panel spaced">
          <div v-if="!table.length" class="empty">没有符合条件的商品</div>
          <div
            v-for="{ item: p, range, low, count, units } in table"
            :key="p.id"
            class="flex line wrapline productRow"
          >
            <img :src="photo(p.art)" width="60" />
            <div class="grow">
              {{ p.name }}
              <small>{{
                p.featured ? "· 首页 " + p.featured : ""
              }}</small><strong>{{ p.category }}　{{ range }}</strong>
              <small>{{ count }} 个规格 · 共 {{ units }} 件</small>
              <small v-if="p.visible && low.length" class="warn"
                >需补货 ·
                {{
                  low.map((v) => v.spec + " " + v.stock + " 件").join("、")
                }}</small
              >
            </div>
            <span>{{ p.visible ? "已上架" : "已下架" }}</span><button
              class="soft"
              @click="start(p)"
            >
              编辑
            </button>
          </div>
        </div></template
      >
      <SaleEditor v-if="admin && panel === '限时购'" />
      <div v-if="panel === '营销与分类'" class="split spaced">
        <form
          class="panel stack"
          @submit.prevent="
            apply('offers', {
              ...offer,
              threshold: Math.round(offer.threshold * 100),
              discount: Math.round(offer.discount * 100),
            })
          "
        >
          <h3>发布优惠券</h3>
          <input v-model="offer.name" required placeholder="券名称" /><label
            >门槛（元）<input
              v-model="offer.threshold"
              required
              type="number"
              min="1" /></label
          ><label
            >减免（元）<input
              v-model="offer.discount"
              type="number"
              min="1"
              required /></label
          ><label
            >数量<input type="number" v-model="offer.count" required /></label
          ><label
            >天数<input type="number" v-model="offer.days" required /></label
          ><button class="primary">发布</button
          ><small v-for="o in s.coupons"
            >{{ o.name }} · 剩余 {{ o.remaining }} 张</small
          >
        </form>
        <form class="panel stack" @submit.prevent="apply('categories', cat)">
          <h3>分类</h3>
          <button
            type="button"
            class="soft"
            v-for="c in s.cats"
            @click="cat = { id: c.id, name: c.name }"
          >
            {{ c.name }}</button><input
            v-model="cat.name"
            required
            placeholder="分类名称"
          /><button class="primary">
            {{ cat.id ? "修改" : "新增" }}</button
          ><button type="button" @click="cat = { id: 0, name: '' }">
            清空
          </button>
        </form>
      </div>
      <div
        class="panel spaced"
        v-if="current === 'members' && !busy && !failure && records.length"
      >
        <div v-for="m in records" :key="m.id" class="flex line wrapline">
          <div class="grow">{{ m.nickname }} · {{ m.login }}</div>
          <template
            v-if="
              !['buyer', 'seller', 'visitor', 'staff'].includes(m.login) &&
              m.id !== s.user?.id
            "
            ><select v-model="m.kind">
              <option value="BUYER">买家</option>
              <option value="STAFF">运营</option>
              <option value="ADMIN">管理员</option></select
            ><el-switch v-model="m.enabled" active-text="启用" /><button
              class="soft"
              @click="apply('member/' + m.id, m, 'PUT')"
            >
              保存
            </button></template
          ><small v-else>{{ m.kind }}</small>
        </div>
        <div class="flex between spaced">
          <button
            class="soft"
            :disabled="cursors.length === 1"
            @click="loadRecords(cursors.slice(0, -1))"
          >
            上一页</button
          ><span>第 {{ cursors.length }} 页</span
          ><button
            class="soft"
            :disabled="more === null"
            @click="more !== null && loadRecords([...cursors, more])"
          >
            下一页
          </button>
        </div>
      </div>
      <div
        class="panel spaced"
        v-if="
          (current === 'stock' || current === 'audit') &&
          !busy &&
          !failure &&
          records.length
        "
      >
        <p v-for="x in records" class="line wrapline">
          <small>{{ stamp(x.created) }}　#{{ x.actor }}</small
          >{{
            x.action_name ||
            x.name + " · " + x.spec + "　" + x.delta + "　" + x.cause
          }}
        </p>
        <small>按时间倒序显示近期记录</small>
      </div>
    </main>
    <div
      class="mask"
      v-if="edit"
      @keydown.esc="!saving && (edit = undefined)"
      @click.self="!saving && (edit = undefined)"
    >
      <form
        class="box stack"
        role="dialog"
        aria-label="商品资料"
        aria-modal="true"
        @submit.prevent="save"
      >
        <div class="flex between">
          <h2>商品资料</h2>
          <button type="button" :disabled="saving" @click="edit = undefined">
            关闭
          </button>
        </div>
        <input v-model="edit.name" placeholder="商品名称" required /><textarea
          v-model="edit.detail"
          required
          placeholder="商品描述"
        />
        <div class="flex wrapline">
          <select v-model="edit.cid">
            <option v-for="c in s.cats" :value="c.id">
              {{ c.name }}
            </option></select
          ><img :src="photo(edit.art)" width="56" /><label
            >图库编号<input
              type="number"
              v-model="edit.art"
              min="1"
              max="36"
              required
          /></label>
          <select v-model="edit.featured">
            <option v-for="v in [0, 1, 2, 3, 4]" :value="v">
              {{ v ? "推荐位 " + v : "不推荐" }}
            </option></select
          ><el-switch v-model="edit.visible" active-text="上架" />
        </div>
        <small>规格名称 / 售价（元） / 库存</small>
        <small v-if="panel === '备货建议'" class="warn"
          >正在核对 {{ edit.spec }} 的库存。只填写已确认可用的数量。</small
        >
        <div
          class="flex"
          v-for="v in edit.variants"
          :class="{
            stockTarget:
              (current === 'restock' || current === 'overview') &&
              v.sid === edit.sid,
          }"
        >
          <input required v-model="v.spec" placeholder="规格" /><input
            required
            type="number"
            min=".01"
            step=".01"
            v-model="v.unit"
          /><input
            required
            type="number"
            min="0"
            v-model="v.stock"
            :aria-label="v.spec + '库存'"
          />
        </div>
        <button type="button" @click="edit.variants.push(variant())">
          增加规格
        </button>
        <section
          v-if="saveError"
          ref="saveNotice"
          tabindex="-1"
          class="receipt"
          role="alert"
        >
          <strong>{{ saveError }}</strong>
          <template v-if="conflict.length">
            <p>
              当前商品 · {{ conflict[0].name }} ·
              {{ conflict[0].visible ? "上架" : "下架" }}
            </p>
            <p v-for="v in conflict" :key="v.sid">
              {{ v.spec }}　{{ price(v.cents) }}　库存 {{ v.stock }} 件
            </p>
            <button
              type="button"
              class="soft spaced"
              @click="
                start(conflict.find((v) => v.sid === edit?.sid) || conflict[0])
              "
            >
              放弃草稿，载入最新数据
            </button>
          </template>
        </section>
        <button class="primary" :disabled="saving || !!conflict.length">
          {{ saving ? "保存中…" : "保存商品" }}
        </button>
      </form>
    </div>
  </div>
</template>
