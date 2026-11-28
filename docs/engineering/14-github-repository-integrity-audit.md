# GitHub 仓库完整性审计

审计日期 2026-11-28（北京时间）。范围为 [`ByElara/smart-menu-app`](https://github.com/ByElara/smart-menu-app) 的远端 `main`、所有可达提交、五个远端版本标签、已发布附件和本地对应验收资产。以 GitHub 为项目唯一正式主档案。本轮在独立分支提交档案改进，产品构建和设备功能测试沿用此前的记录。

## 结论

远端仓库为 `ByElara` 所有的私有仓库，默认分支 `main`，审计基线为 `48a2cee747381f4090b5936b6fe82808e45aed1e`。审计前工作区干净，本地 `main` 与远端无领先或落后。本次以 GitHub 文件树逐项对照本地 Git 对象，107 个路径与 blob ID 一致。关键阶段均能从代码提交追溯到各自的验收报告、Flyway 迁移和已归档的证据。历史报告内的本地路径需要通过[总索引](../../交付资料库/项目交付版本总索引.md#阶段版本追溯)查找。分支保护、CI 和平台侧密钥扫描仍有待办项。

## 审计方法

1. 使用 GitHub REST 核验授权账号、仓库归属及可见性、默认分支、Git 树、所有提交及变更文件、Release 与附件元数据。使用 `git ls-remote --symref` 独立核对 `main` 和标签。
2. 对照本地 `git status --porcelain`、`git rev-list --parents`、`git diff-tree` 和 `git ls-tree -rz`。按路径检查历史原件的变更次数、内容重复和相对 Markdown 链接。
3. 从 GitHub 认证下载 APK 和 ZIP，按响应状态、字节数、SHA-256、ZIP CRC 与包内清单校验。读取源码嵌套 ZIP、JUnit XML、日志、REA JSON、PNG 截图和 APK 内容。APK 签名和 Manifest 使用 Android Build-Tools 35.0.0 的 `apksigner verify --verbose` 和 `aapt dump badging`、`aapt dump permissions`。
4. 扫描 `main` 可达的 122 个历史 blob、Release ZIP 的目录及归档源码、APK DEX，核对本地已知会话值与数据库口令、常见 Token 与私钥模式。回看 35 张 PNG 的缩略图及夹具说明，抽查数据来源。

## 仓库结构与历史原件

| 核查项 | 结果 | 位置 |
|---|---|---|
| Android | 34 个 Git 文件。包含 Gradle Wrapper、应用构建、`main`／`debug`／`release` 源集与 Manifest | [Android](../../android/) |
| 后端 | 36 个 Git 文件。包含 Spring Boot、各模块、Gradle Wrapper、应用配置和测试 | [后端](../../backend/) |
| PostgreSQL 与 Flyway | Compose 的 PostgreSQL 17 和回环端口，密码由环境变量注入。V1–V7 连续，V7 在识别源码提交引入 | [Compose](../../compose.yaml) · [Flyway](../../backend/src/main/resources/db/migration/) |
| Schema | Menu Schema V1.0、变更记录及 10 个场景 JSON | [数据档案](../data/) |
| 产品资料 | 原始 PRD 和 HTML 原型完整，对照根提交仍是相同 Git blob | [PRD](../../项目资料/智能识别菜单APP_立项与完整PRD_V1.0.md) · [原型](../../项目资料/智能菜单APP_交互原型_V1.0.html) |
| 竞品研究 | 四阶段报告和研究总索引完整。第 1–3 阶段报告各有两份相同副本。历史竞品 APK、解码目录未发布到 GitHub | [研究总索引](../../前三阶段研究归档/美团管家菜单识别逆向研究总索引.md) · [第四阶段](../../项目资料/美团管家菜单识别第四阶段OCR与菜名价格配对机制研究.md) |
| REA 证据 | 两份完整的可解析 JSON，分别为 33、12 条。仓库根目录、研究档案目录、Release 内的对应原件内容一致。研究报告中按完整 ID 引用的证据均能找到对应记录 | [第 1 阶段](../../前三阶段研究归档/phase1-rea-evidence.json) · [第 2 阶段](../../前三阶段研究归档/phase2-rea-evidence.json) |
| 工程档案 | 审计前 14 份工程文档（00–13）。历轮验收、报告和版本总索引齐全。根目录已有 README 和 AGENTS，状态和变更日志由本次补齐 | [工程档案](./) · [版本总索引](../../交付资料库/项目交付版本总索引.md) |
| 交付附件 | 一个已发布预发行，两个可下载附件。四个 Debug APK、源码和原始测试证据收录在 ZIP 中 | [累计交付 Release](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-11-28-recognition-review) |

Git 历史核对了 28 个历史资料路径（产品原件、含副本的研究及 REA 文件和 14 个原工程文档），各路径均只有最初入档提交。九组完全相同的 blob 中，四组为 Android／后端各自所需的 Gradle Wrapper 文件，三组为研究报告副本，两组为 REA 副本。研究引用优先走档案目录，第四阶段报告沿用 `项目资料/` 路径。副本保留以维持历史引用。

| 原始 Evidence | 记录 | 字节 | SHA-256 |
|---|---:|---:|---|
| `phase1-rea-evidence.json` | 33 | 12,027,281 | `73d7f29589e9b2b57f78d9e0963e939cd4159b400d20dc41cf7dc2c773818a7c` |
| `phase2-rea-evidence.json` | 12 | 93,937 | `83d061ce72a94110eb67c79eed8ba943ab19b93ba6d6e971984501fe090b02c0` |

## 提交、标签和阶段追溯

远端与本地的 8 个提交依次形成一条父子链，逐提交的 GitHub 变更文件集与 `git diff-tree` 一致。审计前没有额外本地提交。日期按北京时间，历史提交均在 2026-11-28。

| 提交 | 父提交 | 变更文件数 | 阶段或主要路径 |
|---|---|---:|---|
| [`d86cf70`](https://github.com/ByElara/smart-menu-app/commit/d86cf70) | 根提交 | 41 | 产品和竞品资料、Schema、`backend/`、`compose.yaml`、工程文档 00–09 |
| [`12ac808`](https://github.com/ByElara/smart-menu-app/commit/12ac808) | `d86cf70` | 16 | `android/` 最小工程、环境验收报告 10 |
| [`68cd47b`](https://github.com/ByElara/smart-menu-app/commit/68cd47b) | `12ac808` | 21 | Android 中央菜单、后端中央菜单和测试、Flyway V2–V5、报告 11 |
| [`866b39f`](https://github.com/ByElara/smart-menu-app/commit/866b39f) | `68cd47b` | 21 | Android 采集与导入、后端会话与测试、Flyway V6、报告 12 |
| [`9f2858b`](https://github.com/ByElara/smart-menu-app/commit/9f2858b) | `866b39f` | 21 | RecognitionTask、候选配对、校对与入库、测试、V7、Schema 变更记录、报告 13 |
| [`312c189`](https://github.com/ByElara/smart-menu-app/commit/312c189) | `9f2858b` | 5 | `.gitignore`、README、AGENTS、总索引、归档 CSV |
| [`e579b3c`](https://github.com/ByElara/smart-menu-app/commit/e579b3c) | `312c189` | 3 | README、AGENTS、总索引更新发布链接 |
| [`48a2cee`](https://github.com/ByElara/smart-menu-app/commit/48a2cee) | `e579b3c` | 3 | 以上三文件改用 `ByElara` 私有仓库 |

`git ls-remote` 核对五个 annotated tag 的解引用提交。

| Git Tag | 远端目标 | 对应验收 |
|---|---|---|
| `milestone/backend-bootstrap` | `d86cf70` | [后端和空库 V1](08-minimal-runtime-smoke-test.md) |
| `milestone/android-bootstrap` | `12ac808` | [Android 环境](10-android-environment-verification.md) |
| `milestone/central-menu` | `68cd47b` | [中央菜单](11-central-menu-round-one.md) |
| `milestone/image-import` | `866b39f` | [采集和可恢复导入](12-image-capture-import-session.md) |
| `delivery/2026-11-28-recognition-review` | `312c189` | [识别与人工校对](13-ai-menu-recognition-and-review.md)，源码在父提交 `9f2858b` |

归档时第三轮文件名仍为 `源码快照/working-tree-866b39f-AI识别和校对.zip`，反映当时从工作区提取的事实。GitHub 已有独立源码提交 `9f2858b`。快照的 71 个路径和文件字节均与该提交一致。另四份源码快照分别有 14、29、45、58 个文件，与各旧标签目标的工程范围逐字节一致。详细的源码、Flyway、证据子目录、APK 文件名、SHA-256 和验收状态见[阶段版本追溯](../../交付资料库/项目交付版本总索引.md#阶段版本追溯)。

## Release、APK 和测试证据

远端有一个 Release（ID `461498861`，2026-11-28 19:11 发布），`draft=false`、`prerelease=true`，没有正式发行版。四个早期标签没有独立 Release，历史附件集中在该预发行版。

| 实际下载文件 | HTTP | 字节 | SHA-256 |
|---|---:|---:|---|
| `smart-menu-app-2026-11-28-delivery.zip` | 200 | 49,689,490 | `36701bf1f6cc208398253603ebf884270ce7a2872952e0d808ea1ff04f603647` |
| `smart-menu-recognition-archive-debug.apk` | 200 | 12,292,543 | `b429582ecf6a227c61aeb1ba678719580e293ced3a6afb496c81d810cc89348b` |

附件的下载内容、远端 digest 和版本总索引一致。ZIP 有 202 个文件，其中 200 个由 `包内文件清单.csv` 提供逐文件大小和 SHA-256，另两项为历史索引与清单。无重复条目或损坏项。两份原始 Evidence、五份源码快照、四份 Debug APK、33 张验收截图、两张合成菜单夹具以及对应日志均可读取。独立 APK 与 ZIP 内同名 APK 逐字节一致。四份归档 APK 均通过 v2 签名校验，Manifest 为 `com.menuapp.android`、`0.1.0`、`versionCode=1`。三个归档重建包的实际设备功能复验待执行，设备原验收证据与当时的联调包关联。

历史 JUnit XML 分别解析出中央菜单 10 项、导入 13 项、识别与校对 18 项，均 0 失败、0 错误、0 跳过。截图依次为环境 2 张、中央菜单 6 张、导入 17 张、识别校对 8 张。原报告记录 Pixel 7 API 36 验收、Android JVM 测试 `NO-SOURCE`、各阶段 PostgreSQL 迁移及首次构建故障。项目负责人本次确认前三轮功能工程已验收。真实 OCR 服务和美团发布仍待联调，真实 OCR 准确率未评估。

## 安全核查

- `.gitignore` 排除 `.deps/`、`.env`、本机 Android 配置、APK、签名文件、数据库文件和运行目录。远端树无这些路径。PostgreSQL Compose 仅绑定回环端口，数据库口令从 `MENU_DB_PASSWORD` 读取。后端开发授权配置限定本地 profile 和回环访问。[Compose](../../compose.yaml) · [开发授权约束](../../backend/src/main/kotlin/com/menuapp/backend/menu/DevMenuAccess.kt)
- `android/app/build.gradle.kts` 仅向 Debug 注入开发会话值。Debug Manifest 增加网络权限，本地 Release APK 无 `INTERNET`、本地会话值或已知回环 API 标记，为未签名构建。生产签名流程和已签名 Release APK 均待核实。[构建配置](../../android/app/build.gradle.kts) · [Debug Manifest](../../android/app/src/debug/AndroidManifest.xml)
- 122 个远端历史 blob、Release ZIP、嵌套源码和四份发布的 Debug APK DEX 均未命中本次扫描的凭证模式。三个原始联调 APK 命中已知本地会话值，SHA-256 与归档副本不同，留在忽略目录。未见签名私钥、数据库转储或完整商家原图上传。截图与合成夹具仅进行抽查，数据授权清册和 GitHub 平台侧密钥扫描状态待核实。
- 八个既有 Git 提交的作者元数据采用非 GitHub `noreply` 地址。本报告仅登记位置和风险。该元数据已在私有仓库中，本轮新提交采用 GitHub `noreply` 身份。历史处理交项目负责人审批。

## 问题与处理

| 严重程度 | 问题及定位 | 状态 | 处理方式 |
|---|---|---|---|
| 中 | 原总索引将 `9f2858b` 阶段仅登记为 `866b39f` 后的工作区快照 | 已修复并合并至 `main` | 增补源码检查点、交付提交和快照一致性。保留原 ZIP 与标签 |
| 中 | `PROJECT_STATUS.md`、`CHANGELOG.md` 缺失，AGENTS 无完整审阅与验证流程 | 已修复并合并至 `main` | 新增长期状态和变更日志，保留现有内容并补齐协作规范 |
| 中 | 191 处历史报告的相对文件／目录链接无法直接在 GitHub 树解析，涉及 117 个不同目标 | 已建立查阅路径，原链接保留 | 70 处可按原路径在 ZIP 查阅，另有 1 处环境 APK 改在 `Android安装包/`。其余指向本地竞品材料或含会话值的原联调包。审计工作区均可定位，详见阶段追溯与 Evidence ID。相对 `#` 锚和第三方站点可用性未逐一审计 |
| 中 | `main` 的 GitHub `protected=false`。branch protection 与分支规则接口均返回 403 并说明私有仓库需要相应 GitHub 方案。Actions 工作流和运行均为 0 | 待处理 | 保持私有，先执行 PR 审阅流程。项目负责人确认方案后再安排强制审阅和构建状态检查 |
| 中 | 三个本地原始 APK 内含开发会话值。路径为 `.deps/smart-menu-{central,image-import,recognition}-debug.apk` | 现有归档隔离已核验 | 共享包使用无会话值构建。确需处理本地会话值时，由负责人批准轮换和验证 |
| 低 | `main` 的 8 个历史提交包含非 `noreply` 作者地址 | 历史待确认，本轮预防已实施 | 保留原 Git 对象，限制仓库访问。本轮使用 GitHub `noreply` 提交。其他处置由负责人批准 |
| 低 | `phase1-rea-evidence.json`、`phase2-rea-evidence.json` 和三份研究报告各有相同副本 | 已核实 | 使用档案目录作为查阅入口，保留现有路径 |
| 低 | 早期四个标签无独立 Release，三个重建 APK 未在设备重新验收 | 已建累计索引，设备待复验 | 继续以累计预发行版追溯，后续功能里程碑提供独立安全产物和测试记录 |

ChatGPT 项目资料库仅为可选查阅副本。本次未找到可写入口，对审计结论和正式交付无影响。查阅可通过已授权的 GitHub 连接引用正式档案。[项目交付规范](../../AGENTS.md)

## 管理建议

1. 日常使用阶段分支和 PR。`main` 的审批与必需检查在私有仓库方案允许后启用。PR 由项目负责人审阅，合并后再标记正式归档。
2. 先规划最小 CI，分别执行 Kt/Spring 测试、Android Debug 构建、文档相对链路检查、Flyway 迁移检查与敏感信息扫描。集成测试采用临时数据库与合成夹具，并在测例或产物中登记对应提交。GitHub 扫描功能可用性确认前，可将扫描安排为本地或 CI 任务。
3. 继续发布无凭证 APK、SHA-256 清单和验收证据。预发行保留联调边界，正式版本在产品验收、签名和发布授权确认后另发。变更仓库安全设置、生产签名及历史数据处置均由项目负责人审批。

## 最终合并记录

审计已完成。[PR #1](https://github.com/ByElara/smart-menu-app/pull/1) 于 2026-11-28 21:18（北京时间）以普通 Merge Commit 合并至 `main`。合并提交为 [`4ba620396a08841f9b566e1eb28bd2bac1310cb1`](https://github.com/ByElara/smart-menu-app/commit/4ba620396a08841f9b566e1eb28bd2bac1310cb1)，两个父提交为合并前的 `main`（`48a2cee`）和已审核的 PR 分支头（`31b5ec8`）。

合并后核对了六份文档的 Git blob、五个历史标签和两个 Release 附件的 SHA-256 元数据。原始 PRD、HTML 原型、Menu Schema、REA Evidence 和业务代码均保持原样。分支保护、CI 和平台侧密钥扫描仍按上文记录跟踪。
