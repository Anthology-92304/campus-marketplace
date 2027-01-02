# 成员 B · V0.3 本地适配

从 Phase 11 的 `620f490` 分支开发。旧版说明和验收数字保留在分隔线下方。当前入口见 [变更](docs/spec-v0.3-changes.md)、[测试](docs/spec-v0.3-tests.md)、[集成清单](docs/spec-v0.3-integration.md) 和 [31 项核对](docs/acceptance/checkpoints.md)。

沿用下文环境变量，使用独立 MySQL 空库或已备份的旧库副本。先停止旧实例，再按 demo 配置启动并检查 Flyway V1～V5。非 demo 只执行 V1、V4，须由小组提供公共依赖。保持 trade.jobs 开启以便重试。异议提交后立即暂停，案件可稍后关联，管理员受理不改变期限。以下冻结版中与此不同的时序仅作历史参考。

---

# campus-marketplace
校园二手物品交易与互助平台，提供二手交易、免费赠送和废旧物品回收服务。学生通过微信小程序使用，管理员和回收工作人员通过 Web 端管理。

## 成员 B · 二手交易子系统（Phase 11 冻结）

微信小程序和 H5 提供商品、意向、会话、订单、取消及履约异议页面。Spring Boot 服务使用本地演示适配器，所有付款均为模拟。请勿使用真实账户、真实凭证或团队生产库。

1. 按 [启动步骤](docs/trade.md) 建立独立 MySQL 测试库和演示库，完成 Maven 构建和前端依赖安装。
2. 启用 demo 后运行服务，从仓库根执行 node scripts/smoke.mjs，再运行 node scripts/fixture.mjs 生成会话和演示商品。
3. 导入 mini/dist/build/mp-weixin 或打开 H5。局域网调试需按实际环境指定 VITE_API_BASE。

[最终交付与集成](docs/final.md) · [API](docs/api.md) · [追踪矩阵](docs/matrix.md) · [30 项核对](docs/acceptance/checkpoints.md) · [文件清单](docs/files.md)
