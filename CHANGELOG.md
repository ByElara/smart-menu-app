# 智能识别菜单 APP 变更日志

日期为北京时间，按首次在 Git 中可核实的顺序排列。产品 V1.0 指 PRD 与 Menu Schema，Android `0.1.0` / `1` 指 APK Manifest。Git 提交、里程碑标签和 Release 标题用于识别交付版本。

| 日期 | 阶段与里程碑 | Commit / PR | 主要变更 | 测试与验收 | 报告 |
|---|---|---|---|---|---|
| 2026-11-28 | 项目初始化，产品 V1.0 基线首次入档 | [`d86cf70`](https://github.com/ByElara/smart-menu-app/commit/d86cf70) | PRD、HTML 原型、Menu Schema 与案例、四阶段竞品研究和原始 REA 进入根提交 | 产品和研究资料已归档。更早阶段的独立工程提交待核实 | [资料清单](docs/engineering/00-source-inventory.md)、[竞品总索引](前三阶段研究归档/美团管家菜单识别逆向研究总索引.md) |
| 2026-11-28 | 后端环境，`milestone/backend-bootstrap` | [`d86cf70`](https://github.com/ByElara/smart-menu-app/commit/d86cf70) | Spring Boot、Compose PostgreSQL、Gradle Wrapper 和 Flyway V1 | 项目负责人已验收本地后端与空库迁移。原报告保留首次测试进程启动故障与后续验证结果 | [后端实测](docs/engineering/08-minimal-runtime-smoke-test.md) |
| 2026-11-28 | Android 环境，`milestone/android-bootstrap` | [`12ac808`](https://github.com/ByElara/smart-menu-app/commit/12ac808) | 最小 Android 工程、联通健康检查及失败提示 | Debug 构建、安装、启动、重启和 HTTP 200 已测并验收 | [Android 验收](docs/engineering/10-android-environment-verification.md) |
| 2026-11-28 | 中央菜单第一轮，`milestone/central-menu` | [`68cd47b`](https://github.com/ByElara/smart-menu-app/commit/68cd47b) | 中央分类、菜品、规格、价格及草稿，Flyway V2–V5 | 后端 10 项通过。模拟器验证多规格、草稿、重启和断线。项目负责人已验收 | [中央菜单验收](docs/engineering/11-central-menu-round-one.md) |
| 2026-11-28 | 图片采集与可恢复导入，`milestone/image-import` | [`866b39f`](https://github.com/ByElara/smart-menu-app/commit/866b39f) | 多图采集、页序、哈希去重、上传恢复，Flyway V6 | 后端 13 项通过。模拟器验证导入、故障恢复与回归。项目负责人已验收 | [图片导入验收](docs/engineering/12-image-capture-import-session.md) |
| 2026-11-28 | 识别与人工校对，第四阶段第三轮 | [`9f2858b`](https://github.com/ByElara/smart-menu-app/commit/9f2858b) | `RecognitionTask`、Provider 边界、候选配对、校对和保留来源的入库，Flyway V7 | 后端 18 项通过。模拟器以合成夹具通过校对链路。项目负责人已验收工程流程，真实 OCR 待联调 | [识别与校对报告](docs/engineering/13-ai-menu-recognition-and-review.md) |
| 2026-11-28 | GitHub 资料归档，`delivery/2026-11-28-recognition-review` | [`312c189`](https://github.com/ByElara/smart-menu-app/commit/312c189)、[`e579b3c`](https://github.com/ByElara/smart-menu-app/commit/e579b3c)、[`48a2cee`](https://github.com/ByElara/smart-menu-app/commit/48a2cee) | 建立总索引与交付约定，迁至 `ByElara` 私有仓库，保存四个阶段标签和交付标签 | 识别与校对为预发行。ZIP 和独立 Debug APK 已下载并核对 SHA-256 | [版本总索引](交付资料库/项目交付版本总索引.md)、[Release](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-11-28-recognition-review) |
| 2026-11-28 | GitHub 完整性审计第二轮修订 | [PR #1](https://github.com/ByElara/smart-menu-app/pull/1) · Merge Commit [`4ba620396a08841f9b566e1eb28bd2bac1310cb1`](https://github.com/ByElara/smart-menu-app/commit/4ba620396a08841f9b566e1eb28bd2bac1310cb1) | 补充 V1 产品约束，区分实现、测试、验收和服务授权，明确 GitHub 唯一主档案及 ChatGPT 可选副本原则 | 已完成最终审核并合并至 `main`。沿用既有产品测试和验收记录 | [项目状态](PROJECT_STATUS.md)、[审计报告](docs/engineering/14-github-repository-integrity-audit.md) |
| 2026-11-29 | 真实菜单数据集清点 v0.1 | [PR #3](https://github.com/ByElara/smart-menu-app/pull/3) | 清点 21 个编号样本目录的 37 张原始 JPEG，登记图片编号、重复和场景覆盖 | 37 张均可解码，按字节去重为 35 张，排除已确认近重复后为 34 张。OCR 指标未评估，全部图片授权待确认 | [清点报告](docs/testing/menu-dataset-inventory-v0.1.md) · [逐图清单](docs/testing/menu-dataset-inventory-v0.1.csv) |
| 2026-11-29 | 真实菜单标准测试集 v0.1 预标注 | [归档提交记录](https://github.com/ByElara/smart-menu-app/commits/codex/menu-gold-standard-v0.1) | 12 张候选图按 SHA-256 溯源，建立标注规范、模板、逐图草稿和 37 条授权登记 | 文件、坐标及关系核验通过。选区草稿待人工复核，图片权利和云发送许可待确认 | [草稿和质检](docs/testing/gold-standard-v0.1/README.md) |

审计提交、审阅及合并状态以 [GitHub Pull Requests](https://github.com/ByElara/smart-menu-app/pulls) 为准。[审计报告](docs/engineering/14-github-repository-integrity-audit.md)
