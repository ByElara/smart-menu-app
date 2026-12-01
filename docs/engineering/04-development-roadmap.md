# 研发实施计划

本轮完成核查与设计，以下是下一轮获准后启动的实施序列。目录和接口为工程设计候选。

| 阶段 | 建议目录与任务 | 前置依赖 | 验收 |
|---|---|---|---|
| 0 工程启动 | `android/` 原生空壳，`backend/` 健康检查，`backend/src/main/resources/db/migration/` 初始迁移，`contracts/` OpenAPI，版本锁和 CI | SDK、JDK、真机、Git 远端、可运行 PostgreSQL | 可复现构建、签名测试 APK、健康检查、迁移从空库成功 |
| 1 核心 Android APP 基础 | `android/app` 与 capture/merchant/menu 功能，后端 identity/merchants/media/menu、私有文件适配、任务表；按 Schema 建立分类、菜品、基础 SKU、草稿与版本 | PRD、原型与 Schema 已齐；正式登录方式待确认 | 选店采集多图，上传可恢复、租户隔离；可保存缺价菜品为中央草稿或待补充 |
| 2 识别与校对 | recognition/review 模块、本地测试夹具、真实服务适配、第四阶段的原文几何与配对评测 | 服务和外传权限获批后接真实模块；人工标注样本 | 多图部分失败可恢复；错误可定位；校对留痕；真实 OCR 指标分别验收 |
| 3 中央菜单完善 | 按 Schema 完善可组合销售规则、人工确认 SKU、关联检查及导入修订 | 核心菜单与识别候选契约 | 候选原文和来源可回查；缺价可补；归档保留平台映射、在售状态和历史 |
| 4 美团适配和发布 | meituan/publishing，平台配置表、批次/项/尝试表，状态对账及接口合同测试 | 官方文档、实际授权、试点店和测试条件 | 真实商品能创建、查询与修改；部分失败可修复；未确认超时不会再创建 |
| 5 小餐馆试点 | 真机端到端、弱网、重启与重复发布故障注入，签名和发布交付 | 已授权试点、前阶段通过、隐私与运维决策 | 可安装、完整跑通采集到真实美团发布；记录实际节省的耗时、步骤和错误率 |

阶段 0 可先独立进行。阶段 1–3 共用身份、媒体和中央 Schema 契约，识别接口与平台接口可分别用明示测试数据开发。阶段 4 的真实验收有外部授权依赖。任何测试环境的成功只进入测试报告，真实发布需平台返回并完成查询核验。测试分层为金额/校验单测、API/适配器合同、数据库与任务状态集成、Android 真机和授权试点验收。工期在原型及权限到位后按依赖估算。

## OCR 接入当前边界

阶段 2 已具备合成夹具、按页恢复、校对、补录和确认入库。本地 PaddleOCR 已用合成图验证 Android 闭环，PR #7 已合入主分支。Qwen V0.1 接收 OCR 文字、预览坐标和置信度，后端校验 JSON Object，失败使用既有规则。PR #9 已以普通 Merge Commit 合并至 [`489e36b`](https://github.com/ByElara/smart-menu-app/commit/489e36b36eca11d04b08a32ba1c5968efe85d051)。[本地 OCR](16-paddleocr-local-v0.1.md) · [语义验收](18-qwen-semantic-integration-v0.1.md)

阶段 3 的固定价、多规格、称重及组合销售编辑已随 PR #8 合入主分支。后续平台模拟或正式适配应核对线上份量、独立售价和可用关系。正式发布仍以美团授权和实测为准。[规则验收](17-central-menu-sales-rules-v0.1.md)

## 下一阶段的 Android 面试 Demo

当前目标为等级二。保留图片采集、本地 OCR、AI 菜单语义理解、人工校对、中央菜单与平台适配入口的完整演示路径。V1 仅实际适配美团外卖，京东秒送和淘宝闪购暂缓并保留入口，美团点餐小程序为 V2，支付宝点餐小程序已放弃。正式发布与试点保留在后续路线中。

真实 Qwen 首次单页结果与回退保存在 [PR #12](https://github.com/ByElara/smart-menu-app/pull/12)。[PR #13](https://github.com/ByElara/smart-menu-app/pull/13) 合并后，第二次单页真实 `RecognitionTask` 已通过契约校验，五道候选、价格证据、缺价与 Android 校对来源均已复核。默认语义关闭状态已恢复。多页、复杂销售规则和真实样本的模型表现另行验收，真实样本先取得授权。[凭证和启动命令](20-local-and-cloud-secret-configuration-v0.1.md) · [单页复验报告](23-qwen-live-api-single-page-v0.1.1.md)

在隔离数据副本上，复用已归档的真实候选完整验证了 Android 校对、批量确认、中央菜单新增、缺价保留及重放保护。任何正式发布仍按平台授权与实测要求单独验收。[中央菜单入库验证](24-qwen-review-central-closure-v0.1.md)
