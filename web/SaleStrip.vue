<script setup lang="ts">
import { delivery } from "./pricing";
import { computed, onUnmounted, ref } from "vue";
import { ArrowUpRight, ChevronLeft, ChevronRight, Timer, X } from "@lucide/vue";
import { useStore, price, photo, type Row } from "./store";

const props = defineProps<{
  pending: boolean;
  submit: (body: Row) => Promise<void>;
}>();
const emit = defineEmits<{ login: [number] }>();
const s = useStore(),
  index = ref(0),
  now = ref(Date.now()),
  address = ref(""),
  box = ref<HTMLDialogElement>();
const timer = window.setInterval(() => (now.value = Date.now()), 1000);
onUnmounted(() => window.clearInterval(timer));
const sale = computed(() => s.sales[index.value % s.sales.length]);
const left = computed(() =>
  Math.max(
    0,
    Math.ceil((sale.value.ends_ms - now.value - s.clockOffset) / 1000),
  ),
);
const digits = computed(() =>
  [
    Math.floor(left.value / 3600),
    Math.floor(left.value / 60) % 60,
    left.value % 60,
  ]
    .map((n) => String(n).padStart(2, "0"))
    .join(":"),
);
const available = computed(() =>
  Math.min(sale.value.remaining, sale.value.stock),
);
const freight = computed(() => delivery(sale.value.cents));
function open() {
  if (!s.user) return emit("login", sale.value.id);
  address.value = s.user.address || "";
  box.value?.showModal();
}
function resume(id: number) {
  const i = s.sales.findIndex((v) => v.id === id);
  if (i < 0) return false;
  index.value = i;
  if (!available.value || !left.value) return false;
  open();
  return true;
}
defineExpose({ resume });
async function buy() {
  if (!address.value.trim()) return;
  const { sid, cents, id } = sale.value;
  try {
    await props.submit({
      saleId: id,
      address: address.value.trim(),
      coupon: null,
      items: [{ sid, cents, qty: 1 }],
    });
  } finally {
    box.value?.close();
  }
}
</script>
<template>
  <section v-if="sale" class="flash" aria-label="限时购">
    <div class="timing flex">
      <strong class="flex"><Timer :size="20" />限时购</strong
      ><time aria-label="距离活动结束">{{ digits }}</time>
    </div>
    <div class="product flex">
      <img :src="photo(sale.art)" width="70" alt="" />
      <div class="grow">
        <b>{{ sale.name }}</b>
        <div class="variant">{{ sale.spec }}　·　每人限一件</div>
      </div>
    </div>
    <div class="deal-price">
      <strong>{{ price(sale.cents) }}</strong>
      <del>{{ price(sale.regular) }}</del>
    </div>
    <div class="supply">
      <span>剩余 {{ available }} / {{ sale.quota }} 件</span
      ><progress :value="available" :max="sale.quota" />
    </div>
    <div class="actions flex">
      <button
        class="primary"
        :disabled="!available || !left || pending"
        @click="open"
      >
        {{ !left ? "已结束" : available ? "立即抢购" : "已售罄"
        }}<ArrowUpRight :size="16" />
      </button>
      <div v-if="s.sales.length > 1" class="switch flex">
        <button
          aria-label="上一个活动"
          @click="index = (index + s.sales.length - 1) % s.sales.length"
        >
          <ChevronLeft :size="17" />
        </button>
        <button
          aria-label="下一个活动"
          @click="index = (index + 1) % s.sales.length"
        >
          <ChevronRight :size="17" />
        </button>
      </div>
    </div>
  </section>
  <dialog
    v-if="sale"
    ref="box"
    class="box narrow"
    aria-label="限时购结算"
    @cancel="pending && $event.preventDefault()"
  >
    <button
      class="close"
      aria-label="关闭"
      :disabled="pending"
      @click="box?.close()"
    >
      <X />
    </button>
    <form class="stack" @submit.prevent="buy">
      <h2>限时购结算</h2>
      <div class="line flex">
        <img :src="photo(sale.art)" width="64" alt="" /><span class="grow"
          >{{ sale.name }} · {{ sale.spec }} × 1</span
        ><b>{{ price(sale.cents) }}</b>
      </div>
      <label
        >收货信息<textarea
          autofocus
          v-model="address"
          placeholder="请填写虚构的收件人和地址"
          required
          maxlength="255"
        />
      </label>
      <small
        >每人限一件，单独结算，不叠加优惠券。提交后保留购物袋中的同款商品。</small
      >
      <div class="flex between">
        <span>运费 {{ price(freight) }}</span
        ><b>合计 {{ price(sale.cents + freight) }}</b>
      </div>
      <button
        class="primary"
        :disabled="pending || !available || !left || !address.trim()"
      >
        {{
          pending
            ? "提交中…"
            : !left
              ? "已结束"
              : available
                ? "确认抢购"
                : "已售罄"
        }}
      </button>
    </form>
  </dialog>
</template>
<style scoped>
.deal-price {
  display: flex;
  align-items: baseline;
  gap: 4px;
}
.flash {
  display: grid;
  grid-template-columns: auto 1fr auto auto auto;
  gap: clamp(16px, 3.6vw, 60px);
  align-items: center;
  margin-top: 15px;
  padding: 12px 2.3%;
  border-radius: 18px;
  background: linear-gradient(110deg, #fae6d0, #fff5eb 50%, #faeee1);
  color: #4b2d20;
}
.timing {
  gap: 16px;
}
.timing strong {
  gap: 6px;
  color: #a43c19;
  font-size: 18px;
}
time {
  font:
    600 15px/1.4 ui-monospace,
    monospace;
  background: #522f22;
  color: white;
  border-radius: 7px;
  padding: 4px 9px;
  letter-spacing: 1px;
}
.product {
  min-width: 0;
}
.product b {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.variant,
del,
.supply {
  font-size: 13px;
  color: #805541;
}
.deal-price strong {
  font-size: 23px;
  margin-right: 5px;
  color: #b4441d;
}
.supply {
  display: grid;
  gap: 6px;
}
progress {
  width: 104px;
  height: 6px;
  appearance: none;
  border: 0;
  background: #eed9c7;
  border-radius: 10px;
  overflow: hidden;
}
progress::-webkit-progress-bar {
  background: #eed9c7;
}
progress::-webkit-progress-value {
  background: #ca6135;
  border-radius: 10px;
}
progress::-moz-progress-bar {
  background: #ca6135;
}
.flash .primary {
  border-radius: 28px;
  background: #ac411e;
  padding: 11px 21px;
  gap: 7px;
}
.flash .primary:hover {
  background: #813019;
}
.switch {
  gap: 2px;
}
.switch button {
  background: #fff9;
  padding: 4px;
  border-radius: 50%;
}
@media (max-width: 1070px) {
  .flash {
    gap: 20px;
  }
  .timing {
    flex-direction: column;
    gap: 5px;
  }
  .supply {
    display: none;
  }
  .flash {
    grid-template-columns: auto 1fr auto auto;
  }
}
@media (max-width: 800px) {
  .flash {
    grid-template-columns: 1fr auto;
    gap: 3px 10px;
    padding: 10px 14px;
  }
  .timing {
    grid-column: 1/-1;
    flex-direction: row;
    justify-content: space-between;
  }
  .product {
    grid-column: 1/-1;
  }
  .product img {
    width: 47px;
  }
  .flash .primary {
    font-size: 14px;
    padding: 9px 14px;
  }
  .deal-price strong {
    font-size: 19px;
  }
  .timing strong {
    font-size: 16px;
  }
  time {
    font-size: 13px;
  }
  .actions {
    gap: 5px;
  }
  .switch {
    flex-direction: column;
  }
  .deal-price {
    white-space: nowrap;
  }
  .supply {
    display: block;
    grid-area: 2/2;
    justify-self: end;
  }
  .supply progress {
    display: none;
  }
  .product {
    grid-column: 1;
  }
  .variant {
    font-size: 12px;
  }
}
@media (max-width: 380px) {
  del,
  .supply {
    display: none;
  }
  .product {
    grid-column: 1/-1;
  }
}
</style>
