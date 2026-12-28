<script setup lang="ts">
import { computed, ref } from "vue";
import { api, useStore, price, photo, say } from "./store";
const s = useStore(),
  sid = ref(0),
  unit = ref<number>(),
  quota = ref(1),
  minutes = ref(60),
  pending = ref(false),
  confirm = ref<number>();
const eligible = computed(() =>
  s.goods.filter(
    (g) => g.visible && g.stock > 0 && !s.sales.some((f) => f.sid === g.sid),
  ),
);
const selected = computed(() =>
  eligible.value.find((g) => g.sid === sid.value),
);
async function apply(stopId?: number) {
  if (pending.value) return;
  pending.value = true;
  try {
    if (stopId) await api("flash-sales/" + stopId + "/stop", {});
    else {
      if (!selected.value || !unit.value)
        return say("请先选择规格并填写活动价");
      await api("flash-sales", {
        sid: sid.value,
        cents: Math.round(unit.value * 100),
        quota: quota.value,
        minutes: minutes.value,
      });
      sid.value = 0;
      unit.value = undefined;
      quota.value = 1;
    }
    confirm.value = undefined;
    await s.refresh();
    say(stopId ? "活动已停止" : "限时购已发布");
  } finally {
    pending.value = false;
  }
}
</script>
<template>
  <div class="split spaced">
    <form class="panel stack" @submit.prevent="apply()">
      <h3>新建限时购</h3>
      <small>发布后立即开始。名额和普通订单共用库存，活动不预占商品。</small>
      <label
        >商品与规格<select v-model="sid" required>
          <option disabled :value="0">选择在售规格</option>
          <option v-for="g in eligible" :key="g.sid" :value="g.sid">
            {{ g.name }} · {{ g.spec }} / {{ price(g.cents) }} / 库存
            {{ g.stock }}
          </option>
        </select></label
      >
      <label
        >活动价（元）<input
          type="number"
          v-model="unit"
          min="0.01"
          :max="selected ? (selected.cents - 1) / 100 : undefined"
          step="0.01"
          required
      /></label>
      <label
        >限量（件）<input
          type="number"
          v-model="quota"
          min="1"
          :max="selected?.stock"
          required
      /></label>
      <label
        >持续时间（分钟）<input
          type="number"
          min="1"
          max="10080"
          required
          v-model="minutes"
      /></label>
      <button class="primary" :disabled="!selected || pending">
        发布限时购
      </button>
    </form>
    <section class="panel stack">
      <h3>进行中 · {{ s.sales.length }}</h3>
      <small v-if="!s.sales.length">当前没有进行中的限时购</small>
      <div v-for="f in s.sales" :key="f.id" class="line">
        <div class="flex">
          <img width="56" :src="photo(f.art)" alt="" />
          <div class="grow">
            <b>{{ f.name }} · {{ f.spec }}</b>
            <p>
              {{ price(f.cents) }}　剩余名额 {{ f.remaining }} / {{ f.quota }}
            </p>
          </div>
        </div>
        <small
          >{{ new Date(f.ends_ms).toLocaleString("zh-CN") }} 结束 · 库存
          {{ f.stock }}</small
        >
        <p
          v-if="
            !s.goods.find((g) => g.sid === f.sid)?.visible ||
            f.regular <= f.cents
          "
        >
          在售价或上架状态已改变，买家端暂时隐藏。
        </p>
        <div class="flex spaced" v-if="confirm === f.id">
          <button class="soft" :disabled="pending" @click="apply(f.id)">
            确认停止活动</button
          ><button @click="confirm = undefined">返回</button>
        </div>
        <button v-else class="soft spaced" @click="confirm = f.id">
          提前停止
        </button>
      </div>
    </section>
  </div>
</template>
<style scoped>
select {
  display: block;
  width: 100%;
  margin-top: 6px;
}
.line:last-child {
  border-bottom: none;
}
small {
  display: block;
  margin-top: 6px;
}
</style>
