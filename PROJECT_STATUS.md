# 智能识别菜单 APP 项目状态

2026-12-05（北京时间），V1.1 阶段四 A08 三平台选品、临时调价和导出前检查已完成。工程自测通过、负责人验收通过、待归档。隔离菜单的价格、分类关系和空价 SKU 前后一致。见[工程报告 31](docs/engineering/31-v11-a08-platform-adaptation.md)。

最近更新于 2026-12-05（北京时间）。GitHub 的 [`main`](https://github.com/ByElara/smart-menu-app/tree/main) 和对应 Releases 是正式主档案。状态文件随每轮交付更新。

## 项目和版本

2026-12-05（北京时间），阶段二验收通过并按 #24 → #25 → #26 普通合并，合并提交分别为 `9f2f8e4bb686428a0cc16e490fd498251469a6cb`、`e9ad94725a83b6709a77c785aaef0fa326c2991e`、`860944d36e7069eb59935ac78d8b34531c473f84`。合并结果与 #26 已复核文件树一致。Flyway V1–V12 未改，新增 V13–V16。沿用 60、63、65 项工程测试及负责人验收记录。 A12 真机专项进入只读诊断阶段。

2026-12-04，V1.1 生命周期批次完成菜单复制、删除与最近八次识别记录清理。Flyway V15–V16、后端 65 项、Android Debug 和 Release、合成库升级与模拟器走查通过。负责人于 2026-12-05 确认验收通过并合入 main。PR #26 依赖 PR #25、#24。[工程报告 29](docs/engineering/29-v11-menu-lifecycle.md) · [PR #26](https://github.com/ByElara/smart-menu-app/pull/26)

2026-12-04，V1.1 阶段二中央商品批次在 PR #25 实现，依赖已验收并合并的 PR #24。复用 V12 多分类，新增 Flyway V14 以补齐默认 SKU、商品主附图和套餐加料。后端 63 项、Android Debug 与 Release、Android 36 逐屏及合成旧库升级、重启回读通过。2026-12-05 模拟器负责人验收通过并合入 main。验收源码 `387ec73`。[工程报告 28](docs/engineering/28-v11-central-products.md) · [研发 PR #25](https://github.com/ByElara/smart-menu-app/pull/25) · [预发行](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-04-v11-central-products)

2026-12-04，V1.1 首批多菜单、识别归属与回读已在研发分支实现，Flyway V13、后端 60 项、合成 V12 数据升级和 Android 36 模拟器回读通过，Android Debug 与 Release 已构建。负责人已反馈页面可打开、流程顺畅，手动新增输入问题已记录。负责人两次单项保存及重启回读已通过，工程 PR 已合入 main。A12 真机实拍仍待复验。[工程报告 27](docs/engineering/27-v11-menu-task-ownership.md) · [研发 PR #24](https://github.com/ByElara/smart-menu-app/pull/24) · [预发行](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-04-v11-menu-task-ownership)

2026-12-03，V1.1 三平台定向研究已完成 R1 和 R2。[PR #19](https://github.com/ByElara/smart-menu-app/pull/19) 与 [PR #20](https://github.com/ByElara/smart-menu-app/pull/20) 均已合入 main，R2 归档为 `705daa5`。R3 已完成公开渠道、文件模板线索、商家权限与结果的资料核查，研究交付待负责人审核。三平台目标餐饮商品导入模板及真实回执待获准账号验证。V1.1 无授权格式转换与文件导出为确定需求，当前可设计人工参考文件，官方模板兼容待验证。[R3 研究总览](docs/research/platform-adaptation/r3/README.md)

2026-12-02，[PR #18](https://github.com/ByElara/smart-menu-app/pull/18) 经负责人验收，以 [`ae32e0c`](https://github.com/ByElara/smart-menu-app/commit/ae32e0cbdbc76dcd83559feda828a3433da605da) 合入 `main`。最终验收提交为 `5a680b5`，`ae32e0c` 为当前主线业务基线。隔离库 Flyway V1–V12、后端 58 项及 Android Debug 构建通过。本次合并未对真实业务数据库执行 V12。原验收库只读确认仍有 86 道菜、5 条分类关系。Android 16 分类设备证据沿用原合成验收。[工程报告 26](docs/engineering/26-bulk-product-categories-v0.1.md#主线整合与验收准备)

2026-12-02，[PR #17](https://github.com/ByElara/smart-menu-app/pull/17) 已由负责人验收并以 [`cacb25a`](https://github.com/ByElara/smart-menu-app/commit/cacb25ac040f653e02b7e79636ecba9dec3d5f10) 合入 `main`。最终验收提交 [`bfee28a`](https://github.com/ByElara/smart-menu-app/commit/bfee28aab661dc81caa35428d5e3657aa2a41df4) 对应后端 54 项、OCR 9 项及真实本地模型的合成图复验。Flyway V11 随主线保留。历史 APK 和验收 ZIP 均对应交付提交 `585e162`。[工程报告 25](docs/engineering/25-bulk-review-product-details-v0.1.md#pr-17-合并记录)

帮助小餐馆商家将实体菜单图片转成可校对的中央菜品和规格，后续按商家确认的配置发布到美团外卖。产品当前为 **V1.0，Android only**。本轮归档 APK 的 Android `versionName=0.1.0`、`versionCode=1`，各轮由 Git 提交、标签和文件 SHA-256 区分。

- 本地 PaddleOCR V0.1 已完成真实模型接入和合成菜单 Android 端到端验证，[PR #7](https://github.com/ByElara/smart-menu-app/pull/7) 已通过验收并合入 `main`，合并提交为 [`037fb7c`](https://github.com/ByElara/smart-menu-app/commit/037fb7c3afb1dd3dcbd8371c1cdbfd079c21f609)。[验收报告](docs/engineering/16-paddleocr-local-v0.1.md)
- 中央菜单特殊销售规则 V0.1 已通过 [PR #8](https://github.com/ByElara/smart-menu-app/pull/8) 合入 `main`，合并提交为 [`fb82d60`](https://github.com/ByElara/smart-menu-app/commit/fb82d600953e4504159e26a70184ee0841c118cd)。称重、套餐、自选和加料组合编辑及重启回读已验证。[工程验收报告](docs/engineering/17-central-menu-sales-rules-v0.1.md)
- [PR #9](https://github.com/ByElara/smart-menu-app/pull/9) 的 Qwen 菜单语义校对、套餐 SKU、关系证据及加料关联生命周期经负责人批准，于 2026-12-01 以普通 Merge Commit 合入 `main`，合并提交为 [`489e36b`](https://github.com/ByElara/smart-menu-app/commit/489e36b36eca11d04b08a32ba1c5968efe85d051)。[关系校对报告](docs/engineering/18-qwen-semantic-integration-v0.1.md#pr-9-验收修正) · [生命周期修复报告](docs/engineering/18-qwen-semantic-integration-v0.1.md#pr-9-加料关联生命周期修复)
- 当前交付目标为等级二 Android 面试 Demo。第一次真实 Qwen 单页请求被语义契约拒绝并回退，[PR #12](https://github.com/ByElara/smart-menu-app/pull/12) 保留原证据。[PR #13](https://github.com/ByElara/smart-menu-app/pull/13) 合并 V0.1.1 后，第二次真实请求成功通过语义契约，Android 展示五道正确候选。合成单页实测通过，语义已恢复默认关闭。[实测报告](docs/engineering/23-qwen-live-api-single-page-v0.1.1.md)
- Windows 凭证管理 V0.1 已随 [PR #11](https://github.com/ByElara/smart-menu-app/pull/11) 合入 `main`。正式条目可用，语义默认关闭，未来云端沿用同名环境变量。[本地与云端凭证](docs/engineering/20-local-and-cloud-secret-configuration-v0.1.md)
- 第四阶段第三轮「菜单识别与人工校对」的源码检查点为 [`9f2858b`](https://github.com/ByElara/smart-menu-app/commit/9f2858b)，交付记录提交为 [`312c189`](https://github.com/ByElara/smart-menu-app/commit/312c189)。
- 第五阶段第一轮「人工复核结果结构化」的 12 张候选图选区对照、结构校验和原始表已通过 [PR #5](https://github.com/ByElara/smart-menu-app/pull/5) 合并，开发基线为 `864d952`。[逐图对照报告](docs/testing/gold-standard-v0.1/manual-review-reconciliation-v0.1.md)
- OCR 接入与识别闭环第一轮及 Flyway V8 验收修正已通过 [PR #6](https://github.com/ByElara/smart-menu-app/pull/6) 合并，基线为 `4d8b7af`。[工程验收报告](docs/engineering/15-ocr-integration-and-menu-closure.md)
- 仓库完整性审计已完成。[PR #1](https://github.com/ByElara/smart-menu-app/pull/1) 于 2026-11-28 合并至 `main`，Merge Commit 为 [`4ba620396a08841f9b566e1eb28bd2bac1310cb1`](https://github.com/ByElara/smart-menu-app/commit/4ba620396a08841f9b566e1eb28bd2bac1310cb1)。
- [Menu Schema V1.0](docs/data/menu-schema-v1.0.md)继续作为中央菜单基线。Flyway V9 保存计量线上售卖单位，V10 保存语义尝试和 OCR 校正坐标。[迁移 SQL](backend/src/main/resources/db/migration/) · [语义验收](docs/engineering/18-qwen-semantic-integration-v0.1.md)

## 产品核心约束

| 项目 | V1.0 范围 |
|---|---|
| 产品形态 | 独立 AI 菜单上传工具 |
| 核心架构 | 中央菜单 + 平台独立配置。中央菜品数据与平台发布配置分别维护 |
| V1 客户端 | Android |
| V1 实际适配 | 仅美团外卖 |
| 京东秒送 | 暂缓，仅保留适配入口 |
| 淘宝闪购 | 暂缓，仅保留适配入口 |
| 美团点餐小程序 | V2 |
| 支付宝点餐小程序 | 不纳入 |

真实 OCR 与美团外卖正式发布分别取得相应服务授权，完成各自的实际服务测试并通过验收后，方可正式启用。

## 阶段和验收状态

| 模块 | 开发和构建 | 测试状态 | 验收与授权状态 | 依据 |
|---|---|---|---|---|
| 后端、PostgreSQL、Flyway | 已开发、已构建 | 已测试本地健康接口及空库 V1 迁移 | 已验收本地运行 | [后端实测](docs/engineering/08-minimal-runtime-smoke-test.md) |
| Android 最小工程 | 已开发、已构建 | 已测试 Pixel 7 API 36 安装、重启、健康检查和断线提示 | 已验收模拟器运行 | [Android 验收](docs/engineering/10-android-environment-verification.md) |
| 中央菜单第一轮 | 已开发、已构建 | 后端 10 项通过。多规格、无价草稿和重启保留在模拟器已测 | 项目负责人已验收 | [中央菜单验收](docs/engineering/11-central-menu-round-one.md) |
| 多图采集、可恢复导入 | 已开发、已构建 | 后端 13 项通过。多图采集、上传部分失败和恢复在模拟器已测 | 项目负责人已验收 | [图片导入验收](docs/engineering/12-image-capture-import-session.md) |
| `RecognitionTask`、任务编排、候选配对和人工校对 | 已开发、Debug 与 Release 已构建 | 后端 18 项通过。通过明确标记的合成夹具验证部分失败重试、校对恢复、候选确认和中央菜单入库 | 项目负责人已验收夹具覆盖的工程流程 | [识别与校对报告](docs/engineering/13-ai-menu-recognition-and-review.md) |
| OCR 接入与识别闭环第一轮 | 复用 Provider、识别任务和校对页，新增失败恢复、按页补录及确认套餐与自选加料。V8 已补齐四张表的统一元数据 | 修正后 21 项后端测试通过，V1–V8 空库迁移成功。重建 Android Debug 和 Release，Release Lint 有 10 条基线警告。Pixel 7 合成夹具结果沿用首次交付 | 合成夹具交付待重新验收，真实 OCR 待批准 | [闭环验收](docs/engineering/15-ocr-integration-and-menu-closure.md) |
| 真实菜单测试集 Gold Standard V0.1 | 12 张候选图的第一轮人工选区复核已收齐，独立 JSON 保存 52 条原表记录和补充证据 | 12 张原图 SHA-256、JSON 结构及实体引用已核验 | 复核归档已合并。12 份原始标注仍为 `draft / unverified / partial`。图片使用授权待审批 | [逐图对照报告](docs/testing/gold-standard-v0.1/manual-review-reconciliation-v0.1.md) · [结构化结果](docs/testing/gold-standard-v0.1/manual-review-reconciliation-v0.1.json) |
| 本地真实 OCR | PaddleOCR 3.7.0 与 PP-OCRv6 medium CPU 已接入现有 Provider 接口 | 两张合成图真实推理与坐标核验通过。Pixel 7 实测人工校对并保存两个菜品，其中一项保留 NULL 金额 | 合成菜单演示已验收并合并。真实菜单使用待授权 | [本地演示验收](docs/engineering/16-paddleocr-local-v0.1.md) |
| 云 OCR 服务 | 候选与接口对比已归档，接入暂缓 | 真实样本及云服务指标尚未评估 | 服务商、预算、样本外发和联调均待审批 | [审批材料与评估设计](docs/engineering/13-ai-menu-recognition-and-review.md#评估设计与批准材料) |
| 中央菜单特殊销售规则 | 新增称重份量与售价确认、套餐组成及替换、自选和加料编辑。识别确认入库沿用原流程 | 后端 24 项通过，Debug 和 Release 已构建。Pixel 7 已实测四个菜品保存和重启回读 | PR #8 已合并 | [规则验收](docs/engineering/17-central-menu-sales-rules-v0.1.md) |
| 菜单语义理解 | 已接入默认关闭的 Qwen3.7-Flash Provider 和本地合成夹具。校对支持加料归属与解除、套餐组成 SKU 和关系证据 | 首次真实单页回退。V0.1.1 在第二次真实单页请求通过契约校验，Pixel 7 校对页和重启回读通过 | PR #13 已合并。真实单页实测通过，交付证据待审阅。真实商家文本外发另行授权 | [修复报告](docs/engineering/22-qwen-semantic-contract-fix-v0.1.1.md) · [真实单页实测](docs/engineering/23-qwen-live-api-single-page-v0.1.1.md) |
| 美团外卖正式发布 | 正式发布能力尚未完成 | 端到端发布、部分成功处理和安全重试待测试 | 美团外卖平台待授权，正式发布待验收 | [工程待确认项](docs/engineering/05-open-issues.md) |

工程流程的验收结论来自项目负责人本次确认，测试依据来自原始报告、Git 和 Release 证据。历史预发行版继续保留原状态，当前无正式生产发行版。后端测试数量来自各轮 XML，Android 功能结果来自 Pixel 7 模拟器。Android JVM 测试任务记录为 `NO-SOURCE`，重建归档 APK 的设备复验仍待执行。

## 待审批、已知边界与下一步

- V1.0 遗留待验收事项为 Android 真机拍照完整闭环，包括实际相机拍摄、本地 PaddleOCR、负责人校对保存及重启回读。[无价行复验](docs/engineering/25-bulk-review-product-details-v0.1.md#pr-17-无价行几何判定复验)
- 真实菜单清点 v0.1 已通过 [PR #3](https://github.com/ByElara/smart-menu-app/pull/3) 合并。21 个编号样本目录共 37 张原图，按文件字节去重为 35 张，排除已确认近重复后为 34 张。全部图片仍在本地，来源及使用授权待确认。[清点报告](docs/testing/menu-dataset-inventory-v0.1.md) · [逐图清单](docs/testing/menu-dataset-inventory-v0.1.csv)
- 人工标准测试集 v0.1 的 12 张图选区预标注已通过 [PR #4](https://github.com/ByElara/smart-menu-app/pull/4) 合并。原始草稿保留 112 个文字区域和 49 个价格候选。授权台账覆盖 37 张，云 OCR 发送许可均未开通。[标注规范](docs/testing/menu-gold-standard-annotation-v0.1.md) · [草稿和核验](docs/testing/gold-standard-v0.1/README.md) · [授权登记](docs/testing/dataset-permission-ledger.csv)
- 等待项目负责人确认 OCR 服务商、预算、可用样本和授权范围。批准后再用有权样本评估中文小字、多栏、价格单位、折行及现场拍摄质量，并分别记录字符识别和配对指标。
- 中央称重规则独立保存线上售卖单位。识别校对中其他场景的独立销售单位沿用原有审计范围。生产身份、Android Release 服务连接和真实菜单样本使用仍待处理。
- Gold Standard V0.1 本轮选区追问已收齐。整页未覆盖内容和云 OCR 使用授权分别管理。
- 校对页在设备已有原图时支持预览和按页手工补录。远端补图、坐标叠加和同名合并待完善。
- 美团外卖正式接口申请和发布验收按产品计划单独推进。
- [审计报告](docs/engineering/14-github-repository-integrity-audit.md)记录分支保护、自动化与历史证据缺口。[变更日志](CHANGELOG.md)和[阶段追溯表](交付资料库/项目交付版本总索引.md#阶段版本追溯)提供版本入口。
