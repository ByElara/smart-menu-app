# 智能识别菜单 APP · 状态面板

2026-12-13 核对 · Android 商家菜单工具 · 产品 V1.1 · 阶段四

**[V1.1-PLAN-02](docs/roadmap/V1.1-PLAN-02.md) 第二版及补充记录已由项目负责人批准、已冻结。** A09 与 A09-R1 已通过本地验收，[PR #30](https://github.com/ByElara/smart-menu-app/pull/30) 已合并 main。三平台可生成并保存人工参考文件，官方平台导入兼容性尚未验证。首次实现提交 [205bb274](https://github.com/ByElara/smart-menu-app/commit/205bb2742c4fb0e5fc4cccec12cf2051d1597436)。

**下一研发阶段为 A10（退出保护与临时资源生命周期管理）。** A10 尚未获得独立开发授权，未启动。DEC-01 至 DEC-03 待负责人决策。

| 基线 | 已核实记录 |
| --- | --- |
| main | 正式代码基线 [a476bfc15f6709243a8d52350bf27cd243a4a74c](https://github.com/ByElara/smart-menu-app/commit/a476bfc15f6709243a8d52350bf27cd243a4a74c)，含 #29 仓库治理及 #30 A09 合并 |
| 最近已合入工程变更 | [PR #30](https://github.com/ByElara/smart-menu-app/pull/30) 于北京时间 2026-12-13 合并，[a476bfc](https://github.com/ByElara/smart-menu-app/commit/a476bfc15f6709243a8d52350bf27cd243a4a74c) |
| 数据库 | [Flyway V1–V16](backend/src/main/resources/db/migration/)，V13 归属、V14 商品、V15 生命周期、V16 历史保留。A09 无新增迁移，此处为源码版本，未连接运行库 |
| 产品与安装包 | [V1.1 PRD](https://github.com/ByElara/smart-menu-app/blob/e16dc42bd1e715371690a7ed673a0af5940c1f16/docs/product/v1.1-reviewed/01_完整PRD.md) · [原型](https://github.com/ByElara/smart-menu-app/blob/e16dc42bd1e715371690a7ed673a0af5940c1f16/docs/product/v1.1-reviewed/prototype/智能菜单APP_交互原型_V1.1.html) · [导出契约](https://github.com/ByElara/smart-menu-app/blob/e16dc42bd1e715371690a7ed673a0af5940c1f16/docs/product/v1.1-reviewed/03_数据与导出契约.md)，来自 [#23](https://github.com/ByElara/smart-menu-app/pull/23) 审阅分支。阶段二归档 APK 0.1.0 / 1，与产品版本分列 |

## 已完成及验收范围

前期完成采集恢复、OCR、人工校对和中央菜单基础能力。[R1–R3](docs/research/platform-adaptation/) 研究覆盖客户端线索、数据结构和导入渠道。下表引用原报告，测试数量为各轮结果，不累加。

| PR / 已实现 | 已构建 | 已测试 | 负责人验收 | 合入 main | GitHub 发布 |
| --- | --- | --- | --- | --- | --- |
| [#24](https://github.com/ByElara/smart-menu-app/pull/24) [报告 27](docs/engineering/27-v11-menu-task-ownership.md) 多菜单、任务归属与分批保存 | Debug / Release | 60 项，合成夹具 | 阶段二通过 | [9f2f8e4b](https://github.com/ByElara/smart-menu-app/commit/9f2f8e4bb686428a0cc16e490fd498251469a6cb) | 预发行 |
| [#25](https://github.com/ByElara/smart-menu-app/pull/25) [报告 28](docs/engineering/28-v11-central-products.md) 中央商品、SKU、套餐、图片 | Debug / Release | 63 项，合成商品 | 阶段二通过 | [e9ad9472](https://github.com/ByElara/smart-menu-app/commit/e9ad94725a83b6709a77c785aaef0fa326c2991e) | 预发行 |
| [#26](https://github.com/ByElara/smart-menu-app/pull/26) [报告 29](docs/engineering/29-v11-menu-lifecycle.md) 复制、删除与最近八次记录 | Debug / Release | 65 项，合成库 | 阶段二通过 | [860944d3](https://github.com/ByElara/smart-menu-app/commit/860944d36e7069eb59935ac78d8b34531c473f84) | 预发行 |
| [#27](https://github.com/ByElara/smart-menu-app/pull/27) [报告 30](docs/engineering/30-v11-a12-qwen-diagnostics.md) A12 真机识别与规格校对 | Debug | 后端 66 项，真机真实千问出候选 | 校对界面通过，预览补价保存已核 | [120a03cb](https://github.com/ByElara/smart-menu-app/commit/120a03cbb3a7b2e84aca7203ecf2db832d93508e) | 未见独立 Release |
| [#28](https://github.com/ByElara/smart-menu-app/pull/28) [报告 31](docs/engineering/31-v11-a08-platform-adaptation.md) A08 三平台选品、调价与检查 | Debug / unsigned Release | 模拟器合成菜单，中央数据复读一致 | 通过，含两项修订 | [00d2e065](https://github.com/ByElara/smart-menu-app/commit/00d2e0650aa8a5e1d12cac38eb0e99157708d287) | 未见独立 Release |
| [报告 32](docs/engineering/32-v11-a09-reference-export.md) A09 参考导出、R1 一加兼容修复 | Debug PASS | 历史自动化 19/19 PASS，本次 21/21 PASS，三平台真机、中央菜单保护、一加自带阅读器与 WPS 均 PASS | 最终验收 PASS | #30 已合并 main | 未发布 |

## 交接与待验收

- **下一项** A10 未启动，待独立开发授权。继续依据 [#23 资料](https://github.com/ByElara/smart-menu-app/tree/e16dc42bd1e715371690a7ed673a0af5940c1f16/docs/product/v1.1-reviewed) 核对范围。
- **测试边界** A12 原任务 6 条已存、1 条待确认。另一次预览补价保存和后端重启回读有记录，未重复调用模型。SQL NULL 由独立集成测试覆盖。A08 未调用真实平台，官方模板、账号适用性及真实导入均未验证。
- **仓库公开性** 仓库公开性已经由负责人确认，长期保持 Public，无需修改。
- **已知问题** A08 曾发生回环读取失败，重试成功，修订版未复现，原因未定。历史本地链接缺失情况见[审计](docs/repository/REPOSITORY_AUDIT.md)。
- **待决** [五个开放 PR](docs/repository/PR_BRANCH_INDEX.md) 独立审阅。#22 作废，禁止作为研发依据。旧阶段逐项记录见[原状态快照](https://github.com/ByElara/smart-menu-app/blob/97b1b7570990614b83e6063e1902752d74a64f6f/PROJECT_STATUS.md)、[变更日志](CHANGELOG.md)和[交付索引](交付资料库/项目交付版本总索引.md)。
