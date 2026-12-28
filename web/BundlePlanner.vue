<script setup lang="ts">
import { ref, computed } from "vue";
import { Layers, ChevronDown, ArrowRight } from "@lucide/vue";
import { price, photo, type Item } from "./store";
import { planBundle } from "./pricing";
const props = defineProps<{
  items: Item[];
  limit: number | null;
  selected: number[];
}>();
const emit = defineEmits<{ compare: [Item[], number] }>();
const cap = ref<number | string>(props.limit === null ? "" : props.limit / 100);
const required = ref(0);
const cents = computed(() => Math.round(Number(cap.value) * 100));
const valid = computed(
  () => cap.value !== "" && cents.value > 0 && cents.value <= 99999900,
);
const bundle = computed(() =>
  valid.value
    ? planBundle(props.items, cents.value, required.value)
    : undefined,
);
</script>
<template>
  <details class="planner">
    <summary>
      <Layers :size="18" /><strong>帮我配一套</strong
      ><span>按总预算搭配 2–3 件</span><ChevronDown :size="17" />
    </summary>
    <div class="plannerBody">
      <div class="planInputs">
        <label
          >整套预算（含运费）<input
            type="number"
            v-model="cap"
            placeholder="请输入金额，单位元"
            min=".01"
            max="999999"
            step=".01"
            inputmode="decimal"
        /></label>
        <label
          >必选商品<select v-model.number="required">
            <option :value="0">不指定</option>
            <option v-for="p in items" :key="p.sid" :value="p.sid">
              {{ p.name }} · {{ p.spec }}
            </option>
          </select></label
        >
      </div>
      <p>
        只从本次推荐中挑选，每款一件，优先多选，其次选总价更低的组合。不计优惠券和活动价。
      </p>
      <div v-if="bundle" class="planResult" aria-live="polite">
        <div class="planItems">
          <div v-for="p in bundle.items" :key="p.sid">
            <img :src="photo(p.art)" alt="" /><span
              >{{ p.name }} · {{ p.spec }}</span
            ><b>{{ price(p.cents) }}</b>
          </div>
        </div>
        <div class="planActions">
          <div>
            <strong>合计 {{ price(bundle.total) }}</strong
            ><small
              >运费 {{ price(bundle.freight) }} · 预算剩余
              {{ price(cents - bundle.total) }}</small
            >
          </div>
          <button class="primary" @click="emit('compare', bundle.items, cents)">
            {{ selected.length ? "替换当前对比" : "对比这套搭配" }}
            <ArrowRight :size="16" />
          </button>
        </div>
      </div>
      <p role="status" v-else-if="cap !== ''">
        {{
          valid
            ? "预算内无法搭配两件。可以调高总预算或更换必选商品。"
            : "请填写 0.01 到 999999 元之间的金额。"
        }}
      </p>
    </div>
  </details>
</template>
<style scoped>
.planner {
  border-radius: 15px;
  background: #f0f5ed;
  color: var(--green);
  margin-bottom: 16px;
  border: 1px solid #dae8da;
}
summary {
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  padding: 12px 16px;
  margin: 0;
  list-style: none;
}
summary::-webkit-details-marker {
  display: none;
}
summary span {
  color: #546c60;
  font-size: 13px;
}
summary svg:last-child {
  margin-left: auto;
}
details[open] summary svg:last-child {
  transform: rotate(180deg);
}
.plannerBody {
  padding: 0 16px 15px;
}
.planInputs {
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
}
label {
  flex: 1 1 220px;
  min-width: 0;
}
input,
select {
  display: block;
  margin-top: 4px;
  width: 100%;
}
p,
small {
  color: #50685a;
  font-size: 13px;
}
.planResult {
  display: flex;
  gap: 14px;
  flex-wrap: wrap;
  justify-content: space-between;
  margin-top: 13px;
  background: white;
  padding: 14px;
  border-radius: 13px;
}
.planItems {
  flex: 1 1 265px;
  min-width: 0;
}
.planItems div {
  display: flex;
  gap: 8px;
  align-items: center;
  font-size: 14px;
  overflow-wrap: anywhere;
  padding: 3px 0;
}
.planItems b {
  margin-left: auto;
}
img {
  width: 34px;
  background: #eef1ed;
  border-radius: 7px;
}
.planActions {
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
  align-items: center;
}
.planActions strong {
  display: block;
  font-size: 20px;
}
button {
  font-size: 14px;
  min-height: 42px;
  justify-content: center;
}
@media (min-width: 1080px) {
  .planItems {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(145px, 1fr));
    gap: 12px;
    align-items: center;
  }
  .planItems div {
    display: grid;
    grid-template-columns: 48px 1fr;
    gap: 1px 9px;
    padding-right: 9px;
    border-right: 1px solid var(--line);
  }
  .planItems img {
    grid-row: 1/3;
    width: 48px;
  }
  .planItems b {
    margin: 0;
  }
}
@media (max-width: 550px) {
  summary {
    padding: 12px 10px;
    gap: 5px;
    font-size: 14px;
  }
  summary span {
    font-size: 12px;
  }
  .plannerBody {
    padding: 0 10px 10px;
  }
  .planActions {
    width: 100%;
    justify-content: space-between;
  }
  .planActions button {
    flex: auto;
  }
  .planResult {
    padding: 10px;
  }
}
</style>
