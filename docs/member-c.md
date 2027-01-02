# 免费赠送子系统 · 成员 C

前端使用 uni-app、Vue 3、TypeScript 和 Pinia。小程序页面在 [miniapp/src/pages/gift](../miniapp/src/pages/gift)，服务端使用 Spring Boot 和 JDBC，入口在 [backend](../backend)。赠送按有效申请顺序分配，线下交付，无支付环节。

## 本地运行

建议使用 JDK 17 或 21、Maven 3.9 和 Node.js 22 或 24。分别从仓库根目录打开两个终端。

**终端一** 启动后端。

```sh
cd backend
mvn clean package
java -jar target/gift-1.0.0.jar --spring.profiles.active=local
```

服务仅监听本机 127.0.0.1:8080。本地 H2 数据保存在 backend/data，首次启动会载入六件[实拍样品](../backend/src/main/resources/demo/照片来源.md)。本地账号固定，仅供演示，勿将 local 服务开放到公网。

**终端二** 构建微信小程序。

```sh
cd miniapp
npm ci
npm run demo:mp-weixin
```

用微信开发者工具导入 `miniapp/dist/build/mp-weixin`，使用测试号或游客模式。本机模拟器访问 HTTP 服务时，在本地设置中关闭域名校验。持续开发可运行 `npm run dev:mp-weixin`，改为导入 `dist/dev/mp-weixin`。浏览器预览可在 miniapp 下运行 `npm run dev:h5`，打开终端显示的地址，开发服务器会代理 /api 请求。

## 用四个身份验证一次赠送

在广场顶部点「切换身份」。每次切换会返回广场，数据保存在服务端。

1. 林晓在「发布赠品」上传照片并提交。切换到审核员，从「我的赠送」进入「审核赠品」，通过刚才的发布。若退回，林晓可查看原因并修改重提。
2. 陈屿和方晴依次搜索该物品并申请。在「我的申请」可查看进度或撤回待处理申请。
3. 林晓从「我的赠送」进入「管理申请」，点「发起分配」。系统选取最早的有效申请，时间相同按申请编号升序。陈屿获选，方晴保留原有顺位。
4. 陈屿在「我的交接」联系林晓，可自行约好时间地点或提交预约。预约由另一方确认，改约后须重新确认。方晴无法进入两人的交接会话。
5. 实物交付后由林晓点「确认已交付」，方晴的申请变为「未获选」。如需测试递补，在交付前取消交接，由林晓重新发起分配。交接双方可提交投诉及凭证。

## 自动验证

- 后端在 backend 下执行 `mvn test`，覆盖权限、版本、并发分配及交付冲突等场景。
- 前端在 miniapp 下执行 `npm run check` 和 `npm test`。
- 启动 local 后在 miniapp 下执行 `npm run test:local`。该脚本通过 HTTP 走完上传、审核重试、两人申请、分配、会话、预约、停止展示、交付、通知及投诉流程，会新增一条已完成的赠送及相关记录。端口可通过环境变量 GIFT_PORT 配置。

## V0.3.1 联调与升级

本次修改对应详细设计规约第 4.3 节。赠送仍使用独立的领取申请和交接记录，不创建交易订单。

- 修改已退回的赠品，或修改从未收到申请的开放赠品，都会生成新版本并重新送审。撤回的申请保留在历史记录中。旧版本审核不能重新开放赠送。
- 在「审核赠品」中切换到「已公开」，填写原因后可以停止展示。开放申请中的赠品随即关闭并通知排队者。已有交接可继续履行，取消后该赠品关闭。
- 分配按服务端提交时间和申请编号升序复核领取资格。资格服务暂不可用时返回 503，恢复后可重试。取消交接后再次分配使用新的请求键，重放原请求只返回原交接。
- `GET /api/v1/handovers/{id}` 的 `actions` 标明当前参与人可执行的操作。预约变更后，旧版本确认返回 409 和 `PLAN_VERSION_CONFLICT`，客户端应核对最新安排。交付由赠送者确认。尚待确认的预约结束时，`appointmentEndReason` 为“已交付”，交接本身保持已完成。

### 数据库

1. 新建 MySQL 8 库只需执行 [schema.sql](../backend/src/main/resources/schema.sql)。已有赠送库先备份，在停止写入后执行同一文件，补建送审快照、停止展示记录和投诉凭证关联表。脚本保留已有表和业务数据。
2. 旧库若缺少 `gift_handover.appointment_end_reason`，再执行一次 [upgrade-v031.sql](../backend/src/main/resources/upgrade-v031.sql)。该脚本同时处理已交付但预约仍待确认的旧记录。可用 `SHOW COLUMNS FROM gift_handover LIKE 'appointment_end_reason'` 核实，已有该列时不重复执行 ALTER。
3. 本地 H2 的 `local` 和 `campus-local` 配置在启动时自动升级。新版本只记录升级后的送审快照，不补造旧版资料。已有投诉记录保留，旧版未绑定交接的图片不能用于新投诉，须重新上传。

### 请求追踪与性能统计

服务在响应头返回 `X-Request-Id`，按请求编号记录服务端操作、目标编号、HTTP 状态和耗时。排查时用请求编号关联日志，不记录请求体、令牌或聊天内容。按 NFR-D03 截取去掉预热期的日志，在仓库根目录运行以下命令。

```powershell
Get-Content -Encoding utf8 ./gift-window.log | python scripts/gift-latency.py
```

输出按广场检索、提交申请和分配分组。中位数与 P95 使用成功样本，P95 取升序第 ⌈0.95 × 样本数⌉ 项。技术失败率按 408 和 5xx 占全部已记录请求的比例计算，其他 4xx 分列。客户端超时或请求未到达服务时需与压测端记录核对。这份汇总仅覆盖赠送服务，整个平台的混合负载验收另行进行。

## 合入公共模块

| 对接点 | 当前约定 |
| --- | --- |
| 身份与权限 | 联调时启用 campus-local,campus，赠送服务默认监听 8082。与用户服务配置同一个 CAMPUS_KEY，由 CampusIdentity 查询用户中心，gift_account 只同步昵称、资格和审核权限。审核权限不自动授予领取资格。独立演示的 local 模式才使用演示令牌。 |
| 文件 | POST /api/v1/files 使用 multipart 表单，每张 JPG 或 PNG 上限 2 MB。赠品照片用 purpose=gift，投诉凭证用 purpose=evidence 并传交接编号 targetId。预览凭证需要上传者令牌，提交投诉时再次核对所属交接。 |
| 物品与申请 | item 保存公共资料及审核版本，gift_listing 保存赠送状态，claim_application 和 gift_handover 分别保存申请、交接。合库前核对公共 item 主键和字段映射。 |
| 审核 | 审核员 GET /api/v1/gift-reviews 获取列表，POST /api/v1/gift-reviews/{listingId} 提交 contentVersion、decision 和必要的 reason。decision 可为通过、驳回或停止展示。 |
| 会话、通知和投诉 | 当前由赠送服务独立持久化。合入平台时将 CollaborationController 及通知写入对接公共服务，保留交接双方的访问限制。投诉受理后的裁决由管理端负责。 |
| 调用约定 | API 前缀 /api/v1。业务写请求带 Idempotency-Key，同一次网络重试复用原键。请求示例见 [联调脚本](../miniapp/tests/local-flow.mjs)，前端请求封装见 [api.ts](../miniapp/src/api.ts)。 |

## 非演示环境

1. 在独立的 MySQL 8 空库（utf8mb4）中执行 [schema.sql](../backend/src/main/resources/schema.sql)。默认不自动建表。配置 DB_URL、DB_USER 和 DB_PASSWORD，按东八区设置 JDBC 连接时区。接入统一用户中心时启用 campus 配置并设置 CAMPUS_KEY 和 CAMPUS_USER_URL，生产环境不启用 local 或 campus-local。
2. 在 miniapp/src/manifest.json 填写团队的微信小程序 AppID，配置 HTTPS 请求、上传和下载域名。独立构建时设置环境变量 VITE_API_ORIGIN 为服务根地址，末尾不加斜杠或 /api/v1，不启用 VITE_GIFT_LOCAL，运行 `npm run build:mp-weixin`。
3. 构建合并版时，在 user-miniapp 目录执行 `npm ci`、`npm run check` 和 `npm run build:mp-weixin`。组装脚本会读取 miniapp/src 下的赠送源码，修改赠送页面时只维护该来源。
4. 在微信开发者工具中重新开启域名校验，使用真实登录验证图片、通知和双人交接。真机的 127.0.0.1 指向手机自身，不能直接连接电脑上的演示服务。
