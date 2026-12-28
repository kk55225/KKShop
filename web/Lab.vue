<script setup lang="ts">
import { computed, ref, onMounted, onUnmounted } from "vue";
import {
  Activity,
  ArrowRight,
  CheckCircle2,
  CircleAlert,
  Database,
  Download,
  History,
  Layers,
  Play,
  RotateCcw,
  ShieldCheck,
  Square,
  Users,
  Boxes,
  X,
} from "@lucide/vue";
import { api, stamp } from "./store";
import {
  scenarios,
  strategies,
  states,
  download,
  ms,
  type Run,
  type Strategy,
  type Scenario,
  type Summary,
  type Plan,
} from "./lab";
import LabReplay from "./LabReplay.vue";
const keys = Object.keys(strategies) as Strategy[];
const buyers = ref(240),
  stock = ref(80),
  parallelism = ref(12),
  scenario = ref<Scenario>("NORMAL"),
  mode = ref<Strategy | "ALL" | "CUSTOM">("ALL"),
  custom = ref<Strategy[]>([]);
const plan = computed<Plan>(() => ({
  buyers: buyers.value,
  stock: stock.value,
  parallelism: parallelism.value,
  scenario: scenario.value,
  strategies:
    mode.value === "ALL"
      ? keys
      : mode.value === "CUSTOM"
        ? custom.value
        : [mode.value],
}));
const trials = ref<Summary[]>([]),
  run = ref<Run>(),
  chosen = ref(0),
  historyBox = ref<HTMLDialogElement>();
const error = ref(""),
  sending = ref(false),
  stopping = ref(false);
const current = computed(() => run.value?.results[chosen.value]);
const busy = computed(() => sending.value || run.value?.state === "RUNNING");
const dirty = computed(() => {
  const p = run.value?.plan;
  return (
    p &&
    (p.stock !== stock.value ||
      p.buyers !== buyers.value ||
      p.parallelism !== parallelism.value ||
      p.scenario !== scenario.value ||
      p.strategies.join() !== plan.value.strategies.join())
  );
});
const format = (date: string) => stamp(date).slice(5, 19);
let timer = 0,
  alive = true;
function applyPlan(p: Plan) {
  buyers.value = p.buyers;
  stock.value = p.stock;
  parallelism.value = p.parallelism;
  scenario.value = p.scenario;
  custom.value = p.strategies;
  mode.value =
    p.strategies.join() === keys.join()
      ? "ALL"
      : p.strategies.length === 1
        ? p.strategies[0]
        : "CUSTOM";
}
async function historyList() {
  trials.value = await api("lab/runs");
}
async function historyOpen() {
  try {
    await historyList();
    historyBox.value?.showModal();
  } catch (e) {
    error.value = (e as Error).message;
  }
}
function receive(next: Run) {
  if (!alive) return;
  run.value = next;
  if (next.state === "RUNNING") {
    window.clearTimeout(timer);
    timer = window.setTimeout(() => read(next.id), 300);
  } else {
    stopping.value = false;
    historyList().catch(() => {});
  }
}
async function read(id: string, restore = false) {
  try {
    const result: Run = await api("lab/runs/" + id);
    error.value = "";
    if (restore) {
      applyPlan(result.plan);
      chosen.value = 0;
    }
    receive(result);
  } catch (e) {
    error.value = (e as Error).message;
    stopping.value = false;
    if (run.value?.state === "RUNNING") run.value = undefined;
  }
}
async function selectRun(id: string) {
  historyBox.value?.close();
  sending.value = true;
  try {
    await read(id, true);
  } finally {
    sending.value = false;
  }
}
async function start() {
  if (busy.value) return;
  sending.value = true;
  error.value = "";
  try {
    const snapshot = await api("lab/runs", plan.value);
    chosen.value = 0;
    receive(snapshot);
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    sending.value = false;
  }
}
async function cancel() {
  if (!run.value || stopping.value) return;
  stopping.value = true;
  try {
    await api("lab/runs/" + run.value.id + "/cancel", {});
  } catch (e) {
    error.value = (e as Error).message;
    stopping.value = false;
  }
}
onMounted(async () => {
  sending.value = true;
  try {
    await historyList();
    if (trials.value.length) await read(trials.value[0].id, true);
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    sending.value = false;
  }
});
onUnmounted(() => {
  alive = false;
  window.clearTimeout(timer);
});
</script>
<template>
  <div class="lab">
    <div class="flex between head wrapline">
      <div class="flex">
        <h2>交易实验室</h2>
        <span class="isolation flex"><ShieldCheck :size="15" />独立 H2</span>
      </div>
      <button class="soft" :disabled="busy" @click="historyOpen">
        <History :size="16" />实验记录
      </button>
    </div>
    <form class="setup" @submit.prevent="start">
      <div class="modes">
        <button
          type="button"
          v-for="(v, k) in scenarios"
          :key="k"
          :aria-pressed="scenario === k"
          :disabled="busy"
          @click="scenario = k"
        >
          {{ v.name }}
        </button>
      </div>
      <p class="hint">{{ scenarios[scenario].hint }}</p>
      <div class="controls">
        <label
          >买家人数<input
            v-model.number="buyers"
            type="number"
            required
            min="1"
            max="1000"
            :disabled="busy"
        /></label>
        <label
          >初始库存<input
            v-model.number="stock"
            type="number"
            required
            min="1"
            max="1000"
            :disabled="busy"
        /></label>
        <label
          >并发数<input
            v-model.number="parallelism"
            type="number"
            required
            min="1"
            :max="Math.min(32, buyers || 32)"
            :disabled="busy"
        /></label>
        <label
          >扣减策略<select v-model="mode" :disabled="busy">
            <option value="ALL">三种策略对照</option>
            <option
              value="CUSTOM"
              v-if="custom.length > 1 && custom.join() !== keys.join()"
            >
              沿用记录中的顺序
            </option>
            <option v-for="(v, k) of strategies" :key="k" :value="k">
              {{ v.name }}
            </option>
          </select></label
        >
        <button
          class="go flex"
          v-if="run?.state === 'RUNNING'"
          type="button"
          :disabled="stopping"
          @click="cancel"
        >
          <Square :size="15" />{{ stopping ? "停止中" : "停止实验" }}
        </button>
        <button v-else class="go flex" :disabled="sending">
          <Play :size="16" fill="currentColor" />开始实验
        </button>
      </div>
    </form>
    <div class="notice" role="alert" v-if="error">{{ error }}</div>
    <section class="panel spaced" v-if="run?.state === 'RUNNING'">
      <div class="flex between">
        <b>正在执行数据库事务</b
        ><small
          >{{ run.completed }} /
          {{ run.plan.buyers * run.plan.strategies.length }}</small
        >
      </div>
      <progress
        :value="run.completed"
        :max="run.plan.buyers * run.plan.strategies.length"
      />
    </section>
    <div
      class="notice"
      v-else-if="run?.state === 'FAILED' || run?.state === 'CANCELLED'"
    >
      {{ run.message || "实验已停止，临时库已关闭。" }}
    </div>
    <template v-if="run && run.state === 'DONE' && current">
      <div class="flex between wrapline resultHead">
        <div>
          <h3 class="flex">
            {{ scenarios[run.plan.scenario].name }} · 实测结果
            <span v-if="run.results.every((r) => r.balanced)" class="pass flex"
              ><CheckCircle2 :size="15" />核对通过</span
            >
            <span v-else class="fail flex"
              ><CircleAlert :size="16" />存在差异</span
            >
          </h3>
          <small
            >{{ format(run.started) }}　{{ run.plan.buyers }} 人 /
            {{ run.plan.stock }} 件 / 并发 {{ run.plan.parallelism }}</small
          >
        </div>
        <div class="flex actions">
          <button v-if="dirty" class="soft" @click="applyPlan(run.plan)">
            <RotateCcw :size="14" />还原参数
          </button>
          <button class="soft" @click="download(run, false)">
            <Download :size="15" />JSON
          </button>
          <button class="soft" @click="download(run, true)">
            <Download :size="15" />CSV
          </button>
        </div>
      </div>
      <div v-if="dirty" class="note">
        参数已修改。下方仍是上一次的实测结果，点击「开始实验」重新运行。
      </div>
      <p class="guide">
        选择策略查看回放。卡片显示整组耗时，P95 为单个买家的第 95 百分位耗时。
      </p>
      <div class="results" :class="{ single: run.results.length === 1 }">
        <button
          class="result"
          v-for="(r, index) of run.results"
          :key="r.strategy"
          :aria-pressed="chosen === index"
          @click="chosen = index"
        >
          <span class="flex between"
            ><b>{{ strategies[r.strategy].name }}</b
            ><code>{{ strategies[r.strategy].short }}</code></span
          >
          <span class="numbers"
            ><span
              ><strong>{{ ms(r.durationUs) }}</strong> ms</span
            >
            <span>{{ r.orders }} 笔成交</span></span
          >
          <span class="flex between stats"
            ><span>P95　{{ ms(r.p95Us) }} ms</span
            ><span v-if="r.strategy === 'VERSION'"
              >{{ r.conflicts }} 次版本冲突</span
            ><span v-else>{{ r.rejected }} 人未抢到</span></span
          >
        </button>
      </div>
      <LabReplay
        :key="run.id + current.strategy"
        :result="current"
        :plan="run.plan"
      />
      <div class="panel spaced explain">
        <h3>{{ strategies[current.strategy].name }}如何扣减库存</h3>
        <p>{{ strategies[current.strategy].note }}</p>
        <code>{{ strategies[current.strategy].sql }}</code>
        <p>
          耗时从并发工作线程同时放行算起，包含失败请求和通知写入。P95
          按全部买家的处理耗时统计。不同策略依次运行，预热与线程调度会影响结果，单轮结果仅供观察。
        </p>
      </div>
    </template>
    <section class="panel preview spaced" v-else-if="!run && !sending">
      <div class="flex between">
        <h3>实验预览</h3>
        <small>预期值 · 尚未运行</small>
      </div>
      <div class="flow">
        <div>
          <Users /><b>{{ buyers || 0 }} 位买家</b
          ><small>并发 {{ parallelism || 0 }}</small>
        </div>
        <ArrowRight />
        <div>
          <Boxes /><b>{{ stock || 0 }} 件库存</b><small>每人限购一件</small>
        </div>
        <ArrowRight />
        <div>
          <Database /><b>{{ plan.strategies.length }} 组事务</b
          ><small>每组单独建库</small>
        </div>
        <ArrowRight />
        <div>
          <Layers /><b>{{ Math.max(0, Math.min(stock, buyers)) }} 笔成交</b
          ><small>预期订单数 / 组</small>
        </div>
      </div>
      <div class="how">
        <Activity :size="19" /><span
          >运行后可以对照各组耗时，逐笔回放库存变化，下载原始数据。</span
        >
      </div>
    </section>
    <p class="foot">
      每组使用独立的临时 H2 数据库，不读写商城的商品或订单。实验不连接 Redis 与
      RabbitMQ。当前实例保留最近 8 次记录，重启后清空。
    </p>
    <dialog class="box narrow" ref="historyBox" aria-label="实验记录">
      <button class="close" aria-label="关闭记录" @click="historyBox?.close()">
        <X />
      </button>
      <h3>实验记录</h3>
      <p v-if="!trials.length" class="empty">还没有实验记录</p>
      <button
        v-for="t in trials"
        :key="t.id"
        class="line record flex between"
        @click="selectRun(t.id)"
      >
        <span
          ><b>{{ scenarios[t.plan.scenario].name }} · {{ t.plan.buyers }} 人</b
          ><br /><small
            >{{ format(t.started) }} · 并发 {{ t.plan.parallelism }}</small
          ></span
        >
        <span>{{ states[t.state] }} <ArrowRight :size="14" /></span>
      </button>
    </dialog>
  </div>
</template>
<style scoped>
.lab {
  max-width: 1300px;
  margin: auto;
  font-variant-numeric: tabular-nums;
}
.head {
  margin-bottom: 20px;
}
.isolation,
.pass,
.fail {
  font-size: 13px;
  border-radius: 30px;
  color: #196143;
  background: #dceee2;
  padding: 4px 10px;
  gap: 5px;
  font-weight: 500;
}
.fail,
.notice {
  background: #ffeddc;
  color: #974018;
}
.soft {
  background: white;
  border: 1px solid #dce5df;
  gap: 7px;
}
.setup {
  padding: 24px 28px;
  border-radius: 21px;
  background:
    radial-gradient(ellipse at 96% 94%, #286854, transparent 65%), #153f35;
  color: white;
}
.modes {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}
.modes button {
  padding: 8px 17px;
  border: 1px solid #ffffff35;
  border-radius: 30px;
  color: #e5f5ed;
  font-size: 14px;
}
.modes button:hover {
  border-color: #d3ffbc;
}
.modes button[aria-pressed="true"],
.go {
  color: #173c31;
  background: #d0f5ac;
  font-weight: 600;
}
.hint {
  font-size: 14px;
  margin: 14px 0 20px;
  color: #d0e9da;
}
.controls {
  display: grid;
  align-items: end;
  grid-template-columns: repeat(3, minmax(0, 1fr)) minmax(160px, 1.35fr) auto;
  gap: 14px;
}
.controls label {
  color: #d0e9da;
  font-size: 13px;
}
.controls input,
.controls select {
  display: block;
  width: 100%;
  margin-top: 6px;
  height: 45px;
  color: white;
  font-size: 16px;
  background: #ffffff11;
  border-color: #ffffff3d;
}
.controls option {
  color: var(--ink);
}
.go {
  height: 45px;
  border-radius: 11px;
  justify-content: center;
  gap: 9px;
  padding: 0 24px;
}
.go:hover {
  background: #b4ea8e;
}
.notice,
.note {
  padding: 12px 16px;
  border-radius: 12px;
  margin: 12px 0;
}
.note {
  background: #fff5d9;
  color: #754e19;
}
.resultHead {
  margin: 22px 0 14px;
}
.resultHead small {
  display: block;
  margin-top: 4px;
}
.actions {
  gap: 6px;
}
.guide {
  font-size: 13px;
  color: #587166;
  margin-bottom: 10px;
}
.results {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 14px;
}
.results.single {
  grid-template-columns: 1fr;
}
.result {
  display: grid;
  gap: 10px;
  background: white;
  padding: 16px 19px;
  border-radius: 16px;
  border: 1px solid var(--line);
  text-align: left;
}
.result[aria-pressed="true"] {
  border-color: #297658;
  box-shadow: inset 0 0 0 1px #297658;
  background: #f7fff9;
}
.result code {
  font-size: 11px;
  color: #557168;
  letter-spacing: 0.6px;
}
.numbers {
  display: flex;
  flex-wrap: wrap;
  column-gap: 6px;
  justify-content: space-between;
  align-items: baseline;
  font-size: 13px;
  color: #45685b;
}
.numbers strong {
  display: inline;
  font-size: 26px;
  color: var(--ink);
}
.stats {
  font-size: 12px;
  color: #577267;
  border-top: 1px solid #e1eae4;
  padding-top: 9px;
  gap: 4px;
  flex-wrap: wrap;
}
.explain p,
.foot {
  margin-top: 10px;
  color: #5e7169;
  font-size: 14px;
}
.explain code {
  display: block;
  padding: 13px 16px;
  background: #f0f5f2;
  border-radius: 10px;
  overflow-wrap: anywhere;
  margin: 14px 0;
  color: #236148;
}
.foot {
  font-size: 13px;
  margin-top: 20px;
}
.flow {
  display: flex;
  justify-content: space-around;
  align-items: center;
  gap: 10px;
  margin: 30px 0;
}
.flow div {
  display: grid;
  justify-items: center;
  gap: 6px;
}
.flow div svg {
  width: 46px;
  height: 46px;
  padding: 10px;
  border-radius: 14px;
  background: #eaf4eb;
  color: #24614e;
  margin-bottom: 5px;
}
.flow > svg {
  color: #8ea699;
}
.how {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  background: #edf5f0;
  border-radius: 12px;
  padding: 15px;
  color: var(--green);
}
.record {
  width: 100%;
  text-align: left;
  font-size: 14px;
}
.record:first-of-type {
  margin-top: 14px;
}
progress {
  display: block;
  width: 100%;
  margin-top: 12px;
  accent-color: var(--green);
}
@media (max-width: 1150px) {
  .controls {
    grid-template-columns: repeat(4, minmax(0, 1fr));
  }
  .go {
    grid-column: 1/-1;
  }
  .result {
    padding: 12px;
  }
  .numbers strong {
    font-size: 21px;
  }
  .result code {
    display: none;
  }
}
@media (max-width: 880px) {
  .setup {
    padding: 19px;
  }
  .controls {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .modes {
    display: grid;
    grid-template-columns: 1fr 1fr;
  }
  .flow {
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 22px;
  }
  .flow > svg {
    display: none;
  }
}
@media (max-width: 690px) {
  .head {
    gap: 5px;
  }
  .head > div {
    gap: 6px;
  }
  .head .soft {
    font-size: 13px;
    padding: 8px;
  }
  .head h2 {
    font-size: 21px;
  }
  .isolation {
    font-size: 11px;
    padding: 3px 6px;
  }
  .controls select {
    font-size: 14px;
    padding-inline: 5px;
  }
  .results {
    grid-template-columns: 1fr;
    gap: 7px;
  }
  .result {
    grid-template-columns: 1fr auto;
    align-items: center;
    gap: 4px;
  }
  .numbers {
    gap: 8px;
  }
  .stats {
    grid-column: 1/-1;
    border: 0;
    padding: 0;
  }
  .hint {
    min-height: 44px;
  }
  .modes button {
    padding: 8px 5px;
  }
  .resultHead h3 {
    font-size: 17px;
  }
  .resultHead small {
    font-size: 12px;
  }
  .actions .soft {
    font-size: 13px;
    padding: 8px 10px;
  }
}
</style>
