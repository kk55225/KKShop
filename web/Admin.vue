<script setup lang="ts">
import {
  ref,
  computed,
  watch,
  nextTick,
  onUnmounted,
  defineAsyncComponent,
} from "vue";
import { ElSwitch } from "element-plus";
import "element-plus/es/components/switch/style/css";
import "element-plus/theme-chalk/base.css";
import * as charts from "echarts/core";
import { BarChart } from "echarts/charts";
import { GridComponent, TooltipComponent } from "echarts/components";
import { CanvasRenderer } from "echarts/renderers";
import {
  stamp,
  api,
  say,
  useStore,
  price,
  photo,
  type Row,
  type Item,
} from "./main";
import Orders from "./Orders.vue";
import Operations from "./Operations.vue";
import SaleEditor from "./SaleEditor.vue";
const Restock = defineAsyncComponent(() => import("./Restock.vue"));
const Lab = defineAsyncComponent(() => import("./Lab.vue"));
const RuntimePanel = defineAsyncComponent(() => import("./RuntimePanel.vue"));
charts.use([BarChart, GridComponent, TooltipComponent, CanvasRenderer]);
defineEmits(["logout"]);
const s = useStore(),
  panel = ref(
    s.lab && s.user?.kind === "ADMIN" && location.pathname === "/lab"
      ? "交易实验室"
      : "经营概览",
  ),
  orderFilter = ref(""),
  admin = computed(() => s.user?.kind === "ADMIN");
function navigate(value: string) {
  orderFilter.value = "";
  panel.value = value;
  if (value === "交易实验室") history.replaceState(null, "", "/lab");
  else if (location.pathname === "/lab")
    history.replaceState(null, "", "/seller");
  window.scrollTo(0, 0);
}
const chart = ref<HTMLDivElement>(),
  days = ref(7);
let graph: charts.ECharts | undefined;
const resize = () => graph?.resize();
window.addEventListener("resize", resize);
onUnmounted(() => {
  window.removeEventListener("resize", resize);
  graph?.dispose();
});
const sales = computed(() => s.manage.sales || []);
const paid = (x: Row) => ["PAID", "SHIPPED", "DONE"].includes(x.state);
const amount = (a: Row[]) =>
  a.filter(paid).reduce((n, x) => n + Number(x.total), 0);
const count = (a: Row[]) => a.reduce((n, x) => n + Number(x.orders_count), 0);
const date = (n: number) => {
  const d = new Date(s.manage.today + "T00:00:00Z");
  d.setUTCDate(d.getUTCDate() - n);
  return d.toISOString().slice(0, 10);
};
const today = computed(() => sales.value.filter((x: Row) => x.dt === date(0)));
const measures = computed(() => [
  ["今日成交", price(amount(today.value))],
  ["今日下单", count(today.value)],
  ["待发货", count(sales.value.filter((x: Row) => x.state === "PAID"))],
  ["低库存规格", s.goods.filter((x) => x.stock <= 5).length],
  ["累计成交", price(amount(sales.value))],
  [
    "累计退款率",
    (
      (100 * count(sales.value.filter((x: Row) => x.state === "REFUNDED"))) /
      Math.max(1, count(sales.value))
    ).toFixed(1) + "%",
  ],
]);
watch(
  [days, panel, sales],
  async () => {
    await nextTick();
    if (!s.manage.today) return;
    graph?.dispose();
    graph = undefined;
    if (!chart.value) return;
    const d = Array.from({ length: days.value }, (_, i) =>
      date(days.value - i - 1),
    );
    graph = charts.init(chart.value);
    graph.setOption({
      grid: { left: 50, right: 8, bottom: 35, top: 30 },
      tooltip: { trigger: "axis" },
      xAxis: { type: "category", data: d.map((x) => x.slice(5)) },
      yAxis: { type: "value" },
      series: [
        {
          name: "成交额（元）",
          type: "bar",
          barMaxWidth: 38,
          itemStyle: { color: "#307860", borderRadius: [6, 6, 0, 0] },
          data: d.map(
            (y) => amount(sales.value.filter((r: Row) => r.dt === y)) / 100,
          ),
        },
      ],
    });
  },
  { immediate: true },
);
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
const table = computed(() =>
  s.goods.filter(
    (p, i, a) =>
      a.findIndex((g) => g.id === p.id) === i &&
      p.name.includes(search.value) &&
      (filter.value === "全部" ||
        (filter.value === "低库存"
          ? a.some((x) => x.id === p.id && x.stock <= 5)
          : p.visible === (filter.value === "上架"))),
  ),
);
function start(p?: Item) {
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
  await s.refresh();
  say("已更新");
}
function save() {
  const e = edit.value!;
  return apply(
    "goods",
    {
      ...e,
      variants: e.variants.map((v: Row) => ({
        ...v,
        cents: Math.round(v.unit * 100),
      })),
    },
    "PUT",
  );
}
</script>
<template>
  <div class="admin">
    <aside>
      <div class="brand"><span>kk</span> KKSHOP</div>
      <small>卖家中心　/　{{ s.user?.nickname }}</small>
      <nav>
        <button
          v-for="v in [
            '经营概览',
            ...(admin && s.lab ? ['交易实验室'] : []),
            '商品管理',
            '订单售后',
            '库存流水',
            '备货建议',
            ...(admin
              ? ['限时购', '营销与分类', '用户权限', '交易核对', '运行监测']
              : []),
            '操作记录',
          ]"
          :class="{ active: panel === v, labNav: v === '交易实验室' }"
          @click="navigate(v)"
        >
          {{ v }}
        </button>
      </nav>
      <button @click="$emit('logout')">退出登录</button>
    </aside>
    <main>
      <Lab v-if="panel === '交易实验室' && admin && s.lab" />
      <Restock v-else-if="panel === '备货建议'" @edit="start" />
      <RuntimePanel v-else-if="panel === '运行监测' && admin" />
      <Operations v-else-if="panel === '交易核对' && admin" />
      <div v-else-if="panel !== '订单售后'" class="flex between">
        <h2>{{ panel }}</h2>
        <button class="soft" @click="s.refresh">刷新数据</button>
      </div>
      <template v-if="panel === '经营概览'">
        <div v-if="s.manage.today" class="metrics">
          <div class="panel" v-for="m in measures">
            <small>{{ m[0] }}</small>
            <div class="flex between wrapline">
              <h2>{{ m[1] }}</h2>
              <button
                class="soft"
                v-if="m[0] === '待发货'"
                @click="
                  orderFilter = 'PAID';
                  panel = '订单售后';
                "
              >
                去发货 →
              </button>
            </div>
          </div>
        </div>
        <div class="panel spaced">
          <div class="flex between">
            <h3>成交趋势</h3>
            <select v-model="days">
              <option :value="7">近 7 天</option>
              <option :value="30">近 30 天</option>
            </select>
          </div>
          <div style="height: 260px" ref="chart"></div>
          <small
            >按下单日汇总当前待发货、已发货及已完成订单，退款率为已退款笔数占全部订单的比例。</small
          >
        </div>
        <div class="split spaced">
          <div class="panel">
            <h3>销量排行</h3>
            <div class="flex line between" v-for="r in s.manage.rank">
              {{ r.name }}<b>{{ r.units }} 件</b>
            </div>
          </div>
          <div class="panel">
            <div class="flex between wrapline">
              <h3>库存预警</h3>
              <button class="soft" @click="navigate('备货建议')">
                查看备货建议 →
              </button>
            </div>
            <small v-if="!s.goods.some((g) => g.stock <= 5)"
              >暂无库存低于或等于 5 件的规格</small
            >
            <button
              class="flex line between wide"
              v-for="g in s.goods.filter((x) => x.stock <= 5)"
              @click="start(g)"
            >
              {{ g.name }} · {{ g.spec }} <b>{{ g.stock }} 件</b>
            </button>
          </div>
        </div>
      </template>
      <Orders
        v-if="panel === '订单售后'"
        :seller="true"
        :initial-state="orderFilter"
      />
      <template v-if="panel === '商品管理'"
        ><div class="flex wrapline spaced">
          <input v-model="search" placeholder="搜索商品" /><select
            v-model="filter"
          >
            <option v-for="v in ['全部', '上架', '下架', '低库存']">
              {{ v }}
            </option></select
          ><button class="primary" @click="start()">发布商品</button>
        </div>
        <div class="panel spaced">
          <div v-for="p in table" class="flex line wrapline">
            <img :src="photo(p.art)" width="60" />
            <div class="grow">
              {{ p.name }}
              <small>{{
                p.featured ? "· 首页 " + p.featured : ""
              }}</small><strong
                >{{ p.category }}　{{ price(p.cents) }} 起</strong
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
      <div class="panel spaced" v-if="panel === '用户权限'">
        <div v-for="m in s.manage.members" class="flex line wrapline">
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
      </div>
      <div
        class="panel spaced"
        v-if="panel === '库存流水' || panel === '操作记录'"
      >
        <p
          v-for="x in panel === '库存流水' ? s.manage.stock : s.manage.audit"
          class="line wrapline"
        >
          <small>{{ stamp(x.created) }}　#{{ x.actor }}</small
          >{{
            x.action_name ||
            x.name + " · " + x.spec + "　" + x.delta + "　" + x.cause
          }}
        </p>
        <small>按时间倒序显示近期记录</small>
      </div>
    </main>
    <div class="mask" v-if="edit" @click.self="edit = undefined">
      <form class="box stack" @submit.prevent="save">
        <div class="flex between">
          <h2>商品资料</h2>
          <button type="button" @click="edit = undefined">关闭</button>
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
          :class="{ stockTarget: panel === '备货建议' && v.sid === edit.sid }"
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
          增加规格</button
        ><button class="primary">保存商品</button>
      </form>
    </div>
  </div>
</template>
