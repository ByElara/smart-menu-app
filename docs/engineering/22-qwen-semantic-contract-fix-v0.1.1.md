# Qwen 语义契约与菜单标题识别 V0.1.1

2026-12-01（北京时间）。从 `main` 的 [PR #11 合并提交](https://github.com/ByElara/smart-menu-app/commit/e33009daed47ba0e05cab13f7f67b79777bce342) 开发，交付等待审核。真实百炼请求为 0，本轮结果来自本地离线测试。

## 第一次真实联调

Qwen3.7 Flash 北京工作空间返回一个模型结果，输入 3,181 Token、输出 1,004 Token，估算 ¥0.0014394。请求 ID 为 `chatcmpl-f9786092-4424-9445-8403-067cdc6c2c36`。结果通过 JSON 解析后被业务契约拒绝，记录 `SEMANTIC_CONTRACT_INVALID` 并回退至 `MenuPairing`。本地审计和既有运行日志没有该次模型原始响应，数据库只有通用错误码，具体失败字段无法还原。[PR #12 原记录](https://github.com/ByElara/smart-menu-app/pull/12) · [单页验收证据](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-01-qwen-live-api-single-page-v0.1)

## 离线诊断与本轮修复

- **提示词。** 使用 `menu-linking-v0.1.2` 标记修订，继续沿用 `menu-semantic-v0.1` 契约、原固定模型及原单次 JSON Object 请求。补齐七个必填字段、空数组、可选单值 `null`、已用区域互斥和标题排除规则。完整示例覆盖固定价、无价、多规格、套餐和自选加料。价格、币种、单位继续由后端依据 OCR 证据解析。[Qwen 提示词与调用](../../backend/src/main/kotlin/com/menuapp/backend/recognition/QwenSemanticProvider.kt)
- **失败诊断。** 原外层错误码和回退流程继续生效。在 `recognition_semantic_attempt.summary.diagnostic` 加入 `code` 和 `field_path`。例如 `FIELD_MISSING` + `items[0].combo_components`，`PRICE_EVIDENCE_INVALID` + `items[0].price_candidates[0].region_id`，或 `REGION_ALREADY_ASSIGNED` + `unassigned_region_ids[1]`。未知键只定位到所在对象，路径来自固定字段和数组索引。审计不存模型全文、未知键名、模型字段值或凭证，沿用 Flyway V10 已有 JSONB 字段。[语义契约](../../backend/src/main/kotlin/com/menuapp/backend/recognition/SemanticContract.kt) · [审计写入](../../backend/src/main/kotlin/com/menuapp/backend/recognition/RecognitionTasks.kt)
- **本地标题过滤。** 仅当整页第一行只有一个 OCR 区域、行中心在顶部 12% 内、没有同行价格并匹配「菜单」标题样式时跳过。保留原 OCR 证据。分类识别、列划分和金额解析继续沿用原规则。[本地配对](../../backend/src/main/kotlin/com/menuapp/backend/recognition/MenuPairing.kt)

旧版本离线探针曾以真实 12 个 OCR 区域配合合规构造的响应得到 5 道菜。省略 `combo_components`、将空数组设为 `null`、把分类区域同时列为未归属均可复现同类拒绝。本轮单测补充未知区域、额外键、字段类型、枚举、价格与关系证据等定位场景，所有复现均使用构造的离线响应。

## 实际测试与构建

```powershell
backend\gradlew.bat -p backend test --offline --rerun-tasks --no-daemon --console=plain --max-workers=2 '-Dorg.gradle.jvmargs=-Xmx1024m -Dfile.encoding=COMPAT'
backend\gradlew.bat -p backend bootJar --offline --no-daemon --console=plain --max-workers=2 '-Dorg.gradle.jvmargs=-Xmx1024m -Dfile.encoding=COMPAT'
```

JDK 21、项目 Gradle Wrapper 8.14.3 和项目级 Gradle 缓存执行。数据库集成测试使用独立空 PostgreSQL 库并运行 Flyway V1–V10。测试进程默认关闭语义并移除真实 API Key，独立集成用例只启用 `fixture` 路径验证审计写入与本地回退。

| 检查 | 结果 |
|---|---|
| `SemanticContractTest` | 9 项通过，新增 3 项覆盖错误类型及字段路径、空数组、额外字段和完整提示词示例 |
| `MenuPairingTest` | 6 项通过，新增 2 项覆盖已录入的 12 个真实 PaddleOCR 区域和页面顶部无价菜 |
| `MenuIntegrationTest` | 28 项通过，新增 1 项经 PostgreSQL 验证安全诊断 JSONB、回退、缺价和 0 中央菜品写入 |
| `HealthControllerTest` | 1 项通过 |
| 合计 | 44 通过、0 失败、0 错误、0 跳过 |
| 后端 JAR | `bootJar` 成功，`menu-backend-0.1.0.jar` SHA-256 为 `70491426d3ffcadfeebc9950e4971206b4123972cc063c736ce3a9ba213a1443` |

复用[单页合成菜单 OCR 记录](../testing/fixtures/qwen-live-api-smoke-v0.1/ocr-regions.json)的 12 个实际识别区及保存的预览坐标。菜单标题排除后保留热菜与凉菜分类，五道菜全部保留。红烧排骨、凉拌黄瓜、番茄炒蛋、凉拌木耳分别为 3800、1200、2800、1600 分，计价仍为「份」，清炒时蔬保留缺价。单独验证了另一页顶部的正常无价菜仍会保留。

首次联调数据库只读前后核对，原有一条真实 Qwen 审计和六个候选记录一致。Android、中央菜单写入逻辑与历史迁移文件维持原版本。本轮验收覆盖后端离线回归，真实模型能否稳定按新提示词返回仍需单独审批复验。首次模型的具体失败字段及账单仍待核实。

离线证据 ZIP 的 SHA-256 为 `d7ca0ef6db3ddabbddfb3926ea6566c705949395d6f937b4492413b45a125175`。[GitHub 预发行和脱敏离线测试证据](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-01-qwen-semantic-contract-fix-v0.1.1)
