import { ref, watch } from "vue";
import { ApiError, api } from "./api";
import { say, useStore, type Row } from "./store";

function orderId(data: unknown): data is { id: string } {
  return (
    !!data &&
    typeof data === "object" &&
    "id" in data &&
    typeof data.id === "string" &&
    /^[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}$/i.test(data.id)
  );
}

export function useCheckout(
  showOrders: (id?: string) => void,
  refreshCart: () => Promise<void>,
) {
  const s = useStore();
  const pending = ref(false),
    unresolved = ref(""),
    problem = ref("");
  // No address, product list or payment information is needed to recover the receipt.
  sessionStorage.removeItem("checkout");
  const storageKey = () => "kkshop:pending:" + s.user?.id;
  watch(
    () => s.user?.id,
    (uid) => {
      unresolved.value = uid ? sessionStorage.getItem(storageKey()) || "" : "";
      problem.value = "";
    },
    { immediate: true, flush: "sync" },
  );

  function clear() {
    sessionStorage.removeItem(storageKey());
    unresolved.value = "";
    problem.value = "";
  }
  async function accepted(id?: string) {
    clear();
    showOrders(id);
    say(id ? "已找回原订单，请查看当前状态" : "订单已提交");
    await s.refresh().catch(() => say("订单已提交，请刷新查看最新库存"));
  }
  async function submitOrder(body: Row) {
    if (pending.value || unresolved.value || !s.user) return;
    const key = crypto.randomUUID();
    sessionStorage.setItem(storageKey(), key);
    pending.value = true;
    try {
      const data = await api("orders", body, "POST", key);
      if (!orderId(data)) throw Error("未收到有效订单号");
      await accepted();
    } catch (e) {
      if (
        e instanceof ApiError &&
        [400, 403, 404, 409, 429].includes(e.status)
      ) {
        clear();
        pending.value = false;
        await refreshCart();
        throw e;
      }
      unresolved.value = key;
      window.scrollTo(0, 0);
    } finally {
      pending.value = false;
    }
  }
  async function resolve() {
    if (pending.value || !unresolved.value) return;
    pending.value = true;
    problem.value = "";
    try {
      const data = await api(
        "orders/resolve",
        undefined,
        "POST",
        unresolved.value,
      );
      if (data?.outcome === "FOUND" && orderId(data))
        return await accepted(data.id);
      if (data?.outcome !== "CLOSED" || data.id !== null)
        throw Error("暂时无法确认，请重新核对");
      clear();
      pending.value = false;
      await refreshCart();
      say("本次未成单，原请求已关闭。可重新确认后下单");
    } catch (e) {
      problem.value = (e as Error).message;
    } finally {
      pending.value = false;
    }
  }
  return { pending, unresolved, problem, submitOrder, resolve };
}
