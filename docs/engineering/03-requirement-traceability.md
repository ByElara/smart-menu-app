# V1 需求追踪矩阵

V1 仅交付 Android。V01–V14 为工程编号。下方依据 PRD §8.2、§10.6 与 HTML 的页面处理函数绑定正式 P、FR 编号。表中 API 为自研拟定契约。

| ID / 范围 | Android 页面与模块 | 后端与数据模型 | API | 测试与验收 |
|---|---|---|---|---|
| V01 独立 APP | 启动、登录，app / identity | identity / user, merchant_member | 会话创建、刷新和退出 | 签名 APK 在目标真机可安装、启动和登录 |
| V02 商家与门店 | 商家、当前门店，merchant | merchants / merchant, store, merchant_member | GET /merchants，GET/POST /stores | 建店及切换成功；跨租户读写均被拒绝 |
| V03 拍照与相册 | 图片导入，capture | media / media_asset | POST /media/uploads，上传完成确认 | 相机、相册可用；授权拒绝可恢复 |
| V04 多图与恢复 | 图片预览、任务进度，recognition | recognition / recognition_job, recognition_page | POST /recognition-jobs，GET /recognition-jobs/{id}，重试图片 | 单页失败保留成功页，重启和断网不丢任务 |
| V05 OCR 与版面 | 识别进度、原图定位，recognition | recognition / 页、文字框、阅读顺序、关联边 | GET /recognition-jobs/{id}/pages | 经批准的真实 OCR 服务能处理标注多栏和折行图片，失败具有阶段原因码 |
| V06 菜名、价格、分类 | 识别校对，review | recognition / 菜品与金额候选、分类候选 | GET /recognition-jobs/{id}/result | 已标注场景核对菜名和价格配对、分类可修正，低置信度醒目标记 |
| V07 规格单位及多价 | 行详情，review | recognition / variant、单位、价格候选 | 同结果 API，保存校对修订 | 同菜大/小份保留多个金额；分、斤、份分别表示；不明确可标待处理 |
| V08 人工校对 | 校对列表与原图，review | menu / review_revision | PUT /reviews/{id}，POST /reviews/{id}/confirm | 修改、重连、删行及重新进入后能回读；确认按修订幂等 |
| V09 中央菜单 | 菜单列表、分类、编辑，menu | menu / menu_item, menu_category, menu_revision | GET/POST /menu/items，PATCH /menu/items/{id} | 保存和读取一致；并发编辑检测修订冲突 |
| V10 餐饮模型 | 菜品详情、规格、套餐、选项，menu | menu / variant, price, bundle_component, option_group, option_choice | 菜品详情和配置写入 API | 固定价、按份、称重、规格、套餐、必选可选与加料可往返保存 |
| V11 平台入口 | 平台适配页，platform | 美团可用性，京东淘宝无接入后端 | GET /platforms | 美团显示真实授权状态；其余显示暂未接入 |
| V12 美团适配 | 门店关联、平台配置，meituan | meituan / meituan_store_binding, config 与 SKU | GET /meituan/capabilities，平台配置 API | 授权隔离；字段映射和中央、平台价格隔离，明确不可发布原因 |
| V13 配置校验发布 | 商品配置、校验、确认，meituan | meituan / publishing / 配置、确认快照 | POST /meituan/validate，POST /publish-batches | 称重转份量和售价须人工确认；正式测试在授权门店查得真实商品 |
| V14 结果及安全重试 | 发布批次、行失败修复，publishing | publishing / publish_batch, publish_item, publish_attempt | GET /publish-batches/{id}，查询对账、重试选定项 | 部分成功可见；超时后先查询；重复点击、重启和重试不会重复创建 |

完整验收以商家真机操作为主：登录与选店 → 拍摄及相册导入多图 → 可恢复识别 → 人工校对 → 中央菜单 → 美团门店与商品配置 → 校验并确认 → 真实发布 → 复核平台商品及修复失败项。用可重复样本记录耗时、操作步数、录入错误和修正数，和商家手动录入同样菜单对比。目标阈值与负责人确认后锁定。

排除范围为订单、支付、配送、退款、核销、POS、ERP、库存、会员、营销财务和支付宝点餐小程序。美团点餐小程序留到 V2。京东和淘宝仅入口。

## PRD 与 HTML 原型绑定

| PRD | HTML 页面或操作标识 | 工程要求与验收补充 |
|---|---|---|
| P01–P03、FR-001 | `login setup home` | V01/V02。登录、门店初始化、任务工作台；单门店主流程，持久化租户关系 |
| P04–P07、FR-002–004 | `import photos quality processing recognitionError` | V03–V05。多图预览、重拍、删除、排序、质量提示与进度恢复。保留原图及处理图引用，失败不清空选图；允许重试或手工录入 |
| P08–P10、FR-005 | `review edit rules categories` | V06–V08/V10。行级改正、同名处理、分类批量归类、来源查看、修订留痕、草稿恢复和确认入库；多候选价可转换为规格 |
| P11–P13、FR-006 | `central edit rules options` | V09/V10。搜索筛选排序、复制、状态与归档、关联检查；套餐组成及选项组的必选和数量约束可往返 |
| P14、P24–P25、FR-007/012 | `platforms jd tb` | V11。京东淘宝入口可查看，连接和发布禁用 |
| P15、P23、FR-008 | `authorize bind platformDetail` | V12。真实授权有效性、重授权、门店绑定和解绑；失效时保留配置，执行权限以后端和官方授权为准 |
| P16–P17、FR-009 | `mapping config platformEdit` | V12/V13。分类映射，差异和继承，独立 SKU 与价格、图片、描述、状态；中央变更不覆盖平台独立值 |
| P18–P20、FR-010 | `validate confirm publishing` | V13。配置完整性与兼容性校验，预览目标、版本与动作。用户确认后锁定发布快照 |
| P21–P22、FR-010/011 | `result fix verifyUnknown retryFailed` | V14。成功、失败、待核验分别展示；仅重试经修复的失败项；待核验先查平台并补记映射 |
| P26、FR-011 | `me logs`，配置详情 | V02/V09/V12/V14。中央与平台独立版本、未同步状态、发布批次及操作历史可查 |
| P27、FR-002/004/005/010 | `modal` 及错误、确认分支 | 覆盖上传/识别失败、退出、删除、同名和发布确认，保留可恢复输入 |

PRD §2.4 的试点建议值为任务完成、菜名、价格、配对各 ≥95%，录入耗时节省 ≥50%，真实发布成功 ≥98%，重试导致的重复创建率为 0。规格/单位、修正比例和人工校对耗时单独记录。指标为试点验收建议，尚无实测成绩。按 §10.8 用普通餐馆与特殊餐饮样本覆盖主流程。

[PRD §8、§10](../../项目资料/智能识别菜单APP_立项与完整PRD_V1.0.md) · [交互原型](../../项目资料/智能菜单APP_交互原型_V1.0.html)

## Menu Schema 实体与验收

| 需求和页面 | 实体 | 必测场景 |
|---|---|---|
| FR-001，P01–P03 | Merchant、Store、TenantUser | 登录、建店、租户越权拒绝 |
| FR-002–004，P04–P07、P27 | SourceAsset、RecognitionTask、RecognitionPage、RecognitionRegion、RecognitionPriceCandidate | 多图恢复、原图与处理图关联、候选与坐标留存 |
| FR-005，P08–P10、P27 | RecognitionPriceCandidate、CorrectionRecord、Product、ProductSKU、ReferencePrice、MenuCategory | 未选候选可回查；无价格进中央待补充；逐项人工确认后才生成 SKU |
| FR-006，P11–P13、P27 | MasterMenu、MenuRevision、MenuCategory、Product、ProductSKU、ReferencePrice、SaleRule、OptionGroup、OptionItem、Combo、ComboItem | 五种规则可组合；已关联在售商品归档有提醒，外部 ID、SKU、配置、历史不变；单独下架 |
| FR-007/012，P14、P24–P25 | PlatformConnection 的能力视图 | 京东淘宝只展示未接入，无真实适配或任务 |
| FR-008，P15、P23 | PlatformConnection、PlatformStoreBinding | 授权过期及恢复，凭证引用仅服务端可见 |
| FR-009，P16–P17、P23 | PlatformMenuConfig、PlatformCategoryMapping、PlatformProductConfig、PlatformSKUConfig | 中央价格不被回写；覆盖和继承差异提示；配置独立版本 |
| FR-010，P18–P22、P27 | PublishBatch、PublishItem、PublishAttempt、PublishResult | 缺必填价阻断；确认快照、单商品结果、超时先核验、失败修复与幂等 |
| FR-011，P03、P21、P23、P26 | MenuRevision、CorrectionRecord、PlatformMenuConfig、PublishBatch、PublishItem、PublishAttempt、PublishResult | 菜单和平台版本可追溯，成功/失败/待核验可区分 |

[统一数据标准](../data/menu-schema-v1.0.md)
