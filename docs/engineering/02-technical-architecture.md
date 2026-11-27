# V1 技术架构

## 选型与边界

**Android 原生 Kotlin + Jetpack Compose**。V1 仅 Android。拟用 ViewModel、Coroutines、CameraX、系统 Photo Picker、Room 保存草稿和上传队列、WorkManager 恢复后台上传。系统相册与相机在目标真机上验收。原型到位后按原操作链路实现原生页面。版本在工程启动时按兼容矩阵锁定。 [CameraX 官方文档](https://developer.android.com/jetpack/androidx/releases/camera)

**Kotlin + Spring Boot 模块化单体 + PostgreSQL**。共享 Kotlin 工程经验，关系数据库承担中央菜单、平台配置、任务和事务边界。HTTP API 与任务执行器在同一代码库，可独立启动，先用 PostgreSQL 持久任务表，达到容量瓶颈再评估队列。使用 Flyway 迁移和 OpenAPI 契约。开发期私有本地文件存储适配器，部署期使用经批准的私有对象存储。无外部服务采购，本轮无可核实报价，后续按图片 GB 月、流量、OCR 每页和重试次数用官方报价估算后报批。

| 模块 | 职责 |
|---|---|
| identity / merchants | 用户、商家成员资格、门店绑定。每个读取、修改与任务均核验租户与门店范围 |
| media | 分页上传、文件类型与大小校验、校验和去重、短时访问凭证、清理策略。保留原图引用、方向和预处理坐标变换 |
| recognition | 每张图独立状态，分阶段 OCR、版面、配对；提供替换接口和任务恢复。原文、多边形、关联边、分数与模型版本保留供校对 |
| menu | 校对确认后建立中央菜品修订版本，保存分类、规格、价格、套餐组成、加料及选项约束 |
| meituan | 平台配置、验证、官方适配。中央菜单只提供标准数据与引用；京东与淘宝只有入口和“暂未接入”提示 |
| publishing | 确认快照、批次与行状态、持久任务、失败修复、平台查询与安全重试 |

## 数据与接口

以 [Menu Schema V1.0](../data/menu-schema-v1.0.md) 为逻辑契约，物理表名、索引和迁移在后续落实。menu 管理 Product、SKU、ReferencePrice、可组合 SaleRule 和菜单修订。recognition 持久化全部 RecognitionPriceCandidate 和来源。meituan 持久化独立平台配置和关联。publishing 记录批次、项、执行尝试与查询结果。

缺价时中央菜单可存草稿或待补充。候选价不自动生成 SKU，确认后才写入正式 SKU 与参考价。中央归档前检查平台关联并提示在售状态，归档不发送平台命令。平台下架独立授权和确认。

- PostgreSQL 候选实体为 `user, merchant, merchant_member, store, media_asset, recognition_job, recognition_page, review_revision, menu_category, menu_item, menu_revision, variant, price, bundle_component, option_group, option_choice, meituan_store_binding, meituan_product_config, meituan_sku_config, publish_batch, publish_item, publish_attempt`。租户内唯一约束及外键约束覆盖关联；业务写入校验门店归属。任务携带受控租户上下文，后台读写和签发图片访问均复核。
- 中央价格用整数分，计价单位与金额分离，份量用精确数值及质量单位。套餐组成有数量及菜品引用，选项组保存必选及最少、最多和可选项；多规格维护独立价格。美团分类、名称、SKU、售价、图片、描述覆盖值、销售状态与平台商品 ID 独立保存。中央修订变更不自动覆盖已确认平台配置。称重转按份由商家显式确认份量与线上售价。
- 识别端通过 `RecognitionProvider` 返回可审阅结构，包含页、原文、几何、候选与原因码。区分上传、OCR、版面与配对失败，部分完成时显示可用页和待修页；按页重试、恢复进度，原始结果与人工修订分存。未选服务商前可用显式测试夹具，真实能力单独验收。

## 发布与可靠性

内部 API 草案见追踪矩阵。用户确认有效快照后，在同一事务写入批次、发布项和待执行任务。对同一门店及商品的创建串行化，保存外部映射与确认版本；重复确认使用本地幂等键返回原批次。执行器按租约领取、记录尝试与结果，可在进程重启后恢复。

项状态为待执行、提交中、确认成功、可修复失败、待平台核对。批次汇总全成、部分成功、全败和待核对。超时、失联或崩溃后按授权能力先查询平台并对账。已确认创建的项写回平台 ID，查询确认未创建且官方机制允许时才重试。未能可靠确认时保留待核对，屏蔽再次创建。仅重试选定失败项，修复后重新校验并确认。外部副作用去重依赖经验证的官方幂等或确定性查询能力。测试结果和真实结果采用不同环境及明确状态标识。

美团接入需要官方文档、实际门店授权、商品及分类/SKU 能力范围和官方测试条件。静态竞品材料只用来参考通用编辑及任务流程。 [美团外卖官方接入指南](https://developer.waimai.meituan.com/home/guide/4)

## 隔离、观测和测试

从会话解析有效用户和成员资格，对象 ID 只用作查询条件。凭证仅在服务端秘密存储，日志保留请求、租户、批次、项、错误类别和平台请求标识，过滤菜单内容、签名、令牌和图片地址。监控队列积压、错误率、待核对数量、重试次数与处理耗时。单元测试覆盖金额、份量、校验及状态机，合同测试覆盖适配器，PostgreSQL 集成测试覆盖租户、并发、租约恢复与幂等，真机测试覆盖生命周期和发布前确认。
