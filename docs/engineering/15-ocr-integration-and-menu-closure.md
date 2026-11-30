# OCR 接入与识别闭环第一轮

2026-11-30（北京时间）。开发前基线为 `864d952143c3c8676adf22025b07e9f5524f5925`，即 [PR #5 Gold Standard 复核归档的合并提交](https://github.com/ByElara/smart-menu-app/commit/864d952143c3c8676adf22025b07e9f5524f5925)。本轮沿用既有 Android 上传、识别任务、Compose 校对和中央菜单。数据依据为 [PRD V1.0](../../项目资料/智能识别菜单APP_立项与完整PRD_V1.0.md)、[Menu Schema V1.0](../data/menu-schema-v1.0.md)、[上一轮校对验收](13-ai-menu-recognition-and-review.md)和 [Gold Standard 选区复核](../testing/gold-standard-v0.1/manual-review-reconciliation-v0.1.md)。Gold Standard 原图仍在本地，测试使用新生成的合成菜单。

## 已实现

| 模块 | 处理与验证边界 |
|---|---|
| OCR 接口 | 复用 `OcrProvider`。请求携带任务 ID、页 ID、页号、尝试 ID、尝试序号、原图资源 ID、哈希、尺寸、方向和原图流。回复区分原始响应、可选布局、文字、归一化多边形与置信度。每次尝试持久记录 Provider 名称、版本、类型、请求号和失败原因。 |
| 本地夹具 | `local-menu,ocr-fixtures` 显式启用，按合成图片 SHA-256 查找数据，页面首次失败由数据库尝试序号决定。无 Provider 时任务继续处于等待配置。Android 页面清楚标注为本地测试夹具。 |
| 任务恢复 | 沿用导入会话唯一约束、冻结页序、数据库租约和终态回执。重启时保留第 1 页的成功结果。重新领取过期租约时会记录中断，旧尝试晚到的回复不会覆盖成功结果。 |
| 菜单理解 | 利用文字几何划分行与列。分类、折行、规格、多价格、称重、套餐与加料的线索都关联到原图区域。同排归属不清会标注疑点。没有币种标记的数字保留原文和相关规格，标准化金额留空，校对时可人工输入。 |
| 原页校对 | 在现有页面增加按页补录、销售单位输入、套餐组成和自选加料组。缺价可以确认后保存为待补充草稿。每个正式 SKU 仍由商家逐项确认。称重参考价继续与商家录入的线上份价分开。 |
| 中央菜单 | 套餐组成从当前门店、当前菜单已经启用的菜品选取。自选组登记最少和最多选择数、各选项加价。无加价需显式输入 0。菜品、规则、菜单修订快照和入库回执在同一事务生效。重复保存返回原商品 ID。 |

销售单位作为校对和审计数据保存。当前正式模型只有 SKU 或参考价的计价单位，以及计量规则的份量单位，所以独立销售单位尚未投影到中央菜单或平台字段。单独识别到的加料行需要商家在主菜的自选组里确认。普通套餐支持选择基础组成、份数和加价，替换关系的编辑界面仍待开发。

## 数据库与变更范围

- Flyway 新增 [V8](../../backend/src/main/resources/db/migration/V8__recognition_relationships.sql)。允许手工校对项没有 OCR 区域，增加按区域引用的关系线索，创建已有 Menu Schema 中的 `combo`、`combo_item`、`option_group`、`option_item`。历史迁移和 Schema 文档沿用原版。
- 后端改动集中在 `recognition` 和中央菜单的关系持久化／读回。Android 改动集中在既有识别校对页面、状态和本地 API。新增 [合成样本生成脚本](../../scripts/ocr/generate_fixtures.py)与针对性后端回归测试。
- 手工补录接口为 `POST /api/v1/recognition/{task}/review/manual`，请求以客户端生成的 ID 和成功页页码标识。它只创建待校对条目。

## OCR 服务审批建议

沿用 [上一轮服务商对比](13-ai-menu-recognition-and-review.md#可送审批的服务商)。两家适合一起送审，使用同一批授权样本比较中文小字、多栏菜价归属、裸数字、折行和计量单位。先记录延迟、可用率与实际按页账单，再按字面转录和价格关联分别评分。以下为 2026-11-30 在官方页面复核的公开信息，账号实际计费以获批合同和控制台为准。

| 候选 | 技术覆盖与限制 | 公开价格及权限 |
|---|---|---|
| 百度智能云通用文字识别高精度含位置版 | 可返回文字、多边形和行置信度。厂商文档的请求约束为 Base64 后不超过 4M，长边最大 4096 像素。大图使用可回溯的缩放变换。 | 次数包 1 万次 380 元，基础后付费档 0.040 元/次。审批认证与接口权限、后端凭据、预算、数据处理地区及样本外发清单。[接口](https://aca.bce.baidu.com/doc/OCR/s/rkibizxtw) · [价格](https://cloud.baidu.com/product-price/ocr.html) |
| 腾讯云 `GeneralAccurateOCR` | 返回文字、位置和行置信度。容量以 Base64 后不超过 10M 为准，默认 10 次/秒。重试须区分计费错误与可恢复错误。 | 资源包 1000 次 400 元。审批 API 签名身份、地域、接口额度、失败计费和预算。腾讯文档列出部分错误也计费。[接口](https://cloud.tencent.com/document/product/866/34937) · [计费](https://cloud.tencent.com/document/product/866/17619) |

真实接入还需要负责人批准服务商试用范围、成本上限、获准样本、数据保留与删除要求，以及后端专用凭据。随后在本地夹具与生产配置隔离的条件下开发实际适配器，以同批固定样本实测。生产身份接入和 Android Release 的服务连接仍待完成。当前没有真实图片准确率数据。

## 执行命令

使用既有 JDK 21.0.8、Gradle 8.14.3、本地 PostgreSQL 17.12 和 Pixel 7 API 36。仅联调 Debug 如需本地会话值，从本地配置注入。

```powershell
python scripts/ocr/generate_fixtures.py
.\backend\gradlew.bat -p backend '-Dorg.gradle.jvmargs=-Xmx768m -Dfile.encoding=COMPAT' test bootJar --offline --no-daemon --console=plain
.\android\gradlew.bat -p android :app:assembleDebug :app:lintRelease :app:assembleRelease '-Dorg.gradle.jvmargs=-Xmx2g -Dfile.encoding=COMPAT' '-Pkotlin.incremental=false' --rerun-tasks --offline --no-daemon --console=plain
```

设置 `MENU_CENTRAL_TEST_DB_URL` 指向独立的本地测试库，`MENU_DB_PASSWORD` 从本地安全配置读取。Windows 中文项目路径实际构建时通过已有 ASCII 工程连接目录调用 Gradle。模拟器使用 `adb reverse tcp:18080 tcp:18080` 连接本地后端。Fixture 演示通过 `MENU_OCR_FIXTURE_FILE` 关联生成的 `provider-input.json`。

## 验收结果

- 后端 20 项测试通过，0 失败、0 错误、0 跳过。覆盖多栏配对、折行、多档价、按斤价、套餐与加料、手工新增、过期租约恢复和重复保存。15 项数据库集成测试使用真实 PostgreSQL。
- 独立演示数据库从空库运行 Flyway V1–V8，8 条迁移记录全部成功。
- Android Debug、Release 构建及 `:app:lintRelease` 完成，Lint 为 0 错误、10 警告。功能在 Pixel 7 API 36 模拟器和真实本地后端上验证。Android JVM 单元测试未执行。
- 两张合成图尺寸均为 1200 × 960。从图库导入后，两页分别持久化 21 与 9 个文字区域，区域均带合成置信度。首次执行第 1 页成功，第 2 页返回一次夹具超时。重启后端后重试，第 1 页仍为 1 次尝试，第 2 页为 2 次尝试，两页各一份成功响应。
- 几何配对结果与合成标注对照，普通菜单 8 道菜、9 条价格关联全部吻合。特殊菜单 3 道菜、3 条价格关联全部吻合。两组均未多报。这些结果用于验证菜单后处理和校对流程。
- App 强停后恢复改名和两个逐项确认的规格。人工确认批量入库后，已有菜单可读回 2600 与 3900 分两个 SKU，无价草稿金额为 SQL `NULL`。补录项保留页码与销售单位，来源区域为空。
- 模拟器确认的双人套餐为 6000 分，包含已入库的红烧肉和拍黄瓜。自选组为可选 1 项，已确认加蛋附加 300 分。重复发送已保存条目的请求返回原 ID。数据库最终为 1 个识别任务、6 个入库回执、6 个不同商品，补录与识别无价菜品各保留一个 SQL `NULL` 金额。

## 交付证据

[GitHub 预发行归档](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-11-30-ocr-integration-v0.1)包含合成输入、ADB 操作与关键截图、JUnit XML、Flyway 和数据库对账。模拟器用注入本地会话值的 Debug APK。归档 APK 已独立移除本地会话值并验签，未用于此次服务联调。

| 附件 | SHA-256 |
|---|---|
| `smart-menu-ocr-v0.1-archive-debug.apk` | `dbba02b7c06ad3223c1f731709e6349ceb56dbed0258bd911a50e42d40fc2ae5` |
| `smart-menu-ocr-v0.1-evidence.zip` | `3f78ed6dd417cc6a0567b98b73b3896fe9c5827a52d6c94b2635b8447c813653` |

## PR #6 阶段验收修正

修正从 `14e909a184228d2e5e6d8a4cb78b1d890dc41760` 继续提交至 [PR #6](https://github.com/ByElara/smart-menu-app/pull/6)。Flyway V8 的 `combo`、`combo_item`、`option_group` 和 `option_item` 补齐 `created_at`、`updated_at` 和 `version`。前两列均为 `timestamptz NOT NULL DEFAULT now()`。版本为 `bigint NOT NULL DEFAULT 1 CHECK (version > 0)`，与 V2 的 `product` 一致。

### 复验结果

- PostgreSQL 17.12 的独立测试库在启动前确认有 0 张业务表。Flyway V1–V8 八条记录全部成功。数据库查到四张表共 12 个新增字段，字段类型、默认值和非空约束与现有实体一致。
- 后端重新运行 `test bootJar`，共 21 项通过，0 失败、0 错误、0 跳过。其中 16 项连接真实 PostgreSQL。通过识别校对 API 写入 1 个套餐、1 项组成、1 个自选组及 2 个选项，读回时所有新行版本为 1，创建和更新时间相同。
- 菜单修订快照逐项比对菜品、套餐、组成、自选组及加料内容。重放相同确认入库请求后，回执、中央菜品详情和当前菜单修订均一致。
- Android 重新执行 `:app:assembleDebug :app:assembleRelease :app:lintRelease --rerun-tasks`。两种构建成功。Release Lint 为 0 错误、10 警告，与基线逐条一致。模拟器实测记录沿用首次交付。

本轮本地重建产物的 SHA-256 分别为 Debug `c3e9c4c5b95cb03cbdca3dbcebb1f52e814245366cf281c70ab90a4f76998a9d` 和未签名 Release `98a4638b1229756ed9f211ebc8cac2fdb559f34eb3d1bca2c704903f7f81d87f`。完整测试及 Lint 日志保存在本地 `.deps/ocr-v01-review/`。

### Release Lint 十项

以 `main` 的 `864d952143c3c8676adf22025b07e9f5524f5925` 为基线，使用相同的 Android SDK API 36、Build Tools 35.0.0、Gradle 8.14.3 和 JDK 21.0.8 分别强制重跑 `:app:lintRelease`。按文件、行号、类型和原始消息进行匹配。

| 文件与行号 | 警告类型 | 风险 | PR #6 引入 | 修复安排 |
|---|---|---|---|---|
| [ImportFiles.kt:6](../../android/app/src/main/java/com/menuapp/android/imageimport/ImportFiles.kt#L6) | `ExifInterface`，导入平台实现 | 中 | 否 | 图片兼容性专项改用 AndroidX，复测照片方向与坐标 |
| [ImportFiles.kt:41](../../android/app/src/main/java/com/menuapp/android/imageimport/ImportFiles.kt#L41) | `ExifInterface`，从图片流读取方向 | 中 | 否 | 与导入语句一并处理，同一底层原因 |
| [AndroidManifest.xml:5](../../android/app/src/main/AndroidManifest.xml#L5) | `DataExtractionRules`，Android 12+ 数据提取规则缺失 | 中 | 否 | 正式发布前明确并验证云备份与设备间迁移规则 |
| [strings.xml:3](../../android/app/src/main/res/values/strings.xml#L3) | `UnusedResources`，`check_health` | 低 | 否 | Debug 健康页使用，本轮无需修复 |
| [strings.xml:4](../../android/app/src/main/res/values/strings.xml#L4) | `UnusedResources`，`checking_health` | 低 | 否 | Debug 健康页使用，本轮无需修复 |
| [strings.xml:5](../../android/app/src/main/res/values/strings.xml#L5) | `UnusedResources`，`health_unavailable` | 低 | 否 | Debug 健康页使用，本轮无需修复 |
| [strings.xml:6](../../android/app/src/main/res/values/strings.xml#L6) | `UnusedResources`，`health_response` | 低 | 否 | Debug 健康页使用，本轮无需修复 |
| [AndroidManifest.xml:4](../../android/app/src/main/AndroidManifest.xml#L4) | `MissingApplicationIcon`，应用图标缺失 | 低 | 否 | 正式发布前补齐应用图标 |
| [ImportCamera.kt:52](../../android/app/src/main/java/com/menuapp/android/imageimport/ImportCamera.kt#L52) | `UseKtx`，偏好设置编辑 | 低 | 否 | 可选代码清理，本轮无需修复 |
| [ImportCamera.kt:74](../../android/app/src/main/java/com/menuapp/android/imageimport/ImportCamera.kt#L74) | `UseKtx`，字符串转 URI | 低 | 否 | 可选代码清理，本轮无需修复 |

清单已设置 `allowBackup=false`。Android 12 及以上的部分设备仍可能执行设备间迁移，正式发布前需验证商家数据在目标设备上的处理策略。[Android 官方备份文档](https://developer.android.com/identity/data/autobackup#EnablingAutoBackup)

### 当前边界

- 独立销售单位仍只记录在校对与审计数据中，中央菜单 Schema 继续沿用 V1.0。
- 套餐替换编辑、真实 OCR Provider、生产身份及 Android Release 服务连接均待实现。
- 真实菜单样本使用授权尚未批准。本轮的数据库和应用构建测试使用隔离本地条件。
- 原有预发行标签及附件对应 `14e909a`。数据库只读核验显示，已执行旧 V8 的试验库校验和为 `-799385128`，修正后为 `-796326991`。旧库直接启动修正版会遇到 Flyway 校验和不一致；本轮使用新建空库完成验收，旧库升级待单独验证。
