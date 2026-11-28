# 第四阶段第二轮菜单图片采集与可恢复导入

日期为 2026-11-28。开发前 Git 检查点为本地 `main` 的 `68cd47b`，本轮变更保留在工作区。采用 PRD 的 FR-002、FR-003，HTML 原型的 `home → import → photos → quality → processing`，以及竞品研究已证实的图片上传和识别分步边界。[原型](../../项目资料/智能菜单APP_交互原型_V1.0.html) · [PRD](../../项目资料/智能识别菜单APP_立项与完整PRD_V1.0.md) · [REA 总索引](../../前三阶段研究归档/美团管家菜单识别逆向研究总索引.md)

## 实现范围

- 相机使用 CameraX `PreviewView` 和 `ImageCapture`，由生命周期管理预览。拍照完成进入确认页，支持继续拍、预览、替换单页、删除。首次请求相机权限，拒绝时可继续用相册，永久拒绝时提供系统设置入口。[CameraX 拍摄文档](https://developer.android.com/media/camera/camerax/take-photo)
- 相册使用 `PickMultipleVisualMedia`，处理系统返回的有序列表。每次把选中的外部 URI 内容复制到私有存储，按同一会话的 SHA-256 去重，商家可再打开相册继续添加，也可在确认页调整最终页序。Manifest 无全盘媒体读取权限。[Android Photo Picker](https://developer.android.com/training/data-storage/shared/photo-picker)
- 相机和相册共用图片检查和持久化逻辑。设备 SQLite 存储稳定资源 UUID、会话 UUID、页序、来源、MIME、字节数、宽高、EXIF 方向、哈希、时间、上传状态和后端资源 ID。UUID 对应 `noBackupFilesDir/menu-originals` 中的原图文件。先写暂存文件，再用同目录重命名和 SQLite 事务提交；失败保留原有记录，过期孤立文件在启动时清理。
- 当前支持 JPEG、PNG，每任务最多 30 张，每张最多 25 MiB、48 百万像素、任一边不超过 16384 像素。文件不可读和格式错误时提示重选，短边低于 480 像素时提示补拍。预览根据 EXIF 调整方向并采样，上传使用原始字节。无自动裁切、重编码或处理图覆盖。
- 导入会话独立于中央菜单。全部上传通过后，界面显示「待 AI 识别」。未创建识别结果或正式菜品、规格。

## 状态机与可靠性

| 状态 | 进入条件和可用操作 |
|---|---|
| `COLLECTING` | 创建或修改图片，可继续添加、重拍、调序或删除 |
| `DRAFT` | 用户保存草稿，可从首页恢复并继续编辑 |
| `READY_TO_UPLOAD` | 用户提交或重试，冻结页清单，网络可用后进入队列 |
| `UPLOADING` | WorkManager 领取会话，按页上传，显示已确认张数及传输进度 |
| `PARTIAL_FAILED` / `UPLOAD_FAILED` | 有未确认图片，区分已有成功与全部未成功；显示失败原因，可继续重试 |
| `UPLOADED` | 稳定资源 UUID、SHA-256 和服务端资产 ID 均核实，显示待 AI 识别 |
| `CANCELED` | 保留取消记录并清理本机副本；已提交任务同步取消，服务端继续保留已上传原图 |

采用 WorkManager 的网络约束、每会话唯一工作和有限自动退避。SQLite 保存待处理标记，进程重启后重新接续，原图缺失时提示重选。后台无 OCR 工作。应用在前台时可返回首页而保留上传任务。[Android 持久任务调度](https://developer.android.com/develop/background-work/background-tasks/persistent)

每次恢复实际上传前先查询服务端完整清单。超时或连接重置后先查询该页。服务端已确认的页面跳过；当无法核实状态时保留错误和重试入口。重新打开已完成或已停下的失败任务会再查询服务端，设备原图独立核实。服务端在事务中按会话串行修改，以会话内资源 UUID 与 SHA-256 检查重复请求，同一合格页返回同一 SourceAsset ID。

## 数据库、存储与 API

Flyway V6 增加 `import_session` 和 `import_page`，复用 `source_asset(kind=original)`。图片二进制通过 `ImportObjectStore` 写入项目本地私有目录，PostgreSQL 只记录关系和元数据。文件在同目录暂存，服务端流式核验长度及哈希，读取检查 JPEG／PNG 和尺寸，最后原子移动。取消只做逻辑标记。已保存原图继续保留，经授权的相应会话可核对文件状态。 [Flyway V6](../../backend/src/main/resources/db/migration/V6__image_import_sessions.sql) · [Schema 变更记录](../data/menu-schema-v1.0-changes.md)

接口按现有开发身份解析 Merchant 和 Store，客户端无权指定租户。服务端仅在 `local-menu` 回环 profile、数据库开启且 `MENU_IMPORT_ENABLED=true` 时注册。Release 未配置开发 API、会话凭证或明文回环联网。正式登录和对象存储留待后续接入。

| API（前缀 `/api/v1/imports`） | 用途 |
|---|---|
| `PUT /{session}` | 幂等登记有序图片清单。相同会话不能提交不同清单 |
| `GET /{session}` | 核实已登记图片、SHA-256、每页上传状态及已验证的资产 ID |
| `PUT /{session}/pages/{resource}` | 用 `X-Content-SHA256` 和 `application/octet-stream` 上传单张原图 |
| `GET /{session}/pages/{resource}/image` | 有权访问该任务时读取真实原图 |
| `DELETE /{session}` | 逻辑取消且保留已提交原图 |

## UI 与原型映射

| 原型 | Android 本轮 |
|---|---|
| `home` | 保持首页拍照、相册和底部导航，沿用「最近识别任务」区域 |
| `import` | 保持拍照和相册并列入口；补充恢复已选图片与取消任务 |
| `photos` | 保持逐页卡片、预览、删除、上下排序和底部检查入口；卡片内补充重拍、顶部补充保存草稿 |
| `quality` | 保留回到补拍的操作，显示真实文件检查；当前动作标为「上传图片」 |
| `processing/recognitionError` | 保留进度和返回首页的位置，改为实际逐页上传及失败重试。上传结束文案为「待 AI 识别」，原型示例图片及模拟开关未接入 |

## 变更文件

| 位置 | 文件 |
|---|---|
| `android/app/` | `build.gradle.kts`、`src/main/AndroidManifest.xml` |
| `android/app/src/main/java/com/menuapp/android/` | `MainActivity.kt`、`menu/MenuScreens.kt`；新增 `imageimport/ImportStore.kt`、`ImportFiles.kt`、`ImportUpload.kt`、`ImportViewModel.kt`、`ImportCamera.kt`、`ImportScreen.kt` |
| `android/app/src/{debug,release}/java/com/menuapp/android/` | 两个源集各新增 `LocalImportApi.kt` |
| `backend/src/main/kotlin/com/menuapp/backend/imageimport/` | 新增 `ImportModels.kt`、`ImportObjectStore.kt`、`ImportService.kt`、`ImportController.kt` |
| `backend/src/main/resources/` | `application.yml`、新增 `db/migration/V6__image_import_sessions.sql` |
| `backend/src/test/` | 扩展 `MenuIntegrationTest.kt` |
| `docs/` | 增补 Schema 记录和本报告 |

## 构建与后端验证

使用现有 JDK 21.0.8、Gradle 8.14.3 与 API 36。后端和模拟器演示使用分别创建的独立数据库 `menu_central_it_image_20261128`、`menu_import_demo_20261128`，均从空库应用 Flyway V1–V6。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\openjdk\jdk-21.0.8'
$env:GRADLE_USER_HOME = Join-Path (Get-Location) '.gradle'
$env:MENU_CENTRAL_TEST_DB_URL = 'jdbc:postgresql://127.0.0.1:55432/menu_central_it_image_20261128'
$env:MENU_DB_PASSWORD = (Get-Content .deps/bootstrap-db.password -Raw).Trim()
.\backend\gradlew.bat -p backend '-Dorg.gradle.jvmargs=-Xmx512m -Dfile.encoding=COMPAT' test bootJar --offline --no-daemon --console=plain
$a = 'C:\Users\ztq\AppData\Local\Temp\menu-android-source-4a91b8c0'
$env:MENU_DEV_ANDROID_TOKEN = (Get-Content .deps/central-local-session.json -Raw | ConvertFrom-Json).token
& "$a\gradlew.bat" -p $a :app:assembleDebug :app:testDebugUnitTest :app:assembleRelease '-Dorg.gradle.jvmargs=-Xmx2g -Dfile.encoding=COMPAT' '-Pkotlin.incremental=false' --offline --no-daemon --console=plain
```

- 后端 13 项通过，其中 3 项新增测试覆盖实际 PNG 落盘、读取字节、幂等、页序、缺失资产修复、跨门店及商家隔离、错任务访问、取消后保存远端字节。Android 本地 JUnit 任务为 `NO-SOURCE`，实际客户端测试在独立模拟器上执行。[后端构建](../../.deps/import-backend-delivery.log) · [Android 构建](../../.deps/image-import-android-delivery.log)
- 原 Release 失败具体缺 `com.android.tools.lint:lint-gradle:31.13.2`。检查 Gradle 缓存后，通过已有 Google Maven 和 Maven Central 在线执行 `:app:assembleRelease` 补齐依赖。当前完整代码的离线 Debug 和 Release 均通过，执行了 `lintVitalAnalyzeRelease` 与 `lintVitalRelease`。 [官方依赖下载与 Release 日志](../../.deps/import-release-dependencies.log)
- 使用 Build-Tools 35.0.0 核验调试签名。Release APK 的三份 DEX 中均未发现本地开发会话值和回环 API 地址，Manifest 无 INTERNET 及广泛媒体读取权限。Debug APK SHA-256 为 `12e92e291ab3418f90d39979f63e97187475c332e12ba5a6c4bfdd60f4e78fe5`。[Debug APK](../../.deps/smart-menu-image-import-debug.apk) · [后端测试 XML](../../.deps/image-import-test-results/TEST-com.menuapp.backend.menu.MenuIntegrationTest.xml)

## Pixel 7 Android 16 实测

使用 `MenuImport_API36_142231` 和 `emulator-5580`。相机取景为 Emulator 虚拟场景，系统相册为合成测试菜单。用真实相机管线、系统 Photo Picker、SQLite、HTTP 和 PostgreSQL。采集测试在首个 Debug 构建执行，恢复与故障上传测试在补强核验的中间构建执行，保留并读回预先建立的草稿。交付构建再增加相机回调与原会话的绑定。断网和响应超时测试使用本地代理转发给真实 Spring Boot，成功字节由后端落盘。

| 验收 | 实测结果 |
|---|---|
| A 相机 | 拒绝并显示解释，随后通过系统授权，成功拍摄、打开大图、继续拍第二张、替换第一页并删除第二页。另用 Android 权限标记构造永久拒绝状态，从 APP 进入系统应用设置成功 |
| B 相册 | 一次导入 JPEG 和 PNG；追加打开相册，引入一张新图，拒绝 GIF 并忽略重复哈希。校验 EXIF 方向值，比较 SQLite 内的资源 ID 确认调序，删除后保存 |
| C 草稿 | 保存后强停并冷启动，恢复同一会话、原图 ID 和页序；继续添加，再删除一页并保存。另行重启 Android 系统，确认内核 boot ID 更新后，恢复另一个草稿及其私有原图 |
| D 可靠性 | 第一页已确认后暂停第二页传输，启用飞行模式、停用 Wi-Fi 和移动数据，强停 APP。恢复联网后重新打开任务；代理在第二页发送中断开连接，第三页写入真实后端后延迟响应触发客户端读超时。APP 查询服务端，呈现 2/3 和部分失败。手动重试只发送第二页，第一、三页各仅一次 PUT。最终服务端和设备资产 ID 一致，界面显示待 AI 识别 |
| E 隔离与取消 | 后端集成测试通过跨商家、跨门店和错误会话访问验证。模拟器取消草稿后本机文件消失；清理一张已上传图片的本地副本后，服务器仍可返回哈希一致的原图。停止本轮 Spring Boot 进程后，APP 显示导入服务不可用 |
| F 构建 | 模拟器安装最终 Debug APK，重新实拍一页并通过最新后端确认哈希，再回到中央菜单验证仍可打开。实际迁移和后端测试通过。Release Lint 缺包问题已补齐，完整 Release 构建成功 |

数据库将三个存储对象分别登记为 SourceAsset，三个对象 ID 各不相同，且演示库的 Product、ProductSKU、RecognitionTask 均为 0 条。[命令与设备断言](../../.deps/image-import-device/commands.log) · [实际 HTTP 轨迹](../../.deps/image-import-device/http-trace.jsonl) · [PostgreSQL 核对](../../.deps/image-import-device/postgresql-verification.log) · [最终服务端状态](../../.deps/image-import-device/verified-session.json)

[相机预览](../../.deps/image-import-device/03-camera-preview.png) · [相册去重与格式](../../.deps/image-import-device/04-picker-validation.png) · [恢复草稿](../../.deps/image-import-device/06-restored-draft.png) · [部分失败](../../.deps/image-import-device/09-partial-failure.png) · [待 AI 识别](../../.deps/image-import-device/10-uploaded-awaiting-ai.png) · [服务不可用](../../.deps/image-import-device/12-backend-unavailable.png) · [Android 重启后草稿](../../.deps/image-import-device/13-after-android-reboot.png) · [永久拒绝后的系统设置入口](../../.deps/image-import-device/14-camera-permanent-denial.png)

最终交付包单页复测和签名验收材料随日志保留。第一次复测启动命令恢复了上一步的系统设置界面，用新任务和清理任务栈的启动参数后结果通过。[交付 APK 实拍上传](../../.deps/image-import-device/16-delivery-camera-upload.png) · [中央菜单回归](../../.deps/image-import-device/17-central-menu-regression.png) · [签名验证](../../.deps/image-import-device/apk-signature.log)

本地保存了模拟器启动、夹具生成、设备操作和网络故障注入脚本。手动复演可沿用上一轮启动本地后端的方式，连接本轮演示库 `menu_import_demo_20261128`，设置 `MENU_IMPORT_ENABLED=true` 和项目私有 `MENU_IMPORT_STORAGE_ROOT`，使用后端端口 18080 和 `adb reverse tcp:18080 tcp:18080`。故障验收时专用后端用 18081，测试代理占用 18080。[模拟器和后端启动脚本](../../.deps/image-import-device-setup.ps1) · [设备测试脚本](../../.deps/image-import-device-test.py) · [故障代理](../../.deps/image-import-fault-proxy.py) · [本机环境参考](11-central-menu-round-one.md#本机手动复演)

## 已知边界与下一阶段

- 当前上传清单提交后锁定。变更已登记的页需要取消后建立新任务。上传前支持重拍、删除、调序及持续追加。
- 已上传原图独立保存。若本地副本被清理，详情提示设备无可用预览。后端的授权图片读取 API 仍可返回原始字节。生产环境的保留期、孤立服务端文件清理和对象存储需配合正式部署落实。
- 当前以 Pixel 7 Android 16 模拟器验收，真机拍摄质量、多厂商相机和不同 API 的系统选择器表现待真机核查。
- 下一阶段优先从按页排序的已上传原图创建 RecognitionTask，建立可替换 OCR 接口与页级错误恢复，然后将结构化候选送入原型校对流程。
