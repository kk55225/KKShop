<script setup lang="ts">
import { onMounted, ref } from "vue";
import { Bell, X, ChevronRight } from "lucide-vue-next";
import { api, status, stamp } from "./main";
type Notice = {
  event_id: number;
  seen: boolean;
  oid: string;
  state: string;
  created: string;
};
const emit = defineEmits<{ locate: [id: string] }>();
const notices = ref<Notice[]>([]),
  panel = ref<HTMLDialogElement>();
async function refresh() {
  notices.value = await api("notices");
}
onMounted(() => refresh().catch(() => {}));
async function show() {
  await refresh();
  panel.value?.showModal();
}
async function visit(n: Notice) {
  if (!n.seen) await api("notices/" + n.event_id + "/seen", {}, "PUT");
  n.seen = true;
  panel.value?.close();
  emit("locate", n.oid);
}
</script>
<template>
  <button class="soft bell" @click="show" aria-label="订单通知">
    <Bell :size="16" />通知<i v-if="notices.some((n) => !n.seen)" />
  </button>
  <dialog ref="panel" class="box narrow" aria-label="订单通知">
    <button class="close" aria-label="关闭通知" @click="panel?.close()">
      <X />
    </button>
    <h2>订单通知</h2>
    <small>最近 20 条动态，点击可定位订单</small>
    <p class="empty" v-if="!notices.length">暂时没有新动态</p>
    <button
      v-for="n in notices"
      :key="n.event_id"
      class="flex line"
      @click="visit(n)"
    >
      <i :class="{ seen: n.seen }" /><span class="grow"
        ><b>{{ status[n.state] }}</b> · #{{ n.oid.slice(0, 8) }}<br /><small>{{
          stamp(n.created).slice(0, 16)
        }}</small></span
      ><ChevronRight :size="16" />
    </button>
  </dialog>
</template>
<style scoped>
.bell {
  position: relative;
}
.bell i {
  position: absolute;
  right: 5px;
  top: 4px;
}
i {
  background: #d66739;
  border-radius: 50%;
  width: 7px;
  height: 7px;
  flex-shrink: 0;
}
.seen {
  background: #e5ebe5;
}
.line {
  width: 100%;
  text-align: left;
}
</style>
