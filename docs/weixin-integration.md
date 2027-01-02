# 微信小程序联调

本分支只需在微信开发者工具里导入一个项目。一次登录后，进入用户中心的「二手交易」或「免费赠送」即可切换业务。管理员仍在同一小程序内登录，校园认证在用户管理中审核，商品审核在对应业务页面完成。二手交易保留模拟支付和本地文件、案件适配器。

「校园回收」共用用户中心登录，需另启 8083 回收服务。同时联调回收时，在执行脚本前通过 `read -rs -p '回收联调临时密钥' CAMPUS_RECYCLE_KEY` 和 `export CAMPUS_RECYCLE_KEY` 设置与回收服务相同的临时值。只联调回收时可直接按[回收启动说明](member-d.md)运行用户服务和回收服务。

## 启动用户、交易、赠送三个服务

需要 JDK 17、Maven 3.9、MySQL 8、Node.js 22、Python 3.10 以上及 Bash。下列命令在仓库根目录运行。

1. 为这次联调创建**专用空库** campus_trade，字符集 utf8mb4，给开发账号提供该库的建表和读写权限。交易端使用 Flyway 的 campus 迁移，独立 demo 迁移包含预置身份，二者使用不同的库。用户与赠送各自使用独立的 H2 文件，三份数据要成组保留，避免重置用户编号后关联到旧商品。
2. 构建三个可执行 jar。

~~~sh
mvn -f user-management/pom.xml clean package -DskipTests
mvn -f backend/pom.xml clean package -DskipTests
mvn -f trade-backend/pom.xml clean package -DskipTests
~~~

3. 在 Bash 中设置本次联调的账号和数据库。用本机独立测试数据，UM_ADMIN 在用户库首次创建时生效。脚本自动生成仅在三个 Java 进程间使用的临时密钥。

~~~bash
export TRADE_DB_URL='jdbc:mysql://127.0.0.1:3306/campus_trade?connectionTimeZone=Asia/Shanghai'
export TRADE_DB_USER=campus
export UM_ADMIN=admin@example.edu
read -rs -p '交易测试库密码：' TRADE_DB_PASSWORD
echo
read -rs -p '联调管理员密码（至少 8 位）：' UM_ADMIN_PASSWORD
echo
export TRADE_DB_PASSWORD UM_ADMIN_PASSWORD
bash integration/start-local.sh
~~~

看到三个服务的 Started 日志后开始联调。按 Ctrl+C 结束本次启动的 Java 服务。用户服务 local 仅在回环地址返回演示验证码。校园认证使用人工审核。请用虚构资料。

| 端口 | 模块 | Spring profiles | 业务库 |
| --- | --- | --- | --- |
| 8081 | user-management | local，设置 CAMPUS_KEY | H2 用户库 |
| 8080 | trade-backend | campus | MySQL 8 |
| 8082 | backend | campus-local,campus | H2 赠送库 |

## 生成微信小程序

~~~sh
cd user-miniapp
npm ci
npm run check
npm run build:mp-weixin
~~~

在微信开发者工具中导入 user-miniapp/dist/build/mp-weixin。本机调试选择测试号，关闭本地合法域名校验。开发模式使用 npm run dev:mp-weixin，导入 dist/dev/mp-weixin。

- 用户中心、用户管理的页面源文件位于 user-miniapp/src/pages。交易页面从 mini/src/pages/trade 读取，赠送页面和组件从 miniapp/src 读取。安装、检查及构建时 scripts/assemble.mjs 自动同步业务源码和资源，生成目录列在 user-miniapp/.gitignore 中。修改页面时直接改对应的源文件，再重新执行构建。
- 个人中心通过底部标签进入赠送广场、申请、赠送和交接。二手交易有独立的商品、会话和订单导航，点击账号可回到用户中心。
- 真机需在微信后台配置 AppID 和可访问的 HTTPS 请求、上传和下载域名。按 user-miniapp/.env 中的格式在 .env.local 覆盖 VITE_USER_API、VITE_API_BASE、VITE_API_ORIGIN，前两项以 /api/v1 结尾，最后一项只写赠送服务根地址。三个服务内部地址由 CAMPUS_USER_URL、CAMPUS_TRADE_URL、CAMPUS_GIFT_URL 设置。内部密钥只放服务端。

## 接口联调

三套服务均读取同一个 Authorization 请求头。小程序保存原始 accessToken，发送时加 Bearer 前缀。交易和赠送后端向用户服务核验会话，获取用户编号、昵称、认证、角色和当前权限。前端提交的操作人编号不能代替登录凭证。退出、换密、冻结或撤销设备会话后，旧凭证不能继续请求受保护接口。

- 二手交易以 BUY、SELL、MESSAGE 检查操作权限。买家和卖家由业务记录决定，管理员由用户系统授权。联调模式拒绝演示身份登录和测试场景注入。原交易模块的消息、支付和投诉仍沿用其本地适配器。
- 赠送使用 GIFT 和 MESSAGE 校验参与资格。gift_account 保存业务外键及展示信息，账户访问时刷新。分配前按申请顺序重新核实资格。审核人读取统一的管理员状态。联调模式停用本地样例用户和赠送会话登录。
- 用户注销前，服务端调用交易和赠送的 /internal/closure/{uid}。配置 CAMPUS_RECYCLE_KEY 后还会检查回收申请和经办任务。未结束的意向、交易、申请、交接和在架物品阻止注销。任一已接入的业务服务离线时暂停注销。所有内部接口校验 X-Campus-Key，请在反向代理层仅放行小程序所需的公开接口。

## 复跑跨模块测试

只在本机专用测试库执行。脚本使用当前管理员账号创建两名学生及测试物品，会保留审核记录、商品和业务历史。另开终端，在仓库根目录设置与后端相同的 UM_ADMIN 和 UM_ADMIN_PASSWORD 后运行以下命令。

~~~sh
CAMPUS_TEST_DATA=1 python3 integration/smoke.py
~~~

脚本验证两个业务共用同一用户编号和昵称、认证前拒绝交易、管理员审核、本人越权审核被拒、申请赠品与提交购买意向、逐项撤回后恢复注销资格、单独限制赠送或购买、冻结和解除后旧令牌失效，以及退出登录后的跨模块撤权。错误的内部凭证应得到 403，旧演示身份入口应被禁用。

原有回归测试可分别在 user-management 和 backend 执行 mvn test。trade-backend 的 mvn test 使用 demo 迁移，需将 TRADE_DB_URL 指向另一份独立空库。
