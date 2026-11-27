# 本地开发引导

本轮范围是 Android 与后端最小运行基础。中央菜单、美团配置、识别与发布仍由 PRD、交互原型和 Menu Schema 约束。

## 版本管理

Git 初始化于本项目根目录，分支为 `main`，沿用已配置身份。基线保留 PRD、HTML 原型、研究报告及 Evidence JSON、Menu Schema 和研发资料。仓库不配置远程。竞品 APK、解码目录及重复的第二阶段上传交付副本保留在磁盘，通过规则排除。

仓库本地 `core.autocrlf=false` 保持既有资料原始字节，未修改全局 Git 配置。

[完整 .gitignore](../../.gitignore)覆盖环境文件、密钥/令牌、签名文件、Android 本地配置、Gradle/IDE/构建缓存、临时图片、测试缓存和本地数据库数据。每次提交前核对 staged 文件，不提交凭证。基线与实测见 [运行验证](08-minimal-runtime-smoke-test.md)。

## Android 配置

已确定原生 Kotlin + Jetpack Compose。后续拍照使用 CameraX，多图相册用 Android Photo Picker。对大图以 URI 打开流并下采样，记录 EXIF 方向和原图/处理图关系。Room 保留草稿、图片索引和任务状态，WorkManager 在满足网络约束时恢复上传，HTTP 客户端使用 OkHttp 或 Retrofit。当前最小验证只覆盖启动、项目名、退出和重启，以及条件具备后的健康检查。HTML 只作为原生页面基线。

当前未找到 Android Studio、SDK Manager、SDK Platform、Build Tools、Platform Tools、ADB 或 Emulator。经批准后按以下顺序配置：

1. 从官网下载兼容 AGP 8.13 的稳定版 Android Studio，运行 Setup Wizard 并记录 SDK 目录。
2. SDK Manager 选择 Android 16 API 36、Build Tools 35.0.0、Platform-Tools 及命令行工具。拟用 AGP 8.13.2、Gradle 8.14.3 与 Kotlin/Compose 编译器插件 2.2.21，通过实际构建锁定组合。JDK 21.0.8 已在本机可用。目标设备和正式最低版本另行确认。
3. 可用真机时开启 USB 调试、确认授权并用 `adb devices -l` 核验。若无真机，在 SDK Manager 安装 Android Emulator，按 Windows 主机架构选择 API 36 系统镜像，在 Device Manager 创建 AVD。验证虚拟化已启用；如需更改 Windows 功能或 BIOS 另行确认。
4. 只在 Android 工程的忽略文件 `local.properties` 指定 SDK 路径。用项目 Wrapper 运行 `assembleDebug` 和 `testDebugUnitTest`，记录 APK 哈希，随后用 ADB 安装，验证打开、退出及重启。

[Android Studio 安装](https://developer.android.com/studio/install) · [AGP 8.13 兼容矩阵](https://developer.android.com/build/releases/agp-8-13-0-release-notes) · [Kotlin 兼容矩阵](https://developer.android.com/build/kotlin-support)

## 后端与数据库

Kotlin + Spring Boot 模块化单体，使用 JDK 21、Gradle、JDBC、PostgreSQL 与 Flyway。HTTP 默认绑定 `127.0.0.1:8080`。版本来自构建，日志默认由 Spring Boot 输出，统一异常响应仅返回错误代码。当前唯一自研业务外端点为 `GET /health`，服务状态、数据库状态和版本分别报告。数据库未配置或不可用时健康检查返回 503，探针成功才返回 200。

| 变量 | 缺省值及作用 |
|---|---|
| `JAVA_HOME` | 在当前终端指向 JDK 21，可用本机 `C:\Program Files\Android\openjdk\jdk-21.0.8` |
| `GRADLE_USER_HOME` | 可设为根目录 `.gradle`，使缓存不进 Git |
| `MENU_HTTP_ADDRESS`、`MENU_HTTP_PORT` | 默认 `127.0.0.1`、`8080`，不开放到外部网络 |
| `MENU_DB_ENABLED` | 默认 false。设 true 后创建 DataSource 并运行 Flyway |
| `MENU_DB_URL` | 启用时必填，本轮仅 `jdbc:postgresql://127.0.0.1:55432/menu_bootstrap` |
| `MENU_DB_USER` | 启用时必填，Compose 专用库用户 `menu_bootstrap` |
| `MENU_DB_PASSWORD` | 启用及 Compose 启动时必填。由本机随机生成并保存在被忽略的 `.deps/bootstrap-db.password`，不输出和提交 |

优先采用已有 Docker Desktop，Compose 提供专用 PostgreSQL 17 容器、卷和只在本机可用的端口，较易复现和隔离。Windows 原生 PostgreSQL 独立于 Docker，但需要安装、服务维护和额外隔离配置，本轮不采用。现有或来源不明的数据库不用于测试。启动 Compose 前确认专用容器/卷归属和端口；重用本轮卷时使用原本地密码。

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\openjdk\jdk-21.0.8'
$env:GRADLE_USER_HOME = Join-Path (Get-Location) '.gradle'
$env:MENU_DB_PASSWORD = Get-Content -Raw -LiteralPath '.deps/bootstrap-db.password'
docker compose up -d --wait postgres
$env:MENU_DB_ENABLED = 'true'
$env:MENU_DB_URL = 'jdbc:postgresql://127.0.0.1:55432/menu_bootstrap'
$env:MENU_DB_USER = 'menu_bootstrap'
.\backend\gradlew.bat -p backend '-Dorg.gradle.jvmargs=-Xmx512m -Dfile.encoding=COMPAT' test bootJar
.\backend\gradlew.bat -p backend bootRun
```

另一个终端请求 `http://127.0.0.1:8080/health`。Android 后续优先用 `adb reverse tcp:8080 tcp:8080`，真机或模拟器客户端调 `127.0.0.1:8080`。模拟器也可用专用主机地址 `10.0.2.2:8080`。若调试使用 HTTP，只对调试构建放开相应连接。验收时先测真实 200，再关闭服务，确认 APP 清晰提示且可重试。

本机中文路径下的 Gradle Test worker 需要上面命令中的 Windows 原生编码参数。该参数只在命令运行时有效。在全新环境中，先核对项目专用容器与卷均不存在，再生成随机本地密码。已有容器或卷时，应使用创建时的口令，避免误连其他数据库。

Flyway 的 `V1__bootstrap_probe.sql` 只执行 `SELECT 1`，持久变更仅为版本历史表。恢复可停服务后备份专用库或以新的空库重新验证。停止用 `docker compose stop postgres` 保留卷。后续恢复使用明确的新测试实例，禁止对未知库执行清空，Flyway clean 已禁用。
