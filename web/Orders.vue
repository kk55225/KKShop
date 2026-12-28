<script setup lang="ts">
import { ref, watch, onMounted, onUnmounted } from "vue";
import { ArrowLeft, ArrowRight, Search, RefreshCw } from "@lucide/vue";
import Inbox from "./Inbox.vue";
import { stamp, price, photo, status, api, say, useStore } from "./store";

type Order = {
  id: string;
  saleId: number | null;
  state: string;
  address: string;
  created: string;
  amount: number;
  freight: number;
  discount: number;
  tracking: string;
  items: {
    sid: number;
    name: string;
    spec: string;
    art: number;
    cents: number;
    qty: number;
    stars: number | null;
  }[];
  events: { state: string; note: string; created: string }[];
};
type Page = { rows: Order[]; nextCursor: string | null };
const props = defineProps<{
  seller: boolean;
  initialState?: string;
  initialQuery?: string;
}>();
const s = useStore(),
  tab = ref<Order>(),
  action = ref(""),
  note = ref(""),
  stars = ref(5),
  sid = ref(0);
const filter = ref(props.initialState || ""),
  q = ref(props.initialQuery || ""),
  size = ref(10);
const list = ref<Order[]>([]),
  anchors = ref([""]),
  next = ref<string | null>(null);
const loading = ref(true),
  submitting = ref(false),
  failure = ref("");
const top = ref<HTMLElement>();
let revision = 0,
  debounce: number | undefined;

async function load(path = [""], scroll = false): Promise<void> {
  clearTimeout(debounce);
  const request = ++revision;
  loading.value = true;
  failure.value = "";
  const params = new URLSearchParams({
    seller: String(props.seller),
    state: filter.value,
    q: q.value.trim(),
    size: String(size.value),
    after: path.at(-1) || "",
  });
  try {
    const result: Page = await api("orders/page?" + params);
    if (request !== revision) return;
    if (!result.rows.length && path.length > 1) {
      // The last matching order on this page may just have been shipped or refunded.
      return await load(path.slice(0, -1), true);
    }
    list.value = result.rows;
    next.value = result.nextCursor;
    anchors.value = path;
    if (scroll) top.value?.scrollIntoView({ block: "start" });
  } catch (e) {
    if (request === revision) failure.value = (e as Error).message;
  } finally {
    if (request === revision) loading.value = false;
  }
}
function locate(id: string) {
  if (q.value === id && !filter.value) {
    load();
    return;
  }
  filter.value = "";
  q.value = id;
}
function reset() {
  filter.value = "";
  q.value = "";
}
watch(q, () => {
  ++revision;
  loading.value = true;
  clearTimeout(debounce);
  debounce = window.setTimeout(() => load(), 280);
});
const emit = defineEmits<{ state: [string] }>();
watch(
  () => props.initialState,
  (state) => {
    if (props.seller) filter.value = state || "";
  },
);
watch(filter, (state) => {
  if (props.seller) emit("state", state);
});
watch([filter, size], () => load());
onMounted(() => load());
onUnmounted(() => {
  ++revision;
  clearTimeout(debounce);
});
const labels: Record<string, string> = {
  pay: "模拟支付",
  cancel: "取消订单",
  ship: "填写单号并发货",
  finish: "确认收货",
  refund: "申请退款",
  accept: "确认退货并退款",
  reject: "拒绝退款",
  review: "提交评价",
};
function choices(o: Order) {
  if (props.seller)
    return o.state === "PAID"
      ? ["ship"]
      : o.state === "REQUESTED"
        ? ["accept", "reject"]
        : [];
  return (
    (
      {
        PENDING: ["pay", "cancel"],
        PAID: ["refund"],
        SHIPPED: ["finish", "refund"],
        DONE: ["refund"],
      } as Record<string, string[]>
    )[o.state] || []
  );
}
function start(o: Order, act: string, n = 0) {
  tab.value = o;
  action.value = act;
  sid.value = n;
  note.value = "";
  stars.value = 5;
}
async function submit() {
  if (!tab.value || submitting.value) return;
  submitting.value = true;
  try {
    await api(
      action.value === "review"
        ? `review/${tab.value.id}/${sid.value}`
        : `orders/${tab.value.id}/${action.value}`,
      { note: note.value, body: note.value, stars: stars.value },
    );
    tab.value = undefined;
    await load([...anchors.value]);
    try {
      await s.refresh();
      say("操作成功");
    } catch {
      say("操作已完成，请稍后刷新关联数据");
    }
  } finally {
    submitting.value = false;
  }
}
</script>
<template>
  <div class="flex between title" ref="top">
    <h2>{{ seller ? "订单与售后" : "我的订单" }}</h2>
    <div class="flex">
      <Inbox v-if="!seller" @locate="locate" /><button
        class="soft"
        @click="load()"
      >
        <RefreshCw :size="15" />刷新
      </button>
    </div>
  </div>
  <form class="order-tools flex wrapline" @submit.prevent="load()">
    <label class="order-search flex">
      <Search :size="17" />
      <input
        type="search"
        v-model="q"
        maxlength="80"
        aria-label="搜索订单"
        placeholder="订单号或商品名称"
      />
    </label>
    <select aria-label="订单状态" v-model="filter">
      <option value="">全部状态</option>
      <option v-for="(t, k) in status" :key="k" :value="k">{{ t }}</option>
    </select>
    <select aria-label="每页订单数" v-model="size">
      <option v-for="n in [10, 20, 50]" :key="n" :value="n">
        每页 {{ n }} 笔
      </option>
    </select>
    <button v-if="q || filter" class="soft" type="button" @click="reset">
      清除筛选
    </button>
  </form>
  <section :aria-busy="loading" aria-label="订单列表">
    <div class="empty" v-if="failure" role="alert">
      {{ failure }} <button @click="load()">重试</button>
    </div>
    <div class="empty" v-else-if="loading" role="status">正在查询订单…</div>
    <div v-else-if="!list.length" class="empty" role="status">
      {{ q || filter ? "没有符合条件的订单" : "暂无订单" }}
    </div>
    <template v-else>
      <nav class="pager flex wrapline" aria-label="订单分页">
        <small aria-live="polite"
          >第 {{ anchors.length }} 页 · 本页 {{ list.length }} 笔</small
        >
        <button
          class="soft"
          :disabled="anchors.length === 1"
          @click="load(anchors.slice(0, -1), true)"
        >
          <ArrowLeft :size="15" />上一页
        </button>
        <button
          class="soft"
          :disabled="!next"
          @click="next && load([...anchors, next], true)"
        >
          下一页<ArrowRight :size="15" />
        </button>
      </nav>
      <div
        class="panel spaced order-card"
        v-for="o in list"
        :key="o.id"
        :data-order="o.id"
      >
        <div class="flex between">
          <small
            >{{ stamp(o.created).slice(0, 16) }}　#{{ o.id.slice(0, 8) }}</small
          >
          <b class="state-pill" :data-state="o.state">{{ status[o.state] }}</b>
        </div>
        <div v-for="l in o.items" :key="l.sid" class="line flex">
          <img :src="photo(l.art)" width="56" /><span class="grow"
            ><b v-if="o.saleId" class="sale-label">限时购</b>{{ l.name }} ·
            {{ l.spec }} × {{ l.qty }}</span
          ><span>{{ price(l.cents * l.qty) }}</span
          ><button
            class="soft"
            v-if="!seller && o.state === 'DONE' && !l.stars"
            @click="start(o, 'review', l.sid)"
          >
            评价
          </button>
        </div>
        <div class="between flex wrapline spaced">
          <span
            >合计 <b>{{ price(o.amount) }}</b></span
          >
          <div class="flex wrapline">
            <button class="soft" v-for="a in choices(o)" @click="start(o, a)">
              {{ labels[a] }}
            </button>
          </div>
        </div>
        <details>
          <summary>订单详情与进度</summary>
          <p>{{ o.id }} · {{ o.address }}</p>
          <p>
            运费 {{ price(o.freight) }}　优惠 {{ price(o.discount) }}　{{
              o.tracking ? "物流单号 " + o.tracking : ""
            }}
          </p>
          <p v-for="e in o.events">
            {{ stamp(e.created) }}　{{ status[e.state] }}　{{ e.note }}
          </p>
        </details>
      </div>
      <div v-if="next" class="flex pager">
        <button class="soft" @click="next && load([...anchors, next], true)">
          继续查看下一页 <ArrowRight :size="15" />
        </button>
      </div>
    </template>
  </section>
  <div class="mask" v-if="tab" @click.self="!submitting && (tab = undefined)">
    <form class="box narrow stack" @submit.prevent="submit">
      <h2>{{ labels[action] }}</h2>
      <p>订单 {{ tab.id.slice(0, 8) }}　{{ price(tab.amount) }} · 模拟交易</p>
      <select v-if="action === 'review'" v-model="stars">
        <option v-for="i in 5" :value="i">{{ i }} 星</option>
      </select>
      <textarea
        v-if="['ship', 'refund', 'reject', 'review'].includes(action)"
        required
        maxlength="80"
        :placeholder="
          action === 'ship'
            ? '物流单号'
            : action === 'review'
              ? '使用感受'
              : '填写原因'
        "
        v-model="note"
      ></textarea>
      <button class="primary" :disabled="submitting">
        {{ submitting ? "正在提交…" : "确认" }}</button><button
        type="button"
        :disabled="submitting"
        @click="tab = undefined"
      >
        返回
      </button>
    </form>
  </div>
</template>
<style scoped>
.sale-label {
  display: inline-block;
  color: #9c451c;
  background: #fff0df;
  padding: 1px 6px;
  margin-right: 6px;
  border-radius: 5px;
  font-size: 12px;
}
.order-tools {
  padding: 14px;
  border: 1px solid var(--line);
  border-radius: 18px;
  background: white;
}
.order-search {
  flex: 1 1 210px;
  gap: 8px;
  padding: 0 13px;
  background: #f4f6f3;
  border-radius: 11px;
  color: #507265;
}
.order-search input {
  flex: 1;
  padding-inline: 0;
  width: 100%;
  border: none;
  background: none;
  outline: none;
}
.order-search:focus-within {
  box-shadow: 0 0 0 2px var(--green);
}
.pager {
  margin-top: 18px;
  gap: 8px;
  justify-content: flex-end;
}
.pager small {
  margin-right: auto;
  font-variant-numeric: tabular-nums;
}
.pager .soft {
  padding: 7px 12px;
  gap: 5px;
  font-size: 14px;
  background: white;
  border: 1px solid var(--line);
}
.pager .soft:not(:disabled):hover {
  background: var(--soft);
}
.state-pill {
  font-size: 13px;
  line-height: 1.6;
  border-radius: 24px;
  padding: 4px 12px;
  color: var(--green);
  background: var(--soft);
  white-space: nowrap;
}
.state-pill:is(
  [data-state="PAID"],
  [data-state="PENDING"],
  [data-state="REQUESTED"]
) {
  color: #90501d;
  background: #fff0d9;
}
.state-pill:is(
  [data-state="CANCELLED"],
  [data-state="EXPIRED"],
  [data-state="REFUNDED"]
) {
  color: #585f60;
  background: #f2f3f5;
}
.order-card small {
  font-variant-numeric: tabular-nums;
}
.order-card details {
  font-size: 14px;
  color: #52675f;
}
@media (max-width: 600px) {
  .order-tools {
    gap: 8px;
    padding: 10px;
  }
  .order-tools select {
    flex: 1;
    padding: 8px 6px;
  }
  .order-search {
    flex-basis: 100%;
  }
  .order-tools .soft,
  .pager .soft {
    font-size: 13px;
    padding: 7px 9px;
  }
  .order-card small {
    font-size: 12px;
  }
  .state-pill {
    padding: 3px 9px;
    font-size: 12px;
  }
}
</style>
