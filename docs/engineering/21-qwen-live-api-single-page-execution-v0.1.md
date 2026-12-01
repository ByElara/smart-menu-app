# Qwen3.7 Flash 真实 API 单页联调 V0.1

2026-12-01（北京时间）。从 [PR #11 合并提交](https://github.com/ByElara/smart-menu-app/commit/e33009daed47ba0e05cab13f7f67b79777bce342) 执行。**百炼返回了真实响应，语义结果未通过后端契约校验。Android 已进入本地规则回退的校对页。本轮真实 Qwen 语义验收未通过。**

## 调用前检查

- Windows 凭据检查脚本返回 `Credential available`，实际启动由现有启动器注入凭据。固定模型为 `qwen3.7-flash-2026-07-15`，北京工作空间 `https://ws-qgyefay4nu4luni2.cn-beijing.maas.aliyuncs.com/compatible-mode/v1`。现有 Provider 使用 `POST /chat/completions`、非流式、JSON Object、`enable_thinking=false`、`max_tokens=1500`、30 秒超时。
- 唯一输入图片是 [01-two-columns.png](../testing/fixtures/qwen-live-api-smoke-v0.1/01-two-columns.png)。本地、Android 已选文件、服务端上传会话及数据库原图哈希均为 `fa8c6857fff8be7d5d4ba20de6db12985ce9a1b45993b7e960b349b493de6cf5`。仅向百炼发送已有 Provider 生成的合成 OCR 文本及区域信息。真实商家资料仍保留在本地。
- 本地 PaddleOCR 3.7.0 / PP-OCRv6 medium（CPU）HTTP 预检得到 12 个文字区，原文顺序与[预审清单](../testing/fixtures/qwen-live-api-smoke-v0.1/ocr-regions.json)完全一致。PostgreSQL 预检核对 Flyway V1–V10、待处理任务和页面均为 0、已有 Qwen 审计记录为 0。启用与恢复默认后，后端和数据库健康检查均为 HTTP 200、`UP / UP`。
- 调用前按北京短请求公开价估算 4,000 输入及最多 1,500 输出 Token 约 ¥0.0020，低于 ¥0.01 的授权上限。使用 Java 子进程参数 `-Djdk.httpclient.disableRetryConnect=true -Djdk.httpclient.enableAllMethodRetry=false`，保留现有 Provider 的单次 HTTP 交换。[固定模型](https://help.aliyun.com/zh/model-studio/qwen3-7-flash) · [公开定价](https://help.aliyun.com/zh/model-studio/model-pricing) · [地域端点](https://help.aliyun.com/zh/model-studio/base-url) · [Java 21 HTTP Client](https://docs.oracle.com/en/java/javase/21/docs/api/java.net.http/module-summary.html)

## 实际执行与模型审计

以 Pixel 7 Android 16 / API 36 的现装联调 APK 执行。安装包 SHA-256 为 `014283656aea0ea3b83b387bc88cd1c2ed366d664f8cd7fbe62c8e4430509fab`。先执行 `adb -s emulator-5584 reverse tcp:18080 tcp:18091`，从系统图库选取一张已批准图片。服务端上传会话状态为 `UPLOADED`，页面显示「待 AI 识别」。随后对同一会话点击一次「识别与校对」。

| 项目 | 实际结果 |
|---|---|
| 真实模型请求及重试 | 1 次，0 次重试 |
| 数据库 Task / Page | `e508ef6b-bf6d-4529-a873-c387a82a8246` / `99464f5e-0808-41d2-8baf-f3150eef5ab1` |
| `provider` / `model_id` | `qwen` / `qwen3.7-flash-2026-07-15` |
| `request_id` | `chatcmpl-f9786092-4424-9445-8403-067cdc6c2c36` |
| 输入 / 输出 Token | 3,181 / 1,004 |
| Provider 耗时 | 7,383 ms |
| 审计状态 / 错误码 | `fallback` / `SEMANTIC_CONTRACT_INVALID` |
| 提示词 / 契约 | `menu-linking-v0.1.1` / `menu-semantic-v0.1` |
| 估算费用 | ¥0.0014394，低于 ¥0.01。实际扣费待百炼账单核实 |

费用使用实际 Token 数乘当前公开价计算。`recognition_semantic_attempt` 中只有一条 `provider=qwen` 记录。语义审计的 `candidate_source=rules`，任务和页面完成是本地回退流程的结果。现有审计只保留通用错误码，未记录被拒的具体字段、区域引用或供应商原始响应正文，无法从这次记录确定具体校验失败原因。[语义契约代码](../../backend/src/main/kotlin/com/menuapp/backend/recognition/SemanticContract.kt) · [脱敏审计与区域](../testing/fixtures/qwen-live-api-execution-v0.1/verification.json)

## Android 校对与关系核对

APP 显示「本地 PaddleOCR · CPU」及「Qwen 调用失败，已使用本地规则」。人工校对页显示 6 个待确认候选，数据库和同一任务的校对 API 一致。下表金额取自对应 OCR 原价区域，已核对每个价格引用。

| 候选名称 | 分类建议 | OCR 价格原文 | 金额（人民币分） | 复核 |
|---|---|---|---:|---|
| 红烧排骨 | 热菜 | 38元/份 | 3800 | 价格区域匹配 |
| 凉拌黄瓜 | 凉菜 | 12元/份 | 1200 | 价格区域匹配 |
| 番茄炒蛋 | 热菜 | 28元/份 | 2800 | 价格区域匹配 |
| 凉拌木耳 | 凉菜 | 16元/份 | 1600 | 价格区域匹配 |
| 清炒时蔬 | 热菜 | 无价格 | `NULL` | 无价格候选 |
| 演示菜单·合成场景 | 无 | 无价格 | `NULL` | 菜单标题被本地规则误判为额外菜品 |

6 个候选均为 `draft`。4 条固定价证据的计价单位均为「份」。这一页没有规格、套餐、自选或加料场景，校对 API 无相关关系提示。12 个原文区域均有归一化与预览坐标，中央菜单新增商品和人工校对写入操作均为 0。APP 保留在原校对页。[来源与回退截图](../testing/fixtures/qwen-live-api-execution-v0.1/01-recognition-source.png) · [Android 校对页截图](../testing/fixtures/qwen-live-api-execution-v0.1/02-review-candidates.png)

## 语义关闭与验收边界

已停止带 `-EnableSemantic` 的后端，并通过既有启动脚本默认模式恢复 `MENU_SEMANTIC_ENABLED=false`。`127.0.0.1:18091/health` 再次返回 HTTP 200，`status=UP`、`database=UP`。恢复后只读回读了同一任务和全部候选，候选对象与重启前一致，累计 Qwen 审计记录仍为 1。现有运行命令如下。

```powershell
pwsh -NoProfile -File .\scripts\windows\test-qwen-credential.ps1
# 联调期间，由专用进程设置合成图白名单、既有上传存储、Java 禁用重试选项。
pwsh -NoProfile -File .\scripts\windows\run-backend-local.ps1 -EnableSemantic
# 联调结束，沿用同一上传存储并恢复默认模式。
pwsh -NoProfile -File .\scripts\windows\run-backend-local.ps1
Invoke-RestMethod http://127.0.0.1:18091/health
```

本轮实测范围为真实请求、异常回退、Android 校对页及后端重启回读。沿用现装 APK、现有业务代码和 Flyway V10，未重新构建 APK，未执行人工确认及入库。下一步先用离线合成夹具复现契约拒绝和回退误收菜单标题。具体拒绝原因仍待定位，账单仍待核对。另一次真实调用需要单独审批。

GitHub 预发行证据 ZIP SHA-256 为 `8c1bf573e84d47866b113eec041fa2ed26c370137c36c8114133d2e64ba83b74`，内容为上述两张合成场景截图和脱敏结构化核验。[预发行证据](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-01-qwen-live-api-single-page-v0.1)
