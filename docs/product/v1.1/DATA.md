# 数据字典与 Schema 差异

依据 [Menu Schema V1.0](../../data/menu-schema-v1.0.md)、[迁移 SQL](../../../backend/src/main/resources/db/migration/)和 [中央菜单源码](../../../backend/src/main/kotlin/com/menuapp/backend/menu/)。当前 Flyway 到 V12，以下方案未执行迁移。

| 领域 | 现状及差异 | V1.1 规则与迁移验收 |
|---|---|---|
| Merchant / Store / MasterMenu / MenuCategory | V2 已提供租户与菜单作用域 | 沿用。跨门店和菜单的分类、SKU、导出上下文均拒绝串联。 |
| Product / ProductCategory（C01） | V2 有 product.category_id。V12 新增 product_category_link，视图 product_category_membership 合并历史单分类及新关系，列表读取该视图。 | 优先复用关系表和去重读取。迁移或收敛时覆盖历史单分类、两来源重复和无分类。分类删除只解除引用且无菜品删除。 |
| ProductSKU / ReferencePrice（C02） | V2 有 product_sku，没有唯一默认 SKU 约束。reference_price.sku_id 可空。仓库固定、计量商品存在商品级已确认价。 | 每品至少 1 SKU 且恰好 1 默认。需设计事务内默认归属约束；现价、已确认来源、原计价单位及计量规则保持。只有语义清晰时回填默认 SKU 与价格。多 SKU 无可确认默认值、重复或缺值需清单及人工修复方案。 |
| SaleRule / Combo / ComboItem / OptionGroup / OptionItem（C02/C05/E06） | V2 规则及 V8 关系；精确结构以迁移和接口为准。既有套餐可依据生命周期和 SKU 可用性计算。 | 保留商品/SKU 引用、替换、约束、加价、称重单位和原价。生命周期语义变化前回归套餐可用性、校对入库和中央列表。 |
| Product 完整性与生命周期（C03/C05） | 已有价格等问题和 product.state。Android/后端存在历史 active 使用。 | 完整性可定位 reason code、字段与关联，生命周期兼容待设计。缺金额为 NULL，允许草稿。禁止加中央商品启停布尔字段。 |
| ProductImage / SourceAsset（C04/E07） | V3 保存识别原图来源。独立商品图片集合为新增设计。 | 建议记录 image_id、product_id、asset_ref、position、角色。最多一张封面，首图默认。换封面和排序需事务一致，跨商品引用校验。旧识别图和占位图不迁作商品图片。 |
| RecognitionTask / Page / Region / CorrectionRecord | V3/V5/V7–V10 保存识别、价格候选、校对等 | 继承原图区块、OCR 文本、价格候选与修订关联，导出不携带这些私密来源。 |
| PlatformConnection / PlatformCategoryMapping / PlatformProductConfig / PlatformSKUConfig | V4 预留真实配置、库存及发布归档 | 沿用真实美团配置。价格、类别、销售状态与本轮导出隔离。 |
| ExportContext（E01–E08） | 新逻辑模型，持久化未定 | 字段建议包含平台、菜单/版本引用、按 ID 去重的选择、价格调整记录与计算值、临时目标类目、校验原因、生成状态。调整统一整数分，百分比算法待定。 |
| ExportPackageKey（E01/E07/E08） | 新包内契约，持久化未定 | 商品键在七表和图片索引保持一致，SKU/组合/选项使用与父实体关联的稳定键。图片键到 ZIP 相对路径唯一，避免同名碰撞和越界解包路径。 |

## 工作表主键和关联建议

| 工作表 | 建议字段及关系 |
|---|---|
| 商品信息 | 商品键、名称、描述、模式、正常/待处理标识 |
| SKU规格 | 商品键、SKU 键、名称、默认标志、单位、中央参考价、本次价格 |
| 套餐组成 | 套餐商品键、组成键、子商品键、子 SKU 键、数量、替换约束 |
| 口味与加料 | 商品/SKU 键、组键、项键、名称、必选和数量上下限、加价 |
| 商品分类 | 商品键、中央分类键/名称、临时目标分类、来源/状态 |
| 图片索引 | 商品键、图片键、封面/附图、顺序、ZIP 相对路径 |
| 待处理清单 | 商品键、原因码、定位字段或关系、修复说明 |

依赖项未勾选时须保留可解析的引用信息，是否增加依赖参考行见开放问题。金额以整数分存储和运算，表格人读展示单位与机器字段口径待定。未确认的价不得以 0 替换。最终模板需另有数据合同及合成测试样例。
