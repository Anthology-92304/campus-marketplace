import { ref, watch, onUnmounted, type Ref } from "vue";
import { onHide, onShow } from "@dcloudio/uni-app";
type Row = Record<string, any>;

// JDBC dates have no suffix and represent Shanghai wall time.
export function epoch(value: string) {
  if (!value) return NaN;
  const iso = value.replace(" ", "T").replace(/(\.\d{3})\d+/, "$1");
  return Date.parse(/Z$|[+-]\d\d:\d\d$/.test(iso) ? iso : iso + "+08:00");
}
export function remaining(row: Row, now: number) {
  const pay = row.status === "待付款";
  const paused = !pay && row.inspectionPausedAt;
  const end = epoch(pay ? row.expireTime : row.inspectionDeadline);
  const seconds = Math.ceil((end - (paused ? epoch(paused) : now)) / 1000);
  return Number.isFinite(seconds) ? Math.max(0, seconds) : null;
}
export function duration(seconds: number | null) {
  if (seconds === null) return "时间待核实";
  if (!seconds) return "期限已到，等待服务端核实";
  const days = Math.floor(seconds / 86400),
    pad = (n: number) => String(Math.floor(n)).padStart(2, "0");
  return (
    (days ? days + "天" : "") +
    pad((seconds % 86400) / 3600) +
    "小时" +
    pad((seconds % 3600) / 60) +
    "分" +
    pad(seconds % 60) +
    "秒"
  );
}
export function useTradeClock(
  mode: Ref<string>,
  rows: () => Row[],
  refresh: () => boolean,
) {
  const now = ref(Date.now());
  let timer: ReturnType<typeof setInterval> | undefined,
    offset = 0,
    visible = true;
  const notified = new Set<string>();
  function calibrate(value: string) {
    if (Number.isFinite(epoch(value))) offset = epoch(value) - Date.now();
    now.value = Date.now() + offset;
  }
  function tick() {
    now.value = Date.now() + offset;
    for (const r of rows()) {
      if (
        !r ||
        r.inspectionPausedAt ||
        r.releaseResult ||
        !["待付款", "待确认收货"].includes(r.status)
      )
        continue;
      const key = [
        r.tradeId,
        r.status,
        r.inspectionDeadline || r.expireTime,
      ].join("/");
      if (remaining(r, now.value) === 0 && !notified.has(key) && refresh())
        notified.add(key);
    }
  }
  function stop() {
    clearInterval(timer);
    timer = undefined;
  }
  function start() {
    stop();
    if (visible && ["订单详情", "站内会话", "模拟付款"].includes(mode.value)) {
      tick();
      timer = setInterval(tick, 1000);
    }
  }
  watch(mode, () => {
    notified.clear();
    start();
  });
  onHide(() => {
    visible = false;
    stop();
  });
  onShow(() => {
    visible = true;
    start();
  });
  onUnmounted(stop);
  return { now, calibrate };
}
