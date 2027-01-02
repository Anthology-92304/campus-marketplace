# 独立验收入口

本目录为历史证据。当前结论见 [冻结报告](../final.md) 及 [冻结核对](checkpoints.md)。历史日志和截图随评审包分发，旧 MANIFEST、git.txt 不再作为当前清单。

先读 [总结](summary.md)，再核对 [九组问题](defects.md)、[用例及操作步骤](trace.md)、[30 个检查点](checkpoints.md) 和 [79 项测试](tests.md)。原始方法定位至 backend/src/test/java/campus/trade。构建、界面证据、复现失败和通过日志均在 evidence 目录。源码变更见 changes.md。git.txt 描述本地未提交工作区，不含本机编辑器目录内容。

规约已按小组审定原件使用。原型与其他成员的设计资料均留在团队目录。验收用单独 MySQL 实例和演示渠道，服务配置只引用环境变量。数据库和渠道操作故障夹具需要专用空库。日志包含首次失败及最终成功的不同轮次，最终以 package8.log 和两份 Surefire 报告为准。
