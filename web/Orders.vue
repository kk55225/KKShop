<script setup lang="ts">
import { ref, computed } from "vue";
import {
  stamp,
  price,
  photo,
  status,
  api,
  say,
  useStore,
  type Row,
} from "./main";
const props = defineProps<{ seller: boolean }>(),
  s = useStore(),
  filter = ref(""),
  q = ref(""),
  tab = ref<Row>(),
  action = ref(""),
  note = ref(""),
  stars = ref(5),
  sid = ref(0);
const list = computed(() =>
  s.orders.filter(
    (o) =>
      (!filter.value || o.state === filter.value) &&
      (o.id + o.items.map((l: Row) => l.name).join("")).includes(q.value),
  ),
);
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
function choices(o: Row) {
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
function start(o: Row, act: string, n = 0) {
  tab.value = o;
  action.value = act;
  sid.value = n;
  note.value = "";
  stars.value = 5;
}
async function submit() {
  if (!tab.value) return;
  await api(
    action.value === "review"
      ? `review/${tab.value.id}/${sid.value}`
      : `orders/${tab.value.id}/${action.value}`,
    { note: note.value, body: note.value, stars: stars.value },
  );
  tab.value = undefined;
  await s.refresh();
  say("操作成功");
}
</script>
<template>
  <div class="flex between title">
    <h2>{{ seller ? "订单与售后" : "我的订单" }}</h2>
    <button class="soft" @click="s.refresh">刷新</button>
  </div>
  <div class="flex wrapline">
    <input placeholder="订单号或商品名称" v-model="q" /><select
      v-model="filter"
    >
      <option value="">全部状态</option>
      <option v-for="(t, k) in status" :value="k">{{ t }}</option></select
    ><small>最近 200 笔</small>
  </div>
  <div v-if="!list.length" class="empty">暂无订单</div>
  <div class="panel spaced" v-for="o in list" :key="o.id">
    <div class="flex between">
      <small>{{ stamp(o.created).slice(0, 16) }}　#{{ o.id.slice(0, 8) }}</small
      ><b>{{ status[o.state] }}</b>
    </div>
    <div v-for="l in o.items" class="line flex">
      <img :src="photo(l.art)" width="56" /><span class="grow"
        >{{ l.name }} · {{ l.spec }} × {{ l.qty }}</span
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
  <div class="mask" v-if="tab" @click.self="tab = undefined">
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
      <button class="primary">确认</button
      ><button type="button" @click="tab = undefined">返回</button>
    </form>
  </div>
</template>
