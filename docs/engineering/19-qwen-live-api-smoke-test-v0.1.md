# 真实 Qwen API 单页联调准备 V0.1

截至 2026-12-01，PR #9 已以普通 Merge Commit 合入 `main`，合并提交为 `489e36b36eca11d04b08a32ba1c5968efe85d051`。本准备分支从该提交建立。目标是等级二 Android 面试 Demo 的真实模型闭环，当前实际百炼调用及费用均为零。需要负责人确认百炼工作空间地域、兼容 Base URL，并另行批准一次调用。[PR #9](https://github.com/ByElara/smart-menu-app/pull/9) · [合并提交](https://github.com/ByElara/smart-menu-app/commit/489e36b36eca11d04b08a32ba1c5968efe85d051)

## 审批信息

| 项目 | 拟用值 |
|---|---|
| 供应商与模型 | 阿里云百炼 Model Studio，`qwen3.7-flash-2026-07-15` 固定快照 |
| 地域与接口 | 拟用华北 2（北京），须由负责人核对 Key 所属工作空间。北京官方共享示例为 `https://dashscope.aliyuncs.com/compatible-mode/v1`，对应 POST `/compatible-mode/v1/chat/completions`。若控制台提供专属 Base URL，以同地域、同计费方案的控制台地址为准，当前未确定实际地址。 |
| 请求次数与长度 | 一个上传会话，一页，一次识别任务。预计约 4,000 输入 Token、1,000 输出 Token，拟设 `max_tokens=1500`。预算包含固定提示词和 OCR 区域 JSON，实际分词以服务端 `usage` 为准。 |
| 北京单次成本 | 输入 ¥0.20/百万 Token，输出 ¥0.80/百万 Token，按短请求、未缓存价格估算约 **¥0.0016**。以估计输入和输出上限计约 ¥0.0020。 |
| 如工作空间在新加坡 | 官方共享示例为 `https://dashscope-intl.aliyuncs.com/compatible-mode/v1`。按对应短请求价 ¥0.225/¥0.974 每百万 Token，估算约 ¥0.001874，按估计输入和输出上限约 ¥0.002361。地域确认后使用对应口径。 |
| 其他费用 | 这一轮拟用本机 PaddleOCR、PostgreSQL 和 Android 模拟器。请求仅启用文本推理，未安排其他收费调用、套餐、基础设施或服务。 |

模型支持 JSON Object。地区、域名和收费取决于实际使用的工作空间及计费方案。定价于 2026-12-01 查阅，实际费用以调用用量及账单为准。[固定快照与定价](https://help.aliyun.com/zh/model-studio/qwen3-7-flash) · [百炼价格](https://help.aliyun.com/zh/model-studio/model-pricing) · [地域 Base URL](https://help.aliyun.com/zh/model-studio/base-url) · [结构化输出](https://help.aliyun.com/zh/model-studio/qwen-structured-output)

## 唯一拟外发的样本

复用 `scripts/ocr/generate_local_samples.py` 生成的 `01-two-columns.png`，2160×1280，SHA-256 `fa8c6857fff8be7d5d4ba20de6db12985ce9a1b45993b7e960b349b493de6cf5`。该单页有四道固定价格菜品及一道无价格菜品。图片只在本机送入 PaddleOCR，百炼收到以下 12 个原文区块及区块 ID、顺序、几何、置信度和页宽高。素材由项目自生成，无商家、门店、个人信息。只有该 SHA-256 进入单次联调许可名单。[原始合成图](../testing/fixtures/qwen-live-api-smoke-v0.1/01-two-columns.png) · [OCR 区域清单](../testing/fixtures/qwen-live-api-smoke-v0.1/ocr-regions.json)

```text
演示菜单·合成场景
热菜
凉菜
红烧排骨
38元/份
凉拌黄瓜
12元/份
番茄炒蛋
28元/份
凉拌木耳
16元/份
清炒时蔬
```

预算依据为固定提示词约 1,024 字符，按实际 12 区域和 36 字符 UUID 预演的紧凑输入 JSON 约 3,854 字符。提示词与用户内容合计约 5,623 UTF-8 字节，4,000 输入 Token 为包含请求模板余量的估计。区域 UUID 在本地任务创建时分配。

## Provider 与记账边界

`RecognitionTask` 先保存本地 PaddleOCR 原文和位置，再由后端 Provider 非流式 `POST` Chat Completions。请求使用 `messages`、`response_format={"type":"json_object"}`、`stream=false` 和 `enable_thinking=false`。`Authorization: Bearer` 只在后端 HTTP 请求中设置。Provider 仅接受官方 HTTPS 域名及 `/compatible-mode/v1` Base URL，随后补 `/chat/completions`。授权栏限定已批准图片哈希，且要求 OCR 来源为实际本地 PaddleOCR。[Provider 实现](../../backend/src/main/kotlin/com/menuapp/backend/recognition/QwenSemanticProvider.kt) · [百炼兼容接口](https://help.aliyun.com/zh/model-studio/qwen-api-via-openai-chat-completions/)

项目验证 JSON 对象结构、区域属于当前页、价格证据和不确定状态。金额从 OCR 文本解析。`recognition_semantic_attempt` 记录模型、状态、请求 ID、输入和输出 Token、耗时及安全错误码。HTTP 或契约失败使用原本地规则，供应商响应正文与 Key 不进入操作日志。超时或用量缺失时同样停止本轮，再结合响应与账单核对是否计费。[语义契约](../../backend/src/main/kotlin/com/menuapp/backend/recognition/SemanticContract.kt) · [语义审计迁移](../../backend/src/main/resources/db/migration/V10__recognition_semantic_attempts.sql)

## 已完成的免费预演

- 从合并基线在隔离 PostgreSQL 库执行 `bootJar test --rerun-tasks --offline`。JAR 构建成功，38 项全部通过，0 失败、0 跳过，Flyway V1–V10 完整迁移。已覆盖请求 JSON Object 与固定模型、Token 映射、JSON 与区域拒绝、超时及错误正文脱敏、外发门槛、保留 OCR 证据的规则回退。
- Pixel 7 Android 16 使用合并前评审的同源码树本机联调 APK。单张合成图经真实本地 PaddleOCR 产生 12 个 OCR 区块，顺序和原文与审批清单一致。离线语义夹具生成 5 个候选。人工修改一道菜名和金额至 39 元，另保存一条无价中央草稿，金额为 `NULL`。冷启动后两条均可读回。
- PostgreSQL 离线回执只有一个 `provider=fixture`、`succeeded` 的语义尝试。输入 320、输出 160 是夹具计数。实际百炼请求和费用为零。[离线测试与附件哈希证据](../testing/fixtures/qwen-live-api-smoke-v0.1/offline-verification.json)
- PR #8 和 PR #9 的四个历史预发行仍可访问。合并后重新下载并校验了四个 Debug APK 和四个验收 ZIP。[历史版本追溯](../../交付资料库/项目交付版本总索引.md)

## 本地配置及单次执行

在控制台选择实际用于按量推理的百炼工作空间，核对地域及兼容 Base URL。在该工作空间创建或复用有模型权限的 API Key。Key 仅通过本机 PowerShell 隐藏输入传给这一次后端进程。默认应用配置保持关闭。下面命令保留到负责人批准后执行。[百炼 API Key](https://help.aliyun.com/zh/model-studio/get-api-key)

独立 PostgreSQL 库 `menu_qwen_live_call_20261201` 已从本地合成演示库复制，建库后核对未完成识别任务为零。启用前再次确认该库和端口 `18091` 空闲，以及本机 `18087/health` 为 PaddleOCR CPU。先在本机用相同模型处理此图，将识别区块按顺序与清单比对。若文字序列与审批内容不同，先停在本地复核。

```powershell
# 仅在已确认地域、Base URL、凭证和单次调用授权后执行。
$approvedSha = 'fa8c6857fff8be7d5d4ba20de6db12985ce9a1b45993b7e960b349b493de6cf5'
$image = (Resolve-Path 'docs/testing/fixtures/qwen-live-api-smoke-v0.1/01-two-columns.png').Path
if ((Get-FileHash -LiteralPath $image -Algorithm SHA256).Hash.ToLowerInvariant() -cne $approvedSha) {
    throw '联调图片 SHA-256 不一致'
}
$base = (Read-Host '粘贴已审核的百炼兼容 Base URL').Trim().TrimEnd('/')
if (!$base.EndsWith('/compatible-mode/v1')) { throw '请输入以 /compatible-mode/v1 结尾的 Base URL' }
$env:DASHSCOPE_BASE_URL = $base
$env:DASHSCOPE_API_KEY = Read-Host -MaskInput '输入该地域工作空间的百炼 Key'
$env:SPRING_PROFILES_ACTIVE = 'local-menu,ocr-paddle'
$env:MENU_SEMANTIC_ENABLED = 'true'
$env:MENU_SEMANTIC_MODEL = 'qwen3.7-flash-2026-07-15'
$env:MENU_SEMANTIC_TIMEOUT_SECONDS = '30'
$env:MENU_SEMANTIC_MAX_OUTPUT_TOKENS = '1500'
$env:MENU_SEMANTIC_ALLOWED_SHA256 = $approvedSha
$env:MENU_OCR_TIMEOUT_SECONDS = '70'
$env:MENU_PADDLE_OCR_PORT = '18087'
$env:MENU_HTTP_ADDRESS = '127.0.0.1'
$env:MENU_HTTP_PORT = '18091'
$env:MENU_DB_ENABLED = 'true'
$env:MENU_DB_URL = 'jdbc:postgresql://127.0.0.1:55432/menu_qwen_live_call_20261201'
$env:MENU_DB_USER = 'menu_bootstrap'
$env:MENU_DB_PASSWORD = (Get-Content -LiteralPath '.deps/bootstrap-db.password' -Raw).Trim()
$env:MENU_IMPORT_ENABLED = 'true'
$env:MENU_RECOGNITION_ENABLED = 'true'
$env:MENU_IMPORT_STORAGE_ROOT = Join-Path (Get-Location).Path '.deps/qwen-live-api-smoke-v01/live-private-objects'
$session = Get-Content -LiteralPath '.deps/central-local-session.json' -Raw | ConvertFrom-Json
$env:MENU_DEV_SESSIONS = ConvertTo-Json -Compress -InputObject @(@{
    token = $session.token
    actorId = $session.actorId
    storeId = $session.storeId
    menuId = $session.menuId
})
Remove-Variable session
Remove-Item Env:MENU_SEMANTIC_FIXTURE_FILE -ErrorAction SilentlyContinue
try {
    & 'C:\Program Files\Android\openjdk\jdk-21.0.8\bin\java.exe' -jar backend/build/libs/menu-backend-0.1.0.jar
} finally {
    Remove-Item Env:DASHSCOPE_API_KEY,Env:DASHSCOPE_BASE_URL,Env:MENU_SEMANTIC_ENABLED,Env:MENU_SEMANTIC_ALLOWED_SHA256 -ErrorAction SilentlyContinue
}
```

在第二个终端完成 Android 连接与图库导入。ADB 反向映射把已有本机联调构建的设备端 `18080` 指向独立后端 `18091`。先确认健康接口，再从图库只选新导入的 `QwenLiveSmokeApprovedPage.png`，核对导入会话只有一页且页哈希与审批一致。正常上传并点一次「识别与校对」。此操作沿 `RecognitionTask` 触发真实接口。使用本机联调 APK，预发行中的无凭证 APK 用于版本追溯。

```powershell
$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (!$adb) { $adb = Join-Path $env:TEMP 'menu-ocr-v01-sdk/platform-tools/adb.exe' }
$device = 'emulator-5584' # 先以 adb devices 核对实际选用的 Pixel 7 模拟器
$image = (Resolve-Path 'docs/testing/fixtures/qwen-live-api-smoke-v0.1/01-two-columns.png').Path
Invoke-RestMethod http://127.0.0.1:18091/health
& $adb -s $device reverse tcp:18080 tcp:18091
& $adb -s $device push $image /sdcard/DCIM/QwenLiveSmokeApprovedPage.png
& $adb -s $device shell touch /sdcard/DCIM/QwenLiveSmokeApprovedPage.png
& $adb -s $device shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/DCIM/QwenLiveSmokeApprovedPage.png
```

## 获批后的验收清单

1. 在目标任务的语义审计中仅有一次 `provider=qwen`。记录请求 ID、模型、提示词版本、状态、耗时及 `input_tokens`、`output_tokens`，从百炼账单确认费用。
2. 核对模型返回的区域引用有效，四道菜分别关联 3800、1200、2800、1600 分，清炒时蔬保持无价格候选。不明确的关系保留待确认。`recognition_semantic_attempt` 为 `succeeded` 才算真实链路通过。出现回退时记录实际错误码及本地候选，本轮只保留该次调用。
3. 在 Pixel 7 核对 `PaddleOCR + Qwen3.7-Flash` 来源提示、原有校对页和原文证据。人工修改一道菜名和价格，确认写入中央菜单。将无价菜保存为草稿，核对金额为 `NULL`。冷启动 APP 后读回两道菜。
4. 停止单次后端进程，清除会话环境中的 Key 和许可名单。归档脱敏的用量、状态、校对与冷启动证据。此轮平台边界仍是 Android Demo，后续美团外卖适配单独验收。

成功或失败都按本次识别任务 ID 查询审计，再与百炼用量账单对照。以下查询仅包含联调回执字段。

```sql
SELECT provider, model_id, prompt_version, status, request_id,
       input_tokens, output_tokens, duration_ms, error_code
FROM recognition_semantic_attempt
WHERE task_id = '<本次单页任务 UUID>'::uuid;
```
