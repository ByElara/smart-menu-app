# 智能菜单 APP 统一数据标准 Menu Schema V1.0

适用范围为独立 Android APP 与美团外卖。以下字段是自研数据库和 API 的逻辑契约。平台字段表达本系统的意图、配置和观察结果，实际外部报文按获批官方合同映射。

## 字段约定与隔离

- 字段记法为 `名称:类型`，默认非空、无默认值；`?` 表示可空、默认 null；`=值` 表示默认值。UUID 由服务端创建。枚举用稳定字符串，时间为 UTC 时间戳。整数金额类型 `money` 是非负 bigint，单位为分，币种字段为 CNY；精确数量 `qty` 为 decimal(18,6) 且大于零。重量、数量与货币单位独立。JSON API 的整数金额限制在安全整数范围内。
- 每个实体均有 `id:uuid PK`、`created_at:timestamp=now`、`updated_at:timestamp=now` 和 `version:bigint=1`。修改使用期望版本进行比较并递增。不可变记录创建后版本保持 1。每个字段的空值和默认值按上例约定。
- Merchant 的 id 即租户标识；Store、PlatformConnection 及下文 TenantUser 带 `merchant_id:uuid FK Merchant`，门店之外的关联仅限该商家。其他实体均带 `merchant_id:uuid FK Merchant`、`store_id:uuid FK Store`。门店实体 FK 使用带 merchant_id、store_id 的复合约束，另加菜单、商品等归属约束。对 merchant 级对象使用同商家 FK。鉴权从登录会话与成员关系确定范围，后台任务和图片读取也复核范围。
- 业务 FK 默认限制删除，历史证据和外部映射禁止级联清除。默认索引覆盖复合 FK 与租户/门店查询，按任务状态及领取时间建队列索引。

## 实体字典

### 商家与中央菜单

| 实体及用途 | 专属字段 | 关联及约束 |
|---|---|---|
| Merchant · 租户 | `name:text` 商家显示名 | 名称非空白 |
| TenantUser · 操作者及成员关系（新增） | `identity_id:uuid` 登录主体；`role:owner/editor/reader` 店主、编辑、只读；`active:bool=true` 有效标记 | 商家内 identity_id 唯一；具体成员与发布权限按已确认的角色实现，审计引用该实体 |
| Store · 门店 | `name:text` 门店名；`address:text?` 地址 | 同商家可多店；V1 先支持单门店主流程 |
| MasterMenu · 中央菜单 | `name:text` 菜单名；`state:draft/saved=draft` 草稿/正式保存；`saved_revision_id:uuid?` 当前正式修订 | 引用同菜单的 MenuRevision；首次正式保存后写入 |
| MenuCategory · 中央分类 | `menu_id:uuid`；`name:text`；`sort_order:int=0` 排序 | menu_id → MasterMenu |
| Product · 标准菜品 | `menu_id:uuid`；`category_id:uuid?`；`name:text`；`description:text?` 商品描述及商家备注；`ingredients:text?` 已校对原料；`portion_description:text?` 商品分量说明；`image_asset_id:uuid?`；`state:draft/incomplete/active/archived=draft` 草稿、待补充、启用、归档；`recognition_task_id:uuid?`；`source_region_id:uuid?`；`archived_at:timestamp?` | 菜单、分类同归属；图、任务、区域为同门店 FK。归档时间与状态一致；禁止硬删除已关联平台的菜品。商品分量说明可记录重量、容量或尺寸。确认后供各平台配置引用 |
| ProductCategoryLink · 商品补充分类 | `product_id:uuid`；`category_id:uuid`；`menu_id:uuid`；`created_at:timestamp` | 商品与分类同门店、同菜单；商品与分类唯一。和 Product 旧主分类合并后用于筛选、计数及修订快照 |
| ProductSKU · 商家确认的规格 | `product_id:uuid`；`name:text`；`billing_unit:text` 计价单位；`confirmed_by:uuid`；`confirmed_at:timestamp`；`active:bool=true` | 商品 FK；确认人引用商家成员。商品内有效规格名称唯一。正式 SKU 创建须同时有商家确认的规格名、单位和对应已确认 ReferencePrice。缺信息用商品草稿与识别候选保存 |
| ReferencePrice · 中央参考价 | `product_id:uuid`；`sku_id:uuid?`；`amount_minor:money?`；`currency:text=CNY`；`billing_unit:text?`；`status:missing/pending/confirmed=missing` 缺失、待确认、已确认；`candidate_id:uuid?` 选用的候选；`confirmed_by:uuid?`；`confirmed_at:timestamp?` | SKU 属于该商品；相同商品、SKU（含 null）及计价单位只有一个当前参考价。missing 金额为 null，confirmed 必须有金额、单位及确认记录。显式 0 合法，未知保持 null；关联候选不能被覆写 |
| SaleRule · 可组合销售规则 | `product_id:uuid`；`sku_id:uuid?`；`kind:fixed/variant/measured/combo/options` 固定价、规格、计量、套餐、选项；`source_price_id:uuid?` 原始计量参考价；`portion_quantity:qty?`；`portion_unit:text?`；`portion_price_minor:money?`；`portion_currency:text=CNY`；`confirmed_by:uuid?`；`confirmed_at:timestamp?` | 商品或同商品 SKU 为规则对象。同对象同 kind 唯一。measured 保留原始金额及单位，线上份量和售价独立，必须人工确认才可生成线上按份配置；计量单位有歧义时保留待确认。规则记录可组合 |
| OptionGroup · 自选组 | `product_id:uuid`；`name:text`；`required:bool=false`；`min_select:int=0`；`max_select:int` | 商品 FK；0 ≤ min ≤ max，必选时 min ≥1；发布校验上限与可选项数相容 |
| OptionItem · 选项与加料 | `group_id:uuid`；`name:text`；`extra_minor:money=0`；`currency:text=CNY`；`active:bool=true` | OptionGroup FK；组内名称唯一；默认 0 表示明确无加价 |
| Combo · 商品套餐定义 | `product_id:uuid`；`name:text` | 商品 FK；一商品一套定义，可借助 SKU/规则表达规格 |
| ComboItem · 套餐组成或替换 | `combo_id:uuid`；`component_product_id:uuid`；`component_sku_id:uuid?`；`quantity:qty`；`extra_minor:money=0`；`currency:text=CNY`；`replaces_item_id:uuid?` | 套餐、组件、SKU 同门店，SKU 属于组成商品。null 表示基础组成，否则指向同套餐基础项；禁止自引用和套餐循环 |
| MenuRevision · 可追溯菜单修订（新增） | `menu_id:uuid`；`revision_no:int`；`state:draft/saved`；`snapshot:json` 菜品及关联规则快照；`actor_id:uuid` | 菜单及操作者 FK，(menu_id, revision_no) 唯一；快照追加写入 |

### 图片、识别与人工修订

| 实体及用途 | 专属字段 | 关联及约束 |
|---|---|---|
| SourceAsset · 私有图像 | `object_key:text`；`kind:original/processed`；`original_asset_id:uuid?`；`sha256:text`；`width:int`；`height:int`；`transform:json?` | 对象键唯一；尺寸正数；处理图引用同门店原图，坐标变换可回溯；原图无父引用 |
| RecognitionTask · 多页识别 | `requested_by:uuid`；`status:queued/processing/partial/succeeded/failed=queued`；`engine_version:text?`；`error_code:text?` | 操作者 FK；partial 表示有可用页与失败页；状态来自页面汇总 |
| RecognitionPage · 任务页与恢复（新增） | `task_id:uuid`；`page_no:int`；`original_asset_id:uuid`；`processed_asset_id:uuid?`；`status:queued/processing/succeeded/failed=queued`；`stage:upload/ocr/layout/pairing/done=upload`；`error_code:text?` | 任务、原图与处理图同门店；任务内页号唯一且正数；处理图属于原图 |
| RecognitionRegion · 原始文字区域 | `page_id:uuid`；`raw_text:text`；`polygon:json` 原图坐标点序列；`confidence:decimal(5,4)?`；`reading_order:int?`；`region_type:name/price/unit/spec/note/other=other` | 页 FK；置信度在 0–1；有效多边形；证据追加，人工改动不写回原文 |
| RecognitionPriceCandidate · 可追溯候选 | `product_id:uuid?` 草稿商品；`name_region_id:uuid?` 菜名线索；`price_region_id:uuid`；`raw_text:text`；`amount_minor:money?`；`currency:text=CNY`；`billing_unit:text?`；`confidence:decimal(5,4)?` | 标注区域同任务，商品关联同门店；价格区域→页→原图。候选值不可变，是否采用由参考价和修订记录表达，保留全部候选 |
| CorrectionRecord · 审计 | `product_id:uuid`；`region_id:uuid?`；`candidate_id:uuid?`；`actor_id:uuid`；`field_path:text`；`before_value:json?`；`after_value:json?` | 商品与识别来源同门店；操作者同商家；created_at 即修改时间；追加写入 |

### 平台独立配置

| 实体及用途 | 专属字段 | 关联及约束 |
|---|---|---|
| PlatformConnection · 官方授权 | `platform:meituan`；`state:pending/active/expired/revoked=pending`；`secret_ref:text?` 安全凭证引用；`capabilities:json` 实际权限；`expires_at:timestamp?` | 商家级；授权有效时须有安全引用；凭证只在服务端可见 |
| PlatformStoreBinding · 门店连接 | `connection_id:uuid`；`external_store_id:text`；`active:bool=true` | 同商家授权、同门店；同一平台门店关联不重复、历史保留 |
| PlatformMenuConfig · 平台菜单配置 | `binding_id:uuid`；`master_menu_id:uuid`；`revision_no:int=1` 聚合版本 | 同门店；(binding_id, master_menu_id) 唯一；每次有效变更递增聚合版本 |
| PlatformCategoryMapping · 分类映射 | `config_id:uuid`；`category_id:uuid`；`external_category_id:text` | 分类属于关联中央菜单；配置内中央分类唯一 |
| PlatformProductConfig · 平台商品 | `config_id:uuid`；`product_id:uuid`；`category_mapping_id:uuid?`；`external_category_override:text?`；`name_override:text?`；`image_override_asset_id:uuid?`；`description_override:text?`；`desired_state:on_sale/off_sale?` 目标状态；`observed_state:on_sale/off_sale/unknown=unknown` 已核验状态；`external_product_id:text?`；`base_menu_revision_id:uuid?`；`confirmed_effective_fields:json?` 预览基线 | FK 同菜单与门店。配置内商品唯一，外部 ID 在绑定内唯一；分类覆盖优先，其他覆盖 null 表示继承。外部映射只由已核验结果回写 |
| PlatformSKUConfig · 规格映射和平台实际售价 | `platform_product_id:uuid`；`sku_id:uuid?`；`external_sku_id:text?`；`name_override:text?`；`sale_price_minor:money?`；`currency:text=CNY` | SKU 同中央商品，null 为单规格商品槽。平台商品内槽唯一，非空外部 SKU ID 唯一。空售价表示继承可用的已确认中央价格或已确认份价，发布前固化实际值 |

中央变化后，用当前修订重算继承字段并与已确认预览比较。继承值变化或覆盖基线相关中央字段变化时给出差异，由商家重新校验确认。已覆盖值保持原值。平台配置及版本独立，平台价始终不会写回中央；更新中央菜单不触发发布。

### 发布与核验

| 实体及用途 | 专属字段 | 关联及约束 |
|---|---|---|
| PublishBatch · 确认批次 | `config_id:uuid`；`menu_revision_id:uuid`；`config_revision_no:int`；`confirmed_by:uuid`；`confirmed_at:timestamp`；`idempotency_key:text`；`snapshot_hash:text`；`status:queued/running/succeeded/partial/failed/pending_verification=queued` | 同门店配置与同中央菜单修订；配置内键唯一。同键同快照返回原批次，异内容冲突；状态按单品汇总 |
| PublishItem · 发布商品及确认快照 | `batch_id:uuid`；`platform_product_id:uuid`；`operation:create/update/off_sale`；`external_product_id:text?` 平台不透明文本 ID；`snapshot:json`；`status:queued/executing/succeeded/failed/pending_verification=queued` | 批次内商品唯一；更新及下架要求已有外部 ID，创建须无已核验映射且无未决创建。快照含 SKU、实际价格和校验版本 |
| PublishAttempt · 单品执行/查询 | `item_id:uuid`；`ordinal:int`；`kind:submit/verify`；`request_key:text`；`lease_until:timestamp?`；`status:running/finished/timed_out=running` | item FK；项内序号唯一；提交键稳定绑定此次确认的操作身份，查询另记；可恢复地领取提交 |
| PublishResult · 平台结果证据 | `attempt_id:uuid`；`outcome:succeeded/rejected/unknown/not_found` 已证实成功、拒绝、未知、按官方能力确认未创建；`external_product_id:text?`；`platform_request_id:text?`；`error_code:text?`；`detail:text?` 脱敏说明 | 尝试内至多一条最终证据。创建成功须外部 ID 和平台返回或查询证据。保存查询结果但不把未核验超时标为失败或成功 |

平台 ID 在物理层与 API 均为 text，不承担中央 FK。列表查询回传中央 ID 与平台 ID 两种标识。提交时校验授权、价格、规则和配置版本；确认后事务创建批次和项。单商品执行串行化，超时或崩溃进入待核验，先查平台，已创建则补记映射；可靠确认未创建且官方能力允许时才重试。拒绝类失败修复后需按新配置重新校验和确认，使用新快照发起关联批次或单项；已成功商品不会重发。

## 三项正式规则的状态约束

1. 无价菜品可进入中央菜单，状态为 draft 或 incomplete；ReferencePrice 明确区分 missing、pending、confirmed，原始价格文本和图片通过识别来源保留。补价由菜品详情确认，缺必填价禁止发布。
2. 归档只改变 Product 状态。仍在销售时显示继续售卖提示；保留配置、SKU、外部 ID 与历史。下架属于另行确认的美团操作；无接口能力时显示不支持。删除与归档不同，平台已关联商品禁止硬删。
3. 多候选全部留存。候选不会自动变成正式 SKU 或参考价。只有商家逐个确认名称、单位和价格后，事务创建正式 SKU 及对应参考价；无法确定时保留待确认与原始证据。

## ER 概览

```mermaid
erDiagram
  MERCHANT ||--o{ STORE : owns
  STORE ||--o{ MASTER_MENU : owns
  MASTER_MENU ||--o{ MENU_REVISION : versions
  MASTER_MENU ||--o{ MENU_CATEGORY : groups
  MASTER_MENU ||--o{ PRODUCT : owns
  PRODUCT ||--o{ PRODUCT_SKU : contains
  PRODUCT ||--o{ REFERENCE_PRICE : prices
  PRODUCT ||--o{ SALE_RULE : applies
  PRODUCT ||--o{ OPTION_GROUP : offers
  OPTION_GROUP ||--o{ OPTION_ITEM : contains
  PRODUCT ||--o| COMBO : defines
  COMBO ||--o{ COMBO_ITEM : contains
  RECOGNITION_TASK ||--o{ RECOGNITION_PAGE : processes
  SOURCE_ASSET ||--o{ RECOGNITION_PAGE : sources
  RECOGNITION_PAGE ||--o{ RECOGNITION_REGION : locates
  RECOGNITION_REGION ||--o{ RECOGNITION_PRICE_CANDIDATE : supports
  PRODUCT ||--o{ CORRECTION_RECORD : tracks
  PLATFORM_CONNECTION ||--o{ PLATFORM_STORE_BINDING : authorizes
  PLATFORM_STORE_BINDING ||--o{ PLATFORM_MENU_CONFIG : scopes
  PLATFORM_MENU_CONFIG ||--o{ PLATFORM_CATEGORY_MAPPING : maps
  PLATFORM_MENU_CONFIG ||--o{ PLATFORM_PRODUCT_CONFIG : configures
  PRODUCT ||--o{ PLATFORM_PRODUCT_CONFIG : projects
  PLATFORM_PRODUCT_CONFIG ||--o{ PLATFORM_SKU_CONFIG : configures
  PLATFORM_MENU_CONFIG ||--o{ PUBLISH_BATCH : publishes
  PUBLISH_BATCH ||--o{ PUBLISH_ITEM : contains
  PUBLISH_ITEM ||--o{ PUBLISH_ATTEMPT : attempts
  PUBLISH_ATTEMPT ||--o| PUBLISH_RESULT : records
```

## API 使用原则

创建与修改验证租户归属和关联，更新提交期望版本。响应返回业务状态及字段错误；客户端保留空值和未知状态并展示可修复动作。发布预览与确认使用同一版本和快照摘要。公开 API DTO 排除凭证引用和私有对象键。

- 标准菜品详情聚合 `product`、`skus[]`、`reference_prices[]`、`sale_rules[]`、`combo` 和 `option_groups[]`。识别候选及修订以独立集合读取，列表可分页。金额为 JSON 整数或 null，精确数量以十进制字符串传输。
- 对多实体写入使用事务。SKU 确认提交规格名、单位、最终金额、所用候选 ID 或人工输入来源，同时写入价格和审计。保存无价草稿允许无候选，但不得构造数值 0 作为缺省读数。
- 菜单修订快照保存当时的中央菜品和关联规则字段，而非只依赖可变引用。发布项快照保存确认时解析后的平台商品与 SKU 字段、分类、图片引用、销售状态和双方版本。需要修复时保留原尝试与结果，以新的确认快照衔接。
- 批次有未决项时显示待核验并附成功／失败／待核验计数；全部为终态后，成功与失败并存才汇总为部分成功。

[十个 JSON 场景](menu-schema-v1.0-examples.json) · [FR 与页面映射](../engineering/03-requirement-traceability.md)
