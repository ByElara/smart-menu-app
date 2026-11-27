# 最小工程运行验证

核查日期为 2026-11-28，范围为项目本地工程，使用合成或空库数据。此报告记录实际执行与未完成项。

## Android

本机 JDK 21.0.8 已核实。未找到 Android Studio、SDK、ADB 或模拟器。Android 工程按任务门禁待 SDK 就绪后创建，`assembleDebug` 与 `testDebugUnitTest` 本轮未执行。未生成 Debug APK，未完成真机或模拟器安装、启动、重启。已有 APK 是竞品研究样本。

Windows 后端健康检查与 Android 端联通是两个验收项。Android 请求和服务不可用的界面提示均未验证。环境准备见 [阻塞项](09-environment-blockers.md) 和 [配置步骤](07-development-bootstrap.md#android-配置)。

## PostgreSQL 空库

| 实际命令 | 结果 |
|---|---|
| `docker desktop status`、`docker info` | 启动前无法连接引擎 |
| `docker desktop start --timeout 60`、`docker info --format '{{.ServerVersion}}'` | 现有 Docker Desktop 启动，Server 28.4.0。WSL 发行版为 docker-desktop，版本 2 |
| `docker compose config --quiet`、`docker compose up -d --wait --wait-timeout 70 postgres`、`docker compose ps` | 新建项目专用容器和卷。容器 healthy，仅绑定 `127.0.0.1:55432`。启动前已核对项目标签、卷和端口 |
| `docker compose exec -T postgres psql -U menu_bootstrap -d menu_bootstrap -v ON_ERROR_STOP=1` | `SHOW server_version` 返回 17.12，迁移前 public schema 表数为 0 |

专用容器和卷可复用，日常停止保留卷。当前没有业务表，恢复使用备份或独立新测试库。本轮未删除任何历史数据库或卷。

## 后端构建准备

- 官方 Gradle 8.14.3 分发下载到工作区，SHA-256 与官方公布值一致。第一次 curl 下载时，Windows 无法查询证书吊销信息。保留证书链检查并使用官方哈希校验后成功下载。项目缓存复用相同的已验证 ZIP。
- 首次 `gradle -p backend wrapper` 因下载 URL 的远端校验失败。复用已校验归档，使用 `wrapper --offline --no-validate-url --gradle-version 8.14.3` 与显式分发 SHA-256 成功生成标准 Wrapper。沙箱内的 Gradle daemon 环回连接失败，主机验证运行通过该环节。Wrapper 的 `distributionSha256Sum` 保留下载完整性检查。

## 后端与 Flyway 实测

通过 `backend\gradlew.bat -p backend test bootJar --no-daemon --console=plain` 解析依赖、编译、生成 `backend/build/libs/menu-backend-0.1.0.jar`。首次组合命令的 `bootJar` 已成功，`test` 独立失败于工作进程启动，原因见下节。编译器给出 Kotlin 注解默认目标提示。

以 JDK 21.0.8 执行 `java -jar backend/build/libs/menu-backend-0.1.0.jar`，使用 `MENU_HTTP_PORT=18080`，只绑定回环。每轮用 `Invoke-WebRequest http://127.0.0.1:18080/health -SkipHttpErrorCheck` 验证，结束后停止本次启动的后端进程。数据库运行期间使用项目专用端口和随机本地口令。

| 实际场景 | HTTP 与日志 |
|---|---|
| 数据库禁用 | HTTP 503，`{"status":"UP","database":"UNCONFIGURED","version":"0.1.0"}` |
| 启用 PostgreSQL，首次接入空库 | HTTP 200，`{"status":"UP","database":"UP","version":"0.1.0"}`。Flyway 日志从 `Empty Schema` 到 `Successfully applied 1 migration … version v1` |
| 以同一库重启后端 | HTTP 200，数据库 UP。Flyway 读取 version 1，日志 `No migration necessary` |

`docker compose exec -T postgres psql -U menu_bootstrap -d menu_bootstrap` 的查询显示 `flyway_schema_history` 唯一记录为 `installed_rank=1 version=1 description=bootstrap probe success=t`，public schema 只有此表。应用的 200 响应还验证了 Windows 主机经 TCP、JDBC 和认证连通数据库。

在项目专用容器内，用 `pg_dump -Fc` 备份该库。先确认同名库不存在，再用 `createdb -T template0 menu_bootstrap_restore` 创建独立空库并执行 `pg_restore --exit-on-error`。还原库的 `flyway_schema_history` 返回 `version=1, success=t`。原验证库与卷均保留。

## Gradle 测试工作进程

首次 `test` 在运行测试代码之前失败，错误为 `ClassNotFoundException: worker.org.gradle.process.internal.worker.GradleWorkerMain`。当前运行路径包含中文。已知 Windows 上的 Gradle 工作进程参数文件编码存在这一类问题。 [Gradle 问题记录](https://github.com/gradle/gradle/issues/30304)

重跑 `backend\gradlew.bat -p backend '-Dorg.gradle.jvmargs=-Xmx512m -Dfile.encoding=COMPAT' test bootJar --offline --no-daemon --console=plain` 返回 `BUILD SUCCESSFUL`。测试 XML 显示 1 个用例、0 失败、0 错误、0 跳过。此处的编码参数仅影响本轮 Gradle 进程。首次构建的 Kotlin 注解提示及 Gradle 9 弃用提示均未阻止当前 8.14.3 构建。

用重新生成的最终 JAR 再次启动并请求 `/health`，返回 HTTP 200、数据库 UP、版本 0.1.0。最终 JAR SHA-256 为 `80df0c39c476bf60f1443d3beee357b4a1b67ab181cb25845607918185d8a245`。验证结束后后端进程已停止，项目专用 PostgreSQL 容器仍 healthy。

## 工作区验收

保留 PRD、HTML、Schema、案例和两份原始 Evidence 的字节，SHA-256 与上一轮记录一致。后端与数据库实测只覆盖运行基础，不含业务 API。Android、APK 与客户端 HTTP 验收仍缺 SDK；核心业务阶段应在最小 Android 构建及运行补验后推进。

Git 基线范围包含现有可追踪资料、本地 Compose 配置、最小后端及本轮三份工程文档。可用 `git status --short --branch` 和 `git show --stat --oneline HEAD` 复核。构建产物、包缓存和本地数据库口令由 .gitignore 排除。
