# 校园平台 · 用户管理子系统

学生与管理员共用[微信小程序](../user-miniapp)和 Spring Boot 用户服务。校园认证用户按当前交易的参与关系使用购买或出售功能。管理员通过小程序内的用户管理入口处理认证、申诉、限制和服务点授权。数据库脚本见 [users.sql](src/main/resources/users.sql)。

## 本地演示

准备 JDK 17、Maven 3.9、Node.js 22。下列两组命令分别在仓库根目录打开终端执行。

**用户服务**

```sh
cd user-management
export UM_ADMIN=admin@example.edu
read -rs 'UM_ADMIN_PASSWORD?首次启动的管理员密码（至少 8 位）：'
export UM_ADMIN_PASSWORD
mvn clean package
java -jar target/user-management-1.0.0.jar --spring.profiles.active=local
```

上面的密码输入方式适用于 macOS 的 zsh。其他终端可直接设置同名环境变量。首次启动设置管理员后即可移除这两个环境变量。本地服务监听 127.0.0.1:8081，H2 文件保存在 data 目录。本机 local 模式把演示验证码返回给当前页面，仅使用虚构的账号、学号和证明图片。

**微信小程序**

~~~sh
cd user-miniapp
npm ci
npm run build:mp-weixin
~~~

在微信开发者工具中导入 user-miniapp/dist/build/mp-weixin，本机调试选择测试号，勾选「不校验合法域名」，接口地址默认为 http://127.0.0.1:8081/api/v1 。如要边改边调试，可运行 npm run dev:mp-weixin 并导入 dist/dev/mp-weixin。真机联调需要填写小程序 AppID，在 .env.local 设置 VITE_USER_API 为含 /api/v1 的 HTTPS 地址并重新构建。

1. 用手机号或邮箱注册学生账号，输入本地演示验证码并同意协议。登录后在「校园认证」中填写姓名、学号，提交 2 MB 以内的 PNG 或 JPEG 证明材料。
2. 退出学生账号，用首次启动创建的管理员账号登录同一个小程序。点击「进入用户管理」，在校园认证队列中查看材料，确认通过或填写退回原因。切回学生账号即可查看审核结果。
3. 管理员可在「用户管理」中调整角色、冻结账号和解除限制。普通用户权限对全部已认证学生生效。回收点演示使用编号 42，先给用户授予回收工作人员角色，再将其绑定到服务点。撤销后权限查询立即更新。

## 联调约定

请求前缀为 /api/v1。登录后使用 Authorization: Bearer 加空格和原始 sessionToken。小程序保存到 accessToken。每个写操作发送唯一 Idempotency-Key，8 至 128 位，重试沿用同一个键。本地单实例保留最近 2048 次成功请求，重放窗口为两分钟，服务重启后失效。响应结构为 `{"code":0,"msg":"OK","data":{}}`，请求编号见 X-Request-Id。请求失败时使用 HTTP 状态码与 msg 定位问题。

| 用例 | 主要接口和行为 |
| --- | --- |
| UM-01 注册 | POST /auth/codes 按用途发码，POST /auth/register 校验协议、账号和一次性验证码 |
| UM-02 登录 | POST /auth/login 返回会话，GET /auth/sessions 查看设备，DELETE /auth/sessions/current 或指定编号退出 |
| UM-03 校园认证 | POST /me/verification-materials 上传 material，POST /me/campus-verifications 提交 realName、studentId、materialIds，GET /me/campus-verifications/latest 查询。管理员 POST /admin/campus-verifications/{id}/decision 审核 |
| UM-04 资料 | GET /me，PATCH 或 PUT /me/profile，GET /users/{id}/public-profile，PUT /me/contact 同时验证原账号和新账号 |
| UM-05 账号安全 | PUT /me/password、POST /auth/password-resets。人工申诉经 /auth/recovery-materials、/auth/recoveries 提交，凭 X-Recovery-Ticket 查进度。管理员审核后再次验证新账号，POST /auth/recoveries/{id}/complete 完成换绑并更新密码 |
| UM-06 权限 | GET /me/permissions、PUT /admin/users/{id}/roles、PUT /admin/roles/USER/permissions。回收点人员授权在 /admin/recycle-service-points/{pointId}/staff-grants 下查询、添加和撤销 |
| UM-07 限制与注销 | POST /admin/users/{id}/restrictions 和 /admin/restrictions/{id}/release。GET /me/closure-eligibility 检查阻塞事项，POST /me/closure 重新核验本人和业务状态 |

其他业务服务可在后端透传学生的 Bearer 令牌调用 GET /me，使用 data.id 和 data.nickname 识别用户。data.eligible 和 data.moderator 分别提供赠送资格及管理标识。交易服务按 data.permissions 检查购买、出售等功能，再依据当前订单买卖双方编号检查对象权限。回收服务同时校验 RECYCLE_STAFF 和 data.pointIds。业务服务需要自行检查订单、申请与任务归属。独立赠送分支目前使用自己的账号和会话表，合并时需要切换其服务端身份查询。

## 接入外部服务

- MySQL 8 使用独立的 utf8mb4 库，设置 USER_DB_URL、USER_DB_USERNAME、USER_DB_PASSWORD，启动时去掉 local。生产 HTTPS 由入口代理提供。测试使用 H2 的 MySQL 模式。
- 短信与邮件通过 CodeDelivery 发送。未配置提供方时返回 503。校园认证由平台管理员人工核验，认证材料暂存在本地数据库的私有材料表，通过材料编号关联申请。外部文件服务尚待接入。
- 服务点授权读取 um_point_admin 的管理员与有效点位映射，正式数据由回收服务同步。其他模块实现 ClosureCheck，返回未结订单、未完成赠送或回收任务等阻塞原因。非本地环境缺少业务检查时暂停注销。

## 回归验证

后端运行 `mvn test`。测试覆盖验证码重放、重复学号、审核越权、隐私、材料归属、冻结与解限、会话撤销、申诉换绑、跨服务点授权、注销前置条件和重复请求。微信小程序执行 npm run check 与 npm run build:mp-weixin。
