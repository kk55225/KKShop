<script setup lang="ts">
import { computed, ref, onUnmounted } from "vue";
import { ChevronLeft, ChevronRight, Play, Pause, RotateCcw } from "@lucide/vue";
import { ms, strategies, type Result, type Plan } from "./lab";
const props = defineProps<{ result: Result; plan: Plan }>();
const index = ref(props.result.orders),
  playing = ref(false);
const selected = computed(() => props.result.sales[index.value - 1]);
const remaining = computed(() => selected.value?.remaining ?? props.plan.stock);
const peak = computed(() =>
  Math.max(1, ...props.result.sales.map((s) => s.latencyUs)),
);
const x = (i: number) =>
  props.result.orders < 2 ? 300 : (600 * (i - 1)) / (props.result.orders - 1);
const y = (us: number) => 115 - (110 * us) / peak.value;
const curve = computed(() =>
  props.result.sales.map((s) => x(s.sequence) + "," + y(s.latencyUs)).join(" "),
);
const scenarioCount = computed(() => {
  const r = props.result;
  return {
    NORMAL: ["版本冲突", r.conflicts],
    RETRY: ["找回原单", r.replays],
    ROLLBACK: ["回滚次数", r.rollbacks],
    REDELIVER: ["重复拦截", r.duplicates],
  }[props.plan.scenario];
});
let timer = 0;
function stop() {
  window.clearInterval(timer);
  playing.value = false;
}
function select(i: number) {
  stop();
  index.value = Math.min(props.result.orders, Math.max(0, i));
}
function play() {
  if (playing.value) return stop();
  if (index.value === props.result.orders) index.value = 0;
  playing.value = true;
  timer = window.setInterval(
    () => {
      index.value++;
      if (index.value >= props.result.orders) stop();
    },
    Math.max(16, Math.min(450, 5400 / props.result.orders)),
  );
}
function inspect(e: MouseEvent) {
  const box = (e.currentTarget as HTMLElement).getBoundingClientRect();
  select(
    1 +
      Math.round(
        ((props.result.orders - 1) * (e.clientX - box.left)) / box.width,
      ),
  );
}
onUnmounted(stop);
</script>
<template>
  <div class="grid spaced">
    <section class="panel chart">
      <div class="flex between wrapline">
        <h3>成交回放</h3>
        <small>{{ strategies[result.strategy].name }} · 按扣库序号</small>
      </div>
      <div class="flex between legend">
        <small>成交买家处理耗时 · ms</small
        ><b>{{ index }} / {{ result.orders }} 笔</b>
      </div>
      <div class="plot" @click="inspect">
        <svg
          viewBox="0 0 600 120"
          preserveAspectRatio="none"
          aria-label="成交买家耗时曲线"
          role="img"
        >
          <defs>
            <linearGradient id="shade" x1="0" x2="0" y1="0" y2="1">
              <stop offset="0%" stop-color="#3c9874" stop-opacity=".32" />
              <stop offset="100%" stop-color="#3c9874" stop-opacity=".03" />
            </linearGradient>
          </defs>
          <path
            v-for="p in [5, 60, 115]"
            :key="p"
            :d="'M0 ' + p + 'H600'"
            stroke="#dae6e0"
            stroke-dasharray="4 6"
          />
          <polygon
            v-if="result.orders > 1"
            :points="'0,115 ' + curve + ' 600,115'"
            fill="url(#shade)"
          />
          <polyline
            :points="curve"
            fill="none"
            stroke="#267258"
            stroke-width="2"
            vector-effect="non-scaling-stroke"
            stroke-linejoin="round"
          />
          <line
            v-if="selected"
            :x1="x(index)"
            :x2="x(index)"
            y1="0"
            y2="116"
            stroke="#cc6834"
            stroke-width="1.6"
            vector-effect="non-scaling-stroke"
          />
        </svg>
        <span
          class="dot"
          v-if="selected"
          :style="{
            left: x(index) / 6 + '%',
            top: y(selected.latencyUs) / 1.2 + '%',
          }"
        ></span>
        <span
          class="tick"
          v-for="(v, i) in [peak, peak / 2, 0]"
          :key="i"
          :style="{ top: y(v) / 1.2 + '%' }"
          >{{ ms(v) }}</span
        >
      </div>
      <div class="flex player">
        <button
          class="toggle"
          @click="play"
          :aria-label="playing ? '暂停回放' : '播放回放'"
        >
          <Pause v-if="playing" :size="15" /><Play
            v-else
            :size="15"
            fill="currentColor"
          />
        </button>
        <button
          aria-label="上一笔"
          @click="select(index - 1)"
          :disabled="index === 0"
        >
          <ChevronLeft :size="18" />
        </button>
        <input
          aria-label="成交序号"
          type="range"
          min="0"
          :max="result.orders"
          v-model.number="index"
          @input="stop"
        />
        <button
          aria-label="下一笔"
          @click="select(index + 1)"
          :disabled="index === result.orders"
        >
          <ChevronRight :size="18" />
        </button>
        <button aria-label="回到起点" @click="select(0)">
          <RotateCcw :size="16" />
        </button>
      </div>
      <div class="facts">
        <div>
          全部买家 P50<b>{{ ms(result.p50Us) }} ms</b>
        </div>
        <div>
          P95<b>{{ ms(result.p95Us) }} ms</b>
        </div>
        <div>
          P99<b>{{ ms(result.p99Us) }} ms</b>
        </div>
      </div>
    </section>
    <section class="panel detail">
      <div class="flex between">
        <h3>{{ selected ? "买家 #" + selected.buyer : "初始状态" }}</h3>
        <small>{{
          selected ? ms(selected.latencyUs) + " ms" : "尚未扣减"
        }}</small>
      </div>
      <div class="stock">
        <div class="flex between">
          <span>当时剩余库存</span
          ><b data-rest>{{ remaining }} / {{ plan.stock }}</b>
        </div>
        <div class="meter">
          <i :style="{ width: (remaining / plan.stock) * 100 + '%' }"></i>
        </div>
      </div>
      <div class="timeline" v-if="selected">
        <span>提交购买请求 · 1 件</span>
        <span v-if="selected.rolledBack">首次扣减回滚，重新提交</span>
        <span v-if="selected.conflicts"
          >版本冲突 {{ selected.conflicts }} 次，重读后成功</span
        >
        <span
          >库存 {{ selected.remaining + 1 }} → {{ selected.remaining }}，订单
          #{{ selected.sequence }} 提交</span
        >
        <span v-if="selected.retried">重试命中原单，未重复扣库</span>
        <span
          >通知入库 1 条{{
            selected.duplicates
              ? "，拦截 " + selected.duplicates + " 次重复投递"
              : ""
          }}</span
        >
      </div>
      <p v-else class="timeline">
        点击播放或拖动时间轴，查看每笔已提交的事务。
      </p>
      <div class="facts">
        <div>
          售罄拒绝<b>{{ result.rejected }}</b>
        </div>
        <div>
          通知总量<b>{{ result.notices }}</b>
        </div>
        <div>
          {{ scenarioCount[0] }}<b>{{ scenarioCount[1] }}</b>
        </div>
      </div>
    </section>
  </div>
</template>
<style scoped>
.grid {
  display: grid;
  grid-template-columns: 1.55fr 1fr;
  gap: 16px;
}
.panel {
  display: flex;
  flex-direction: column;
  min-width: 0;
}
.legend {
  margin-top: 15px;
  font-size: 13px;
  color: #23614b;
}
.plot {
  position: relative;
  margin: 11px 8px 4px 51px;
  height: 132px;
  cursor: crosshair;
}
.plot svg {
  height: 100%;
  width: 100%;
  overflow: visible;
}
.tick {
  position: absolute;
  transform: translateY(-50%);
  right: calc(100% + 9px);
  font:
    11px ui-monospace,
    monospace;
  color: #75847e;
}
.dot {
  position: absolute;
  transform: translate(-50%, -50%);
  border-radius: 50%;
  background: #c85926;
  border: 2px solid white;
  box-shadow: 0 0 0 3px #bd552530;
  width: 12px;
  height: 12px;
}
.player {
  gap: 9px;
  margin: 8px 0 15px;
}
.player button {
  flex-shrink: 0;
  line-height: 1;
}
.toggle {
  width: 32px;
  height: 32px;
  border-radius: 50%;
  background: var(--green);
  color: white;
}
input[type="range"] {
  flex: 1;
  min-width: 20px;
  accent-color: #297654;
  padding: 0;
  cursor: pointer;
}
.facts {
  display: flex;
  gap: 6px;
  padding-top: 13px;
  border-top: 1px solid var(--line);
  margin-top: auto;
  color: #62746c;
  font-size: 12px;
  justify-content: space-between;
}
.facts b {
  font-size: 15px;
  display: block;
  color: var(--ink);
}
.stock {
  background: #eff6ef;
  padding: 13px 14px;
  border-radius: 12px;
  font-size: 14px;
  margin-top: 14px;
}
.meter {
  height: 6px;
  border-radius: 8px;
  background: #d8e6db;
  margin-top: 10px;
  overflow: hidden;
}
.meter i {
  height: 100%;
  background: #267258;
  display: block;
}
.timeline {
  font-size: 13px;
  color: #446254;
  margin: 17px 0;
  display: grid;
  gap: 6px;
}
.timeline span {
  display: flex;
  align-items: center;
  gap: 8px;
}
.timeline span:before {
  content: "";
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #408266;
  flex-shrink: 0;
}
@media (max-width: 1050px) {
  .grid {
    grid-template-columns: 1.2fr 1fr;
  }
  .panel {
    padding: 16px;
  }
  .facts b {
    font-size: 13px;
  }
}
@media (max-width: 900px) {
  .grid {
    grid-template-columns: 1fr;
  }
  .player {
    gap: 5px;
  }
}
</style>
