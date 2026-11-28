# 第四阶段第一轮中央菜单交付报告

日期为 2026-11-28。开发前本地 `main` 安全检查点为 `12ac808`，本轮改动保留在该提交之后的工作区。本轮使用 PRD 的 FR-006、HTML 原型的 `home`、`central`、`categories`、`edit`、`rules` 和 Menu Schema V1.0。[PRD](../../项目资料/智能识别菜单APP_立项与完整PRD_V1.0.md) · [HTML 原型](../../项目资料/智能菜单APP_交互原型_V1.0.html) · [Menu Schema V1.0](../data/menu-schema-v1.0.md)

## 本轮实现

- 首页保留拍照识别主入口，中央菜单从「查看菜单」进入。手动新增与编辑作为中央菜单辅助操作。拍照与相册入口在当前构建中显示为未开放。
- 分类可新增、查询、改名、排序和归档。归档只从可选和活动分类列表隐藏分类，原菜品和外部关联保留。
- 中央菜品支持列表、详情、搜索、分类筛选、创建、编辑、草稿、正式保存及归档。已保存状态从真实后端读取。
- 固定价格使用独立中央参考价。多规格的名称、计价单位、整数分价格、确认记录及启用状态分别保存。已有 SKU 停用后保留 ID 及历史。菜单写入按菜单加锁，更新要求产品或分类期望版本。
- 无价草稿保留名称、分类和描述，金额为 SQL `NULL`。固定价区分 `missing`、`pending`、`confirmed`。不完整规格放在草稿快照，完整确认后才写正式 SKU 和价格。识别候选独立追加，通过来源区域追溯。
- 菜品归档只写中央状态和修订。在售映射要求人工确认，保留平台外部 ID、SKU 关联、配置和发布记录。中央参考价与平台售价分表。
- 开发身份由本地后端配置映射到 `Merchant → Store → MasterMenu` 和有效操作者。客户端只传本地会话凭证。后端要求 `local-menu` profile、数据库启用、回环监听并检查请求来源；读取和写入使用租户与门店范围，数据库用复合外键校验归属。Android Release 源集提供空服务接入，Debug 测试凭证和明文回环配置只进入 Debug。

## 文件清单

| 位置 | 新增或修改 |
|---|---|
| `backend/src/main/resources/db/migration/` | 新增 [V2 中央菜单](../../backend/src/main/resources/db/migration/V2__central_menu.sql)、[V3 识别价格证据](../../backend/src/main/resources/db/migration/V3__recognition_price_evidence.sql)、[V4 平台归档依赖](../../backend/src/main/resources/db/migration/V4__platform_archive_links.sql)、[V5 价格变更审计](../../backend/src/main/resources/db/migration/V5__menu_price_corrections.sql) |
| `backend/src/main/kotlin/com/menuapp/backend/menu/` | 新增 `MenuModels.kt`、`MenuRepository.kt`、`MenuService.kt`、`MenuController.kt`、`DevMenuAccess.kt` |
| `backend/src/main/` | 修改 `kotlin/com/menuapp/backend/ApiExceptionHandler.kt`、`resources/application.yml` |
| `backend/src/test/kotlin/com/menuapp/backend/menu/` | 新增 `MenuIntegrationTest.kt` |
| `android/app/` | 修改 `build.gradle.kts`、`src/main/java/com/menuapp/android/MainActivity.kt` |
| `android/app/src/main/java/com/menuapp/android/menu/` | 新增 `MenuData.kt`、`MenuViewModel.kt`、`MenuScreens.kt`、`MenuEditor.kt`。包含首页入口、中央菜单、分类、详情、菜品编辑和销售规则页 |
| `android/app/src/{debug,release}/java/com/menuapp/android/` | 两个构建源集分别新增 `LocalMenuRepository.kt` |
| `docs/engineering/` | 新增本报告 |
| `.deps/` | 本地保留 APK、构建日志、测试 XML、模拟器脚本与运行证据 |

## 后端 API

统一路径前缀为 `/api/v1/menu`，仅启用本地开发配置后注册。创建返回 HTTP 201。更新建议以服务器最新版本为准。

| 方法和路径 | 功能 |
|---|---|
| `GET /`（实际请求 `/api/v1/menu`） | 菜单、分类和菜品列表。支持 `q`、`categoryId`、`includeArchived` |
| `GET /categories` | 分类排序列表，支持 `includeArchived` |
| `POST /categories`、`PUT /categories/{id}` | 创建、改名及调整 `sortOrder` |
| `POST /categories/{id}/archive` | 分类归档 |
| `GET /products/{id}` | 菜品详情、SKU、参考价、规则、草稿 SKU、在售映射摘要与价格阻断原因 |
| `POST /products`、`PUT /products/{id}` | 事务保存菜品、规格和参考价。可传 `saveAsDraft=true` |
| `POST /products/{id}/archive` | 菜品归档。仍在售时要求 `acknowledgeOnSale=true` |
| `GET /products/{id}/price-candidates` | 独立读取本门店的识别候选，候选写入以本地数据层验证 |

## 构建与已执行测试

以下命令从项目根目录运行。Gradle 进程使用现有 JDK 21.0.8 和 Gradle 8.14.3。Windows 上的 Android 构建使用上一轮的纯 ASCII 目录联接。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\openjdk\jdk-21.0.8'
$env:GRADLE_USER_HOME = Join-Path (Get-Location) '.gradle'
$env:MENU_CENTRAL_TEST_DB_URL = 'jdbc:postgresql://127.0.0.1:55432/menu_central_it_20261128'
$env:MENU_DB_PASSWORD = (Get-Content .deps/bootstrap-db.password -Raw).Trim()
.\backend\gradlew.bat -p backend '-Dorg.gradle.jvmargs=-Xmx512m -Dfile.encoding=COMPAT' test bootJar --offline --no-daemon --console=plain
$android = 'C:\Users\ztq\AppData\Local\Temp\menu-android-source-4a91b8c0'
$env:MENU_DEV_ANDROID_TOKEN = (Get-Content .deps/central-local-session.json -Raw | ConvertFrom-Json).token
& "$android\gradlew.bat" -p $android :app:assembleDebug :app:testDebugUnitTest '-Dorg.gradle.jvmargs=-Xmx2g -Dfile.encoding=COMPAT' '-Pkotlin.incremental=false' --offline --no-daemon --console=plain
& .\.deps\android-build-sdk\build-tools\35.0.0\apksigner.bat verify --verbose .deps/smart-menu-central-debug.apk
& .\.deps\central-menu-emulator-test.ps1
```

| 检查 | 结果 |
|---|---|
| 后端 | 通过。1 个健康测试和 9 个业务集成测试，0 失败、0 跳过。业务测试使用 PostgreSQL 17.12，覆盖分类创建、查询、排序、归档及关联保留，菜品创建、搜索、修改、并发版本冲突，SKU 创建、改价、停用，无价和待确认及发布前价格阻断，候选独立保存，平台映射与发布记录留存，跨商家和跨门店隔离 |
| 数据库 | 两个本轮独立测试库由确认过的项目专用 PostgreSQL 容器创建。演示库从空库完整执行 V1–V5。原数据库和旧迁移保留 |
| Schema 案例 | 使用原十个场景的夹具。案例 1、2、6、7、8、9 的本轮能力通过实际 API 检查，案例 10 检查发布历史保留及状态枚举夹具。案例 3–5 验证数据示例的既有规则，称重、套餐和选项业务未纳入运行验收 |
| Android 构建 | `assembleDebug` 成功，签名通过。JUnit 任务为 `NO-SOURCE`，设备操作结果另列 |
| Release 开发身份隔离 | Kotlin 及 DEX 生成通过。检查合并 Manifest，未包含 Debug 网络配置。扫描两份 Release DEX，未发现开发会话值、`LOCAL_MENU_TOKEN` 或本地 API 地址。完整 `assembleRelease` 在离线 Lint 阶段因缺少 `lint-gradle:31.13.2` 缓存而中止，未进行 Release 安装 |

[后端构建与测试日志](../../.deps/central-backend-test-final.log) · [中央菜单测试 XML](../../.deps/central-backend-test-results/TEST-com.menuapp.backend.menu.MenuIntegrationTest.xml) · [Android Debug 构建日志](../../.deps/central-android-debug.log) · [Debug APK](../../.deps/smart-menu-central-debug.apk)

APK SHA-256 为 `c5cdf0ed4066f6164e9f0aba56294134bb8b810ac4047e9afe12591e2f8ced94`。

## Pixel 7 Android 16 模拟器验收

使用独立 Pixel 7 API 36 AVD `MenuCentral_API36_20261128-135009`，设备号 `emulator-5580`。本轮 APK 通过 ADB 安装，通过 `adb reverse tcp:18080 tcp:18080` 连接 Windows 本地 Spring Boot。启动、安装、ADB 操作、UI Automator 中的实际页面和数据库核对结果已归档。验收脚本退出码为 0，输出 `CENTRAL MENU ANDROID ACCEPTANCE: PASS`。[执行命令与结果](../../.deps/central-emulator-20261128-135009/commands.log) · [服务与 Flyway 日志](../../.deps/central-emulator-20261128-135009/backend.log) · [运行脚本](../../.deps/central-menu-emulator-test.ps1) · [设备日志](../../.deps/central-emulator-20261128-135009/device-logcat.txt)

| 操作 | 实测结果 |
|---|---|
| 安装、首启、查看菜单 | 安装返回 `Success`，冷启动返回 `Status: ok`，点击「查看菜单」进入中央菜单 |
| 分类与菜品列表 | 在分类管理创建 `Hot-135009`，保存后从后端读回，中央菜单出现可选分类和菜品列表 |
| 正式保存多规格 | 创建 `Braised-135009`，保存并重新打开详情。小份 19.90 元／份，大份 28.00 元／份 |
| 修改菜品 | 通过详情编辑，列表显示新名称 `Braised-135009-Edited` |
| 无价草稿 | 创建 `Draft-135009`，点击保存草稿，列表提示「已保存为待补充」，详情显示「价格待补充」 |
| 进程重启与搜索 | 强制停止 APP 进程后重新冷启动，中央菜单重新读到两条记录。搜索草稿仅显示匹配结果，详情仍显示缺价 |
| 后端异常 | 停止本轮后端进程，APP 返回中央菜单时显示「无法连接本地后端，请重试。」并提供重试入口 |

对演示库的只读查询核对到 `Braised-135009-Edited|active|小份:1990:confirmed,大份:2800:confirmed` 和 `Draft-135009|draft|-:NULL:missing`。测试结束后关闭本轮专用模拟器与后端进程，保留独立测试库中的验收数据。

[首页](../../.deps/central-emulator-20261128-135009/01-home.png) · [分类列表](../../.deps/central-emulator-20261128-135009/02-categories.png) · [多规格详情](../../.deps/central-emulator-20261128-135009/03-product-two-skus.png) · [无价草稿列表](../../.deps/central-emulator-20261128-135009/04-draft.png) · [重启后草稿详情](../../.deps/central-emulator-20261128-135009/05-restart-and-draft-detail.png) · [后端不可用](../../.deps/central-emulator-20261128-135009/06-backend-unavailable.png)

## 本机手动复演

使用项目现有 PostgreSQL 容器和已初始化的 `menu_central_demo_20261128`。以下命令在新的 PowerShell 会话从项目目录启动仅监听本机的服务。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\openjdk\jdk-21.0.8'
$local = Get-Content .deps/central-local-session.json -Raw | ConvertFrom-Json
$env:SPRING_PROFILES_ACTIVE = 'local-menu'
$env:MENU_HTTP_ADDRESS = '127.0.0.1'
$env:MENU_HTTP_PORT = '18080'
$env:MENU_DB_ENABLED = 'true'
$env:MENU_DB_URL = 'jdbc:postgresql://127.0.0.1:55432/menu_central_demo_20261128'
$env:MENU_DB_USER = 'menu_bootstrap'
$env:MENU_DB_PASSWORD = (Get-Content .deps/bootstrap-db.password -Raw).Trim()
$env:MENU_DEV_SESSIONS = ConvertTo-Json -Compress -InputObject @(@{
    token = $local.token; actorId = $local.actorId; storeId = $local.storeId; menuId = $local.menuId
})
& "$env:JAVA_HOME/bin/java.exe" -jar backend/build/libs/menu-backend-0.1.0.jar
```

启动 Pixel 7 API 36 模拟器。在另一个 PowerShell 会话中执行以下命令。此处 `-e` 选择唯一连接的模拟器，有多台模拟器时使用 `-s` 指定序列号。

```powershell
$adb = '.deps/android-build-sdk/platform-tools/adb.exe'
& $adb devices -l
& $adb -e reverse tcp:18080 tcp:18080
& $adb -e install -r .deps/smart-menu-central-debug.apk
& $adb -e shell am start -W -n com.menuapp.android/.MainActivity
```

## 原型与 Schema 对照

| 内容 | 本轮取舍 |
|---|---|
| 分类管理 | 保留分类列表和「新增分类」弹窗。本轮要求的编辑、排序和归档补在原分类页面。排序值按从小到大应用，分类增加可空 `archived_at`，原 Schema 字段和已存在菜品关联继续保留 |
| 菜品详情与草稿 | 在原列表增加「查看详情」，同时保留编辑和归档入口。编辑保留「取消／保存菜品」，增加本轮明确要求的「保存草稿」。无价时列表显示「待补充」 |
| 原型演示功能 | 原图查看、复制、图片演示标记、套餐、自选加料、称重、时价、识别校对及平台发布暂未纳入。平台页面保留三个平台入口位置与接入状态。原型的演示授权和模拟发布数据未接入 APP |
| 本轮可编辑规则 | 固定价和多规格。规格计价单位和启用开关源自 Schema 及本轮要求。手工规格草稿由修订快照持久化。正式 SKU、价格候选和平台 SKU 分表 |
| 数据与身份 | 本地开发会话由后端在已知门店解析。正式登录、注册、账号授权及生产端接入仍待后续确认 |

## 后续工作

下一轮优先接入 Android 相机和相册多图采集，建立可恢复的导入会话，打通从图片到可校对草稿的入口。随后接入获批识别服务、保存来源证据和候选。平台授权及真实商品发布按后续阶段验收。
