# Qwen3.7 Flash 第二次真实单页联调 V0.1.1

2026-12-01（北京时间）。在 [PR #13 合并版本](https://github.com/ByElara/smart-menu-app/commit/6162defbf15abaaf6b2859da31237c7fa4128719) 上执行。**一次真实请求通过语义契约校验，Android 校对页展示了五道正确候选。** 第一次联调的契约拒绝与规则回退仍由原始报告和证据记录。[第一次联调](https://github.com/ByElara/smart-menu-app/pull/12) · [V0.1.1 离线修复](22-qwen-semantic-contract-fix-v0.1.1.md)

## 运行环境与执行范围

- Pixel 7 Android 16 / API 36，原本地联调 APK。后端 JAR SHA-256 为 `70491426d3ffcadfeebc9950e4971206b4123972cc063c736ce3a9ba213a1443`，与 PR #13 构建记录一致。PostgreSQL 使用原独立联调库，Flyway V1–V10。
- 唯一输入为已审批的 [单页合成菜单](../testing/fixtures/qwen-live-api-smoke-v0.1/01-two-columns.png)，SHA-256 为 `fa8c6857fff8be7d5d4ba20de6db12985ce9a1b45993b7e960b349b493de6cf5`。本地 CPU PaddleOCR 实测 12 个区域，顺序与审批记录一致。百炼收到的是合成 OCR 文本和区域数据。
- 启动器仅允许该哈希，Java HTTP 自动重试关闭，维持原北京工作空间、固定模型、非流式 JSON Object、30 秒超时和 1,500 输出 Token 上限。Android 上传时 ADB 映射丢失，恢复映射后继续上传同一导入会话，期间无识别任务。核对服务端一页原图哈希后，先记录一次性执行标记，再点击一次「识别与校对」。

## 真实请求与验收结果

| 项目 | 实际结果 |
|---|---|
| 模型与执行 | 北京百炼 `qwen3.7-flash-2026-07-15`，本轮真实请求 1 次，模型重试 0 次 |
| 请求 ID | `chatcmpl-e07f8eaf-27ee-984a-a611-705338765e3b` |
| 用量与耗时 | 输入 3,627 Token，输出 995 Token，7,362 ms |
| 提示词 / 契约 | `menu-linking-v0.1.2` / `menu-semantic-v0.1` |
| 审计 | `provider=qwen`、`status=succeeded`、`candidate_source=semantic`、无错误码 |
| 费用 | 按本轮实际 Token 数及北京公开价估算 ¥0.0015214，低于 ¥0.01 授权上限。实际扣费待账单核对 |

[脱敏审计与区域](../testing/fixtures/qwen-live-api-execution-v0.1.1/verification.json) · [百炼公开定价](https://help.aliyun.com/zh/model-studio/model-pricing)

| 菜品 | 分类 | 价格原文 | 标准金额（人民币分） |
|---|---|---|---:|
| 红烧排骨 | 热菜 | 38元/份 | 3800 |
| 凉拌黄瓜 | 凉菜 | 12元/份 | 1200 |
| 番茄炒蛋 | 热菜 | 28元/份 | 2800 |
| 凉拌木耳 | 凉菜 | 16元/份 | 1600 |
| 清炒时蔬 | 热菜 | 无价格 | `null` |

四个价格均可回溯到同页 OCR 原文区域，候选均为人工待确认草稿。菜单标题「演示菜单·合成场景」出现在未归属文字中。Android 来源标识显示「PaddleOCR + Qwen3.7-Flash」。[识别来源截图](../testing/fixtures/qwen-live-api-execution-v0.1.1/01-recognition-source.png) · [人工校对截图](../testing/fixtures/qwen-live-api-execution-v0.1.1/02-review-candidates.png)

## 恢复与归档

已关闭语义并重启后端。健康检查为 HTTP 200 和 `UP / UP`，同一任务及候选可完整回读，APP 停留在校对页。独立测试库的 Qwen 审计由 1 条增加到 2 条，第一次调用的原审计及 6 个候选逐条一致。测试库原 9 条中央菜单商品逐条一致，本轮新增中央菜单商品和人工确认操作均为 0。

本轮真实验收仅覆盖一页普通双栏合成菜单。套餐、加料、多页表现、真实商家准确率及实际账单仍在本轮验收范围之外。无业务源码、数据库迁移和 APK 变更。

证据 ZIP SHA-256 为 `908743269261423905ea2db6047965cfb49fd7e7eddd9a7243f63f540da486cc`。[GitHub 预发行](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-01-qwen-live-api-v0.1.1)
