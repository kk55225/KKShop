<script setup lang="ts">
import { ref, computed } from "vue";
import {
  Sparkles,
  ArrowRight,
  Check,
  Scale,
  ShieldCheck,
  RefreshCw,
  ChevronRight,
} from "@lucide/vue";
import { api, photo, price, useStore, type Item } from "./store";
import BundlePlanner from "./BundlePlanner.vue";
const s = useStore();
const props = defineProps<{ selected: number[] }>();
const emit = defineEmits<{
  open: [Item];
  toggle: [Item];
  compare: [Item[], number];
  login: [];
  shop: [];
  budget: [number | null];
}>();
type Pick = { sid: number; cents: number; stock: number; reason: string };
type Response = {
  mode: string;
  topic: string;
  minCents: number | null;
  maxCents: number | null;
  fallback: boolean;
  picks: Pick[];
};
const examples = [
  "300 元以内的自习好物",
  "周末露营，预算 250 元",
  "100 元以内的生日礼物",
  "自习，不要阅读灯和方格本",
];
const query = ref(""),
  budget = ref<number | string>(""),
  busy = ref(false),
  error = ref(""),
  useModel = ref(false);
const response = ref<Response>(),
  last = ref("");
const names: Record<string, string> = {
  offline: "本地检索",
  qwen: "通义千问",
  ollama: "本机 Ollama",
};
const results = computed(
  () =>
    response.value?.picks.flatMap((p) => {
      const product = s.goods.find((g) => g.sid === p.sid);
      if (!product || !product.stock || product.cents !== p.cents) return [];
      return [
        {
          product,
          why: p.reason,
        },
      ];
    }) || [],
);
const dirty = computed(
  () =>
    response.value &&
    last.value !== JSON.stringify([query.value, budget.value, useModel.value]),
);
async function find(example?: string) {
  if (busy.value) return;
  if (example) {
    query.value = example;
    budget.value = "";
  }
  if (!query.value.trim()) {
    error.value = "写下想买的东西或使用场景";
    return;
  }
  busy.value = true;
  error.value = "";
  const key = JSON.stringify([query.value, budget.value, useModel.value]);
  try {
    const data: Response = await api("guide", {
      query: query.value.trim(),
      maxCents:
        budget.value === "" ? null : Math.round(Number(budget.value) * 100),
      useModel: useModel.value,
    });
    if (
      data.picks.some(
        (p) =>
          !s.goods.some(
            (g) =>
              g.sid === p.sid && g.stock === p.stock && g.cents === p.cents,
          ),
      )
    )
      await s.refresh();
    response.value = data;
    emit("budget", data.maxCents);
    last.value = key;
  } catch (e) {
    error.value = (e as Error).message;
    response.value = undefined;
    emit("budget", null);
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <section class="finder">
    <div class="brief">
      <div class="art" aria-hidden="true">
        <span class="orbit"></span>
        <img
          v-for="(id, i) in [8, 7, 11]"
          :key="id"
          :class="'art' + i"
          :src="photo(id)"
          alt=""
        />
        <Sparkles class="shimmer" :size="35" />
      </div>
      <div class="intro">
        <div class="eyebrow flex">
          <Sparkles :size="18" /> 智能导购
          <span>{{ useModel ? names[s.guide] : "离线可用" }}</span>
        </div>
        <h1>今天想挑点什么？</h1>
        <p>说说用途、预算或喜欢的颜色，我会从有货的规格里帮你选。</p>
        <form @submit.prevent="find()" class="ask">
          <input
            v-model="query"
            aria-label="选购需求"
            type="search"
            placeholder="比如，至少 100 元的自习用品"
            maxlength="140"
            :disabled="busy"
            required
          />
          <label
            >¥<input
              aria-label="单件最高价"
              v-model="budget"
              type="number"
              inputmode="decimal"
              placeholder="单件上限"
              min="0"
              max="999999"
              step=".01"
              :disabled="busy"
          /></label>
          <button class="primary" :disabled="busy">
            {{ busy ? "挑选中…" : "帮我挑" }}<ArrowRight :size="17" />
          </button>
        </form>
        <div class="prompts flex wrapline">
          <button
            type="button"
            v-for="q in examples"
            :disabled="busy"
            @click="find(q)"
          >
            {{ q }}
          </button>
        </div>
        <div v-if="s.guide !== 'offline'" class="consent">
          <label v-if="s.user"
            ><input v-model="useModel" :disabled="busy" type="checkbox" /> 用{{
              names[s.guide]
            }}理解需求</label
          >
          <button v-else @click="emit('login')">
            登录后可选用{{ names[s.guide] }}辅助
          </button>
          <small>{{
            s.guide === "qwen"
              ? "勾选后，每次提交会将本次需求文本发送至阿里云百炼，可能产生费用。请勿输入个人信息。"
              : "启用后本次需求将发送至服务器上的 Ollama。"
          }}</small>
        </div>
      </div>
    </div>
    <div v-if="error" class="empty" role="alert">
      {{ error }} <button @click="find()">重试</button>
    </div>
    <div v-else-if="busy" class="empty" role="status">
      正在核对可选规格与库存…
    </div>
    <template v-else-if="response">
      <div class="flex between wrapline meta">
        <h2 aria-live="polite">
          {{ response.topic }} <sup>{{ results.length }} 款</sup>
        </h2>
        <div class="flex wrapline">
          <span v-if="response.minCents !== null"
            >最低 {{ price(response.minCents) }}</span
          ><span v-if="response.maxCents !== null"
            >单件 ≤ {{ price(response.maxCents) }}</span
          ><small class="flex"
            ><ShieldCheck :size="16" />{{ names[response.mode] }}</small
          >
        </div>
      </div>
      <p v-if="response.fallback" role="status" class="alert">
        模型未返回可用结果，本次已改用本地检索。
      </p>
      <p v-if="dirty" class="alert">条件已改变，点击「帮我挑」更新下方结果。</p>
      <BundlePlanner
        v-if="!dirty && results.length >= 2"
        :items="results.map((r) => r.product)"
        :limit="response.maxCents"
        :selected="selected"
        @compare="(items, total) => emit('compare', items, total)"
      />
      <div class="choices" v-if="results.length">
        <article v-for="{ product: p, why } in results" :key="p.sid">
          <button
            class="snapshot"
            :aria-label="'查看' + p.name"
            @click="emit('open', p)"
          >
            <img
              :src="
                photo(
                  p.art,
                  s.goods
                    .filter((g) => g.id === p.id)
                    .findIndex((g) => g.sid === p.sid) % 2,
                )
              "
              :alt="p.name"
            />
          </button>
          <div class="info">
            <small class="reason">{{ why }}</small>
            <div class="flex between wrapline">
              <h3>{{ p.name }}</h3>
              <b>{{ price(p.cents) }}</b>
            </div>
            <small>{{ p.spec }}　·　库存 {{ p.stock }} 件</small>
            <p>{{ p.detail }}</p>
            <div class="flex actions">
              <button
                class="soft"
                :aria-pressed="selected.includes(p.sid)"
                :aria-label="'对比' + p.name"
                @click="emit('toggle', p)"
              >
                <Check v-if="selected.includes(p.sid)" :size="17" /><Scale
                  v-else
                  :size="17"
                />{{ selected.includes(p.sid) ? "已选" : "对比" }}
              </button>
              <button class="primary" @click="emit('open', p)">
                看详情<ChevronRight :size="16" />
              </button>
            </div>
          </div>
        </article>
      </div>
      <div v-else class="empty">
        <h3>暂时没找到符合条件的现货</h3>
        <p>试着换个品类，或放宽单件预算。</p>
        <button @click="emit('shop')">浏览全部商品</button>
      </div>
      <div class="endnote flex between wrapline">
        <small
          >以普通单件标价筛选，不含运费、优惠券和限时购。下单时会再次核价。</small
        ><button class="flex" @click="find()">
          <RefreshCw :size="15" /> 更新结果
        </button>
      </div>
    </template>
    <div v-else class="why">
      <div>
        <b>01　说出场景</b>
        <p>试试学习、通勤、露营、运动、送礼等需求。</p>
      </div>
      <div>
        <b>02　核对规格</b>
        <p>按单件标价筛选，只显示当前在售且有库存的规格。</p>
      </div>
      <div>
        <b>03　按总预算搭配</b>
        <p>点「帮我配一套」，试算含运费的组合，也可以指定必选商品。</p>
      </div>
    </div>
  </section>
</template>
<style scoped>
.brief {
  position: relative;
  isolation: isolate;
  overflow: hidden;
  background:
    radial-gradient(ellipse at 85% 75%, #345f47, transparent 52%), #143d35;
  color: #fff;
  border-radius: 26px;
  padding: 36px 42px 32px;
}
.intro {
  max-width: 69%;
  position: relative;
}
.eyebrow {
  font-weight: 650;
  color: #d6f7b9;
  font-size: 15px;
  gap: 7px;
}
.eyebrow span {
  border: 1px solid #ffffff49;
  border-radius: 14px;
  padding: 1px 8px;
  font-size: 12px;
  color: #fff;
}
h1 {
  font-size: clamp(30px, 3.6vw, 46px);
  margin: 10px 0 4px;
  letter-spacing: -1px;
  line-height: 1.35;
}
.intro p {
  font-size: 15px;
  color: #e1eee7;
}
.ask {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px;
  border-radius: 17px;
  background: white;
  color: var(--ink);
  margin: 21px 0 16px;
}
.ask input {
  border: none;
  font-size: 16px;
  padding: 10px 7px;
  min-width: 0;
}
.ask > input {
  flex: 1;
}
.ask label {
  display: flex;
  align-items: center;
  padding-left: 14px;
  border-left: 1px solid #dce4df;
}
label input {
  width: 112px;
}
.ask .primary {
  color: white;
  background: var(--green);
  border-radius: 12px;
  padding: 12px 18px;
  gap: 8px;
  justify-content: center;
}
.prompts {
  gap: 7px;
}
.prompts button {
  color: #fff;
  background: #ffffff13;
  border-radius: 20px;
  padding: 6px 11px;
  font-size: 13px;
}
.prompts button:hover,
.prompts button:focus-visible {
  background: #ffffff36;
}
.art {
  width: 32%;
  aspect-ratio: 1;
  position: absolute;
  right: 1%;
  top: 50%;
  transform: translateY(-50%);
  z-index: -1;
}
.orbit {
  position: absolute;
  inset: 10%;
  border: 1px solid #e4f8d736;
  border-radius: 50%;
  box-shadow:
    0 0 0 29px #dbfcca07,
    0 0 0 65px #dbfcca06;
}
.art img {
  position: absolute;
  filter: drop-shadow(0 12px 12px #001a1750);
  width: 55%;
}
.art .art0 {
  left: 0;
  bottom: 11%;
  transform: rotate(-12deg);
  width: 47%;
}
.art .art1 {
  left: 23%;
  top: 8%;
  width: 70%;
}
.art .art2 {
  right: 0;
  bottom: 8%;
  width: 45%;
}
.shimmer {
  position: absolute;
  top: 23%;
  left: 15%;
  color: #e1f6be;
}
.consent {
  margin-top: 14px;
}
.consent small {
  display: block;
  color: #d5e4dc;
  margin-top: 4px;
}
.why,
.choices {
  display: grid;
  gap: 16px;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  margin: 26px 0;
}
.why > div {
  padding: 24px;
  background: #eff3eb;
  border-radius: 16px;
}
.why p,
.info p {
  color: #586b61;
  font-size: 14px;
  margin-top: 8px;
}
.meta {
  margin: 27px 0 15px;
}
.meta span,
.reason {
  font-size: 13px;
  color: var(--green);
  background: #e9f3e7;
  padding: 4px 10px;
  border-radius: 16px;
}
.meta small {
  gap: 4px;
}
.choices {
  grid-template-columns: repeat(4, minmax(0, 1fr));
  margin: 0;
}
.choices article {
  border: 1px solid var(--line);
  background: white;
  border-radius: 20px;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}
.snapshot {
  width: 100%;
  aspect-ratio: 1.64;
  background: #edf2ec;
}
article:nth-child(2n) .snapshot {
  background: #f3efe7;
}
article:nth-child(3n) .snapshot {
  background: #edf1f7;
}
.snapshot img {
  width: 54%;
  transition: transform 0.18s;
}
.snapshot:hover img {
  transform: scale(1.05);
}
.info {
  display: flex;
  flex-direction: column;
  padding: 18px;
  flex: 1;
  gap: 6px;
}
.info b {
  font-size: 18px;
  color: var(--green);
}
.reason {
  align-self: flex-start;
  margin-bottom: 4px;
}
.info p {
  margin: 3px 0 14px;
  flex: 1;
}
.actions {
  gap: 8px;
}
.actions button {
  padding: 10px 12px;
  gap: 6px;
  justify-content: center;
  flex: 1;
  font-size: 14px;
}
.endnote {
  margin-top: 18px;
  color: var(--green);
  font-size: 14px;
}
.alert {
  background: #fff3d8;
  padding: 9px 14px;
  border-radius: 10px;
  margin-bottom: 10px;
}
@media (max-width: 1090px) {
  .choices {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .intro {
    max-width: 75%;
  }
  .brief {
    padding: 30px;
  }
  .art {
    width: 26%;
    top: 33%;
  }
}
@media (max-width: 800px) {
  .intro {
    max-width: 100%;
  }
  .art {
    display: none;
  }
  .why {
    grid-template-columns: 1fr;
    gap: 8px;
  }
  .why > div {
    padding: 16px;
  }
}
@media (max-width: 600px) {
  .brief {
    padding: 21px 16px;
    border-radius: 19px;
  }
  .intro p {
    font-size: 13px;
  }
  .ask {
    margin: 14px 0;
    flex-wrap: wrap;
  }
  .ask > input {
    flex-basis: 100%;
    border-bottom: 1px solid var(--line);
    border-radius: 0;
  }
  .ask label {
    border: 0;
    padding: 0 6px;
    flex: 1;
    min-width: 0;
  }
  .ask label input {
    width: 100%;
  }
  .ask .primary {
    padding: 10px 12px;
    font-size: 14px;
  }
  .prompts button {
    font-size: 12px;
    padding: 5px 8px;
  }
  .choices {
    grid-template-columns: 1fr;
    gap: 11px;
  }
  .choices article {
    display: grid;
    grid-template-columns: 31% 1fr;
  }
  .info {
    padding: 12px;
    gap: 3px;
  }
  .snapshot {
    aspect-ratio: auto;
  }
  .snapshot img {
    width: 100%;
  }
  .info h3,
  .info b {
    font-size: 16px;
  }
  .info p {
    font-size: 13px;
    margin: 2px 0 8px;
  }
  .actions button {
    padding: 9px 4px;
    font-size: 13px;
  }
  .meta h2 {
    font-size: 21px;
  }
  .meta {
    margin-top: 18px;
  }
  .meta span {
    font-size: 12px;
  }
  .endnote {
    gap: 8px;
  }
}
</style>
