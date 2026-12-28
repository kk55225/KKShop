<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { Boxes, RefreshCw, ArrowUpRight, Search } from "@lucide/vue";
import { api, useStore, photo, type Item } from "./store";
type Demand = {
  sid: number;
  stock: number;
  recent: number;
  previous: number;
  target: number;
  gap: number;
};
const props = defineProps<{ low: boolean }>();
defineEmits<{ edit: [Item]; all: [] }>();
const s = useStore();
const days = ref(14),
  query = ref(""),
  onlyGap = ref(false),
  busy = ref(false),
  error = ref("");
const report = ref<Demand[]>([]);
const index = computed(() => new Map(s.goods.map((g) => [g.sid, g])));
const total = computed(() => report.value.reduce((a, r) => a + r.gap, 0));
const short = computed(() => report.value.filter((r) => r.gap > 0));
const shown = computed(() =>
  report.value.flatMap((r) => {
    const p = index.value.get(r.sid);
    if (
      !p ||
      (!r.gap && onlyGap.value) ||
      (props.low && r.stock > 5) ||
      !(p.name + p.spec).includes(query.value.trim())
    )
      return [];
    return [{ ...r, p }];
  }),
);
let sequence = 0;
async function load() {
  const id = ++sequence;
  busy.value = true;
  error.value = "";
  try {
    const rows = await api("operations/restock?days=" + days.value);
    if (sequence === id) report.value = rows;
  } catch (e) {
    if (id === sequence) error.value = (e as Error).message;
  } finally {
    if (id === sequence) busy.value = false;
  }
}
watch([days, () => s.goods], load, { immediate: true });
</script>
<template>
  <section class="restock">
    <div class="flex between wrapline">
      <h2>备货建议</h2>
      <button class="soft" :disabled="busy" @click="s.refresh">
        <RefreshCw :size="16" />刷新数据
      </button>
    </div>
    <div class="summary flex between wrapline">
      <div>
        <span class="flex"
          ><Boxes :size="20" />未来 {{ days }} 天 · 建议补货</span
        >
        <h2>{{ total }} <small>件</small></h2>
        <span
          >{{ report.length }} 个在售规格中有
          {{ short.length }} 个低于目标库存</span
        >
      </div>
      <label
        >备货周期<select v-model.number="days" :disabled="busy">
          <option v-for="n in [7, 14, 30]" :value="n">{{ n }} 天</option>
        </select></label
      >
    </div>
    <details class="method">
      <summary>为什么建议补这么多？</summary>
      <p>
        按下单时间统计当前已付款、已发货、已完成的件数。近 7 天销量权重为 2，前
        7 天权重为 1。目标库存取（近 7 天销量 × 2 ＋ 前 7 天销量）÷ 21 ×
        备货天数，向上取整且至少 5 件。建议补货量是目标库存超过当前库存的部分。
      </p>
      <p>
        尚未计入供应商交货周期、在途库存与临时促销。零销量时只按 5
        件陈列量计算。点击调整后仍需手动核对和保存。
      </p>
    </details>
    <div class="flex between wrapline toolbar">
      <label class="flex"
        ><Search :size="17" /><input
          placeholder="商品或规格"
          v-model="query"
          type="search" /></label
      ><label><input v-model="onlyGap" type="checkbox" /> 仅看需补货</label>
    </div>
    <button v-if="low" class="soft" @click="$emit('all')">
      在售库存 ≤ 5 件 · 清除筛选 ×
    </button>
    <div class="empty" v-if="error" role="alert">
      {{ error }} <button @click="load">重试</button>
    </div>
    <div class="empty" v-else-if="busy">正在计算…</div>
    <div v-else-if="!shown.length" class="empty">
      {{ query || low ? "没有匹配的规格" : "当前没有需要补货的规格" }}
    </div>
    <div class="panel" v-else>
      <div class="row headings">
        <span>商品及规格</span><span>前 7 天</span><span>近 7 天</span
        ><span>库存 / 目标</span><span>建议补货</span><span>操作</span>
      </div>
      <div class="row stockItem" v-for="r in shown" :key="r.sid">
        <div class="flex item">
          <img :src="photo(r.p.art)" alt="" width="50" />
          <div>
            <b>{{ r.p.name }}</b><small>{{ r.p.spec }}</small>
          </div>
        </div>
        <span><small>前 7 天</small>{{ r.previous }}</span
        ><span><small>近 7 天</small>{{ r.recent }}</span>
        <span><small>库存 / 目标</small>{{ r.stock }} / {{ r.target }}</span>
        <span :class="{ gap: r.gap }"
          ><small>建议补货</small>{{ r.gap ? r.gap + " 件" : "充足" }}</span
        >
        <button
          class="soft"
          :aria-label="'调整' + r.p.name + r.p.spec"
          @click="$emit('edit', r.p)"
        >
          调整<ArrowUpRight :size="15" />
        </button>
      </div>
    </div>
  </section>
</template>
<style scoped>
.summary {
  background: linear-gradient(120deg, #163d32, #236451);
  color: white;
  padding: 25px 28px;
  border-radius: 20px;
  margin-top: 18px;
  font-size: 14px;
}
.summary small,
.summary span {
  color: #e6f4e9;
}
.summary h2 {
  font-size: 38px;
  color: #d9ffb6;
}
.summary select {
  color: var(--ink);
  margin-left: 12px;
}
.method {
  color: var(--green);
  font-size: 14px;
}
.method p {
  max-width: 75ch;
}
.toolbar {
  margin: 23px 0 15px;
}
.row {
  display: grid;
  grid-template-columns: minmax(160px, 2fr) repeat(4, minmax(67px, 1fr)) 80px;
  gap: 10px;
  align-items: center;
  padding: 10px 0;
  font-variant-numeric: tabular-nums;
}
.row + .row {
  border-top: 1px solid var(--line);
}
.row .item small {
  display: block;
}
.row .item img {
  border-radius: 12px;
  background: var(--soft);
}
.row > span small {
  display: none;
}
.headings {
  font-size: 13px;
  color: #567066;
}
.gap {
  font-weight: 700;
  color: #a74d15;
}
.row button {
  padding: 10px;
  gap: 6px;
  justify-content: center;
}
@media (max-width: 955px) {
  .row {
    grid-template-columns: repeat(4, 1fr);
    gap: 9px;
  }
  .headings {
    display: none;
  }
  .row .item {
    grid-column: 1/4;
  }
  .row > span small {
    display: block;
    font-size: 12px;
  }
  .row button {
    grid-area: 1/4;
  }
  .row > span {
    font-size: 14px;
  }
  .summary {
    padding: 18px;
  }
  .toolbar label {
    gap: 5px;
  }
  .toolbar input[type="search"] {
    width: 145px;
  }
}
</style>
