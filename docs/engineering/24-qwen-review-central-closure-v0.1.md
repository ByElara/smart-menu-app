# 真实 Qwen 候选人工校对与中央菜单入库 V0.1

2026-12-01（北京时间）。隔离库端到端验证通过，交付证据待负责人审核。

## 测试基线与隔离

本轮复用 [PR #14](https://github.com/ByElara/smart-menu-app/pull/14) 已完成的单页任务 `48eaef77-2d57-49a8-ba30-202c735eb648`，页面 `fef74292-1011-419f-b648-e6dd2195e9a0`。从已核验的 [main 合并提交](https://github.com/ByElara/smart-menu-app/commit/984a75440ab2e02bc702b29d20417b38173716a9) 开立 `codex/qwen-review-central-closure-v0.1`。复用经验证的后端 JAR 和 Pixel 7 Android 16 / API 36 上的原联调 APK。[上轮真实结果](23-qwen-live-api-single-page-v0.1.1.md)

原库 `menu_qwen_live_call_20261201` 仅通过只读查询和 `pg_dump` 访问。新建本机 PostgreSQL 副本 `menu_qwen_review_closure_20261201`，逐类对比任务、页面、12 个 OCR 区域、5 个候选、4 条价格候选和基线商品后才开始写测。独立复制这一页的已批准合成原图，哈希 `fa8c6857fff8be7d5d4ba20de6db12985ce9a1b45993b7e960b349b493de6cf5`。测试后端监听 `127.0.0.1:18092`，只启用 `local-menu`，保持模型关闭且无 OCR Provider。Android 通过 `adb reverse tcp:18080 tcp:18092` 连接隔离后端。

## 现有能力与验证方法

现有 Android 校对页支持编辑菜名、价格、分类、计价单位和选填销售单位，并可将缺价行确认为待补充草稿。后端已有校对保存、批量确认、中央菜单入库和重放保护。本轮在隔离副本中通过现有分类接口建立「热菜」「凉菜」，然后在 Android 中完成五道菜的逐行校对和批量确认。红烧排骨的菜名输入框验证了增删字符，提交前恢复原名。其价格输入验证了 `38.00`，保留对应原始价格候选。四个有价菜的销售单位填写为「份」，无价菜保持未知。[Android 校对页](../../android/app/src/main/java/com/menuapp/android/recognition/RecognitionScreen.kt) · [确认与入库](../../backend/src/main/kotlin/com/menuapp/backend/recognition/RecognitionReview.kt) · [Menu Schema V1.0](../data/menu-schema-v1.0.md)

中央菜单的固定价结构保存参考价计价单位 `billing_unit`。独立可选 `salesUnit` 保存于校对记录并进入校对审计。中央参考价通过商品关联候选和校对记录中的已选候选 ID 回溯，`ReferencePrice.candidate_id` 在该入库路径为空。[中央菜单服务](../../backend/src/main/kotlin/com/menuapp/backend/menu/MenuService.kt)

## 五道菜的确认结论

| 菜品 | 分类 | 金额（分） | 中央菜单计价单位 | 校对销售单位 | 商品状态 / 参考价状态 |
|---|---|---:|---|---|---|
| 红烧排骨 | 热菜 | 3800 | 份 | 份 | `active` / `confirmed` |
| 凉拌黄瓜 | 凉菜 | 1200 | 份 | 份 | `active` / `confirmed` |
| 番茄炒蛋 | 热菜 | 2800 | 份 | 份 | `active` / `confirmed` |
| 凉拌木耳 | 凉菜 | 1600 | 份 | 份 | `active` / `confirmed` |
| 清炒时蔬 | 热菜 | `null` | `null` | `null` | `draft` / `missing` |

## 验收结果

| 检查点 | 实际结果 |
|---|---|
| Android 打开 | 五项原始真实候选均在现有校对页显示，来源标识为「PaddleOCR + Qwen3.7-Flash」 |
| 未确认前尝试保存 | `POST /api/v1/recognition/{task}/save` 返回 HTTP 400，中央菜单仍为 9 条 |
| Android 批量确认 | 五项进入 `confirmed`，中央菜单仍为 9 条 |
| Android 保存 | 拒绝默认的同名保存后，APP 弹出同名提醒。隔离副本中明确选择「保留为新菜品」，保留两项同名基线商品，商品总数从 9 增至 14。本任务关联 5 个新增商品 ID |
| 来源与人工操作 | 四条价格可从商品候选查询回到原始区域和多边形。五条菜名均可回到原图及原 Qwen 审计。每项都有校对保存、批量确认和中央入库审计 |
| 重放同一批确认 | 相同请求项和版本返回 HTTP 409 `MENU_VERSION_CONFLICT`，没有重复确认或新增商品 |
| 重放同一批保存 | 相同请求体返回 HTTP 200 和相同的五个商品 ID，总数仍为 14 |
| 后端重启 | 新 Java 进程监听 `18092`，`/health` HTTP 200，后端和数据库均为 `UP`。五项详情、价格及来源候选经 API 回读，与重启前完全一致 |
| Android 冷重启 | `am force-stop` 后重新启动。中央菜单通过五个新商品的 UI ID 逐项定位，排除同名基线误判。清炒时蔬详情显示「待补充」「价格待补充」 |

同名操作只在测试副本内执行。两项同名商品通过不同商品 ID 区分，基线商品、参考价、规格和销售规则逐行核验一致。原库的商品、候选、任务、页面、OCR 区域和原始审计记录在测试前后保持一致，副本内的识别与模型审计也未新增。本轮新增模型调用和 OCR 调用均为 0。

[结构化证据](../testing/fixtures/qwen-review-central-closure-v0.1/verification.json) · [原候选](../testing/fixtures/qwen-review-central-closure-v0.1/01-five-existing-candidates.png) · [已确认待保存](../testing/fixtures/qwen-review-central-closure-v0.1/02-confirmed-before-save.png) · [同名提醒](../testing/fixtures/qwen-review-central-closure-v0.1/same-name-review-warning.png) · [Android 保存回执](../testing/fixtures/qwen-review-central-closure-v0.1/03-android-save-receipt.png) · [重启后无价菜详情](../testing/fixtures/qwen-review-central-closure-v0.1/05-unpriced-central-draft.png)

## 交付范围与已知边界

本轮改动限报告、脱敏测试证据和项目管理文档。业务代码、Menu Schema 和 Flyway V1–V10 继续沿用原版本。中央固定价商品仍缺少独立销售单位字段，确认过的 `salesUnit` 通过校对审计读取。若需要中央菜单分别显示销售单位和计价单位，需另行明确数据契约。验证范围为这张已批准的合成单页。

验收证据 ZIP SHA-256 为 `db1a51167755408f6685dfe26f33002f2514873d84607e6e64e786cf5d13d92e`。隔离服务和模拟器保留在本机，模拟器停在新入库的无价菜详情。[交付标签](https://github.com/ByElara/smart-menu-app/tree/delivery/2026-12-01-qwen-review-central-closure-v0.1) · [脱敏证据预发行](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-01-qwen-review-central-closure-v0.1)
