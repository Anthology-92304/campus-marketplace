# 校园回收本地联调

当前跑通固定回收点的申请、受理、交接和确认，覆盖 UC-D01 至 UC-D05 的主要流程。微信小程序复用用户中心的账号和登录凭证。Web 工作台由回收服务直接提供。

## 启动

从仓库根目录分别打开终端。需要 JDK 17、Maven 3.9、Node.js 22 或更高版本。已生成 jar 时可跳过 Maven 构建。使用本机演示账号和虚构材料。

**先配置回收结清检查**。在 PowerShell 中运行一次 `[guid]::NewGuid().ToString('N')`，把生成的临时值分别粘贴到用户服务和回收服务终端的以下提示中。两个服务启动前都要设置同一个值。请勿把它写入小程序、仓库或截图。

~~~powershell
$env:CAMPUS_RECYCLE_KEY = Read-Host '回收联调临时密钥'
~~~

设置后，用户服务在查询注销资格和实际注销时都会检查回收申请和经办任务，回收服务离线或密钥不匹配时暂停注销。若服务地址变化，请在用户服务终端设置 CAMPUS_RECYCLE_URL，默认为 http://127.0.0.1:8083。仅联调原有三个模块时可不设 CAMPUS_RECYCLE_KEY，此时不检查回收业务。

**1. 用户服务**

若使用 [A、B、C 联调环境](weixin-integration.md)，重新构建用户服务，在启动脚本的终端设置上述变量后启动，复用 8081 服务并跳到第 2 步。单独联调回收时可以使用 PowerShell 启动本地用户库。

~~~powershell
Set-Location user-management
mvn -DskipTests package
$env:UM_ADMIN = 'admin@example.edu'
$env:UM_ADMIN_PASSWORD = (Get-Credential -UserName $env:UM_ADMIN -Message '首次创建管理员，请设置至少 8 位演示密码').GetNetworkCredential().Password
java -jar target/user-management-1.0.0.jar --spring.profiles.active=local
~~~

A 在本地模式首次创建管理员时给该账号分配 42 号点管理权限。已有管理员时沿用原账号，环境变量不会重置密码或补授点位权限。

**2. 回收服务与 Web 工作台**

~~~powershell
Set-Location recycle-backend
mvn package
java -jar target/recycle-backend-1.0.0.jar
~~~

访问 [本机回收工作台](http://127.0.0.1:8083/)。默认连接 http://127.0.0.1:8081，可用 CAMPUS_USER_URL 指定用户服务根地址。两个服务分别使用各自 data 目录中的 H2 数据库，保留或切换数据时需保持用户编号与回收记录对应。

**3. 统一微信小程序**

~~~powershell
Set-Location user-miniapp
npm ci
npm run check
npm run build:mp-weixin
~~~

在微信开发者工具中导入 user-miniapp/dist/build/mp-weixin，使用测试号，本机调试时勾选「不校验合法域名」。默认地址为 http://127.0.0.1:8083/api/v1/recycle，可在 user-miniapp/.env.local 设置 VITE_RECYCLE_API 后重建。默认配置仅供本机开发。回收页和图片的源文件在 recycle-miniapp/src，构建时自动复制到统一小程序。

## 演示步骤

1. 在小程序分别注册学生和工作人员两个账号，记下工作人员用户编号。学生提交校园认证。管理员从「进入用户管理」审核认证，把工作人员账号设为「回收工作人员」，再从「回收点授权」给该账号添加 42 号点授权。
2. 学生从「用户中心 → 校园回收」选择书刊纸品、图书馆回收点、未来时段，填写物品和数量。提交后可在「我的回收」查看或撤回待受理的申请。
3. 工作人员登录 Web，受理时核对日期和时段。一个时段有 3 个名额，受理成功才占用。拒绝时必须填写原因，写入 recycle_handling_record 的拒绝记录 note 字段。学生刷新后可以查看原因。
4. 经办人在「已预约」中开始交接，到「回收中」登记实收。可用申报 2 本、实收 1 本演示核对。演示环境允许提前开始交接。
5. 学生在「我的回收」刷新，核对无误后确认完成。工作人员刷新「已完成」查看结果。若实收有误，请先保留待确认状态，目前尚未接入投诉流程。

## 权限边界与后续范围

- D 每次办理都通过 A 的 GET /api/v1/me 获取当前用户和权限。工作人员须同时具有 RECYCLE_STAFF 和对应的有效 pointIds，不能经办自己的申请。已受理任务由原经办人登记，撤权后无法继续办理。当前未提供转派功能。
- 规约里由回收机构维护所属点位的人员授权。A 的 staff-grants 接口当前校验 ADMIN 和 um_point_admin 绑定关系。本次保留原接口及其权限检查，演示由具备该点管理权限的管理员配置。后续需对接机构身份和点位归属。点位地址、接收范围和时段维护是单独的业务。
- 目前提供固定点送达。上门服务、申请修改和图片、预约改约与取消、机构工作台、平台管理和投诉处理等尚未接入。

## 自动验证

两个 jar 均已构建后，在仓库根目录使用 Python 3.10 以上运行以下命令。

~~~sh
python integration/recycle_smoke.py
~~~

脚本使用随机本机端口、独立临时密钥和内存数据库，退出时关闭服务。覆盖校园认证、跨点拦截、撤回、拒绝原因、重复请求、并发预约、实收时间、本人确认、撤权、退出登录和注销结清检查。
