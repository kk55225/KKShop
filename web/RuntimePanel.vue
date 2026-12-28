<script setup lang="ts">
import { ref, computed, onMounted, onUnmounted } from "vue";
import { Pause, Play, Activity, Cpu, Database } from "@lucide/vue";
import { api, stamp } from "./store";
type Traffic = {
  requests: number;
  throttled: number;
  failures: number;
  totalUs: number;
  maxUs: number;
};
type Sample = {
  sampledAt: string;
  uptimeSeconds: number;
  heapBytes: number;
  maxHeapBytes: number;
  dbActive: number;
  dbIdle: number;
  dbWaiting: number;
  dbCapacity: number;
  traffic: Traffic & {
    active: number;
    series: (Traffic & { second: number })[];
  };
};
const sample = ref<Sample>(),
  paused = ref(false),
  error = ref(""),
  loading = ref(false);
const peak = computed(() =>
  Math.max(1, ...(sample.value?.traffic.series.map((b) => b.requests) || [])),
);
const toMB = (n: number) => Math.round(n / 1048576);
const duration = computed(() => {
  const s = sample.value?.uptimeSeconds || 0;
  return (
    Math.floor(s / 3600) + " 小时 " + Math.floor((s % 3600) / 60) + " 分钟"
  );
});
async function refresh() {
  if (loading.value || paused.value || document.hidden) return;
  loading.value = true;
  try {
    sample.value = await api("operations/runtime");
    error.value = "";
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    loading.value = false;
  }
}
function toggle() {
  paused.value = !paused.value;
  if (!paused.value) refresh();
}
let timer = 0;
onMounted(() => {
  refresh();
  timer = window.setInterval(refresh, 3000);
  document.addEventListener("visibilitychange", refresh);
});
onUnmounted(() => {
  clearInterval(timer);
  document.removeEventListener("visibilitychange", refresh);
});
</script>
<template>
  <div class="runtime">
    <div class="flex between">
      <h2>运行监测</h2>
      <button class="soft" @click="toggle">
        <Play v-if="paused" :size="15" /><Pause v-else :size="15" />{{
          paused ? "恢复刷新" : "暂停刷新"
        }}
      </button>
    </div>
    <p role="alert" v-if="error">{{ error }}</p>
    <template v-if="sample">
      <div class="flex between wrapline spaced">
        <small>已运行 {{ duration }}　·　每 3 秒采样</small
        ><small
          >{{ paused ? "已暂停" : "最后采样" }}
          {{ stamp(sample.sampledAt).slice(11, 19) }}</small
        >
      </div>
      <div class="tiles spaced">
        <div class="panel">
          <small>近 60 秒请求</small>
          <h2>{{ sample.traffic.requests }}</h2>
        </div>
        <div class="panel">
          <small>平均耗时</small>
          <h2>
            {{
              sample.traffic.requests
                ? (
                    sample.traffic.totalUs /
                    sample.traffic.requests /
                    1000
                  ).toFixed(2) + " ms"
                : "—"
            }}
          </h2>
        </div>
        <div class="panel">
          <small>限流 · 429</small>
          <h2>{{ sample.traffic.throttled }}</h2>
        </div>
        <div class="panel">
          <small>服务错误 · 5xx</small>
          <h2>{{ sample.traffic.failures }}</h2>
        </div>
      </div>
      <section class="panel spaced">
        <div class="flex between wrapline">
          <h3 class="flex"><Activity :size="19" />商城 API 请求</h3>
          <small
            >处理中的请求 {{ sample.traffic.active }}　·　每秒峰值
            {{
              Math.max(...sample.traffic.series.map((v) => v.requests))
            }}</small
          >
        </div>
        <div class="bars" aria-label="最近 60 秒每秒请求量">
          <div
            v-for="v in sample.traffic.series"
            :key="v.second"
            :title="
              new Date(v.second * 1000).toLocaleTimeString() +
              ' · ' +
              v.requests +
              ' 次请求'
            "
          >
            <i
              :style="{ height: (100 * v.requests) / peak + '%' }"
              :class="{ failed: v.failures }"
            />
          </div>
        </div>
        <div class="flex between">
          <small>59 秒前</small><small>当前秒</small>
        </div>
      </section>
      <div class="half spaced">
        <section class="panel">
          <h3 class="flex"><Cpu :size="18" />JVM 堆内存</h3>
          <h2>
            {{ toMB(sample.heapBytes) }}
            <small>/ {{ toMB(sample.maxHeapBytes) }} MiB</small>
          </h2>
          <progress
            :max="sample.maxHeapBytes"
            :value="sample.heapBytes"
          /><small>当前已用 / 最大堆内存</small>
        </section>
        <section class="panel">
          <h3 class="flex"><Database :size="18" />业务数据库连接池</h3>
          <h2>
            {{ sample.dbActive }}
            <small>/ {{ sample.dbCapacity }} 条活跃</small>
          </h2>
          <progress :max="sample.dbCapacity" :value="sample.dbActive" /><small
            >空闲 {{ sample.dbIdle }}　·　等待 {{ sample.dbWaiting }}</small
          >
        </section>
      </div>
      <p>
        滚动窗口统计当前实例的业务
        API，排除监测接口和实验室流量。图中出现服务错误的秒以橙色标记。只记录聚合计数与耗时，不保存请求内容。
      </p>
    </template>
  </div>
</template>
<style scoped>
.runtime {
  font-variant-numeric: tabular-nums;
}
.tiles,
.half {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
}
.half {
  grid-template-columns: 1fr 1fr;
}
.tiles h2,
.half h2 {
  margin-top: 10px;
}
progress {
  accent-color: #246549;
  width: 100%;
  display: block;
  margin: 12px 0;
}
.bars {
  display: flex;
  gap: 4px;
  height: 190px;
  align-items: end;
  margin: 24px 0 8px;
  border-bottom: 1px solid var(--line);
  background: repeating-linear-gradient(
    0deg,
    #e9eeec 0,
    #e9eeec 1px,
    transparent 1px,
    transparent 25%
  );
}
.bars div {
  flex: 1;
  height: 100%;
  display: flex;
  align-items: end;
}
.bars i {
  display: block;
  background: #327c61;
  border-radius: 4px 4px 0 0;
  width: 100%;
}
.bars i.failed {
  background: #c75923;
}
.bars div:hover {
  background: #48866412;
}
p {
  margin-top: 15px;
  font-size: 13px;
  color: #586d62;
}
@media (max-width: 900px) {
  .tiles {
    grid-template-columns: 1fr 1fr;
  }
  .half {
    grid-template-columns: 1fr;
  }
  .bars {
    gap: 2px;
  }
}
</style>
