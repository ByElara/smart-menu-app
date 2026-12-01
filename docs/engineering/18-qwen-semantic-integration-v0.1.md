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

## PR #9 验收修正

本次在原 PR 分支补齐套餐和加料的人工校对。已有的 PaddleOCR、语义契约字段、Menu Schema V1.0、Flyway V1–V10 和中央菜单发布边界沿用原设计。语义提示词修订为 `menu-linking-v0.1.1`，用原有 `option_groups` 表达有证据支持的加料归属。Qwen 默认关闭，本轮使用合成菜单和本地语义夹具。

| 审核项 | 实现及边界 |
|---|---|
| 明确归属的加料 | 根据已关联至主菜的语义证据生成自选组草稿，保留 OCR 原文、区域和可空加价。原文没有选项限制时使用可编辑的 0–1 草稿值，商家在校对页核对后确认。 |
| 待关联加料 | 从当前任务的可编辑主菜或已启用的中央主菜中选择。关联至当前任务后重回主菜草稿确认。关联至中央菜单主菜时，加价未知可先记录归属和空金额，确认加价后才写入正式自选组。加料来源和选中主菜留在校对记录中。 |
| 套餐组成 SKU | 套餐组成选择复用中央菜单的有效规格列表。换商品清除上次的规格。有多个有效 SKU 时须明确选择，无 SKU 的普通商品直接选商品。保存时后端核对 SKU 所属商品和有效状态。 |
| 关系线索 | 校对页区分套餐组成、套餐替换、自选组、自选选项、加料和未归属文字，可查看原文和区域 ID。套餐替换保留待确认线索。 |

实施位置包括 [Android 校对页](../../android/app/src/main/java/com/menuapp/android/recognition/RecognitionScreen.kt)、[后端校对事务](../../backend/src/main/kotlin/com/menuapp/backend/recognition/RecognitionReview.kt)、[关系持久化](../../backend/src/main/kotlin/com/menuapp/backend/recognition/ReviewRelations.kt)、[语义契约](../../backend/src/main/kotlin/com/menuapp/backend/recognition/SemanticContract.kt)和[集成测试](../../backend/src/test/kotlin/com/menuapp/backend/menu/MenuIntegrationTest.kt)。

### 本机后端及构建结果

| 项目 | 实际结果 |
|---|---|
| `bootJar test --rerun-tasks --offline` | JAR 成功。33 项测试通过，其中 22 项连接独立 PostgreSQL，0 失败、0 跳过。集成测试覆盖无 SKU 组成、多 SKU 必选、跨商品 SKU 拒绝、两类主菜加料归属、未知加价、门店隔离及重复提交。 |
| Flyway 文件和空库 | 沿用 V1–V10，独立空库逐条迁移成功。原始迁移 SQL 与 Menu Schema V1.0 无变更。 |
| `:app:assembleDebug :app:assembleRelease :app:lintRelease --offline` | Debug 和未签名 Release 构建成功。Release Lint 为 0 错误、10 条既有警告。 |
| GitHub 检查 | 本节测试结果来自本机执行。 |

归档 Debug APK 为单独构建。`apksigner verify --verbose` 验证 v1 和 v2 签名，设备业务联调用单独的本地会话构建。证据包保存已清理个人路径的命令、截图、Flyway 结果和数据库读回数据。

### Pixel 7 Android 16 验收结果

1. 从 Android 图库导入 `03-relations-synthetic.png` 并上传到本地后端。PaddleOCR 3.7.0、PP-OCRv6 medium CPU 实际输出 23 个 OCR 区域。该页使用与原图 SHA-256 对应的语义夹具。显示了两条未归属文字。
2. 在校对页将加脆海苔关联到本次识别的双人烤肉套餐，采用有原文证据的加价 2 元。将另一条待定加料关联到已有中央主菜时先保存未知加价，数据库校对审计保留 `null`。补填 3 元后才写入该主菜加料组。
3. 套餐组成从「大份」切换到无 SKU 的商品时规格清除。切回多规格商品后手工重新选择「大份」，将组成改为 3 份和加价 2.50 元，另一项用无 SKU 商品。确认汤底选项、芝士片加料及已关联的海苔后，将 89 元套餐保存到中央菜单。替换关系仍在校对证据中，中央菜单没有自动生成替换规则或独立加料商品。
4. 强制停止并冷启动 APP，重新打开中央菜单中的套餐详情。前后两次后端详情完全一致。独立 PostgreSQL 合成库记录一个本任务入库商品，匹配两个组成关系和已确认选项。

证据中 `screenshots/01` 至 `05` 对应识别来源、未归属文字、两种加料归属与替换证据。`screenshots/06` 至 `09` 对应指定规格、无 SKU 组成、自选项和冷启动回读。`results/central-proof.json` 和 `results/device-database-audit.json` 保存读回值与数据库审计，`logs/device-run.log` 保留测试脚本的中间修正及最终结果。

### 本轮附件

交付状态为待负责人复验。[PR #9](https://github.com/ByElara/smart-menu-app/pull/9) · [修正预发行](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-01-qwen-semantic-review-relations-v0.1)

| 附件 | SHA-256 |
|---|---|
| `smart-menu-qwen-semantic-review-relations-v0.1-archive-debug.apk` | `650c3c6dd87946d6a0eb2b4fee45fa5a9b3dd933144084d0745a06897fd128bc` |
| `smart-menu-qwen-semantic-review-relations-v0.1-evidence.zip` | `b70f7378f4b94e3b9a561cd0b9561310edeaef82b1b7826bbac194a1138c3c66` |

实际百炼用量和费用均为零。真实商家图片或 OCR 文本的使用审批仍依照原授权台账。

## PR #9 加料关联生命周期修复

基线为 [`71e92674d1f89b87f5f78d3102b5dc67a0fc1e35`](https://github.com/ByElara/smart-menu-app/commit/71e92674d1f89b87f5f78d3102b5dc67a0fc1e35)。原逻辑在关联时把加料候选标记为 `saved`，主菜退出校对时只更新主菜。加料候选因此可能停在 `saved`，无法重新选择主菜。

主菜执行暂缓、无法识别或删除时，后端在同一识别任务锁和数据库事务内核对双方关系。来源须属于同一商家、门店与任务，并仍指向当前主菜，且尚未形成中央商品。加料恢复为 `draft`，保留 OCR 原文、区域、原价候选和最新人工编辑的名称及加价。源行清除 `add_on_target`，主菜按稳定 `sourceItemId` 移除对应选项与关系线索。自动生成的加料组在移除其最后一个选项时删除，其他手工选项和组保留。

草稿保存与确认继续保留关系。正常入库沿用中央菜单的原有选项结构。`targetKind=central` 仍可记录空加价，金额确认后才加入正式加料组。Android 用原校对页刷新服务端返回的状态，增量字段只在识别校对草稿中传递。Flyway、PaddleOCR、Qwen 识别逻辑和中央菜单结构沿用基线。

每次变更检查请求版本，写入时再次匹配记录版本，并保存主菜与每条加料的独立前后快照。旧草稿可从有完整审计链且选项位置仍可证实的记录恢复来源 ID。旧版曾编辑过且无法证明来源的选项保留，避免误删手工选项；加料候选仍释放回待关联。已在旧版变成不可编辑的历史记录未做批量修复。

### 本轮回归

| 检查 | 实际结果 |
|---|---|
| `./gradlew bootJar test --rerun-tasks --offline` | JAR 构建成功。38 项通过，0 失败、0 跳过，其中 27 项在独立 PostgreSQL 17.12 执行。空库 V1–V10 迁移全部成功。 |
| 新增数据库用例 | 5 个，包含暂缓、无法识别和删除三个参数化用例，以及并发和旧版审计恢复两个用例。验证多源解除、同名手工项保留、主菜相互隔离、中央加料待确认、证据与审计一致、重复请求、版本冲突和跨门店拒绝。既有套餐入库用例增加已入库关联保护的断言。 |
| `./gradlew :app:assembleDebug :app:assembleRelease :app:lintRelease --offline` | Debug 和未签名 Release 构建成功。Release Lint 0 错误。10 条既有警告的文件、行号和类型均与上一轮一致。 |
| Pixel 7 Android 16 模拟器 | 导入合成菜单，经本地 PaddleOCR 与语义夹具生成候选。在主菜校对页将已关联海苔加价改为 2.75 元并保存草稿。将主菜暂缓后，加料恢复待关联并保留 2.75 元和原始证据。用同一候选重新关联已有中央主菜，后端读回 275 分。无法识别、删除和并发由 PostgreSQL 集成覆盖。 |

### 本轮预发行

归档 APK 单独构建并通过签名验证，证据 ZIP 包括 3 张模拟器截图、构建与测试日志、Flyway 结果和模拟器读回记录。状态为等待负责人验收。真实百炼调用和费用为零，正式联调仍待批准。[PR #9](https://github.com/ByElara/smart-menu-app/pull/9) · [生命周期修复预发行](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-01-qwen-addon-lifecycle-v0.1)

| 附件 | SHA-256 |
|---|---|
| `smart-menu-qwen-addon-lifecycle-v0.1-archive-debug.apk` | `fda9379985a3f2eb8c4234ccf074c075311fc1b7fb1e9e5f3f55d546bc9b0cea` |
| `smart-menu-qwen-addon-lifecycle-v0.1-evidence.zip` | `179f8e6d9a0e4cb40fd14a9e3dbdff24d7318833e806607ff57d895b06812953` |
