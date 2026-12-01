# 第五阶段第二轮验收材料

Qwen 菜单语义理解 V0.1，状态为待项目负责人验收。以下记录截至 2026-11-30，供审核人依据代码、测试与运行证据给出结论。

PR #9 的加料关联、套餐组成 SKU 及关系线索复验使用本轮更新后的报告和证据。下文记录首次交付。[验收修正](18-qwen-semantic-integration-v0.1.md#pr-9-验收修正) · [修正预发行](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-01-qwen-semantic-review-relations-v0.1)

- 审查 [PR #9](https://github.com/ByElara/smart-menu-app/pull/9) 和[变更清单](https://github.com/ByElara/smart-menu-app/pull/9/files)。构建和设备验收所对应的实现提交为 [`764531eab9ceae7750e8b5b6d97353f2cc92cb1f`](https://github.com/ByElara/smart-menu-app/commit/764531eab9ceae7750e8b5b6d97353f2cc92cb1f)。
- [工程验收报告](18-qwen-semantic-integration-v0.1.md)包括完整流程、JSON 契约示例、后端环境变量和单张合成图联调步骤。
- [预发行附件](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-11-30-qwen-menu-semantic-v0.1)保存无联调凭证的 Debug APK 与证据 ZIP。两个附件均已下载并核对 SHA-256。预发行对应上面的实现提交。

## 最终开发汇报

Qwen3.7-Flash Provider 已接入现有 RecognitionTask。PaddleOCR 识别后先保存原文和稳定的区域引用，随后由后端在数据库事务外发起语义请求。指定快照为 `qwen3.7-flash-2026-07-15`，使用 JSON Object 和严格的本地契约校验。模型提供文本区域之间的关系，后端从 OCR 原文提取金额和计价单位。人工确认是中央菜单入库的必要步骤。

Pixel 7 Android 16 实际用本地 PaddleOCR 识别两页合成图，共得到 25 个文字区块。语义夹具产生 8 个候选。人工将排骨改价为 39 元、确认饺子 18 元和 28 元的两个规格、将无价菜以 SQL `NULL` 存为草稿。三道菜在冷启动后均可读回。语义未启用及夹具故障回退均在设备实测。共享 OCR 实例首轮超时后，使用独立预热实例重试成功。模拟器联调时限为 70 秒，默认仍为 30 秒。

后端 32 项全过、0 跳过，JAR 构建通过。PostgreSQL V1–V10 空库迁移及 V9 演示库副本升级通过。Android Debug 与未签名 Release 构建通过，Release Lint 为 0 错误、10 条既有警告。以上测试来自本机。

## 逐项验收依据

下表中的证据路径位于预发行的证据 ZIP 内。

| 审查项 | 代码与证据 | 已观察到的结果与验收边界 |
|---|---|---|
| 接入 PaddleOCR 识别任务 | [RecognitionWorker.runOnce](https://github.com/ByElara/smart-menu-app/blob/764531eab9ceae7750e8b5b6d97353f2cc92cb1f/backend/src/main/kotlin/com/menuapp/backend/recognition/RecognitionWorker.kt#L33)、[RecognitionTasks.prepareSemantic](https://github.com/ByElara/smart-menu-app/blob/764531eab9ceae7750e8b5b6d97353f2cc92cb1f/backend/src/main/kotlin/com/menuapp/backend/recognition/RecognitionTasks.kt#L210)、`results/paddle-health.json` | 现有多页任务先提交 OCR 证据再执行语义阶段。 |
| OCR、语义、人工校对和入库 | [RecognitionReview.save](https://github.com/ByElara/smart-menu-app/blob/764531eab9ceae7750e8b5b6d97353f2cc92cb1f/backend/src/main/kotlin/com/menuapp/backend/recognition/RecognitionReview.kt#L107)、`logs/device-run.log`、`results/central-proof.json`、`screenshots/01-fixture-source.png` 至 `04-reopened-central.png` | 真实本地 OCR、夹具语义与人工入库已实测。真实百炼服务闭环待验证。 |
| 菜名、价格、规格、套餐和加料的映射 | [普通、双栏、规格与称重测试](https://github.com/ByElara/smart-menu-app/blob/764531eab9ceae7750e8b5b6d97353f2cc92cb1f/backend/src/test/kotlin/com/menuapp/backend/recognition/SemanticContractTest.kt#L39)、[套餐替换及选项测试](https://github.com/ByElara/smart-menu-app/blob/764531eab9ceae7750e8b5b6d97353f2cc92cb1f/backend/src/test/kotlin/com/menuapp/backend/recognition/SemanticContractTest.kt#L65)、`synthetic/semantic-success.json` | 设备实测菜名和价格编辑及两个规格入库。套餐、替换、锅底和加料的证据映射由本地契约测试验证，替换作为待复核线索保留。 |
| JSON 校验、价格证据及不确定性 | [SemanticContract](https://github.com/ByElara/smart-menu-app/blob/764531eab9ceae7750e8b5b6d97353f2cc92cb1f/backend/src/main/kotlin/com/menuapp/backend/recognition/SemanticContract.kt#L46)、[无效 JSON 与区域引用测试](https://github.com/ByElara/smart-menu-app/blob/764531eab9ceae7750e8b5b6d97353f2cc92cb1f/backend/src/test/kotlin/com/menuapp/backend/recognition/SemanticContractTest.kt#L87) | 无效 JSON、额外金额字段、未授权及外页区域被拒绝。缺价、裸价或缺加价证据保留为空。称重价为参考价候选。 |
| 本地规则回退 | [中断恢复集成测试](https://github.com/ByElara/smart-menu-app/blob/764531eab9ceae7750e8b5b6d97353f2cc92cb1f/backend/src/test/kotlin/com/menuapp/backend/menu/MenuIntegrationTest.kt#L797)、`results/semantic-audit.json`、`screenshots/05-disabled-rules.png` 与 `06-fixture-fallback.png` | 禁用和夹具故障时均生成可校对的本地候选。中断恢复沿用已有区域。 |
| API Key 与数据授权 | [请求及错误净化测试](https://github.com/ByElara/smart-menu-app/blob/764531eab9ceae7750e8b5b6d97353f2cc92cb1f/backend/src/test/kotlin/com/menuapp/backend/recognition/SemanticContractTest.kt#L103)、[授权门槛测试](https://github.com/ByElara/smart-menu-app/blob/764531eab9ceae7750e8b5b6d97353f2cc92cb1f/backend/src/test/kotlin/com/menuapp/backend/recognition/SemanticContractTest.kt#L157)、`results/apk-verification.json` | 百炼密钥由后端当前进程读取，开关默认关闭，外发需图片哈希获批。真云用量及费用为零。本轮验证只用了合成菜单。 |
| 数据库、后端与 Android 测试 | [Flyway V10](https://github.com/ByElara/smart-menu-app/blob/764531eab9ceae7750e8b5b6d97353f2cc92cb1f/backend/src/main/resources/db/migration/V10__recognition_semantic_attempts.sql#L4)、`results/junit-summary.json`、`logs/upgrade-verified.log`、`logs/android-build.log`、`logs/release-lint.txt` | 迁移、32 项后端测试、Android 构建与设备操作均有本机记录。审计中的输入 640、输出 320 是夹具 Token。 |
| APK、版本及交付文档 | 本页的 PR、实现提交、工程报告和预发行链接 | APK 与 ZIP 均可从私有 GitHub 获取，已校验附件。 |

## 待审核事项

1. 配置获批的百炼工作空间后，用一张合成图验证真实 API 请求、响应、回退与实际 Token 记录。
2. 核实真实菜单及 OCR 文本外发授权后，再评估真实菜单准确率。
3. 审核人根据上述证据记录「通过」「部分通过」或「不通过」。当前状态为待验收。

| 预发行附件 | SHA-256 |
|---|---|
| `smart-menu-qwen-semantic-v0.1-archive-debug.apk` | `12f353825823d311ee153f23c56c0ff790db70f525e78450325f1fb8897992ec` |
| `smart-menu-qwen-semantic-v0.1-evidence.zip` | `31a354907e17d9b1386179fe640c4724be82488ee250aa5430a55a0a5a28b164` |
