# Qwen 菜单语义理解 V0.1 验收报告

开发基线为 PR #8 合并提交 [`fb82d60`](https://github.com/ByElara/smart-menu-app/commit/fb82d600953e4504159e26a70184ee0841c118cd)。本轮使用合成资料和本地夹具，真实百炼 API 联调仍待负责人批准。真实商家菜单准确率未评估。

## 工作流与契约

RecognitionTask 先由本地 PaddleOCR 读取原图。后端在短事务内提交 OCR 原始响应和稳定的区域 ID。语义调用在事务外运行，完成后独立提交识别候选和用量审计。Android 沿用原校对页面的编辑、草稿、确认和中央菜单入库。校对前不创建正式商品或 SKU。

| 内容 | 模型提供 | 后端处理 |
|---|---|---|
| 菜名与分类 | 菜名和分类证据区域、候选销售类型 | 从原文生成展示名，不创建中央分类 |
| 价格与规格 | 价格区域、角色和规格区域 | 从 OCR 原文解析整数分和单位。裸价保持 null，称重价保留为线下参考价候选 |
| 套餐 | 组成、数量、替换和加价证据 | 解析数量和加价，缺证保持空。组成商品和 SKU 由用户选择。替换先保留线索，正式替换在中央菜单编辑 |
| 自选与加料 | 组选项、限制和加价证据 | 只在选择限制有证据时预填组。无加价证据保持 null |
| 未归属及疑点 | 区域 ID 和受限疑点标记 | 校验 ID 属于本页且已出站。保留未归属区域和复核原因 |

### 模型输出示例

合成例中两段原文为「红烧排骨」「38元/份」。后端解析为 3800 分和份，进入校对候选。

```json
{
  "contract_version": "menu-semantic-v0.1",
  "items": [{
    "name_region_ids": ["4f862dec-c03a-4013-969c-735219f4c22a"],
    "category_region_id": null,
    "sales_hint": "fixed",
    "price_candidates": [{
      "region_id": "7bc4bcb2-79b4-4bea-a9fe-acfb8433e85e",
      "role": "sale",
      "spec_region_ids": []
    }],
    "combo_components": [],
    "option_groups": [],
    "uncertainties": []
  }],
  "unassigned_region_ids": []
}
```

出站数据为页号、方向校正后宽高、区域 ID、OCR 文本、归一化预览坐标、阅读序号和信心分数。原图像素坐标、原文和图像 SHA-256 留在本地 PaddleOCR 证据中。图片、文件名、图片 URL、商家和门店 ID、凭证不进入请求。明显的联系人、网址和联系提示区域会被过滤。当前 21 个样本目录及 Gold Standard 真实菜单的使用授权保持原状。

V0.1 使用 JSON Object。后端严格校验字段、枚举、类型、JSON 文档边界及区域引用。模型直接提交金额、未知字段、未出站或跨页区域 ID 会触发回退。官方当前 JSON Schema 列表也列出 Qwen3.7-Flash 系列，本项目仍选 JSON Object。指定工作空间兼容性待真连。[百炼结构化输出](https://help.aliyun.com/zh/model-studio/qwen-structured-output)

## 回退与审计

未启用、缺配置、未授权、超时、HTTP 错误、JSON 或引用校验失败时沿用原 Kotlin 规则。Android 显示来源和回退状态，夹具明确标记。每页只分配一个语义尝试。调用中断后使用已保存的 OCR 区域回退，自动重派不重复发起付费请求。

Flyway V10 新增 `recognition_semantic_attempt`，记录关联门店、任务、页面、模型、提示词和契约版本、请求 ID、状态、Token、耗时、错误及摘要。另在 `recognition_region` 添加可空的方向校正多边形供恢复使用。其余迁移保留。请求鉴权头和供应商错误正文不落盘。

## 本地配置与单次合成图测试

从同一百炼工作空间取得地域兼容 URL 和 API Key。地址使用控制台实际提供的 HTTPS Base URL。后端验证官方域名。密钥只进入本机后端进程。项目当前的 `.gitignore` 排除本地环境文件。[百炼 API Key 说明](https://help.aliyun.com/zh/model-studio/get-api-key)

| 环境变量 | 设置 |
|---|---|
| `MENU_SEMANTIC_ENABLED` | 默认 false，批准后显式设为 true |
| `DASHSCOPE_API_KEY` | 通过当前后端进程环境注入 |
| `DASHSCOPE_BASE_URL` | 控制台提供的兼容地址，保留 `/compatible-mode/v1` |
| `MENU_SEMANTIC_MODEL` | `qwen3.7-flash-2026-07-15` |
| `MENU_SEMANTIC_TIMEOUT_SECONDS` | 默认 20 秒，限制 2–45 秒 |
| `MENU_SEMANTIC_MAX_OUTPUT_TOKENS` | 默认 3500，限制 256–8192 |
| `MENU_SEMANTIC_ALLOWED_SHA256` | 默认空。真连只对明确批准的合成图片哈希开启，多个哈希以逗号分隔。已有商家样本不得加入 |

离线验证带 `local-menu,ocr-paddle,ocr-semantic-fixtures`，启用语义，`MENU_SEMANTIC_FIXTURE_FILE` 指向[生成的合成夹具](../../scripts/ocr/semantic_demo_fixtures.py)。纯夹具模式无需密钥。真实联调使用 `local-menu,ocr-paddle`，移除夹具变量，沿用本地数据库和 PaddleOCR 配置。

以下命令留待负责人明确批准后执行。设置 `$device` 为测试模拟器序列号。脚本把单张合成图放入图库。启动后端后，在 APP 中只导入这一张图并提交一次，工作流才会发起一个可计费请求。

```powershell
$env:DASHSCOPE_BASE_URL = (Read-Host '填入控制台的区域 Base URL').TrimEnd('/')
$env:DASHSCOPE_API_KEY = Read-Host -MaskInput '只在当前后端会话输入 API Key'
$env:MENU_SEMANTIC_MODEL = 'qwen3.7-flash-2026-07-15'
$env:SPRING_PROFILES_ACTIVE = 'local-menu,ocr-paddle'
$env:MENU_SEMANTIC_ENABLED = 'true'
$synthetic = (Resolve-Path '.deps/paddleocr-local-v01/samples/01-two-columns.png').Path
$env:MENU_SEMANTIC_ALLOWED_SHA256 = (Get-FileHash -LiteralPath $synthetic -Algorithm SHA256).Hash.ToLowerInvariant()
adb -s $device push $synthetic /sdcard/DCIM/ApprovedSemanticSmoke.png
adb -s $device shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/DCIM/ApprovedSemanticSmoke.png
```

## 实际验证

| 项目 | 结果 |
|---|---|
| HTTP 请求与 JSON 校验 | 本地假传输验证请求体、固定模型、JSON Object、错误净化、Token 字段和授权门槛 |
| 后端测试与 JAR | 本地 32 项通过，0 失败、0 跳过，`bootJar` 构建成功。含原识别和校对回归、错误净化、授权与中断回退 |
| PostgreSQL | 独立空库迁移 V1–V10。V9 演示库副本升级至 V10 前后均保留 6 道菜、7 条参考价、8 份修订 |
| Android 构建 | Debug、未签名 Release 和 Release Lint 成功。0 错误、10 条既有警告 |
| Pixel 7 Android 16 | 从图库导入两页合成图，真实 PaddleOCR 输出 12 和 13 个文字块。语义夹具生成八个候选。排骨改名改价并保存校对草稿，确认后以 3900 分入库。手工饺子确认两个规格，分别为 1800 和 2800 分。无价菜保留 SQL NULL。三道菜在 APP 冷启动后读回。语义未启用和夹具失败时均显示本地规则、保留可校对候选。最终 Debug 重新安装后启动成功 |

Android 设备联调使用独立本地 PaddleOCR 3.7.0、PP-OCRv6 medium CPU 与已有缓存权重。首轮共用 OCR 实例超过既有 30 秒时限。后续采用独立预热实例，从原上传会话重试。此轮模拟器专用配置通过 `MENU_OCR_TIMEOUT_SECONDS=70` 留出本机负载余量，产品默认仍为 30 秒。

根据北京短请求 ¥0.20/¥0.80 每百万输入/输出 Token，4000 输入与 1000 输出的单页预算约 ¥0.0016。本轮真实云 Token 与实际费用均为零。四页数据库审计分别记录夹具成功两页、未启用一页和夹具失败回退一页。合计 640 输入、320 输出为夹具用量。[百炼价格](https://help.aliyun.com/zh/model-studio/model-pricing)

[预发行](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-11-30-qwen-menu-semantic-v0.1)保存无联调凭证的归档 APK 和合成验收证据。设备验证使用独立本机开发构建。

| 附件 | SHA-256 |
|---|---|
| `smart-menu-qwen-semantic-v0.1-archive-debug.apk` | `12f353825823d311ee153f23c56c0ff790db70f525e78450325f1fb8897992ec` |
| `smart-menu-qwen-semantic-v0.1-evidence.zip` | `31a354907e17d9b1386179fe640c4724be82488ee250aa5430a55a0a5a28b164` |
