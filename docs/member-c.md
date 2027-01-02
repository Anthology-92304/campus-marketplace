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
- 启动 local 后在 miniapp 下执行 `npm run test:local`。该脚本通过 HTTP 走完上传、审核、两人申请、分配、会话、预约、交付和通知流程，会新增一条已完成的赠送及相关记录。端口可通过环境变量 GIFT_PORT 配置。

## 合入公共模块

| 对接点 | 当前约定 |
| --- | --- |
| 身份与权限 | 正式构建从本地存储 accessToken 读取原始令牌，自动加 Bearer 前缀。服务端 GiftDb 按 gift_session 的令牌 SHA-256 十六进制摘要和过期时间查用户，gift_account 提供昵称、认证资格和审核权限。接入统一登录时更换此查询或同步账户和会话，客户端不传操作人编号。 |
| 物品与申请 | item 保存公共资料及审核版本，gift_listing 保存赠送状态，claim_application 和 gift_handover 分别保存申请、交接。合库前核对公共 item 主键和字段映射。 |
| 审核 | 审核员 GET /api/v1/gift-reviews 获取列表，POST /api/v1/gift-reviews/{listingId} 提交 contentVersion、decision 和必要的 reason。decision 可为通过、驳回或停止展示。 |
| 会话、通知和投诉 | 当前由赠送服务独立持久化。合入平台时将 CollaborationController 及通知写入对接公共服务，保留交接双方的访问限制。投诉受理后的裁决由管理端负责。 |
| 调用约定 | API 前缀 /api/v1。业务写请求带 Idempotency-Key，同一次网络重试复用原键。请求示例见 [联调脚本](../miniapp/tests/local-flow.mjs)，前端请求封装见 [api.ts](../miniapp/src/api.ts)。 |

## 非演示环境

1. 在独立的 MySQL 8 空库（utf8mb4）中执行 [schema.sql](../backend/src/main/resources/schema.sql)。默认不自动建表。配置 DB_URL、DB_USER 和 DB_PASSWORD，按东八区设置 JDBC 连接时区。启动时省略 local 配置，接入团队真实账户和会话。
2. 在 miniapp/src/manifest.json 填写团队的微信小程序 AppID，配置 HTTPS 请求、上传和下载域名。设置构建环境变量 VITE_API_ORIGIN 为服务根地址，末尾不加斜杠或 /api/v1，不启用 VITE_GIFT_LOCAL，运行 `npm run build:mp-weixin`。
3. 在微信开发者工具中重新开启域名校验，使用真实登录验证图片、通知和双人交接。真机的 127.0.0.1 指向手机自身，不能直接连接电脑上的演示服务。
