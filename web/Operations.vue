<script setup lang="ts">
import { computed, ref, onMounted } from "vue";
import {
  Activity,
  CheckCircle2,
  CircleAlert,
  Database,
  Inbox,
  RefreshCw,
  Send,
  ArrowUpRight,
  ScanLine,
  X,
} from "lucide-vue-next";
import { api, say, status } from "./main";

type Delay = { id: number; oid: string; state: string; sent: string };
type Report = {
  checkedAt: string;
  orders: number;
  skus: number;
  campaigns: number;
  checks: { code: string; label: string; errors: number; examples: string[] }[];
  delivery: {
    pending: number;
    received: number;
    inFlight: number;
    overdue: number;
    missing: Delay[];
  };
  cache: {
    redis: boolean;
    memoryHits: number;
    redisHits: number;
    databaseReads: number;
    errors: number;
  };
  transport: string;
};
const help: Record<string, string> = {
  stock: "规格库存与期初库存、后续出入库流水一致",
  sold: "各规格销量与已付款且未完成退款的商品件数一致",
  money: "明细合计、运费、优惠与实付金额一致",
  sale: "已用名额、有效订单与买家占用记录一致",
  voucher: "折扣、门槛、用券账号和关联订单一致",
  history: "订单状态与最新一条进度记录一致",
};
const report = ref<Report>(),
  busy = ref(false),
  error = ref(""),
  chosen = ref<Delay>(),
  dialog = ref<HTMLDialogElement>();
const mismatches = computed(
  () => report.value?.checks.filter((c) => c.errors).length || 0,
);
const format = (time: string) =>
  new Date(time).toLocaleString("zh-CN", { hour12: false });
async function run() {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  try {
    report.value = await api("operations/report");
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
function confirm(n: Delay) {
  chosen.value = n;
  dialog.value?.showModal();
}
async function retry() {
  if (!chosen.value || busy.value) return;
  const id = chosen.value.id;
  busy.value = true;
  dialog.value?.close();
  try {
    await api("operations/notices/" + id + "/retry", {});
    say("补发请求已记录，稍后刷新查看结果");
  } catch (e) {
    say((e as Error).message);
  } finally {
    busy.value = false;
    await run();
  }
}
onMounted(run);
</script>

<template>
  <div class="ops">
    <div class="flex between wrapline">
      <h2>交易核对</h2>
      <button class="primary" @click="run" :disabled="busy">
        <RefreshCw :size="16" :class="{ rotating: busy }" />{{
          busy ? "核对中…" : "重新核对"
        }}
      </button>
    </div>
    <p role="alert" class="warning spaced" v-if="error">
      {{ error }} {{ report ? "下方保留上次核对结果。" : "" }}
    </p>
    <template v-if="report">
      <section class="summary spaced" :class="{ warn: mismatches }">
        <div class="flex summary-title">
          <div class="symbol"><ScanLine :size="28" /></div>
          <div>
            <h3>
              {{
                mismatches
                  ? mismatches + " 项存在差异"
                  : "全部 " + report.checks.length + " 项账目一致"
              }}
            </h3>
            <div class="time">{{ format(report.checkedAt) }} · 只读快照</div>
          </div>
        </div>
        <div class="figures">
          <div>
            <b>{{ report.orders }}</b
            >订单
          </div>
          <div>
            <b>{{ report.skus }}</b
            >规格
          </div>
          <div>
            <b>{{ report.campaigns }}</b
            >限时购活动
          </div>
        </div>
      </section>
      <div class="columns spaced">
        <section class="panel">
          <h3 class="flex"><Database :size="18" />交易与库存</h3>
          <div v-for="item of report.checks" :key="item.code" class="row">
            <div class="flex between">
              <b>{{ item.label }}</b>
              <span v-if="!item.errors" class="ok flex"
                ><CheckCircle2 :size="14" />一致</span
              >
              <span v-else class="warning flex"
                ><CircleAlert :size="15" />{{ item.errors }} 条差异</span
              >
            </div>
            <small>{{ help[item.code] }}</small>
            <p v-if="item.errors" class="warning">
              样例编号　{{ item.examples.join("、") }}
            </p>
          </div>
          <small
            >按核对项列出最多 5 个异常编号，系统不会自动改写订单或库存。</small
          >
        </section>
        <div class="right">
          <section class="panel">
            <div class="flex between">
              <h3 class="flex"><Inbox :size="19" />通知投递</h3>
              <small>{{
                report.transport === "LOCAL" ? "本机投递" : "RabbitMQ"
              }}</small>
            </div>
            <div class="figures notices">
              <div>
                <b>{{ report.delivery.received }}</b
                >已送达
              </div>
              <div>
                <b>{{ report.delivery.pending }}</b
                >待发布
              </div>
              <div>
                <b>{{ report.delivery.inFlight }}</b
                >传输中
              </div>
              <div :class="{ warning: report.delivery.overdue }">
                <b>{{ report.delivery.overdue }}</b
                >超时
              </div>
            </div>
            <div class="fine flex" v-if="!report.delivery.overdue">
              <CheckCircle2 :size="17" />暂无超时未送达的通知
            </div>
            <template v-else>
              <small
                >已发布超过 60 秒且未写入收件箱。优先展示最早 20 条。</small
              >
              <div
                v-for="n of report.delivery.missing"
                :key="n.id"
                class="row flex between wrapline"
              >
                <div>
                  <b>#{{ n.oid.slice(0, 8) }} · {{ status[n.state] }}</b
                  ><br /><small>{{ format(n.sent) }}</small>
                </div>
                <button class="soft" :disabled="busy" @click="confirm(n)">
                  <Send :size="14" />补发
                </button>
              </div>
            </template>
          </section>
          <section class="panel">
            <h3 class="flex"><Activity :size="19" />分类缓存</h3>
            <div class="flex between row">
              <span>本机命中</span><b>{{ report.cache.memoryHits }}</b>
            </div>
            <div class="flex between row">
              <span>Redis 命中</span
              ><b>{{
                report.cache.redis ? report.cache.redisHits : "未启用"
              }}</b>
            </div>
            <div class="flex between row">
              <span>数据库读取</span><b>{{ report.cache.databaseReads }}</b>
            </div>
            <div class="flex between row">
              <span>缓存异常</span><b>{{ report.cache.errors }}</b>
            </div>
            <small
              >计数从当前应用启动时开始，分类缓存不参与库存和金额判断。</small
            >
          </section>
          <a
            class="flex api-link"
            href="/api-docs.html"
            target="_blank"
            rel="noopener"
            >查看接口文档 <ArrowUpRight :size="16"
          /></a>
        </div></div
    ></template>
    <dialog class="box narrow" ref="dialog" aria-label="确认补发">
      <button @click="dialog?.close()" class="close" aria-label="关闭">
        <X />
      </button>
      <form v-if="chosen" class="stack" @submit.prevent="retry">
        <h3>补发通知 #{{ chosen.id }}</h3>
        <p>
          重新投递订单 {{ chosen.oid }} 的「{{
            status[chosen.state]
          }}」通知。会保留操作记录，不改变订单、库存和支付状态。
        </p>
        <button class="primary" :disabled="busy">确认补发</button>
      </form>
    </dialog>
  </div>
</template>
<style scoped>
.ops {
  max-width: 1260px;
  margin: 0 auto;
}
.summary {
  display: flex;
  gap: 20px;
  align-items: center;
  justify-content: space-between;
  color: white;
  background: linear-gradient(115deg, #153f34, #20694f);
  border-radius: 20px;
  padding: 28px 32px;
}
.summary.warn {
  background: #814321;
}
.summary h3 {
  font-size: 22px;
}
.symbol {
  border: 1px solid #ffffff45;
  border-radius: 16px;
  padding: 12px;
  background: #ffffff13;
}
.time {
  font-size: 13px;
  opacity: 0.82;
  margin-top: 2px;
}
.figures {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 13px;
  text-align: center;
}
.figures div {
  padding: 0 clamp(12px, 2.4vw, 42px);
}
.figures div + div {
  border-left: 1px solid #ffffff42;
}
.figures b {
  display: block;
  font-size: 24px;
  font-variant-numeric: tabular-nums;
}
.columns {
  display: grid;
  grid-template-columns: 1.05fr 1fr;
  gap: 16px;
  align-items: start;
}
.columns > * {
  min-width: 0;
}
.right {
  display: grid;
  gap: 16px;
}
.row {
  padding: 13px 0;
  border-top: 1px solid var(--line);
}
h3 + .row {
  margin-top: 16px;
}
.row small {
  display: block;
  margin-top: 5px;
}
.ok,
.warning,
.fine {
  gap: 6px;
  font-size: 13px;
}
.ok,
.fine {
  color: var(--green);
}
.fine {
  padding: 11px 14px;
  background: #edf5ef;
  border-radius: 11px;
}
.warning {
  color: #a94821;
}
.notices {
  margin: 20px 0;
}
.notices div {
  flex: 1;
  padding: 0 3px;
}
.notices div + div {
  border-color: var(--line);
}
.api-link {
  color: var(--green);
  text-decoration: none;
  font-size: 14px;
  justify-content: flex-end;
}
.rotating {
  animation: rotate 1s linear infinite;
}
@keyframes rotate {
  to {
    transform: rotate(360deg);
  }
}
@media (max-width: 1120px) {
  .summary {
    padding: 22px;
    flex-wrap: wrap;
  }
  .summary h3 {
    font-size: 19px;
  }
  .summary .figures {
    flex: 1;
  }
  .figures div {
    padding: 0 8px;
  }
}
@media (max-width: 850px) {
  .columns {
    grid-template-columns: 1fr;
  }
  .summary .figures {
    min-width: 100%;
  }
  .figures b {
    font-size: 21px;
  }
  .notices div {
    padding: 0 2px;
  }
}
</style>
