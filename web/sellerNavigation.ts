import { computed, onUnmounted, ref } from "vue";
import {
  LayoutDashboard,
  ChartNoAxesCombined,
  Boxes,
  PackageCheck,
  ReceiptText,
  History,
  Timer,
  Tags,
  Users,
  ClipboardCheck,
  Activity,
  ScrollText,
} from "@lucide/vue";

const pages = [
  { id: "overview", label: "经营概览", icon: LayoutDashboard, group: "店铺" },
  { id: "orders", label: "订单售后", icon: ReceiptText, group: "店铺" },
  { id: "products", label: "商品管理", icon: Boxes, group: "店铺" },
  { id: "restock", label: "备货建议", icon: PackageCheck, group: "店铺" },
  { id: "stock", label: "库存流水", icon: History, group: "店铺" },
  { id: "sales", label: "限时购", icon: Timer, group: "运营", admin: true },
  {
    id: "marketing",
    label: "营销与分类",
    icon: Tags,
    group: "运营",
    admin: true,
  },
  { id: "members", label: "用户权限", icon: Users, group: "运营", admin: true },
  {
    id: "report",
    label: "交易核对",
    icon: ClipboardCheck,
    group: "工具",
    admin: true,
  },
  {
    id: "runtime",
    label: "运行监测",
    icon: Activity,
    group: "工具",
    admin: true,
  },
  { id: "audit", label: "操作记录", icon: ScrollText, group: "工具" },
  {
    id: "lab",
    label: "交易实验室",
    icon: ChartNoAxesCombined,
    group: "工具",
    admin: true,
  },
];

export function useSellerNavigation(admin: boolean, lab: boolean) {
  const allowed = pages.filter(
    (p) => (!p.admin || admin) && (p.id !== "lab" || lab),
  );
  const groups = [...new Set(allowed.map((p) => p.group))].map((group) => ({
    group,
    items: allowed.filter((p) => p.group === group),
  }));
  const current = ref("overview"),
    orderFilter = ref(""),
    expanded = ref(false);
  const panel = computed(
    () => allowed.find((p) => p.id === current.value)!.label,
  );
  function setPage(id: string, state: string, replace: boolean) {
    current.value = allowed.find((p) => p.id === id)?.id || "overview";
    orderFilter.value =
      current.value === "restock" && state === "low"
        ? "low"
        : current.value === "orders" &&
            [
              "PAID",
              "REQUESTED",
              "SHIPPED",
              "DONE",
              "REFUNDED",
              "PENDING",
              "EXPIRED",
              "CANCELLED",
            ].includes(state)
          ? state
          : "";
    expanded.value = false;
    const path =
      current.value === "lab"
        ? "/lab"
        : current.value === "overview"
          ? "/seller"
          : "/seller?panel=" +
            current.value +
            (orderFilter.value ? "&state=" + orderFilter.value : "");
    if (path !== location.pathname + location.search) {
      if (replace) history.replaceState(null, "", path);
      else history.pushState(null, "", path);
    }
  }
  function readPage() {
    const params = new URLSearchParams(location.search);
    setPage(
      location.pathname === "/lab" ? "lab" : params.get("panel") || "overview",
      params.get("state") || "",
      true,
    );
  }
  function navigate(id: string, state = "") {
    setPage(id, state, false);
    window.scrollTo(0, 0);
  }
  function orderState(state: string) {
    setPage("orders", state, true);
  }
  readPage();
  window.addEventListener("popstate", readPage);
  onUnmounted(() => window.removeEventListener("popstate", readPage));
  return {
    panel,
    groups,
    current,
    expanded,
    navigate,
    orderFilter,
    orderState,
  };
}
