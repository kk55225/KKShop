<script setup lang="ts">
import { computed } from "vue";
import { delivery } from "./pricing";
import { ArrowLeft, X } from "@lucide/vue";
import { price, photo, useStore, type Item } from "./store";
const props = defineProps<{
  products: Item[];
  budget: number | null;
  cap: number | null;
}>();
const emit = defineEmits<{
  open: [Item];
  remove: [Item];
  back: [];
  change: [number, number];
}>();
const s = useStore();
const variants = (p: Item) => s.goods.filter((g) => g.id === p.id);
const subtotal = computed(() =>
  props.products.reduce((sum, p) => sum + p.cents, 0),
);
const full = computed(() => subtotal.value + delivery(subtotal.value));
const cheapest = computed(() =>
  Math.min(...props.products.map((p) => p.cents)),
);
</script>
<template>
  <section class="comparison">
    <div class="flex between wrapline">
      <div>
        <h2>
          商品对比 <sup>{{ products.length }} / 3</sup>
        </h2>
        <small>按所选规格的普通单价比较，运费和优惠在结算时计算。</small>
      </div>
      <button class="soft" @click="emit('back')">
        <ArrowLeft :size="18" />继续挑选
      </button>
    </div>
    <div
      v-if="cap !== null"
      class="bundleTotal flex between wrapline"
      role="status"
    >
      <div>
        <b>每款一件 · 合计 {{ price(full) }}</b
        ><small>含运费 {{ price(delivery(subtotal)) }}，未扣优惠</small>
      </div>
      <b v-if="products.some((p) => !p.stock)" class="warn">部分规格已售罄</b>
      <b v-else-if="full > cap" class="warn"
        >整套超出 {{ price(full - cap) }}</b
      >
      <b v-else>整套预算剩余 {{ price(cap - full) }}</b>
    </div>
    <div class="compareTable" :style="{ '--items': products.length }">
      <div class="label">商品</div>
      <div v-for="p in products" class="product">
        <button
          class="remove"
          :aria-label="'移除对比' + p.name"
          @click="emit('remove', p)"
        >
          <X :size="16" />
        </button>
        <button @click="emit('open', p)">
          <img
            :src="
              photo(p.art, variants(p).findIndex((v) => v.sid === p.sid) % 2)
            "
            alt=""
          /><b>{{ p.name }}</b>
        </button>
      </div>
      <div class="label">规格</div>
      <div v-for="p in products">
        <select
          :aria-label="p.name + '的规格'"
          :value="p.sid"
          @change="
            emit(
              'change',
              p.sid,
              Number(($event.target as HTMLSelectElement).value),
            )
          "
        >
          <option v-for="g in variants(p)" :value="g.sid">{{ g.spec }}</option>
        </select>
      </div>
      <div class="label">单价</div>
      <div v-for="p in products">
        <strong>{{ price(p.cents) }}</strong>
        <small
          v-if="budget !== null && p.cents > budget"
          class="warn"
          role="status"
          >超预算 {{ price(p.cents - budget) }}</small
        ><small v-else-if="products.length > 1">{{
          p.cents === cheapest ? "最低价" : "贵 " + price(p.cents - cheapest)
        }}</small>
      </div>
      <div class="label">现货</div>
      <div v-for="p in products">
        {{ p.stock ? p.stock + " 件" : "已售罄" }}
      </div>
      <div class="label">特点</div>
      <div v-for="p in products">{{ p.detail }}</div>
      <div class="label">选购</div>
      <div v-for="p in products">
        <button
          class="primary"
          :aria-label="'查看' + p.name"
          @click="emit('open', p)"
        >
          看详情
        </button>
      </div>
    </div>
  </section>
</template>
<style scoped>
.bundleTotal {
  margin-top: 16px;
  padding: 15px;
  border-radius: 14px;
  background: #e8f3ea;
  color: #155443;
}
.bundleTotal small {
  display: block;
}
.bundleTotal + .compareTable {
  margin-top: 12px;
}
.comparison {
  max-width: 1020px;
  margin: 34px auto;
}
.compareTable {
  display: grid;
  grid-template-columns: 90px repeat(var(--items), minmax(0, 1fr));
  background: var(--line);
  border: 1px solid var(--line);
  gap: 1px;
  border-radius: 18px;
  overflow: hidden;
  margin-top: 25px;
}
.compareTable > div {
  background: white;
  padding: 16px;
  text-align: center;
  overflow-wrap: anywhere;
}
.compareTable .label {
  display: grid;
  place-items: center;
  background: #edf3ec;
  color: var(--green);
}
.product {
  position: relative;
}
.product img {
  width: min(100%, 160px);
  display: block;
  margin: auto;
}
.remove {
  position: absolute;
  top: 6px;
  right: 6px;
  padding: 6px;
  background: #f5f6f2;
  border-radius: 50%;
}
.primary {
  margin: auto;
}
select {
  max-width: 100%;
}
@media (max-width: 670px) {
  .comparison {
    margin: 10px auto;
  }
  .compareTable {
    grid-template-columns: 37px repeat(var(--items), minmax(0, 1fr));
    font-size: 13px;
  }
  .compareTable > div {
    padding: 10px 4px;
  }
  .compareTable .product {
    padding-top: 33px;
  }
  .compareTable button.primary,
  select {
    font-size: 13px;
    padding: 8px 3px;
    justify-content: center;
    width: 100%;
  }
  .compareTable .label {
    font-size: 12px;
  }
  .compareTable strong {
    font-size: 15px;
  }
  .comparison h2 {
    font-size: 22px;
  }
}
</style>
