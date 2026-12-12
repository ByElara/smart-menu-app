# 仓库地图

[首页](../../README.md) · [资料导航](../README.md) · [完整基线文件树](https://github.com/ByElara/smart-menu-app/tree/97b1b7570990614b83e6063e1902752d74a64f6f) · [分支](PR_BRANCH_INDEX.md)

| 位置 | 查阅内容 |
| --- | --- |
| 根目录 | README、PROJECT_STATUS、CHANGELOG、AGENTS 分别负责入口、状态、变更和协作。compose.yaml 为本地服务配置，.gitignore 为排除规则 |
| [android](../../android/) | [主代码](../../android/app/src/main/java/com/menuapp/android/) 从 MainActivity.kt 进入，另有 [Debug 实现](../../android/app/src/debug/) |
| [backend](../../backend/) | [Kotlin 服务](../../backend/src/main/kotlin/com/menuapp/backend/) 从 MenuApplication.kt 进入，[测试](../../backend/src/test/) 与 [Flyway](../../backend/src/main/resources/db/migration/) 分开 |
| [scripts](../../scripts/) | ocr 为本地识别与夹具，windows 为启动及凭证工具 |
| [项目资料](../../项目资料/) | V1.0 PRD、原型、第四阶段研究。V1.1 单独查 [#23 固定快照](https://github.com/ByElara/smart-menu-app/tree/e16dc42bd1e715371690a7ed673a0af5940c1f16/docs/product/v1.1-reviewed) |
| [前三阶段研究归档](../../前三阶段研究归档/) | 研究总索引、三份报告、两份 REA JSON。根目录同名 JSON 供旧链接使用 |
| [docs](../) | architecture 存模型决策，data 存契约，engineering 存工程与阶段验收，research 存平台研究，testing 存样本说明与截图，repository 存本轮治理资料 |
| [交付资料库](../../交付资料库/) | [总索引](../../交付资料库/项目交付版本总索引.md) 和[早期上传清单](../../交付资料库/2026-11-28-累计归档/上传文件清单.csv)。APK 请按下表进入 Release 核对附件与校验值 |

## 基线目录清单

逐级统计包含子目录的跟踪文件，不能跨层求和。新增导航未计入。

- [android](../../android/) · 38
- [android/app](../../android/app/) · 31
- [android/app/src](../../android/app/src/) · 30
- [android/app/src/debug](../../android/app/src/debug/) · 6
- [android/app/src/debug/java](../../android/app/src/debug/java/) · 4
- [android/app/src/debug/java/com](../../android/app/src/debug/java/com/) · 4
- [android/app/src/debug/java/com/menuapp](../../android/app/src/debug/java/com/menuapp/) · 4
- [android/app/src/debug/java/com/menuapp/android](../../android/app/src/debug/java/com/menuapp/android/) · 4
- [android/app/src/debug/res](../../android/app/src/debug/res/) · 1
- [android/app/src/debug/res/xml](../../android/app/src/debug/res/xml/) · 1
- [android/app/src/main](../../android/app/src/main/) · 20
- [android/app/src/main/java](../../android/app/src/main/java/) · 18
- [android/app/src/main/java/com](../../android/app/src/main/java/com/) · 18
- [android/app/src/main/java/com/menuapp](../../android/app/src/main/java/com/menuapp/) · 18
- [android/app/src/main/java/com/menuapp/android](../../android/app/src/main/java/com/menuapp/android/) · 18
- [android/app/src/main/java/com/menuapp/android/imageimport](../../android/app/src/main/java/com/menuapp/android/imageimport/) · 6
- [android/app/src/main/java/com/menuapp/android/menu](../../android/app/src/main/java/com/menuapp/android/menu/) · 8
- [android/app/src/main/java/com/menuapp/android/recognition](../../android/app/src/main/java/com/menuapp/android/recognition/) · 3
- [android/app/src/main/res](../../android/app/src/main/res/) · 1
- [android/app/src/main/res/values](../../android/app/src/main/res/values/) · 1
- [android/app/src/release](../../android/app/src/release/) · 4
- [android/app/src/release/java](../../android/app/src/release/java/) · 4
- [android/app/src/release/java/com](../../android/app/src/release/java/com/) · 4
- [android/app/src/release/java/com/menuapp](../../android/app/src/release/java/com/menuapp/) · 4
- [android/app/src/release/java/com/menuapp/android](../../android/app/src/release/java/com/menuapp/android/) · 4
- [android/gradle](../../android/gradle/) · 2
- [android/gradle/wrapper](../../android/gradle/wrapper/) · 2
- [backend](../../backend/) · 55
- [backend/gradle](../../backend/gradle/) · 2
- [backend/gradle/wrapper](../../backend/gradle/wrapper/) · 2
- [backend/src](../../backend/src/) · 49
- [backend/src/main](../../backend/src/main/) · 45
- [backend/src/main/kotlin](../../backend/src/main/kotlin/) · 28
- [backend/src/main/kotlin/com](../../backend/src/main/kotlin/com/) · 28
- [backend/src/main/kotlin/com/menuapp](../../backend/src/main/kotlin/com/menuapp/) · 28
- [backend/src/main/kotlin/com/menuapp/backend](../../backend/src/main/kotlin/com/menuapp/backend/) · 28
- [backend/src/main/kotlin/com/menuapp/backend/imageimport](../../backend/src/main/kotlin/com/menuapp/backend/imageimport/) · 4
- [backend/src/main/kotlin/com/menuapp/backend/menu](../../backend/src/main/kotlin/com/menuapp/backend/menu/) · 8
- [backend/src/main/kotlin/com/menuapp/backend/recognition](../../backend/src/main/kotlin/com/menuapp/backend/recognition/) · 12
- [backend/src/main/resources](../../backend/src/main/resources/) · 17
- [backend/src/main/resources/db](../../backend/src/main/resources/db/) · 16
- [backend/src/main/resources/db/migration](../../backend/src/main/resources/db/migration/) · 16
- [backend/src/test](../../backend/src/test/) · 4
- [backend/src/test/kotlin](../../backend/src/test/kotlin/) · 4
- [backend/src/test/kotlin/com](../../backend/src/test/kotlin/com/) · 4
- [backend/src/test/kotlin/com/menuapp](../../backend/src/test/kotlin/com/menuapp/) · 4
- [backend/src/test/kotlin/com/menuapp/backend](../../backend/src/test/kotlin/com/menuapp/backend/) · 4
- [backend/src/test/kotlin/com/menuapp/backend/menu](../../backend/src/test/kotlin/com/menuapp/backend/menu/) · 1
- [backend/src/test/kotlin/com/menuapp/backend/recognition](../../backend/src/test/kotlin/com/menuapp/backend/recognition/) · 2
- [docs](../../docs/) · 104
- [docs/architecture](../../docs/architecture/) · 1
- [docs/data](../../docs/data/) · 3
- [docs/engineering](../../docs/engineering/) · 31
- [docs/research](../../docs/research/) · 20
- [docs/research/platform-adaptation](../../docs/research/platform-adaptation/) · 20
- [docs/research/platform-adaptation/r2](../../docs/research/platform-adaptation/r2/) · 6
- [docs/research/platform-adaptation/r3](../../docs/research/platform-adaptation/r3/) · 7
- [docs/testing](../../docs/testing/) · 49
- [docs/testing/fixtures](../../docs/testing/fixtures/) · 6
- [docs/testing/fixtures/qwen-live-api-execution-v0.1.1](../../docs/testing/fixtures/qwen-live-api-execution-v0.1.1/) · 3
- [docs/testing/fixtures/qwen-live-api-smoke-v0.1](../../docs/testing/fixtures/qwen-live-api-smoke-v0.1/) · 3
- [docs/testing/gold-standard-v0.1](../../docs/testing/gold-standard-v0.1/) · 17
- [docs/testing/gold-standard-v0.1/source-materials](../../docs/testing/gold-standard-v0.1/source-materials/) · 1
- [docs/testing/v1.1-central-products](../../docs/testing/v1.1-central-products/) · 18
- [docs/testing/v1.1-menu-lifecycle](../../docs/testing/v1.1-menu-lifecycle/) · 4
- [scripts](../../scripts/) · 14
- [scripts/ocr](../../scripts/ocr/) · 8
- [scripts/windows](../../scripts/windows/) · 6
- [交付资料库](../../交付资料库/) · 2
- [交付资料库/2026-11-28-累计归档](../../交付资料库/2026-11-28-累计归档/) · 1
- [前三阶段研究归档](../../前三阶段研究归档/) · 6
- [项目资料](../../项目资料/) · 6

## 标签与附件

21 个标签，17 个可见预发行，未见正式 Release。链接指向 GitHub 版本页，数量取自附件元数据，未重新下载。

| 标签 | 提交 | Release |
| --- | --- | --- |
| milestone/image-import | [866b39fa](https://github.com/ByElara/smart-menu-app/commit/866b39fa6aaf811a53f3f27b97acadfbe65c8086) | 未见 |
| milestone/central-menu | [68cd47b1](https://github.com/ByElara/smart-menu-app/commit/68cd47b10ff0bfddc4c0237c384d2c1086c9d161) | 未见 |
| milestone/backend-bootstrap | [d86cf705](https://github.com/ByElara/smart-menu-app/commit/d86cf70543e51b68172b25712540e0be44890546) | 未见 |
| milestone/android-bootstrap | [12ac8082](https://github.com/ByElara/smart-menu-app/commit/12ac808288436a7254eba5e66df3abecfd7895a9) | 未见 |
| delivery/2026-12-04-v11-menu-task-ownership | [d053c680](https://github.com/ByElara/smart-menu-app/commit/d053c680ed9ed70433e019ba0a56db29f098c449) | [预发行 · 2 个附件](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-04-v11-menu-task-ownership) |
| delivery/2026-12-04-v11-menu-lifecycle | [643ededa](https://github.com/ByElara/smart-menu-app/commit/643ededa9b9bcdb08a9fb90e6079fb0ce23a35d7) | [预发行 · 2 个附件](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-04-v11-menu-lifecycle) |
| delivery/2026-12-04-v11-central-products | [85e70e37](https://github.com/ByElara/smart-menu-app/commit/85e70e3723abdf02be72a8a26c2d6d4189ad1810) | [预发行 · 2 个附件](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-04-v11-central-products) |
| delivery/2026-12-02-bulk-product-categories-v0.1 | [294d22e8](https://github.com/ByElara/smart-menu-app/commit/294d22e826ca9935c0f13d10ab99c3413e7025ea) | [预发行 · 2 个附件](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-02-bulk-product-categories-v0.1) |
| delivery/2026-12-02-bulk-menu-review-v0.1 | [585e1624](https://github.com/ByElara/smart-menu-app/commit/585e1624365c5366b0c06d9b2949a13adb037975) | [预发行 · 2 个附件](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-02-bulk-menu-review-v0.1) |
| delivery/2026-12-01-qwen-semantic-review-relations-v0.1 | [71e92674](https://github.com/ByElara/smart-menu-app/commit/71e92674d1f89b87f5f78d3102b5dc67a0fc1e35) | [预发行 · 2 个附件](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-01-qwen-semantic-review-relations-v0.1) |
| delivery/2026-12-01-qwen-semantic-contract-fix-v0.1.1 | [70e9b13a](https://github.com/ByElara/smart-menu-app/commit/70e9b13ac1b7aa54a07e6329d381f5123e0627fe) | [预发行 · 1 个附件](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-01-qwen-semantic-contract-fix-v0.1.1) |
| delivery/2026-12-01-qwen-review-central-closure-v0.1 | [8452bdd5](https://github.com/ByElara/smart-menu-app/commit/8452bdd57fc6ac435a6a99c7d09473b29161e777) | [预发行 · 1 个附件](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-01-qwen-review-central-closure-v0.1) |
| delivery/2026-12-01-qwen-live-api-v0.1.1 | [3915d3a0](https://github.com/ByElara/smart-menu-app/commit/3915d3a038a888d42e8d65fe5319b6c6a2c1d3e1) | [预发行 · 1 个附件](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-01-qwen-live-api-v0.1.1) |
| delivery/2026-12-01-qwen-live-api-single-page-v0.1 | [d8a1d69c](https://github.com/ByElara/smart-menu-app/commit/d8a1d69cd9a6cc075ee04f15f006cff0a771ead2) | [预发行 · 1 个附件](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-01-qwen-live-api-single-page-v0.1) |
| delivery/2026-12-01-qwen-credential-management-v0.1 | [d633cd4c](https://github.com/ByElara/smart-menu-app/commit/d633cd4c2226b8b51cd3e6fe6bf507d7db32e6df) | [预发行 · 1 个附件](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-01-qwen-credential-management-v0.1) |
| delivery/2026-12-01-qwen-addon-lifecycle-v0.1 | [352cda46](https://github.com/ByElara/smart-menu-app/commit/352cda46feb1678b5e69d2682cb8b70fd2fa414a) | [预发行 · 2 个附件](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-01-qwen-addon-lifecycle-v0.1) |
| delivery/2026-11-30-qwen-menu-semantic-v0.1 | [764531ea](https://github.com/ByElara/smart-menu-app/commit/764531eab9ceae7750e8b5b6d97353f2cc92cb1f) | [预发行 · 2 个附件](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-11-30-qwen-menu-semantic-v0.1) |
| delivery/2026-11-30-paddleocr-local-v0.1 | [25e1ea50](https://github.com/ByElara/smart-menu-app/commit/25e1ea505c781a165b470281d37b1f7fa3a4dce8) | [预发行 · 2 个附件](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-11-30-paddleocr-local-v0.1) |
| delivery/2026-11-30-ocr-integration-v0.1 | [14e909a1](https://github.com/ByElara/smart-menu-app/commit/14e909a184228d2e5e6d8a4cb78b1d890dc41760) | [预发行 · 2 个附件](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-11-30-ocr-integration-v0.1) |
| delivery/2026-11-30-central-menu-sales-rules-v0.1 | [1a644d3c](https://github.com/ByElara/smart-menu-app/commit/1a644d3c794a0d1f8f83e49cc8dbe70c18eb9aac) | [预发行 · 2 个附件](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-11-30-central-menu-sales-rules-v0.1) |
| delivery/2026-11-28-recognition-review | [312c1896](https://github.com/ByElara/smart-menu-app/commit/312c1896e11bd08b917ca5875736a447a352b389) | [预发行 · 2 个附件](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-11-28-recognition-review) |
