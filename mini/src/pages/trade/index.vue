<script setup lang="ts">
import { duration, remaining, epoch, useTradeClock } from "./clock";
import { ref, reactive, computed } from "vue";
import TradeImage from "./TradeImage.vue";
import { onShow, onLoad, onUnload } from "@dcloudio/uni-app";
type Data = Record<string, any>;
const base = import.meta.env.VITE_API_BASE || "http://127.0.0.1:8080/api/v1";
const campus = import.meta.env.VITE_CAMPUS === "true";
const session = ref<Data>(campus ? {} : uni.getStorageSync("trade-session") || {}),
  mode = ref("交易广场"),
  list = ref<Data[]>([]),
  item = ref<Data>({}),
  form = ref<Data>({}),
  error = ref(""),
  busy = ref(false),
  total = ref(0);
// JDBC 本地时间为上海时间；带偏移的外部时间只换算一次。
function localTime(value: string | Date) {
  if (!value) return "";
  const raw = String(value);
  if (typeof value === "string" && !/(Z|[+-]\d\d:\d\d)$/.test(raw))
    return raw.replace("T", " ").split(".")[0];
  const ms = new Date(value).getTime();
  if (!Number.isFinite(ms)) return raw;
  return new Date(ms + 8 * 3600000)
    .toISOString()
    .slice(0, 19)
    .replace("T", " ");
}
function stamp(day: string, clock: string) {
  if (!day || !clock) throw Error("请选择日期和时间");
  return day + "T" + clock + ":00+08:00";
}
function nowFields() {
  const local = localTime(new Date());
  return { day: local.slice(0, 10), clock: local.slice(11, 16) };
}
const filter = reactive({
  keyword: "",
  category: "",
  minPrice: "",
  maxPrice: "",
  conditionLevel: "",
  sort: "",
  page: 1,
});
const categories = ["学习资料", "数码电器", "生活用品", "其他"],
  tabs = ["交易广场", "我的意向", "我的商品", "我的订单"],
  icons = ["market", "claim", "mine", "meet"];
const keys = new Map<string, string>();
let retryRead: (() => Promise<any>) | undefined;
let pageRead: (() => Promise<any>) | undefined;
const uncertain = new Map<string, () => Promise<any>>();
const writeWarning = ref("");
async function api(
  path: string,
  data: Data = {},
  method = "GET",
  lookup?: string,
): Promise<any> {
  const fingerprint = JSON.stringify([session.value.id, path, data, method]);
  if (!keys.has(fingerprint))
    keys.set(fingerprint, Date.now() + "-" + Math.random());
  const write = method !== "GET" && !path.startsWith("/demo/");
  const key = keys.get(fingerprint)!;
  const actor = session.value.id;
  const checkWrite = async () => {
    const trade = path.match(/^\/trades\/(\d+)\/(payments|receipt)$/);
    if (trade) {
      const r = await api("/trades/" + trade[1]);
      if (trade[2] === "payments" && r.paymentStatus === "已支付")
        return { result: "SUCCESS" };
      if (trade[2] === "receipt" && r.status === "已完成")
        return { result: "SUCCESS" };
      if (
        r.releaseResult ||
        !r.actions.includes(trade[2] === "payments" ? "付款" : "确认收货")
      )
        throw Error("订单状态已变化，请回到订单查询处理进度");
    } else if (path === "/trades/offline" || path === "/trades/links") {
      const rows: Data[] = await api(
        "/conversations/" + data.conversationId + "/messages",
      );
      const found = rows.find(
        (m) => m.messageId === data.confirmedMessageId,
      )?.order;
      if (found) return found;
    } else {
      const result = await api("/request-result", {}, "GET", key);
      if (result.committed) return result.result;
    }
    return undefined;
  };
  async function reconcile() {
    const result = await checkWrite();
    if (session.value.id !== actor) throw Error("身份已切换，请重新查询");
    uncertain.delete(fingerprint);
    if (!uncertain.size) writeWarning.value = "";
    if (result !== undefined) keys.delete(fingerprint);
    return result;
  }
  if (write && uncertain.has(fingerprint)) {
    const result = await reconcile();
    if (result !== undefined) return result;
  }
  return new Promise((resolve, reject) => {
    const lost = async () => {
      if (!write) {
        if (method === "GET" && !lookup) retryRead = pageRead;
        reject(
          Error(
            method === "GET"
              ? "加载失败，请检查网络后重试"
              : "登录失败，请重试",
          ),
        );
        return;
      }
      uncertain.set(fingerprint, async () => {
        const saved = await reconcile();
        // Keep the key for a manual continuation after a lost response.
        keys.set(fingerprint, key);
        return saved;
      });
      writeWarning.value = "提交结果待核实，联网后点击核查原操作";
      try {
        const result = await reconcile();
        if (result !== undefined) {
          resolve(result);
          return;
        }
        reject(Error("暂未查到提交成功记录，请核对后按原内容重试"));
      } catch {
        reject(Error("核查未完成，请联网后重试核查"));
      }
    };
    const bearer = session.value.token || "";
    uni.request({
      url: base + path,
      method: method as any,
      data,
      header: {
        Authorization: bearer,
        "Idempotency-Key": lookup || key,
      },
      success(r) {
        const v = r.data as Data;
        if (r.statusCode >= 500 || r.statusCode === 408) {
          void lost();
          return;
        }
        keys.delete(fingerprint);
        if (r.statusCode === 401) {
          session.value = {};
          if (campus) {
            if (uni.getStorageSync("accessToken") === bearer.slice(7)) uni.removeStorageSync("accessToken");
            userCenter();
          } else uni.removeStorageSync("trade-session");
        }
        if (v.code === "HANDOVER_CONFLICT") {
          uni.showModal({ content: v.msg, showCancel: false });
          resolve(v.data);
        } else if (r.statusCode >= 300)
          reject(Error(v.msg || "请求失败 " + r.statusCode));
        else resolve(path.startsWith("/demo/") ? v : v.data);
      },
      fail: () => void lost(),
    });
  });
}
const post = (path: string, b: Data = {}) => api(path, b, "POST");
async function run(fn: () => Promise<any>) {
  if (busy.value) return;
  busy.value = true;
  pageRead = undefined;
  retryRead = undefined;
  try {
    await fn();
    error.value = "";
  } catch (e: any) {
    error.value = e.message || "请重试";
  } finally {
    busy.value = false;
  }
}
async function page(name: string, r: Data = {}): Promise<void> {
  if (!session.value.id && !["交易广场", "商品详情", "演示身份"].includes(name))
    name = "演示身份";
  pageRead = () => page(name, r);
  let rows: Data[] = [];
  if (campus && name === "演示身份") return userCenter();
  if (name === "演示身份") rows = await api("/demo/users");
  if (["交易广场", "我的商品", "审核"].includes(name)) {
    const res = await api(
      name === "交易广场"
        ? "/items"
        : name === "审核"
          ? "/items/audit"
          : "/items/mine",
      name === "交易广场" ? filter : { size: 100 },
    );
    rows = res.items;
    total.value = res.total;
  }
  if (name === "卖家资料") rows = [await api("/items/" + r.itemId + "/seller")];
  if (name === "商品详情") item.value = await api("/items/" + r.itemId);
  if (name === "发布商品")
    form.value = {
      name: r.name || "",
      category: r.category || categories[0],
      images: [...(r.images || [])],
      description: r.description || "",
      conditionLevel: r.conditionLevel || "全新",
      originalPrice: r.originalPrice || "",
      orderAcceptanceMode: r.orderAcceptanceMode || "排队接单",
      itemId: r.itemId,
      contentVersion: r.contentVersion,
    };
  if (name === "我的意向") rows = await api("/intents");
  if (name === "意向管理") {
    item.value = r;
    rows = await api("/items/" + r.itemId + "/intents");
  }
  if (name === "提交意向") {
    item.value = r;
    form.value = {};
    const own = await api("/intents");
    if (
      own.some(
        (x: Data) =>
          x.itemId === r.itemId && ["协商中", "待处理"].includes(x.status),
      )
    )
      return page("我的意向");
  }
  if (name === "我的会话") {
    if (mode.value !== "我的会话") {
      chatRole.value = "全部";
      keyword.value = "";
    }
    list.value = [];
    mode.value = name;
    rows = await api("/conversations");
    rows.sort(
      (a, b) =>
        epoch(b.lastMessageTime || b.createTime) -
        epoch(a.lastMessageTime || a.createTime),
    );
  }
  if (name === "异议核查") {
    rows = await api("/admin/trade-cases");
    rows.sort((a, b) => Number(hasChoice(b)) - Number(hasChoice(a)));
  }
  if (name === "站内会话") {
    if (!r.conversationId) throw Error("该订单缺少会话关联");
    if (chat.value.conversationId !== r.conversationId) msg.value = "";
    const current = (await api("/conversations")).find(
      (c: Data) => c.conversationId === r.conversationId,
    );
    if (!current) throw Error("未找到本单关联会话");
    chat.value = current;
    rows = await api("/conversations/" + r.conversationId + "/messages");
    calibrate(rows.find((m) => m.order)?.order.serverTime);
    plan.value = {};
    confirm.value = {};
    for (const x of rows) {
      if (x.messageType === "plan") {
        plan.value = x;
        confirm.value = {};
      }
      if (x.messageType === "confirm") confirm.value = x;
    }
  }
  if (name === "交易方案")
    form.value = { paymentMethod: "线上", ...nowFields() };
  if (name === "我的订单") {
    rows = await api("/trades", {
      role: role.value,
      status: status.value,
      page: pageNo.value,
    });
    payMessage.value = "";
  }
  if (name === "订单详情") {
    if (orderData.value.tradeId !== r.tradeId) payMessage.value = "";
    orderData.value = await api("/trades/" + r.tradeId);
    calibrate(orderData.value.serverTime);
    orderActions.value = orderData.value.actions;
    historyRows.value = [];
    if (
      session.value.demo &&
      (orderData.value.complaintId || orderData.value.requestId)
    )
      historyRows.value = (
        await api("/demo/trades/" + r.tradeId + "/cases")
      ).data;
  }

  list.value = rows;
  mode.value = name;
  if (special.value) jump(name === "站内会话" ? "chatEnd" : "screenStart");
}
function go(name: string, r: Data = {}) {
  run(() => page(name, r));
}
function userCenter() {
  uni.switchTab({ url:"/pages/user/index" });
}

async function refreshCampus() {
  const token=uni.getStorageSync("accessToken");
  if (!token) {
    session.value={};
    return userCenter();
  }
  if (session.value.token && session.value.token!=="Bearer "+token) {
    session.value={};
    return uni.reLaunch({url:"/pages/trade/index"});
  }
  try {
    const me=await new Promise<Data>((resolve,reject) => {
      uni.request({
        url:(import.meta.env.VITE_USER_API || "http://127.0.0.1:8081/api/v1")+"/me",
        header:{Authorization:"Bearer "+token},
        success:r=>{
          if (r.statusCode===401 && token===uni.getStorageSync("accessToken")) uni.removeStorageSync("accessToken");
          if (r.statusCode!==200) reject(new Error((r.data as Data)?.msg || "请重新登录"));
          else resolve((r.data as Data).data);
        },
        fail:()=>reject(new Error("无法连接用户服务")),
      });
    });
    if (token!==uni.getStorageSync("accessToken")) return userCenter();
    session.value={ id:me.id, nickname:me.nickname, token:"Bearer "+token, admin:me.moderator };
    if (pendingRef) return run(openPayment);
    showTrade();
  } catch(e) {
    session.value={};
    uni.showToast({title:(e as Error).message,icon:"none"});
    userCenter();
  }
}

function login(id: number) {
  if (campus) return userCenter();
  run(async () => {
    session.value = await post("/demo/login/" + id);
    uni.setStorageSync("trade-session", session.value);
    msg.value = "";
    role.value = "";
    status.value = "";
    pageNo.value = 1;
    form.value = {};
    keys.clear();
    uncertain.clear();
    writeWarning.value = "";
    payment.value = {};
    historyRows.value = [];
    orderData.value = {};
    if (pendingRef) await openPayment();
    else await page("交易广场");
  });
}
const chatRole = ref("全部");
const visibleChats = computed(() =>
  list.value
    .filter((r) =>
      [r.peer, r.name].some((x) =>
        String(x).toLowerCase().includes(keyword.value.trim().toLowerCase()),
      ),
    )
    .filter(
      (r) =>
        chatRole.value === "全部" ||
        (chatRole.value === "我买的" ? r.buyerId : r.sellerId) ===
          session.value.id,
    ),
);
function contact() {
  run(async () => {
    const id = orderData.value.conversationId;
    await page("站内会话", { conversationId: id });
  });
}
function save() {
  run(async () => {
    const b = form.value;
    if (!b.name?.trim()) throw Error("请填写商品名称");
    if (!b.description?.trim()) throw Error("请填写商品描述");
    if (!b.images.length) throw Error("请上传至少一张商品图片");
    if (!b.conditionLevel?.trim()) throw Error("请填写商品成色");
    if (!Number(b.originalPrice) || Number(b.originalPrice) < 0)
      throw Error("请填写有效的标价");
    await api(
      b.itemId ? "/items/" + b.itemId : "/items",
      b,
      b.itemId ? "PATCH" : "POST",
    );
    await page("我的商品");
  });
}
function action(r: Data, op: string) {
  uni.showModal({
    title: op === "delete" ? "删除商品" : "确认操作",
    content: r.name,
    success: (z) => {
      if (z.confirm)
        run(async () => {
          await api(
            "/items/" + r.itemId + (op === "delete" ? "" : "/" + op),
            { contentVersion: r.contentVersion, approve: true },
            op === "delete" ? "DELETE" : "POST",
          );
          await page(mode.value);
        });
    },
  });
}
function upload() {
  uni.chooseImage({
    count: 1,
    success: (r) =>
      run(
        () =>
          new Promise<void>((resolve, reject) =>
            uni.uploadFile({
              url: base + "/demo/files",
              filePath: r.tempFilePaths[0],
              name: "file",
              header: { Authorization: session.value.token },
              success(z) {
                if (z.statusCode >= 500)
                  return reject(Error("上传服务暂不可用，请重新选择图片重试"));
                if (z.statusCode === 401)
                  return reject(Error("请重新登录后上传"));
                try {
                  const ref = JSON.parse(z.data).ref;
                  if (!ref) throw Error();
                  if (!form.value.images.includes(ref))
                    form.value.images.push(ref);
                  resolve();
                } catch {
                  reject(Error("图片上传失败，请选择 JPG 或 PNG"));
                }
              },
              fail() {
                reject(Error("图片上传中断，已保留表单，请联网后重新选择图片"));
              },
            }),
          ),
      ),
  });
}
function search() {
  filter.page = 1;
  go("交易广场");
}
function checkPending() {
  if (!uncertain.size || busy.value) return;
  run(async () => {
    for (const check of uncertain.values()) {
      const saved = await check();
      uni.showToast({title: saved === undefined ? "未查到成功记录，请核对后重试" : "提交已生效，请刷新查看", icon:"none"});
    }
  });
}
function retryFailure() {
  if (uncertain.size) return checkPending();
  if (retryRead) run(retryRead);
  else if (special.value) refreshView();
}
function reconnect(s: { isConnected: boolean }) {
  if (s.isConnected && uncertain.size) return checkPending();
  if (s.isConnected && retryRead && !busy.value) run(retryRead);
}
uni.onNetworkStatusChange(reconnect);
onUnload(() => uni.offNetworkStatusChange(reconnect));
onShow(() => {
  if (campus) void refreshCampus();
  else showTrade();
});
function showTrade() {
  if (mode.value === "模拟付款") go("订单详情", orderData.value);
  else if (mode.value === "我的会话") go(mode.value);
  else if (mode.value === "异议核查") go(mode.value);
  else if (mode.value === "站内会话") go(mode.value, chat.value);
  else if (mode.value === "订单详情") go(mode.value, orderData.value);
  else if (tabs.includes(mode.value)) go(mode.value);
}
const uniTop = uni.getSystemInfoSync().statusBarHeight || 0,
  expanded = ref(false);
const chat = ref<Data>({}),
  msg = ref(""),
  plan = ref<Data>({}),
  confirm = ref<Data>({});
function openChat(r: Data) {
  run(async () => {
    if (!session.value.id) return page("演示身份");
    const c = await post("/conversations", {
      itemId: r.itemId,
      intentId: r.intentId,
    });
    await page("我的会话");
    await page(
      "站内会话",
      list.value.find((x) => x.conversationId === c.conversationId)!,
    );
  });
}
function submitIntent() {
  run(async () => {
    if (
      (form.value.day && !form.value.clock) ||
      (!form.value.day && form.value.clock)
    )
      throw Error("请同时选择交接日期和时间，或全部留空");
    form.value.handoverTime = form.value.day
      ? stamp(form.value.day, form.value.clock)
      : "";
    const { day, clock, ...intent } = form.value;
    await post("/intents", { ...intent, itemId: item.value.itemId });
    await page("我的意向");
  });
}
function handle(r: Data, op: string) {
  run(async () => {
    await post("/intents/" + r.intentId + "/" + op, { reason: msg.value });
    msg.value = "";
    await page(op === "accept" ? "我的会话" : mode.value, item.value);
  });
}
function send(type: string) {
  run(async () => {
    await post(
      "/conversations/" + chat.value.conversationId + "/messages",
      type === "plan"
        ? {
            price: form.value.price,
            paymentMethod: form.value.paymentMethod,
            location: form.value.location,
            time: stamp(form.value.day, form.value.clock),
            type,
          }
        : {
            type: "text",
            text: type === "renew" ? "希望重新购买，请重新协商方案" : msg.value,
            renew: type === "renew",
          },
    );
    msg.value = "";
    await page("站内会话", chat.value);
  });
}
function order(agree: boolean) {
  run(async () => {
    const r = chat.value,
      offline = plan.value.content.paymentMethod === "线下";
    const b = agree
      ? await post("/conversations/" + r.conversationId + "/confirm", {
          messageId: plan.value.messageId,
        })
      : { confirmedMessageId: confirm.value.messageId };
    if (!agree || offline) {
      const created = await post("/trades/" + (offline ? "offline" : "links"), {
        ...b,
        itemId: r.itemId,
        conversationId: r.conversationId,
      });
      await page("订单详情", created);
    } else await page("站内会话", r);
  });
}
const orderData = ref<Data>({}),
  role = ref(""),
  status = ref(""),
  pageNo = ref(1),
  orderActions = ref<string[]>([]),
  active = ref(""),
  payMessage = ref("");
function operate(op: string) {
  run(async () => {
    const r = orderData.value,
      path = "/trades/" + r.tradeId;
    if (op === "付款") {
      if (!r.paymentLink || !r.actions.includes("付款"))
        throw Error("付款链接不可用，请刷新订单");
      const ref = r.paymentLink.split("?ref=")[1];
      const resolved = await api("/payment-links/" + encodeURIComponent(ref));
      if (resolved.tradeId !== r.tradeId || !resolved.mock)
        throw Error("仅支持本人订单的模拟付款");
      payment.value = { ...resolved, ref };
      await page("模拟付款");
    } else if (op === "确认收货") {
      const z = await post(path + "/receipt");
      payMessage.value = "模拟渠道 · " + z.result;
      await page("订单详情", r);
    } else if (op === "查询付款") {
      const z = await api(path + "/payment");
      payMessage.value = "核查结果 · " + z.paymentStatus;
      await page("订单详情", r);
    } else {
      active.value = op;
      form.value = {
        images: [],
        ...nowFields(),
        handoverStatus: "",
        note: "",
      };
      await page("办理订单");
    }
  });
}
function submitOrder() {
  run(async () => {
    const b = form.value,
      r = orderData.value,
      path = "/trades/" + r.tradeId;
    if (active.value === "提交交接凭证" && !b.place?.trim())
      throw Error("请填写交接地点");
    if (
      ["提交交接凭证", "提交退货凭证"].includes(active.value) &&
      !b.images.length
    )
      throw Error("请先上传凭证图片，等待缩略图出现后再提交");
    if (active.value === "提交交接凭证")
      await post(path + "/handover", {
        actualHandoverTime: stamp(b.day, b.clock),
        actualHandoverLocation: b.place,
        handoverNote: b.note,
        handoverImages: b.images,
      });
    else {
      const op = active.value,
        requestId = r.requestId;
      if (["申请取消", "答复取消"].includes(op) && !b.handoverStatus)
        throw Error("请声明实际交付情况");
      if (op === "答复取消" && !b.decision) throw Error("请选择同意或拒绝取消");
      if (op === "申请取消" && !b.note.trim()) throw Error("请填写取消原因");
      if (op === "提出异议" && (!b.note.trim() || !b.images.length))
        throw Error("请填写异议说明并上传证据");
      if (op === "申请取消")
        await post(path + "/cancellations", {
          reason: b.note,
          handoverStatus: b.handoverStatus,
        });
      else if (op === "答复取消")
        await post("/cancellations/" + requestId + "/reply", {
          decision: b.decision,
          handoverStatus: b.handoverStatus,
        });
      else if (op === "确认线下款清")
        await post(path + "/cleared", { requestId });
      else if (op === "提交退货凭证")
        await post(path + "/return-proof", {
          requestId,
          returnTime: stamp(b.day, b.clock),
          returnImages: b.images,
        });
      else if (op === "确认收回")
        await post(path + "/return-confirmation", { requestId });
      else {
        const registered = await post(path + "/disputes", {
          operation: op === "提出异议" ? "提交异议" : op,
          note: b.note,
          images: b.images,
          complaintId: r.complaintId,
          requestId,
        });
        if (registered?.disputeRequestId) {
          // Keep the acknowledged pause even when the following detail GET fails.
          orderData.value = {
            ...r,
            status: "异议处理中",
            disputeRequestId: registered.disputeRequestId,
            inspectionPausedAt: registered.inspectionPausedAt,
            complaintId: null,
            actions: [],
          };
          orderActions.value = [];
          historyRows.value = [];
          mode.value = "订单详情";
        }
      }
    }
    await page("订单详情", r);
  });
}
const payment = ref<Data>({});
function confirmPayment() {
  run(simulate);
}
async function simulate() {
  const { ref, tradeId } = payment.value;
  if (!ref || tradeId !== orderData.value.tradeId) return;
  try {
    const result = await post("/trades/" + tradeId + "/payments", { ref });
    payMessage.value =
      "模拟付款 · " +
      ((
        {
          SUCCESS: "到账成功",
          FAILED: "付款失败",
          UNKNOWN: "结果待核查",
        } as Data
      )[result.result] || "请查询付款结果");
  } catch (e) {
    await page("订单详情", { tradeId });
    if (orderData.value.paymentStatus === "已支付") {
      payMessage.value = "已核实模拟到账";
      return;
    }
    throw e;
  }
  await page("订单详情", { tradeId });
}
let pendingRef = "";
async function openPayment() {
  const ref = pendingRef;
  pendingRef = "";
  const resolved = await api("/payment-links/" + encodeURIComponent(ref));
  await page("订单详情", resolved);
}
onLoad((q: any) => {
  if (q?.ref) {
    pendingRef = q.ref;
    if (!campus) run(async () => (session.value.id ? openPayment() : page("演示身份")));
  }
});
const hasChoice = (r: Data) => !!r.choices?.length;
const hasPending = computed(() => list.value.some(hasChoice));
const historyRows = ref<Data[]>([]),
  selectedCase = ref<Data>({});
function chooseCase(r: Data) {
  selectedCase.value = r;
  form.value = { note: "", images: [] };
  go("案件详情");
}
function decide(operation: string) {
  run(async () => {
    const r = selectedCase.value;
    if (!form.value.note.trim()) throw Error("请填写核查依据与处理意见");
    await post("/admin/trades/" + r.tradeId + "/decision", {
      complaintId: r.complaintId,
      requestId: r.requestId,
      operation,
      note: form.value.note,
    });
    await page("异议核查");
    uni.showToast({ title: "已记录处理结果", icon: "none" });
  });
}

const anchor = ref(""),
  keyboard = ref(0);
function jump(id: string) {
  anchor.value = "";
  setTimeout(() => {
    anchor.value = id;
  }, 80);
}
function keyboardChange(e: any) {
  keyboard.value = e.detail.height || 0;
  if (keyboard.value) jump("chatEnd");
}
const keyword = ref("");
const special = computed(() =>
  ["站内会话", "我的会话", "订单详情"].includes(mode.value),
);
const { now, calibrate } = useTradeClock(
  mode,
  () =>
    mode.value === "站内会话"
      ? list.value.map((x) => x.order).filter((x) => x?.status === "待付款")
      : [orderData.value],
  () => {
    if (busy.value) return false;
    refreshView();
    return true;
  },
);
function refreshView() {
  if (mode.value === "站内会话") go("站内会话", chat.value);
  else if (mode.value === "我的会话") go("我的会话");
  else go("订单详情", orderData.value);
}
const left = (r: Data) => remaining(r, now.value);
const money = (value: any) => Number(value).toFixed(2);
const tone = (status: string) =>
  status === "已完成"
    ? "good"
    : ["待交接", "待确认收货", "待付款"].includes(status)
      ? "waiting"
      : ["异议处理中", "取消处理中"].includes(status)
        ? "attention"
        : "quiet";
function shortTime(value: string) {
  const time = localTime(value),
    today = localTime(new Date(now.value));
  if (!time) return "";
  if (time.slice(0, 10) === today.slice(0, 10)) return time.slice(11, 16);
  return time.slice(0, 10) ===
    localTime(new Date(now.value - 86400000)).slice(0, 10)
    ? "昨天"
    : time.slice(5, 10);
}
const buying = computed(() => orderData.value.buyerId === session.value.id);
const headline = computed(
  () =>
    (
      ({
        待付款: buying.value ? "待付款" : "待买家付款",
        待交接: "待双方交接",
        待确认收货: buying.value ? "待确认收货" : "待买家确认收货",
        异议处理中: "履约异议处理中",
        取消处理中: "取消处理中",
        已完成: "交易完成",
        已取消: "订单已取消",
        已关闭: "订单已关闭",
      }) as Data
    )[orderData.value.status],
);
const funds = computed(() => {
  const r = orderData.value;
  if (r.paymentMethod === "线下") return "双方线下直接付款";
  if (r.releaseResult)
    return r.releaseResult === "SUCCESS"
      ? "放款成功"
      : r.releaseResult === "UNKNOWN"
        ? "放款结果核查中"
        : "放款重试中";
  if (r.refundResult)
    return r.refundResult === "SUCCESS"
      ? "退款成功"
      : r.refundResult === "UNKNOWN"
        ? "退款结果核查中"
        : "退款处理中";
  return r.paymentStatus === "已支付"
    ? "资金在平台模拟担保账户中"
    : r.paymentStatus;
});
const countdown = computed(() => {
  const r = orderData.value;
  if (
    r.paymentMethod !== "线上" ||
    r.releaseResult ||
    ["已完成", "已取消", "已关闭"].includes(r.status)
  )
    return "";
  if (r.status === "待付款") return "付款剩余";
  if (r.inspectionPausedAt) return "验货计时已暂停 · 剩余";
  return r.status === "待确认收货" ? "验货剩余" : "";
});
const guidance = computed(() => {
  const r = orderData.value;
  if (r.releaseResult && r.status !== "已完成")
    return "正在核实担保放款，请刷新查看结果";
  if (countdown.value) {
    if (r.inspectionPausedAt) {
      if (r.disputeRequestId && !r.complaintId) return "异议已登记，等待平台处理";
      return "自动确收及放款已暂停";
    }
    return r.status === "待付款"
      ? "到期核实未付款后，系统将关闭订单并解除本笔锁定"
      : "到期满足条件时自动确收，放款成功后完成交易";
  }
  if (r.status === "待交接")
    return buying.value
      ? "请按约定时间、地点与卖家见面"
      : "完成实物交接后，请提交交接凭证";
  if (r.status === "取消处理中")
    return "请查看取消进度，处理期间不能发起新付款";
  return "";
});
const actionList = computed(() =>
  [...orderActions.value]
    .filter((op) => op !== "付款" || !!left(orderData.value))
    .sort(
      (a, b) =>
        Number(["提出异议", "申请取消"].includes(a)) -
        Number(["提出异议", "申请取消"].includes(b)),
    ),
);
const bottomActions = computed(() => [...actionList.value].reverse());
function copyId() {
  uni.setClipboardData({ data: String(orderData.value.tradeId) });
}
function linkLabel(r: Data) {
  if (r.paymentStatus === "已支付") return "已支付";
  if (r.status === "取消处理中") return "取消处理中，暂停付款";
  if (r.status !== "待付款") return "链接已失效";
  return left(r) ? "剩余 " + duration(left(r)) : duration(left(r));
}
</script>
<template>
  <view
    class="phone"
    :class="{ modern: special }"
    :style="{ paddingTop: uniTop + 'px' }"
  >
    <view class="top"
      ><button
        v-if="mode !== '交易广场'"
        class="back"
        @click="
          go(
            mode === '站内会话'
              ? '我的会话'
              : mode === '订单详情'
                ? '我的订单'
                : '交易广场',
          )
        "
      >
        ‹</button
      ><text class="navTitle">{{
        mode === "站内会话"
          ? chat.peer + " · " + (chat.buyerId === session.id ? "卖家" : "买家")
          : mode
      }}</text></view
    >
    <view v-if="writeWarning" @click="checkPending" class="warn">{{ writeWarning }}</view>
    <view v-if="error" class="warn" @click="retryFailure">{{ error }}</view>
    <view v-if="busy" class="hint">处理中…</view>
    <image class="field" src="/static/field.jpg" mode="aspectFill" /><view
      class="mist"
    />
    <view v-if="mode === '站内会话'" class="productBar"
      ><view class="sheet align">
        <TradeImage
          v-if="chat.images?.length"
          mode="aspectFill"
          shape="tile"
          :base="base"
          :token="session.token"
          :file-id="chat.images[0]"
        />
        <view class="grow"
          ><view class="nick ellipsis">{{ chat.name }}</view
          ><view class="subject"
            >标价 ¥{{ money(chat.listedPrice) }}</view
          ></view
        >
        <text class="tag" :class="tone(chat.lastStatus)">{{
          chat.lastStatus || "咨询中"
        }}</text>
        <text class="olive" @click="refreshView">刷新</text></view
      >
    </view>
    <view class="stage"
      ><scroll-view scroll-y :scroll-into-view="anchor" class="body"
        ><view class="pad"
          ><view v-if="special" id="screenStart" />
          <view v-if="!special" class="row between"
            ><button @click="go('演示身份')">
              {{ session.nickname || "登录" }} · {{ campus ? "用户中心" : "模拟环境" }}</button
            ><button
              v-if="session.demo && session.admin"
              @click="go('异议核查')"
            >
              异议核查</button
            ><button v-if="session.admin" @click="go('审核')">审核</button
            ><button @click="go('我的会话')">我的会话</button></view
          >
          <template v-if="mode === '交易广场'">
            <view class="row"
              ><input
                class="input grow"
                placeholder="搜索想买的物品"
                v-model="filter.keyword"
                @confirm="search"
              /><button @click="search">搜索</button
              ><button @click="expanded = !expanded">筛选</button></view
            >
            <view class="row"
              ><button
                v-for="cat in ['', ...categories]"
                :key="cat"
                :class="filter.category === cat ? 'mini primary' : 'mini'"
                @click="
                  filter.category = cat;
                  search();
                "
              >
                {{ cat || "全部" }}
              </button></view
            >
            <view v-if="expanded" class="panel"
              ><input v-model="filter.minPrice" placeholder="最低价" /><input
                v-model="filter.maxPrice"
                placeholder="最高价"
              /><input
                v-model="filter.conditionLevel"
                placeholder="成色"
              /><button
                @click="
                  filter.sort = filter.sort === 'asc' ? 'desc' : 'asc';
                  search();
                "
              >
                价格{{ filter.sort === "asc" ? "升序" : "降序" }}
              </button></view
            >
          </template>
          <template v-if="['交易广场', '我的商品', '审核'].includes(mode)">
            <view v-for="r in list" :key="r.itemId" class="card">
              <view
                class="row"
                @click="mode === '交易广场' && go('商品详情', r)"
                ><TradeImage
                  shape="thumb"
                  mode="aspectFill"
                  :base="base"
                  :token="session.token"
                  :file-id="r.images[0]"
                /><view class="grow"
                  ><view class="bold">{{ r.name }}</view
                  >{{ r.conditionLevel }} · {{ r.category
                  }}<view class="sub"
                    >{{ r.seller.nickname }} · {{ r.visibilityStatus }} ·
                    {{ r.saleStatus }}</view
                  ></view
                >¥{{ r.originalPrice }}</view
              >
              <view
                v-if="mode === '我的商品' && r.saleStatus === '在售'"
                class="actions"
                ><button @click="action(r, 'delete')">删除</button
                ><button @click="go('发布商品', r)">编辑</button
                ><button
                  @click="
                    action(
                      r,
                      r.visibilityStatus === '已下架' ? 'publish' : 'withdraw',
                    )
                  "
                >
                  {{
                    r.visibilityStatus === "已下架" ? "上架" : "下架"
                  }}</button
                ><button @click="go('意向管理', r)">管理意向</button></view
              >
              <button v-if="mode === '审核'" @click="action(r, 'review')">
                通过当前版本
              </button></view
            >
            <view v-if="mode === '交易广场'" class="row"
              ><button
                v-if="filter.page > 1"
                @click="
                  filter.page--;
                  go(mode);
                "
              >
                上一页</button
              ><button
                v-if="filter.page * 20 < total"
                @click="
                  filter.page++;
                  go(mode);
                "
              >
                下一页
              </button></view
            >
            <button
              v-if="mode !== '审核'"
              class="primary"
              @click="go('发布商品')"
            >
              ＋ 发布商品
            </button>
          </template>
          <view v-if="mode === '演示身份'" class="panel"
            ><button v-for="u in list" :key="u.id" @click="login(u.id)">
              {{ u.nickname }}
            </button></view
          >
          <view v-if="mode === '发布商品'" class="panel">
            <input
              class="input"
              placeholder="商品名称"
              v-model="form.name"
            /><input
              class="input"
              placeholder="公开标价（元）"
              v-model="form.originalPrice"
            />
            <picker
              :range="categories"
              @change="form.category = categories[+$event.detail.value]"
              >分类 · {{ form.category }} ›</picker
            >
            <input
              v-model="form.conditionLevel"
              class="input"
              placeholder="成色"
            /><view class="hint">商品描述与图片均必填</view
            ><textarea v-model="form.description" placeholder="商品描述" />
            <button
              @click="
                form.orderAcceptanceMode =
                  form.orderAcceptanceMode === '排队接单'
                    ? '自主选择'
                    : '排队接单'
              "
            >
              {{ form.orderAcceptanceMode }} ⇄
            </button>
            <view v-for="(s, i) in form.images" :key="s"
              ><TradeImage
                shape="thumb"
                :base="base"
                :token="session.token"
                :file-id="s"
                @remove="form.images.splice(i, 1)"
              />
              点击移除</view
            >
            <button @click="upload">上传图片</button
            ><button class="primary" @click="save">提交审核</button></view
          >
          <view v-if="mode === '卖家资料' && list.length" class="card"
            ><view class="bold">{{ list[0].nickname }}</view
            ><view>{{ list[0].verified ? "已认证" : "未认证" }}</view
            ><button @click="go('商品详情', item)">返回商品</button></view
          >
          <view v-if="mode === '商品详情'" class="panel"
            ><TradeImage
              v-for="s in item.images"
              :key="s"
              shape="hero"
              mode="widthFix"
              preview
              :base="base"
              :token="session.token"
              :file-id="s"
            /><view class="bold"
              >{{ item.name }}　¥{{ item.originalPrice }}</view
            >{{ item.category }} · {{ item.conditionLevel }} ·
            {{ item.publishTime?.slice(0, 16).replace("T", " ") }}
            <view
              >{{ item.seller.nickname }}
              {{ item.seller.verified ? "已认证" : "" }} ·
              {{ item.orderAcceptanceMode }}</view
            ><button @click="go('卖家资料', item)">查看卖家资料</button
            ><view>{{ item.description }}</view>
            <view v-if="session.id !== item.sellerId" class="actions"
              ><button @click="openChat(item)">直接咨询</button
              ><button class="primary" @click="go('提交意向', item)">
                提交或查看意向
              </button></view
            >
          </view>
          <view v-if="mode === '提交意向'" class="panel"
            >{{ item.name }}
            <input
              class="input"
              placeholder="意向价（选填）"
              v-model="form.intendedPrice"
            /><view class="hint">意向交接时间 · 选填（北京时间）</view>
            <view class="row">
              <picker
                mode="date"
                class="grow"
                :value="form.day"
                @change="form.day = $event.detail.value"
                ><view class="input">{{ form.day || "选择日期" }}</view></picker
              >
              <picker
                mode="time"
                class="grow"
                :value="form.clock"
                @change="form.clock = $event.detail.value"
                ><view class="input">{{
                  form.clock || "选择时间"
                }}</view></picker
              > </view
            ><button
              v-if="form.day || form.clock"
              @click="
                form.day = '';
                form.clock = '';
              "
            >
              清空时间</button
            ><input
              class="input"
              placeholder="地点"
              v-model="form.handoverLocation"
            /><input
              class="input"
              placeholder="咨询内容"
              v-model="form.inquiryContent"
            /><button class="primary" @click="submitIntent">
              提交意向
            </button></view
          >
          <template v-if="['意向管理', '我的意向'].includes(mode)">
            <view
              class="card"
              :class="{ intentCard: mode === '我的意向' }"
              v-for="r in list"
              :key="r.intentId"
            >
              <template v-if="mode === '我的意向'">
                <view class="intentHead">
                  <TradeImage
                    v-if="r.images?.length"
                    shape="tile"
                    :base="base"
                    :token="session.token"
                    :file-id="r.images[0]"
                    preview
                  />
                  <view class="grow"
                    ><view class="nick ellipsis">{{ r.name }}</view
                    ><view class="stamp"
                      >提交于 {{ localTime(r.submitTime) }}</view
                    ></view
                  >
                  <text
                    class="tag"
                    :class="
                      r.status === '已转交易'
                        ? 'intentDone'
                        : r.status === '待处理' || r.status === '协商中'
                          ? 'intentWaiting'
                          : 'quiet'
                    "
                    >{{ r.status }}</text
                  >
                </view>
                <view v-if="r.transactionPrice != null || r.intendedPrice != null" class="pair"
                  ><text>{{ r.transactionPrice != null ? '成交金额' : '意向金额' }}</text>¥{{ money(r.transactionPrice ?? r.intendedPrice) }}</view
                >
                <view v-if="r.handoverArrangement?.time || r.handoverTime" class="pair"
                  ><text>{{ r.handoverArrangement ? '约定交接时间' : '期望交接时间' }}</text
                  >{{ localTime(r.handoverArrangement?.time || r.handoverTime) }}</view
                >
                <view v-if="r.handoverArrangement?.location || r.handoverLocation" class="pair"
                  ><text>{{ r.handoverArrangement ? '约定交接地点' : '期望交接地点' }}</text>{{ r.handoverArrangement?.location || r.handoverLocation }}</view
                >
                <view v-if="r.inquiryContent" class="snippet">{{
                  r.inquiryContent
                }}</view>
                <view v-if="r.rejectReason" class="warn">{{
                  r.rejectReason
                }}</view>
              </template>
              <template v-else
                >{{ r.name || r.buyerId }} · {{ r.status }} ·
                {{ localTime(r.submitTime)
                }}<view
                  >{{ r.intendedPrice }} {{ r.inquiryContent }}
                  {{ localTime(r.handoverTime) }} {{ r.handoverLocation }}
                  {{ r.rejectReason }}</view
                > </template
              ><view v-if="['待处理', '协商中'].includes(r.status)">
                <template v-if="mode === '意向管理'"
                  ><input
                    class="input"
                    placeholder="拒绝原因"
                    v-model="msg"
                  /><button @click="handle(r, 'reject')">拒绝</button
                  ><button
                    v-if="r.canAccept"
                    class="primary"
                    @click="handle(r, 'accept')"
                  >
                    接受意向
                  </button></template
                >
                <template v-else
                  ><button @click="handle(r, 'withdraw')">撤回</button
                  ><button @click="openChat(r)">联系卖家</button></template
                ></view
              ></view
            ></template
          >
          <view v-if="mode === '我的会话'" class="inboxList">
            <view class="find"
              ><view class="glass" /><input
                v-model="keyword"
                placeholder="搜索昵称或商品名称"
                confirm-type="search"
              /><text v-if="keyword" @click="keyword = ''">清除</text></view
            >
            <view class="chatFilters"
              ><text
                v-for="x in ['全部', '我买的', '我卖的']"
                :key="x"
                :class="{ chosen: chatRole === x }"
                @click="chatRole = x"
                >{{ x }}</text
              ></view
            >
            <view v-if="busy && !list.length" class="blank">正在加载会话…</view>
            <view v-else-if="error" class="blank" @click="refreshView"
              >加载失败，点击重试</view
            >
            <view v-else-if="!visibleChats.length" class="blank">{{
              keyword || chatRole !== "全部" ? "没有匹配的会话" : "暂无会话"
            }}</view>
            <view
              v-for="r in visibleChats"
              :key="r.conversationId"
              class="thread"
              hover-class="pressed"
              @click="go('站内会话', r)"
            >
              <view class="face">{{ r.peer?.slice(0, 1) }}</view>
              <view class="grow">
                <view class="align"
                  ><text class="nick ellipsis">{{ r.peer }}</text
                  ><text class="tag" :class="tone(r.lastStatus)">{{
                    r.lastStatus || "咨询中"
                  }}</text></view
                >
                <view class="subject ellipsis"
                  >{{ r.buyerId === session.id ? "我买的" : "我卖的" }} ·
                  {{ r.name }}</view
                >
                <view class="snippet ellipsis">{{ r.latest }}</view><view
                  class="stamp"
                  >{{ shortTime(r.lastMessageTime || r.createTime) }}</view
                >
              </view>
              <TradeImage
                v-if="r.images?.length"
                mode="aspectFill"
                shape="tile"
                :base="base"
                :token="session.token"
                :file-id="r.images[0]"
              />
            </view>
          </view>
          <view v-if="mode === '站内会话'" class="dialogue">
            <view class="center">会话 {{ chat.conversationId }}</view
            ><view v-for="m in list" :key="m.messageId" class="entry">
              <view
                class="center"
                v-if="m.messageType === 'system' || !m.senderId"
                >{{ m.content.text }}</view
              >
              <view
                v-else
                class="talk"
                :class="{ mine: m.senderId === session.id }"
              >
                <view class="face">{{
                  (m.senderId === session.id
                    ? session.nickname
                    : chat.peer
                  )?.slice(0, 1)
                }}</view>
                <view class="bubbleWrap">
                  <view v-if="m.messageType === 'text'" class="speech">{{
                    m.content.text
                  }}</view>
                  <view v-else-if="m.messageType === 'plan'" class="proposal">
                    <view class="olive"
                      >交易方案 · {{ m.content.paymentMethod }}付款</view
                    >
                    <view class="amount">¥{{ money(m.content.price) }}</view>
                    <view>{{ m.content.location }}</view><view>{{
                      localTime(m.content.time)
                    }}</view>
                    <button
                      class="pill solid"
                      v-if="
                        plan.messageId === m.messageId &&
                        !confirm.messageId &&
                        chat.buyerId === session.id
                      "
                      @click="order(true)"
                    >
                      确认方案
                    </button>
                  </view>
                  <view
                    v-else-if="m.messageType === 'confirm'"
                    class="proposal"
                  >
                    <view class="bold">已确认交易方案</view>
                    <button
                      v-if="
                        confirm.messageId === m.messageId &&
                        !m.order &&
                        plan.content?.paymentMethod === '线下' &&
                        chat.buyerId === session.id
                      "
                      class="pill solid"
                      @click="order(false)"
                    >
                      查看或续办线下订单
                    </button>
                    <button
                      v-if="
                        confirm.messageId === m.messageId &&
                        !m.order &&
                        plan.content?.paymentMethod === '线上' &&
                        chat.sellerId === session.id
                      "
                      class="pill solid"
                      @click="order(false)"
                    >
                      生成付款链接
                    </button>
                  </view>
                  <view class="stamp">{{ shortTime(m.sendTime) }}</view>
                </view>
              </view>
              <view
                v-if="m.order"
                class="sheet linkCard"
                @click="go('订单详情', m.order)"
              >
                <view class="align"
                  ><text class="grow bold">{{
                    m.order.paymentMethod === "线上"
                      ? "专属付款链接"
                      : "线下订单"
                  }}</text
                  ><text class="tag" :class="tone(m.order.status)">{{
                    m.order.status
                  }}</text></view
                >
                <view class="amount"
                  >¥{{ money(m.order.transactionPrice) }}</view
                >
                <template v-if="m.order.expireTime"
                  ><view class="snippet"
                    >有效期至 {{ localTime(m.order.expireTime) }}</view
                  ><view class="subject" :class="tone(m.order.status)">{{
                    linkLabel(m.order)
                  }}</view></template
                >
                <view class="olive"
                  >{{
                    chat.buyerId === session.id &&
                    m.order.status === "待付款" &&
                    left(m.order)
                      ? "查看订单并模拟付款"
                      : "查看订单"
                  }}
                  ›</view
                >
              </view>
            </view>
            <view id="chatEnd" />
          </view>
          <view class="panel" v-if="mode === '交易方案'"
            ><input
              class="input"
              v-model="form.price"
              placeholder="本次成交价（元）"
            /><view class="hint">约定交接时间（北京时间）</view>
            <view class="row">
              <picker
                mode="date"
                class="grow"
                :value="form.day"
                @change="form.day = $event.detail.value"
                ><view class="input">{{ form.day || "选择日期" }}</view></picker
              >
              <picker
                mode="time"
                class="grow"
                :value="form.clock"
                @change="form.clock = $event.detail.value"
                ><view class="input">{{
                  form.clock || "选择时间"
                }}</view></picker
              > </view
            ><input
              class="input"
              v-model="form.location"
              placeholder="交接地点"
            /><button
              @click="
                form.paymentMethod =
                  form.paymentMethod === '线上' ? '线下' : '线上'
              "
            >
              {{ form.paymentMethod }}付款 ⇄</button
            ><button class="primary" @click="send('plan')">
              提交交易方案
            </button></view
          >
          <view v-if="mode === '模拟付款'" class="panel">
            <view class="bold">模拟担保付款</view>
            <view class="hint">仅供本地演示，不会扣取真实资金</view>
            <view
              >{{ orderData.itemSnapshot.name }} · ¥{{
                orderData.transactionPrice
              }}</view
            >
            <view>订单 {{ payment.tradeId }}</view>
            <view>截止 {{ localTime(payment.expireTime) }}</view
            ><view class="waiting">{{ duration(left(orderData)) }}</view>
            <button
              class="primary"
              :disabled="busy || !left(orderData)"
              @click="confirmPayment()"
            >
              确认模拟付款
            </button>
            <button @click="go('订单详情', orderData)">返回订单</button>
          </view>
          <view v-if="mode === '异议核查'">
            <button @click="go('异议核查')">刷新案件</button>
            <view class="hint">待处理</view>
            <view v-if="!hasPending" class="hint">暂无待处理案件</view>
            <view
              v-for="r in list"
              :key="r.complaintId"
              class="card"
              @click="chooseCase(r)"
            >
              <view class="bold"
                >{{ r.choices.length ? "待处理" : "记录" }} · {{ r.kind }} ·
                {{ r.status }}</view
              >
              <view>订单 {{ r.tradeId }} · {{ r.orderStatus }}</view>
              <view class="hint">{{ r.history[0]?.note }}</view>
            </view>
          </view>
          <view v-if="mode === '案件详情'" class="panel">
            <view class="bold"
              >{{ selectedCase.kind }} · {{ selectedCase.status }}</view
            >
            <view
              >订单 {{ selectedCase.tradeId }} ·
              {{ selectedCase.orderStatus }}</view
            >
            <view v-if="selectedCase.requestId"
              >申请 {{ selectedCase.requestId }} · 申请方{{
                selectedCase.applicant
              }}
              / 答复方{{ selectedCase.responder }}</view
            >
            <view v-if="selectedCase.review"
              >退货核查 · {{ selectedCase.review }}</view
            >
            <view v-if="selectedCase.handover?.length">交接凭证</view>
            <TradeImage
              v-for="s in selectedCase.handover"
              shape="thumb"
              :base="base"
              :token="session.token"
              :file-id="s"
              preview
            />
            <view v-if="selectedCase.proof?.length">退货凭证</view>
            <TradeImage
              v-for="s in selectedCase.proof"
              shape="thumb"
              :base="base"
              :token="session.token"
              :file-id="s"
              preview
            />
            <view class="card" v-for="ev in selectedCase.history">
              <view
                >{{ ev.operation }} · {{ ev.actor }}
                {{ localTime(ev.time) }}</view
              >{{ ev.note }}
              <TradeImage
                v-for="s in ev.images"
                shape="thumb"
                :base="base"
                :token="session.token"
                :file-id="s"
                preview
              />
            </view>
            <textarea
              v-if="selectedCase.choices.length"
              v-model="form.note"
              placeholder="核查依据与处理意见（必填）"
            />
            <button
              class="primary"
              :disabled="busy"
              v-for="op in selectedCase.choices"
              @click="decide(op)"
            >
              {{ op }}
            </button>
            <button @click="go('异议核查')">返回案件列表</button>
          </view>
          <template v-if="mode === '我的订单'">
            <view class="row"
              ><button
                v-for="(label, k) in ['全部', '我买的', '我卖的']"
                :key="label"
                @click="
                  role = ['', 'buyer', 'seller'][k];
                  pageNo = 1;
                  go(mode);
                "
              >
                {{ label }}</button
              ><input
                v-model="status"
                placeholder="订单状态"
                @confirm="
                  pageNo = 1;
                  go(mode);
                "
            /></view>
            <view
              class="card"
              v-for="r in list"
              :key="r.tradeId"
              @click="go('订单详情', r)"
              ><view class="row between"
                >{{ r.name }} <text class="bold">{{ r.status }}</text></view
              >{{ r.paymentMethod }} · ¥{{ r.transactionPrice
              }}<view class="sub">订单 {{ r.tradeId }}</view></view
            >
            <button
              v-if="pageNo > 1"
              @click="
                pageNo--;
                go(mode);
              "
            >
              上一页</button
            ><button
              v-if="list.length === 20"
              @click="
                pageNo++;
                go(mode);
              "
            >
              下一页
            </button></template
          >
          <view v-if="mode === '订单详情'" class="details">
            <view class="summary">
              <view class="align"
                ><text class="headline grow">{{ headline }}</text
                ><text class="olive" @click="refreshView">刷新进度</text></view
              >
              <view v-if="countdown" class="timer"
                >{{ countdown }} {{ duration(left(orderData)) }}</view
              >
              <view v-if="guidance" class="snippet">{{ guidance }}</view>
            </view>
            <view class="sheet">
              <view class="align">
                <TradeImage
                  shape="tile"
                  v-if="orderData.itemSnapshot.images?.length"
                  mode="aspectFill"
                  :base="base"
                  :token="session.token"
                  :file-id="orderData.itemSnapshot.images[0]"
                />
                <view class="grow"
                  ><view class="nick">{{ orderData.itemSnapshot.name }}</view
                  ><view class="snippet"
                    >{{
                      orderData.paymentMethod === "线上"
                        ? "线上模拟担保交易"
                        : "线下面交"
                    }}
                    · {{ buying ? "卖家" : "买家" }} {{ orderData.peer }}</view
                  ></view
                >
                <view class="priceBox"
                  ><view class="stamp">成交价</view
                  ><view class="amount"
                    >¥{{ money(orderData.transactionPrice) }}</view
                  ></view
                >
              </view>
              <view class="pair divider"
                ><text>资金状态</text
                ><text class="olive">{{ funds }}</text></view
              >
              <view v-if="orderData.paymentStatus" class="pair"
                ><text>付款记录</text
                ><view
                  >{{
                    orderData.paymentStatus !== funds
                      ? orderData.paymentStatus
                      : ""
                  }}　<text class="olive" @click="operate('查询付款')"
                    >查询付款 ›</text
                  ></view
                ></view
              >
              <view class="hint" v-if="payMessage">{{ payMessage }}</view>
            </view>
            <view class="sheet">
              <view class="nick">校园交接</view>
              <view class="pair"
                ><text>约定地点</text
                >{{ orderData.handoverArrangement.location }}</view
              >
              <view class="pair"
                ><text>约定时间</text
                >{{ localTime(orderData.handoverArrangement.time) }}</view
              >
              <template v-if="orderData.firstHandoverSubmitTime">
                <view class="pair divider"
                  ><text>实际地点</text
                  >{{ orderData.actualHandoverLocation }}</view
                >
                <view class="pair"
                  ><text>实际时间</text
                  >{{ localTime(orderData.actualHandoverTime) }}</view
                >
                <view class="pair" v-if="orderData.handoverNote"
                  ><text>交接说明</text>{{ orderData.handoverNote }}</view
                >
                <view class="subject">交接凭证 · 点击预览</view>
                <TradeImage
                  v-for="s in orderData.handoverImages"
                  :key="s"
                  shape="proof"
                  mode="aspectFill"
                  :base="base"
                  :token="session.token"
                  :file-id="s"
                  preview
                />
              </template>
            </view>
            <view class="sheet">
              <view class="nick">订单信息</view>
              <view class="pair"
                ><text>订单编号</text
                ><view
                  >{{ orderData.tradeId }}　<text class="olive" @click="copyId"
                    >复制</text
                  ></view
                ></view
              >
              <view class="pair"
                ><text>创建时间</text
                >{{ localTime(orderData.createTime) }}</view
              >
              <view class="pair" v-if="orderData.status === '待付款'"
                ><text>付款截止</text
                >{{ localTime(orderData.expireTime) }}</view
              >
              <view class="pair" v-if="orderData.paidTime"
                ><text>付款时间</text>{{ localTime(orderData.paidTime) }}</view
              >
              <view
                class="pair"
                v-if="
                  orderData.status === '待确认收货' &&
                  !orderData.inspectionPausedAt
                "
                ><text>验货截止</text
                >{{ localTime(orderData.inspectionDeadline) }}</view
              >
              <view class="pair" v-if="orderData.receiptConfirmTime"
                ><text>确收时间</text
                >{{ localTime(orderData.receiptConfirmTime) }}</view
              >
            </view>
            <view
              v-if="orderData.disputeRequestId || orderData.requestId || historyRows.length"
              class="sheet"
              id="progress"
            >
              <view class="nick">处理进度</view>
              <view v-if="orderData.disputeRequestId && !orderData.complaintId" class="hint">
                异议已登记，等待平台处理。验货、自动确收及放款已暂停，无需重复提交。
              </view>
              <view v-if="orderData.returnImages?.length" class="subject"
                >退货凭证</view
              >
              <TradeImage
                v-for="s in orderData.returnImages"
                :key="s"
                shape="proof"
                mode="aspectFill"
                :base="base"
                :token="session.token"
                :file-id="s"
                preview
              />
              <view v-if="orderData.requestId" class="hint"
                >{{ orderData.cancellationReason }} · 申请方{{
                  orderData.declaration
                }}
                · {{ orderData.cancellationStatus }} · 执行{{
                  orderData.executionStatus
                }}
                <view v-if="orderData.review">{{
                  orderData.review === "暂未证实"
                    ? "退货暂未证实，可补证或申请复核"
                    : orderData.review
                }}</view></view
              >

              <view v-for="r in historyRows" :key="r.complaintId" class="card">
                <view>{{ r.kind }} · {{ r.status }} {{ r.review }}</view>
                <view class="hint" v-for="ev in r.history">
                  <view>{{ localTime(ev.time) }} · {{ ev.operation }} {{ ev.note }}</view>
                  <TradeImage
                    v-for="s in ev.images"
                    :key="s"
                    shape="proof"
                    :base="base"
                    :token="session.token"
                    :file-id="s"
                    preview
                  />
                </view>
              </view>
            </view></view
          >
          <view class="panel" v-if="mode === '办理订单'"
            >{{ active }}
            <template v-if="['提交交接凭证', '提交退货凭证'].includes(active)"
              ><view class="hint"
                >{{
                  active === "提交交接凭证" ? "实际交接时间" : "实际退货时间"
                }}（北京时间）</view
              >
              <view class="row">
                <picker
                  mode="date"
                  class="grow"
                  :value="form.day"
                  @change="form.day = $event.detail.value"
                  ><view class="input">{{
                    form.day || "选择日期"
                  }}</view></picker
                >
                <picker
                  mode="time"
                  class="grow"
                  :value="form.clock"
                  @change="form.clock = $event.detail.value"
                  ><view class="input">{{
                    form.clock || "选择时间"
                  }}</view></picker
                > </view
              ><view v-if="active === '提交交接凭证'" class="hint"
                >实际交接地点（必填）</view
              ><input
                class="input"
                v-if="active === '提交交接凭证'"
                v-model="form.place"
                placeholder="交接地点"
            /></template>
            <view v-if="['申请取消', '答复取消'].includes(active)"
              >实际交付情况
              <radio-group @change="form.handoverStatus = $event.detail.value"
                ><label v-for="x in ['未交付', '已交付']" :key="x"
                  ><radio :value="x" color="#777d50" />{{ x }}</label
                ></radio-group
              >
              <radio-group
                v-if="active === '答复取消'"
                @change="form.decision = $event.detail.value"
                ><label v-for="x in ['同意', '拒绝']" :key="x"
                  ><radio :value="x" color="#777d50" />{{ x }}取消</label
                ></radio-group
              ></view
            >
            <view class="hint">{{
              active === "提交交接凭证" ? "交接说明（选填）" : "说明或理由"
            }}</view><textarea v-model="form.note" placeholder="说明或备注" />
            <view class="hint"
              >图片凭证 · JPG / PNG（已上传
              {{ form.images.length }} 张，点击可移除）</view
            >
            <TradeImage
              @remove="form.images.splice(form.images.indexOf(s), 1)"
              shape="thumb"
              v-for="s in form.images"
              :key="s"
              :base="base"
              :token="session.token"
              :file-id="s"
            /><button @click="upload">上传凭证</button>
            <button class="primary" @click="submitOrder">确定</button
            ><button @click="go('订单详情', orderData)">返回</button></view
          >
          <!-- pages -->
          <view
            v-if="
              !busy &&
              !error &&
              !writeWarning &&
              !list.length &&
              [...tabs, '审核', '意向管理'].includes(mode)
            "
            class="empty"
            >暂无记录</view
          >
        </view></scroll-view
      ></view
    >
    <view
      v-if="mode === '订单详情'"
      class="dock"
      :class="{
        compactBar:
          bottomActions.length >= 2 &&
          (orderData.disputeRequestId || orderData.requestId || historyRows.length),
      }"
    >
      <button class="pill" @click="contact">
        联系{{ buying ? "卖家" : "买家" }}
      </button>
      <button
        v-if="orderData.disputeRequestId || orderData.requestId || historyRows.length"
        class="pill"
        @click="jump('progress')"
      >
        查看进度
      </button>
      <button
        v-for="op in bottomActions"
        :key="op"
        class="pill"
        :class="{ solid: op === actionList[0] && op !== '申请取消' }"
        @click="operate(op)"
      >
        {{ op === "付款" ? "立即付款" : op === "提出异议" ? "提出异议" : op }}
      </button>
    </view>
    <view
      v-if="mode === '站内会话'"
      class="dock chatDock"
      :style="{ marginBottom: keyboard + 'px' }"
    >
      <button
        class="quick"
        v-if="chat.buyerId === session.id && chat.lastStatus === '已关闭'"
        @click="send('renew')"
      >
        重新表达购买意愿
      </button>
      <button
        class="quick"
        v-if="chat.sellerId === session.id"
        @click="go('交易方案')"
      >
        提出交易方案
      </button>
      <view class="align composer"
        ><input
          v-model="msg"
          placeholder="输入消息"
          confirm-type="send"
          :adjust-position="false"
          @keyboardheightchange="keyboardChange"
          @blur="keyboard = 0"
          @confirm="send('text')"
        /><button
          class="pill solid"
          :disabled="!msg.trim() || busy"
          @click="send('text')"
        >
          发送
        </button></view
      >
    </view>
    <view v-if="!special" class="tabs row"
      ><button v-for="(n, i) in tabs" :key="n" class="tab" @click="go(n)">
        <image :src="'/static/' + icons[i] + (mode === n ? 1 : 0) + '.png'" />{{
          n
        }}
      </button></view
    >
  </view>
</template>
<style src="./trade.css"></style>
<style src="./detail.css"></style>
<style>
.top {
  z-index: 2;
}
.warn,
.hint {
  z-index: 2;
}
.thumb {
  width: 76px;
  height: 76px;
  border-radius: 9px;
}
.row {
  flex-wrap: wrap;
}
.row .mini {
  width: auto;
  padding: 5px 9px;
  font-size: 12px;
  min-width: 0;
}
.row .primary {
  margin: 0;
}
.tabs {
  display: flex;
  flex-wrap: nowrap;
}
.pad > view,
.panel > view,
.panel > button,
.panel > input,
.panel > picker {
  margin-bottom: 12px;
}
.panel {
  padding: 16px;
}
.warn {
  padding: 10px;
  background: white;
}
.panel textarea {
  width: 100%;
  height: 90px;
}
.actions {
  flex-wrap: wrap;
}
.tab image {
  width: 20px;
  height: 20px;
}
</style>
