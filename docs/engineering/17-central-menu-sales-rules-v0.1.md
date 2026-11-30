# 中央菜单特殊销售规则 V0.1 验收报告

本轮从 PR #7 合并提交 [`037fb7c`](https://github.com/ByElara/smart-menu-app/commit/037fb7c3afb1dd3dcbd8371c1cdbfd079c21f609) 开发，测试日期为 2026-11-30（北京时间）。正式档案为阶段 PR、预发行和下述测试证据。本轮只在本机使用合成菜品。

## 编辑范围

| 能力 | 编辑和回读 |
|---|---|
| 固定价 | 菜名、分类、中央价、计价单位、描述、草稿及正式保存沿用原路径 |
| 多规格 | 分别管理名称、计价单位、金额和启停状态。未正式确认的草稿 SKU 可以删除，正式 SKU 和相关历史可保留 |
| 称重与计量 | 原始参考价格和计价单位独立保存。线上售卖单位、数量、数量单位及金额由商家填写并确认。未确认时返回发布前校验阻塞 |
| 单层套餐 | 可选择同门店已启用的中央菜品和 SKU，维护数量、加价及基础项的替换关系。详情标记已经失效的引用 |
| 自选与加料 | 可配必选、最少和最多数量、选项名称、加价和启停。未进入正式修订的选项可删除，已使用选项通过停用保留。停用时按启用项调整选择上限 |
| 组合 | 固定价、多规格、称重是基础计价。套餐和自选组独立叠加。中央菜单金额和未来美团实际售价由各自的配置管理 |

## API 与存储

- 增加 `GET /api/v1/menu/products/components`，只返回同门店菜单已启用的非套餐菜品和启用 SKU。中央编辑器从当前商品的选择列表排除自身。
- 原菜品 `POST /api/v1/menu/products` 与 `PUT /api/v1/menu/products/{id}` 可接受 `measured` 及 `structure`，`GET /api/v1/menu/products/{id}` 返回完整规则、套餐、选项和编辑草稿。省略 `structure` 时保留已有结构。显式删除受历史校验保护。
- 商品版本、门店范围、引用、金额与数量在同一菜单事务中校验和更新。金额使用整数分或 null，API 用十进制字符串返回精确数量。正式保存写入菜单修订，无法写入正式关系表的未完成结构复用菜单修订草稿。旧版 OCR 已写入的量价字段仍可查看，缺少线上单位时需在中央菜单补充并重新确认。
- Flyway V9 在 `sale_rule` 新增可空的 `portion_sales_unit`。V2 的 `portion_unit` 表示数量单位，例如克，独立的线上售卖单位表示每份或每盒。V1–V8 与锁定的 Menu Schema V1.0 文件保留。平台配置和 OCR 业务代码均未变更。

## 本地构建与验证

使用 JDK 21、Gradle 8.14.3、Android SDK 36 和 PostgreSQL 17.12。Gradle 工程缓存、开发会话和数据库凭证均留在本机。以下命令中的 Android 工程使用本机的纯 ASCII 联接，避免 Windows 构建路径问题。

```powershell
.\.deps\gradle-8.14.3\bin\gradle.bat -p backend '-Dorg.gradle.jvmargs=-Xmx1024m -Dfile.encoding=COMPAT' test bootJar --rerun-tasks --offline --no-daemon --console=plain --max-workers=2
.\.deps\gradle-8.14.3\bin\gradle.bat -p $androidAsciiPath '-Dorg.gradle.jvmargs=-Xmx2g -Dfile.encoding=COMPAT' '-Pkotlin.incremental=false' :app:assembleDebug :app:assembleRelease :app:lintRelease --offline --no-daemon --console=plain --max-workers=2
adb -s emulator-5582 reverse tcp:18080 tcp:18084
adb -s emulator-5582 install -r <本机联调Debug APK>
```

| 验证任务 | 结果 |
|---|---|
| 后端测试与 JAR | 24 项通过，0 失败、0 跳过，`bootJar` 构建成功。含固定价和 SKU 回归、计量确认、组合及替换、选项历史、草稿、门店隔离和旧 OCR 确认入库 |
| 空库与演示库升级 | PostgreSQL 17.12 测试空库成功执行 V1–V9。上轮 V8 演示库的临时副本升级至 V9，迁移前后均保留 2 个菜品、2 条参考价和 2 个修订，原演示库仍为 V8 |
| Android Debug、Release、Release Lint | 构建成功。Release 为 unsigned 构建产物。Release Lint 0 错误、10 条基线警告 |
| Pixel 7 Android 16 | 安装本机联调 Debug APK，经真实 HTTP 和 PostgreSQL 创建四个合成菜品。固定价 ¥28，多规格 ¥19 / ¥29，称重 ¥32/斤、150 克/份、¥12.90/份经确认。套餐包含两项基础组成、一个替换项和明确 SKU，并添加必选锅底与可选加料。随后修改套餐名称和基础数量，终止应用进程并重启，逐个回读四道菜 |

套餐在 Android 实测中采用固定价并叠加套餐、自选锅底与加料。后端独立集成测试还验证了多规格叠加套餐及自选，保留组成项与选项 ID、历史快照及过期版本拦截。Android 界面截图共 6 张。测试均在本机执行。

## 交付与范围

无开发会话凭证的归档 Debug APK 可用于安装，模拟器后台联调使用单独的本机 Debug APK。验收证据只包含自造菜品截图、测试摘要和校验记录。

- `smart-menu-central-sales-v0.1-archive-debug.apk` 的 SHA-256 为 `737111e56ce9d2edc59d4bfbb620f5ab953104ee53bebd444f102e901e509285`。
- `smart-menu-central-sales-v0.1-evidence.zip` 的 SHA-256 为 `244dfaedd80989bd99d2ef54220c7b3fdfaf00c38538c568a5341f0ef1dadca1`。内含测试、迁移、APK 核验和模拟器截图。
- [本轮预发行标签](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-11-30-central-menu-sales-rules-v0.1)

[Qwen3.7-Flash 选型](../architecture/ai-menu-semantic-model-decision-v1.0.md)只记录官方来源、契约和后续试验。云 API 用量和费用为零。真实菜单授权评估、Android Release 服务连接和美团发布分别等待对应阶段及授权。
