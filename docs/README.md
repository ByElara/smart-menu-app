# 文档导航

先看[状态面板](../PROJECT_STATUS.md)，再按问题查证。历史报告中的“待验收”“待合并”只描述记录当时。

## 产品与研究

- V1.1 采用 [#23](https://github.com/ByElara/smart-menu-app/pull/23) 的[审阅目录](https://github.com/ByElara/smart-menu-app/tree/e16dc42bd1e715371690a7ed673a0af5940c1f16/docs/product/v1.1-reviewed)，[V1.1 PRD](https://github.com/ByElara/smart-menu-app/blob/e16dc42bd1e715371690a7ed673a0af5940c1f16/docs/product/v1.1-reviewed/01_完整PRD.md) · [原型](https://github.com/ByElara/smart-menu-app/blob/e16dc42bd1e715371690a7ed673a0af5940c1f16/docs/product/v1.1-reviewed/prototype/智能菜单APP_交互原型_V1.1.html) · [导出契约](https://github.com/ByElara/smart-menu-app/blob/e16dc42bd1e715371690a7ed673a0af5940c1f16/docs/product/v1.1-reviewed/03_数据与导出契约.md)。该草稿尚未合入 main。#22 已撤回，禁止作为研发依据。
- V1.0 [完整 PRD](../项目资料/智能识别菜单APP_立项与完整PRD_V1.0.md) 和 [HTML 原型](../项目资料/智能菜单APP_交互原型_V1.0.html) 保留作继承基线。
- [前三阶段研究及 REA](../前三阶段研究归档/) · [第四阶段](../项目资料/美团管家菜单识别第四阶段OCR与菜名价格配对机制研究.md) · [R1 客户端](research/platform-adaptation/) · [R2 字段](research/platform-adaptation/r2/) · [R3 渠道](research/platform-adaptation/r3/) · [人工核验表](research/platform-adaptation/r3/manual-verification-checklist.md)

## 工程、数据与验收

- [架构](engineering/02-technical-architecture.md) · [模型决策](architecture/ai-menu-semantic-model-decision-v1.0.md) · [Schema 基线](data/menu-schema-v1.0.md) · [实际迁移](../backend/src/main/resources/db/migration/)
- [测试集及授权记录](testing/gold-standard-v0.1/) · [合成夹具](testing/fixtures/) · [商品走查](testing/v1.1-central-products/) · [生命周期走查](testing/v1.1-menu-lifecycle/)
- [全部工程报告](engineering/) 按原编号保留。近期证据如下。

- [#24](https://github.com/ByElara/smart-menu-app/pull/24) [V1.1 首批多菜单归属、识别绑定与保存回读](../docs/engineering/27-v11-menu-task-ownership.md)
- [#25](https://github.com/ByElara/smart-menu-app/pull/25) [V1.1 阶段二中央商品、套餐加料与商品图片](../docs/engineering/28-v11-central-products.md)
- [#26](https://github.com/ByElara/smart-menu-app/pull/26) [V1.1 阶段二｜菜单与识别记录生命周期](../docs/engineering/29-v11-menu-lifecycle.md)
- [#27](https://github.com/ByElara/smart-menu-app/pull/27) [A12 千问异步传输失败诊断](../docs/engineering/30-v11-a12-qwen-diagnostics.md)
- [#28](https://github.com/ByElara/smart-menu-app/pull/28) [V1.1 A08：三平台选品、临时调价与导出前检查](../docs/engineering/31-v11-a08-platform-adaptation.md)

## 交付与治理

[历史交付](../交付资料库/项目交付版本总索引.md) · [目录与版本地图](repository/REPOSITORY_MAP.md) · [分支及 PR](repository/PR_BRANCH_INDEX.md) · [审计与问题](repository/REPOSITORY_AUDIT.md) · [Codex 接续](../AGENTS.md)
