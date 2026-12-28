<script setup lang="ts">
import { computed, ref, onMounted, onUnmounted, watch, nextTick } from "vue";
import {
  RefreshCw,
  ArrowUpRight,
  Truck,
  Undo2,
  Boxes,
  BadgeCent,
  ShoppingBag,
  Wallet,
  Percent,
} from "@lucide/vue";
import * as charts from "echarts/core";
import { LineChart } from "echarts/charts";
import { GridComponent, TooltipComponent } from "echarts/components";
import { CanvasRenderer } from "echarts/renderers";
import { api, useStore, price, photo, type Item } from "./store";

charts.use([LineChart, GridComponent, TooltipComponent, CanvasRenderer]);
type Point = { date: string; amount: number; orders: number };
type Report = {
  today: string;
  summary: {
    orders: number;
    amount: number;
    refunded: number;
    awaitingShipment: number;
    awaitingRefund: number;
  };
  trend: Point[];
  rank: { name: string; units: number; art: number }[];
};
const emit = defineEmits<{ navigate: [string, string?]; edit: [Item] }>();
const s = useStore();
const report = ref<Report>(),
  busy = ref(false),
  error = ref(""),
  savedAt = ref("");
const days = ref(7),
  chart = ref<HTMLDivElement>();
const low = computed(() =>
  s.goods
    .filter((p) => p.visible && p.stock <= 5)
    .sort((a, b) => a.stock - b.stock || a.sid - b.sid),
);
const today = computed(() => report.value?.trend.at(-1));
const metrics = computed(() => {
  if (!report.value || !today.value) return [];
  const sum = report.value.summary;
  return [
    { name: "今日成交", value: price(today.value.amount), icon: BadgeCent },
    { name: "今日下单", value: today.value.orders, icon: ShoppingBag },
    { name: "累计成交", value: price(sum.amount), icon: Wallet },
    {
      name: "累计退款率",
      value: sum.orders
        ? ((sum.refunded * 100) / sum.orders).toFixed(1) + "%"
        : "—",
      icon: Percent,
    },
  ];
});
const series = computed(() => report.value?.trend.slice(-days.value) || []);
const previous = computed(
  () => report.value?.trend.slice(-2 * days.value, -days.value) || [],
);
const total = (rows: Point[]) => rows.reduce((n, r) => n + r.amount, 0);
const difference = computed(() => total(series.value) - total(previous.value));
let graph: charts.ECharts | undefined, observer: ResizeObserver | undefined;
function plot() {
  if (!chart.value || !report.value) return;
  if (!graph) {
    graph = charts.init(chart.value);
    observer = new ResizeObserver(() => graph?.resize());
    observer.observe(chart.value);
  }
  const line = (rows: Point[], active: boolean) => ({
    name: active ? "本期" : "上期",
    type: "line",
    smooth: false,
    symbol: active ? "circle" : "none",
    symbolSize: 7,
    lineStyle: { width: active ? 3 : 2, type: active ? "solid" : "dashed" },
    itemStyle: { color: active ? "#187456" : "#a6b5b1" },
    areaStyle: active
      ? {
          color: new charts.graphic.LinearGradient(0, 0, 0, 1, [
            { offset: 0, color: "#64c89066" },
            { offset: 1, color: "#64c89004" },
          ]),
        }
      : undefined,
    data: rows.map((r) => r.amount / 100),
  });
  graph.setOption(
    {
      animation: false,
      tooltip: {
        trigger: "axis",
        confine: true,
        renderMode: "richText",
        formatter: ([p]: { dataIndex: number }[]) =>
          [series.value[p.dataIndex], previous.value[p.dataIndex]]
            .map((r) => r.date + "  " + price(r.amount))
            .join("\n"),
      },
      grid: { containLabel: true, top: 14, bottom: 8, left: 4, right: 17 },
      xAxis: {
        type: "category",
        boundaryGap: false,
        axisLine: { show: false },
        axisTick: { show: false },
        axisLabel: { hideOverlap: true, color: "#64776f", margin: 14 },
        data: series.value.map((r) => r.date.slice(5)),
      },
      yAxis: {
        type: "value",
        axisLabel: { color: "#64776f" },
        splitLine: { lineStyle: { type: "dashed", color: "#e3ebe6" } },
      },
      series: [line(previous.value, false), line(series.value, true)],
    },
    true,
  );
}
async function load(refresh = false) {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  try {
    if (refresh) await s.refresh();
    report.value = await api("operations/overview");
    savedAt.value = new Date().toLocaleTimeString("zh-CN", { hour12: false });
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
watch([report, days], async () => {
  await nextTick();
  plot();
});
onMounted(() => load());
onUnmounted(() => {
  observer?.disconnect();
  graph?.dispose();
});
</script>
<template>
  <section class="overview">
    <div class="flex between wrapline heading">
      <div>
        <h2>经营概览</h2>
        <small v-if="report">{{ report.today }}　{{ savedAt }} 更新</small>
      </div>
      <button class="soft" @click="load(true)" :disabled="busy">
        <RefreshCw :size="16" />{{ busy ? "刷新中…" : "刷新数据" }}
      </button>
    </div>
    <p v-if="error" class="notice" role="alert">
      {{ error }} {{ report ? "报表仍显示上次结果。" : "" }}
      <button @click="load(true)">重试</button>
    </p>
    <template v-if="report">
      <div class="metrics">
        <div class="stat" v-for="m in metrics" :key="m.name">
          <div class="flex between">
            <span>{{ m.name }}</span><component :is="m.icon" :size="18" />
          </div>
          <h2>{{ m.value }}</h2>
        </div>
      </div>
      <div class="overviewGrid">
        <section class="panel trend">
          <div class="flex between wrapline">
            <h3>成交趋势</h3>
            <div class="period">
              <button
                v-for="n in [7, 30]"
                :aria-pressed="days === n"
                @click="days = n"
              >
                近 {{ n }} 天
              </button>
            </div>
          </div>
          <div class="total flex wrapline">
            <strong>{{ price(total(series)) }}</strong><small
              >较前 {{ days }} 天
              {{
                difference === 0
                  ? "持平"
                  : (difference > 0 ? "增加 " : "减少 ") +
                    price(Math.abs(difference))
              }}</small
            >
          </div>
          <div
            ref="chart"
            class="plot"
            role="img"
            :aria-label="
              '近' +
              days +
              '天成交合计' +
              price(total(series)) +
              '，上期' +
              price(total(previous))
            "
          ></div>
          <div class="flex between wrapline">
            <div class="legend"><i />本期 <i />上期</div>
          </div>
          <details>
            <summary>每日明细与统计口径</summary>
            <p>
              按下单日期统计。成交额只计当前待发货、待收货和已完成的订单，含今天截至刷新时的数据。退款率为已退款笔数占全部订单的比例。
            </p>
            <table>
              <thead>
                <tr>
                  <th>日期</th>
                  <th>成交额</th>
                  <th>上期日期</th>
                  <th>上期成交</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="(point, i) in series" :key="point.date">
                  <td>{{ point.date.slice(5) }}</td>
                  <td>{{ price(point.amount) }}</td>
                  <td>{{ previous[i].date.slice(5) }}</td>
                  <td>{{ price(previous[i].amount) }}</td>
                </tr>
              </tbody>
            </table>
          </details>
        </section>
        <section class="panel tasks">
          <h3>待处理</h3>
          <div class="task">
            <span><Truck :size="20" /></span>
            <div class="grow">
              待发货<strong>{{ report.summary.awaitingShipment }} 笔</strong>
            </div>
            <button @click="emit('navigate', 'orders', 'PAID')">
              去发货 →
            </button>
          </div>
          <div class="task">
            <span><Undo2 :size="20" /></span>
            <div class="grow">
              退款申请<strong>{{ report.summary.awaitingRefund }} 笔</strong>
            </div>
            <button @click="emit('navigate', 'orders', 'REQUESTED')">
              去审核 →
            </button>
          </div>
          <div class="task">
            <span><Boxes :size="20" /></span>
            <div class="grow">
              低库存规格<strong>{{ low.length }} 个</strong>
            </div>
            <button @click="emit('navigate', 'restock', 'low')">
              去查看 →
            </button>
          </div>
          <small>库存预警只统计在售且库存不超过 5 件的规格。</small>
        </section>
      </div>
      <div class="overviewGrid lower">
        <section class="panel">
          <div class="flex between wrapline">
            <h3>库存预警</h3>
            <button class="shortcut flex" @click="emit('navigate', 'restock')">
              查看备货建议 <ArrowUpRight :size="16" />
            </button>
          </div>
          <p v-if="!low.length">暂无低库存商品</p>
          <button
            class="productRow"
            v-for="g in low.slice(0, 5)"
            :key="g.sid"
            @click="emit('edit', g)"
          >
            <img :src="photo(g.art)" alt="" /><span class="grow"
              >{{ g.name }} <small>{{ g.spec }}</small></span
            ><b :class="{ urgent: g.stock <= 2 }">{{
              g.stock ? g.stock + " 件" : "已售罄"
            }}</b
            ><ArrowUpRight :size="16" />
          </button>
          <button
            v-if="low.length > 5"
            class="all"
            @click="emit('navigate', 'restock', 'low')"
          >
            查看全部 {{ low.length }} 个低库存规格 →
          </button>
        </section>
        <section class="panel">
          <div class="flex between wrapline">
            <h3>销量排行</h3>
            <small>累计售出件数</small>
          </div>
          <p v-if="!report.rank.length">成交后将在这里展示热销商品。</p>
          <div
            v-for="(p, i) in report.rank.slice(0, 5)"
            class="productRow"
            :key="i"
          >
            <small>{{ String(i + 1).padStart(2, "0") }}</small><img
              :src="photo(p.art)"
              alt=""
            /><span class="grow">{{ p.name }}</span
            ><b>{{ p.units }} 件</b>
          </div>
          <button class="all" @click="emit('navigate', 'products')">
            管理商品 →
          </button>
        </section>
      </div>
    </template>
    <div v-else-if="!error" class="empty" role="status">正在汇总订单…</div>
  </section>
</template>
<style scoped>
.overview {
  font-variant-numeric: tabular-nums;
}
.heading {
  margin-bottom: 18px;
}
.heading h2 {
  font-weight: 750;
}
.overview .soft {
  background: white;
  border: 1px solid #dce6df;
  gap: 7px;
}
.metrics {
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
}
.stat,
.panel {
  border-radius: 17px;
  background: white;
  border: 1px solid #e0e8e1;
  box-shadow: 0 3px 7px #163d3403;
}
.panel {
  padding: 21px 23px;
}
.stat {
  min-width: 0;
  padding: 18px 21px;
  color: #52685e;
  font-size: 14px;
}
.stat h2 {
  margin-top: 9px;
  color: var(--ink);
  font-size: clamp(22px, 2.05vw, 31px);
  line-height: 1.3;
  overflow-wrap: anywhere;
}
.stat:first-child {
  background:
    radial-gradient(ellipse at 95% 0, #367156, transparent 68%), #134738;
  color: #d2e9d9;
  border-color: #194f3e;
}
.stat:first-child h2 {
  color: white;
}
.overviewGrid {
  display: grid;
  grid-template-columns: minmax(0, 1.85fr) minmax(275px, 1fr);
  gap: 16px;
  margin-top: 16px;
  align-items: start;
}
.lower {
  grid-template-columns: repeat(2, minmax(0, 1fr));
}
.period {
  display: flex;
  gap: 4px;
  background: #eff4f0;
  padding: 3px;
  border-radius: 10px;
}
.period button {
  font-size: 13px;
  padding: 5px 11px;
  color: #52685e;
  border-radius: 8px;
}
.period [aria-pressed="true"] {
  background: white;
  color: var(--green);
  font-weight: 650;
  box-shadow: 0 1px 4px #092f1915;
}
.total {
  gap: 10px;
  margin: 12px 0 3px;
}
.total strong {
  font-size: 23px;
  overflow-wrap: anywhere;
}
.plot {
  overflow: clip;
  min-width: 0;
  height: 198px;
  width: 100%;
}
.legend {
  display: flex;
  align-items: center;
  gap: 6px;
  color: #52685e;
  font-size: 12px;
}
.legend i {
  width: 19px;
  border-bottom: 3px solid #187456;
}
.legend i + i {
  margin-left: 10px;
  border-bottom: 2px dashed #8e9e99;
}
details {
  font-size: 13px;
  color: #52685e;
}
summary {
  margin-top: 6px;
}
table {
  width: 100%;
  text-align: right;
  font-size: 13px;
  overflow-wrap: anywhere;
  table-layout: fixed;
}
td,
th {
  padding: 6px 1px;
  border-bottom: 1px solid var(--line);
}
.tasks {
  align-self: stretch;
  display: flex;
  flex-direction: column;
}
.task {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 15px 0;
  flex: 1;
  border-bottom: 1px solid #ecf0ed;
  font-size: 14px;
  color: #53675e;
}
.task > span {
  background: #e2f3e9;
  display: grid;
  place-items: center;
  width: 39px;
  height: 39px;
  border-radius: 13px;
  color: #236a50;
}
.task:nth-child(3) > span {
  color: #936130;
  background: #fff0da;
}
.task:nth-child(4) > span {
  color: #365d89;
  background: #e9f0fc;
}
.task strong {
  display: block;
  color: var(--ink);
  font-size: 20px;
}
.task button,
.shortcut,
.all {
  font-weight: 600;
  color: #1b664d;
  font-size: 14px;
  min-height: 36px;
}
.shortcut {
  gap: 2px;
}
.tasks > small {
  margin-top: 16px;
}
.productRow {
  width: 100%;
  display: flex;
  gap: 11px;
  align-items: center;
  text-align: left;
  padding: 10px 0;
  border-bottom: 1px solid #edf1ed;
  font-size: 14px;
}
.productRow img {
  width: 40px;
  height: 40px;
  background: #f3f5f1;
  border-radius: 10px;
}
.productRow .grow small {
  display: block;
}
.productRow b {
  font-size: 14px;
  white-space: nowrap;
}
.urgent {
  color: #b2441c;
}
.all {
  margin-top: 10px;
}
.notice {
  color: #923918;
  padding: 12px;
}
@media (max-width: 1100px) {
  .overviewGrid:not(.lower) {
    grid-template-columns: minmax(0, 1fr);
  }
  .tasks {
    display: grid;
    grid-template-columns: repeat(3, 1fr);
    gap: 10px;
  }
  .tasks h3,
  .tasks > small {
    grid-column: 1/-1;
    margin: 0;
  }
  .task {
    flex-wrap: wrap;
    gap: 6px;
    padding: 4px 0;
  }
  .task > span {
    display: none;
  }
  .stat {
    padding: 16px;
  }
  .task button {
    font-size: 13px;
  }
}
@media (max-width: 720px) {
  .metrics {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 8px;
  }
  .lower,
  .tasks {
    display: block;
  }
  .overviewGrid {
    gap: 12px;
    margin-top: 12px;
  }
  .heading {
    margin-bottom: 10px;
  }
  .tasks {
    grid-row: 1;
  }
  .task {
    padding: 8px 0;
    flex-wrap: nowrap;
  }
  .task .grow {
    display: flex;
    gap: 7px;
    align-items: center;
  }
  .task strong {
    font-size: 16px;
  }
  .task > span {
    display: grid;
    width: 30px;
    height: 30px;
    border-radius: 9px;
  }
  .tasks > small {
    display: block;
    margin-top: 10px;
  }
  .lower .panel + .panel {
    margin-top: 12px;
  }
  .panel {
    padding: 15px;
  }
  .stat {
    padding: 12px;
  }
  .stat h2 {
    font-size: 21px;
    margin-top: 4px;
  }
  .total strong {
    font-size: 20px;
  }
  .period button {
    padding: 6px 8px;
  }
  .plot {
    height: 175px;
  }
  .stat .flex {
    gap: 3px;
  }
}
</style>
