# 第四阶段第三轮菜单识别与人工校对

核查日期为 2026-11-28。Git 开发前检查点为 `866b39f`。本轮以已经验收的导入链路、PRD、HTML 原型和 Menu Schema V1.0 为基线。竞品证据仅支持图片上传和识别是分步接口、客户端收到已结构化菜品。竞品使用的 OCR 引擎、布局和配对算法仍未知。本轮没有重扫 APK 或使用竞品私有服务。[导入验收](12-image-capture-import-session.md) · [原型](../../项目资料/智能菜单APP_交互原型_V1.0.html) · [PRD](../../项目资料/智能识别菜单APP_立项与完整PRD_V1.0.md) · [REA 第三阶段](../../前三阶段研究归档/美团管家菜单识别第三阶段静态研究.md)

## 交付状态

已实现从真实上传原图创建识别任务、保存 OCR 接口输出、候选配对、校对、批量确认和中央菜单入库的工程链路。当前项目资料没有已获批的 OCR 服务商、合同接口或可用配置。普通本地配置显示「等待 OCR 配置」。额外启用 `ocr-fixtures` 时，仅能查到明确列入夹具文件的图片 SHA-256，Android 展示「本地测试夹具 · 人工标注输入」。夹具使用本地标注，实际 OCR 识别率、市场可用性和真实商家图片效果仍待验证。

## 数据与任务编排

| 实体 | 实现 |
|---|---|
| RecognitionTask | 关联唯一导入会话、商家、门店与目标菜单，记录操作者、创建、启动及终止时间、Provider 名称与版本 |
| RecognitionPage | 复用已上传的 SourceAsset，冻结导入页序、客户端资源 ID 与 SHA-256。OCR 执行由数据库租约和后台工作者管理 |
| RecognitionOcrAttempt | 每次尝试记录 Provider、版本、种类、请求 ID、来源资源、响应文本、可选布局、错误码及耗时依据。原始响应保持文本，不因校对更新 |
| RecognitionRegion | 保留未经校对的原文、原图归一化坐标、阅读顺序和可选置信度 |
| ReviewItem 与 PriceCandidate | 菜名原始片段、标准化名称、区域引用、分类和销售方式建议、全部候选金额／单位／角色／规格提示、关联依据以及版本化校对数据 |
| ReviewAudit | 存储操作者、操作、修改前后快照和时间。入库后关联中央 Product |

当前状态使用既有数据库命名，`waiting_provider` 等待配置，`queued` 待识别，`processing` 识别中，`partial` 部分页失败，`failed` 全部失败，`succeeded` 已完成，`canceled` 已取消。成功页与失败页可共存，重试只重排可重试的失败页。应用关闭或重启后，以导入会话 ID 查询同一任务。首次创建锁定导入记录并检查所有文件，重复提交由唯一约束和查询回执处理。

工作者使用 PostgreSQL 行锁和领取租约，旧租约回调无法覆盖新结果。单进程同时最多执行一页，默认 OCR 调用超时 30 秒、领取租约 90 秒。超时、丢失原图、输入越限与入库失败分别留码。原图丢失或识别失败都保留元数据，重试直接复用 SourceAsset。任务取消不会删除图片或历史尝试。

[Flyway V7](../../backend/src/main/resources/db/migration/V7__menu_recognition_review.sql) · [Schema 增补](../data/menu-schema-v1.0-changes.md) · [任务服务](../../backend/src/main/kotlin/com/menuapp/backend/recognition/RecognitionTasks.kt) · [工作者](../../backend/src/main/kotlin/com/menuapp/backend/recognition/RecognitionWorker.kt)

## Provider 与配对

`OcrProvider` 接收带哈希、尺寸、方向和 MIME 的原图资源及超时，返回请求 ID、原始响应、标准化版面和文字区域。适配器负责坐标换算，配对器独立处理文字几何，中央菜单写入在另一事务入口。未确认 OCR 供应商时，服务不出网。未来供应商凭证由服务端环境变量提供。按稳态限流和预算设置重试，只重试瞬时失败并保留请求 ID。

配对基线按文字框纵向中心聚行，通过多行重复的列间隔与左右价格证据找分栏。栏内以同排、近邻下排、缩进折行、显式规格行生成候选。折行和弱信号标为待核对，多价格保留各自区域与依据，区分原价、优惠价、规格、称重及附加价。缺失价格保持空值。原始文本和原始价格都保留，Provider 置信度可空。列证据稀少、同一文字框混排、无清晰边界或促销标签不完整的结果必须人工核对。[Provider](../../backend/src/main/kotlin/com/menuapp/backend/recognition/OcrProvider.kt) · [配对实现](../../backend/src/main/kotlin/com/menuapp/backend/recognition/MenuPairing.kt)

称重价与线上售价隔离。候选中的按斤、克等价格不能选为线上 SKU。正式确认需要商家填写每份内容、份量及单位，再独立确认线上每份价格或每个 SKU 的价格。线下金额、单位和区域仍保留为候选。套餐和加料已识别为独立提示，完整套餐组成和可选加料关系留待后续建模，本轮可暂缓或明确保留待补充草稿。

## Android 校对与中央菜单

沿用原型的上传进度、结果列表、来源页码、原图和编辑页面结构。新增单页失败重试、等待服务配置、测试夹具标记和校对草稿恢复。列表支持全部或待处理。单项可编辑菜名、选择已有中央分类、选价或手输、拆分规格、暂缓、标记无法识别或软删除错误候选。

每个正式 SKU 由商家确认名字、单位与金额。校对草稿保存到后端，重启从任务重新读取。批量确认要求勾选已保存校对草稿并通过校验。另一步「保存到中央菜单」仅接收明确确认的条目。服务器核对版本、同名和重复请求。同名提示提供改名、暂缓或明确保留为新菜品，本轮没有覆盖既有同名菜品的动作。无价草稿可保存为中央待补充且保留发布阻断。同一确认重发返回已有 Product ID。产品的 `recognition_task_id` 和 `source_region_id` 可追溯到原图。校对端和测试 profile 均未增加平台发布行为。

[Android 页面](../../android/app/src/main/java/com/menuapp/android/recognition/RecognitionScreen.kt) · [校对服务](../../backend/src/main/kotlin/com/menuapp/backend/recognition/RecognitionReview.kt)

## API

以下路径以 `/api/v1/recognition` 为前缀。由现有服务端开发会话确定商家、门店和目标菜单。每条读写按范围检查。仅在已有 local-menu 回环环境、数据库和图片导入开启且 `MENU_RECOGNITION_ENABLED=true` 时注册。

| 方法和路径 | 作用 |
|---|---|
| `PUT /imports/{clientSessionId}` | 核实已上传原图，创建或返回同一任务 |
| `GET /imports/{clientSessionId}` | 断线或重启后查已有任务 |
| `GET /{task}` | 任务状态、原图哈希和有序页面 |
| `POST /{task}/retry` | 检查 Provider 可用性或重排可重试失败页 |
| `POST /{task}/cancel` | 停止未完成任务，保留证据 |
| `GET /{task}/review` | 候选、来源区域、分类、已存校对状态 |
| `PUT /{task}/review/{item}` | 版本控制下保存、确认、暂缓、标记无法识别或删除 |
| `POST /{task}/confirm` | 批量确认已审阅且被显式选中的条目 |
| `POST /{task}/save` | 事务保存选中的已确认条目到中央菜单 |

## 评估设计与批准材料

当前只有可复现的合成菜单与人工坐标，尚无完整标注图像集。首轮计划纳入约 300 张自有或有权使用的菜单照片，按商家或同一物理菜单划分训练、验证和测试，避免同版菜单跨集合。分层覆盖普通菜单与称重餐饮、主食加料及套餐，至少包含多栏、折行、大小份、无价、原价与优惠价、倾斜和模糊。标注菜名、类别、区域、金额分、规格、计价单位、名称—价格关联及销售规则。称重样本分别标注线下单位和图片是否明确标出线上份量，缺失项留空。

真实 OCR 评测报告字符错误率、中文菜名和金额字段准确性、金额单位错误、几何框召回、多栏跨列错误、菜名价格配对 P/R/F1、多规格或销售规则完整率、人工修改率、无法识别比例。普通餐馆与称重、套餐、加料分开报告分母。当前阶段的两页夹具只衡量后处理与业务校对链路，不能据此计算真实 OCR 字符指标或人工修改率。

### 可送审批的服务商

| 候选 | 文档核对 | 成本与审批条件 |
|---|---|---|
| 腾讯云 `GeneralAccurateOCR` | 支持中文、数字、常见符号和文字框。Base64 上限 10M，接口文档给出默认 10 次／秒。静态菜单多栏与货币符号准确性需实测，按页调度 | 公开价 1000 次资源包 400 元，0 至不足 1 万次／月按量阶梯为 0.50 元／次，实际额度与地区以账号合同为准。条款说明境内处理，需确认问题数据用途、保留和删除，并审批样本范围。[接口](https://cloud.tencent.com/document/product/866/34937) · [计费](https://cloud.tencent.com/document/product/866/17619) · [服务条款](https://cloud.tencent.com/document/product/301/96890) |
| 百度通用文字识别高精度含位置版 | 支持中文，返回文字区域，官方技术参考给出 Base64 上限 4M、长边上限 4096。价格、货币、版面折行和多栏需用同一标注样本评估。逐页请求及实际 QPS 以账户约定为准 | 公开价 1 万次资源包 380 元。可另评估内网私有化方案。公有云需书面明确地区、保留、删除、训练用途及诊断数据范围。[技术参考](https://ai.baidu.com/ai-doc/OCR/rkibizxtw) · [价格](https://ai.baidu.com/ai-doc/OCR/9k3h7xuv6) · [私有化说明](https://ai.baidu.com/tech/ocr_private) |

价格核查日期为 2026-11-28。审批时确认版本、测试地区、数据授权、预算、允许格式和尺寸、并发限额、超时、限流码、计费重试及服务协议。不同服务的页面大小上限低于当前原图允许的 25 MiB 时，后续适配器创建独立衍生图并保存变换，原图保持不动。

## 构建命令

在项目根目录，使用现有 JDK 和 Gradle，后端测试连接独立识别测试库。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\openjdk\jdk-21.0.8'
$env:GRADLE_USER_HOME = Join-Path (Get-Location) '.gradle'
$env:MENU_CENTRAL_TEST_DB_URL = 'jdbc:postgresql://127.0.0.1:55432/menu_central_it_recognition_20261128'
$env:MENU_DB_PASSWORD = (Get-Content .deps/bootstrap-db.password -Raw).Trim()
.\backend\gradlew.bat -p backend '-Dorg.gradle.jvmargs=-Xmx512m -Dfile.encoding=COMPAT' test bootJar --offline --no-daemon --console=plain
$a = 'C:\Users\ztq\AppData\Local\Temp\menu-android-source-4a91b8c0'
$env:MENU_DEV_ANDROID_TOKEN = (Get-Content .deps/central-local-session.json -Raw | ConvertFrom-Json).token
& "$a\gradlew.bat" -p $a :app:assembleDebug :app:testDebugUnitTest :app:assembleRelease '-Dorg.gradle.jvmargs=-Xmx2g -Dfile.encoding=COMPAT' '-Pkotlin.incremental=false' --offline --no-daemon --console=plain
```

[后端测试构建日志](../../.deps/recognition-backend-verified.log) · [Android 构建日志](../../.deps/recognition-android.log) · [Debug APK](../../.deps/smart-menu-recognition-debug.apk)

## 实际测试结果

后端 18 项通过，0 失败、0 跳过。涵盖 PostgreSQL 17.12 上的上传校验、稳定任务 ID、跨商家和门店拒绝、原始响应持久化、部分失败重试、校对版本冲突、同名拦截、重复提交回执和取消保留原图。称重测试拒绝把 32 元／斤的候选用作线上价，并接受商家单独输入的 17.80 元／份和 450 克份量，线下候选仍保留 32 元／斤。演示库从空库实际迁移 V1–V7。[测试 XML](../../.deps/recognition-test-results/TEST-com.menuapp.backend.menu.MenuIntegrationTest.xml) · [Flyway 启动日志](../../.deps/recognition-device/backend.log)

Android Debug 与 Release（含 Lint）通过。Android JVM 测试任务为 `NO-SOURCE`，功能测试在 Pixel 7 Android 16 模拟器通过。Debug APK 签名验证通过，SHA-256 为 `8d606ec930ffe346608f229f4f35d053ba285c42f2f499272a255fa0b7a1b450`。Release 三份 DEX 均未包含本地会话值和识别回环 URL，清单未申请 INTERNET 权限。[签名日志](../../.deps/recognition-device/apk-signature.log) · [Release 权限核查](../../.deps/recognition-device/release-permissions.log)

| 模拟器与数据库步骤 | 实测 |
|---|---|
| 相册导入、真实上传、创建识别任务 | 上传两份图片得到两个 SourceAsset。原图哈希和页序准确，识别沿用这些资源，无重新上传。无 Provider 时 UI 显示等待配置，后台无候选／中央菜品 |
| 明确启用夹具并恢复任务 | 重连保留同一任务 ID。第一页成功，第二页首次返回夹具超时。点击重试只处理第二页，最终为「夹具校对就绪」。数据库保存两份成功原始响应和一条超时日志 |
| 多规格与校对重启 | 编辑「招牌牛肉」，逐项选用 26 元和 39 元的候选并勾选每个 SKU。保存校对草稿后强停 APP，重新打开任务后恢复改名与规格勾选 |
| 批量确认、无价、正式入库 | 批量确认已校对规格项，另单独确认无价时蔬为待补充草稿。只勾选两项入库，在中央菜单读回一项启用、多规格两条 2600／3900 分，另一项状态 `draft` 且金额为 SQL `NULL`。其余九条候选仍留在校对会话，两道菜均保存任务来源 |

本地夹具输入由人工标注的文字区域生成。下表为真实应用流程中后处理与标注逐条比较的计数，金额、单位、角色、规格和菜名同时一致才算命中一条关联。两组都没有多报的关系。真实 OCR 字符准确率、人工修改率和无法识别比例仍未评估。

| 合成场景 | 菜名命中 | 分类命中 | 价格关联命中 | 特殊标签 |
|---|---:|---:|---:|---|
| 普通餐馆，多栏、折行、缺价、优惠、多规格 | 8/8 | 8/8 | 9/9 | 多规格 1/1 |
| 特殊餐饮，称重、套餐、加料 | 3/3 | 3/3 | 3/3 | 3/3 |

[合成样本与标注](../../.deps/recognition-fixtures/annotations.json) · [离线配对比较](../../.deps/recognition-device/pairing-evaluation.json) · [PostgreSQL 核对](../../.deps/recognition-device/postgresql-verification.log) · [设备命令与断言](../../.deps/recognition-device/commands.log)

[未配 OCR 时状态](../../.deps/recognition-device/01-waiting-provider.png) · [部分页失败](../../.deps/recognition-device/02-fixture-partial.png) · [校对列表](../../.deps/recognition-device/04-review-list.png) · [逐规格确认](../../.deps/recognition-device/05-variant-confirmation.png) · [重启后校对](../../.deps/recognition-device/06-review-restored.png) · [中央菜单结果](../../.deps/recognition-device/08-central-menu.png)

复演使用本轮独立 PostgreSQL 和回环服务。先按导入验收文档设置本地变量，数据库改为 `menu_recognition_demo_20261128`，加 `MENU_RECOGNITION_ENABLED=true`，再运行目标设备脚本的 `intake` 阶段。配置已确认本地测试的 `SPRING_PROFILES_ACTIVE=local-menu,ocr-fixtures` 与 `MENU_OCR_FIXTURE_FILE` 后，在同一导入任务运行 `fixture` 和 `review` 两阶段。切换 Java 进程时，第一次点击检查配置遇到旧连接超时，重连 ADB 并冷启动 APP 后恢复。脚本中的 `fixture` 阶段包含这两个恢复步骤。[启动脚本](../../.deps/recognition-device-setup.ps1) · [设备脚本](../../.deps/recognition-device-test.py) · [样本生成脚本](../../.deps/recognition-generate-fixtures.py)

## 未完成与下一步

真实 OCR 联调、真实菜单指标、不同手机和 Android 版本的复验仍待开展。校对页当前在设备本地有原图时提供预览，同时显示来源文字。远端补图和坐标叠加待后续接入。原型中的批量分类、合并同名和校对页手动新增菜品本轮未实现。按批准范围使用小批有权样本对比 Provider，优先验证中文小字、数字／货币符号、多栏及线下称重。在验收真实 OCR 后补齐复杂套餐和自选加料编辑、跨页配对、系统级数据保留与生产授权。
