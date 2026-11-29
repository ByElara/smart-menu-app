# 真实菜单测试集标注规范 v0.1

本轮覆盖 12 张候选图的选区预标注。文件为 `draft` / `unverified`，用于人工复核。完整图页转录、身份与授权核验、第二人复核均需另行记录，达到这些条件后才可定为人工标准答案。[草稿与模板](gold-standard-v0.1/README.md) · [授权登记](dataset-permission-ledger.csv)

## A. 图片和版本

| 字段 | 约定 |
|---|---|
| `image.image_id`、`image.sha256` | 清点 CSV 中的图片 ID 和原件 SHA-256。先匹配两个值，再在本地按标注坐标找到原件 |
| `image.sample_group_id` | `SG-nn` 暂按编号样本目录分组，尚未证实为物理门店或菜单来源 |
| `image.content_group_id`、`image.related_image_ids`、`image.split` | 记录已知同板异拍或折页重叠等关联。划分评测集合前保持 `split=null`。同原件、近重复、重叠和疑似同源图分在同一组 |
| `image.source_type`、`image.quality_flags` | 可见来源类型 `camera_style`、`flat_menu`、`phone_screenshot` 或 `unknown`。质量标记沿用清点清单 |
| `image.width_px`、`image.height_px`、`image.coordinate_space` | 存储像素尺寸和 `original_pixel_top_left`。候选原件的 EXIF 方向均为 1 |
| `image.permission_status`、`image.cloud_ocr_allowed` | 来源、权利和审批见授权表。当前分别为 `pending`、`false` |
| `format_version`、`annotation_status`、`verification_status`、`scope` | 格式为 `0.1`。本轮均为 `draft`、`unverified`、`partial` |

## B. 文字区域

每个 `regions` 项包含 `region_id`、`raw_text`、`region_type`、`polygon`、`reading_order`、`legibility`、`field_status` 和 `confidence`。

- `raw_text` 按可辨认字面记录，保留斜线、数字、小数点和明确的币种或单位。局部可辨可只记录确定的片段，完全无法确认用 `null`。`legibility` 取 `legible`、`partial` 或 `unreadable`。待核字段的 `field_status` 为 `needs_review`，其余仍是 `draft`。`confidence=null`。
- `region_type` 采用 `name/price/unit/spec/note/other`。当前分类标题和菜号用 `other`，通过关联区分。店名、账号、联系方式、标识码及无关画面省略转录。
- 坐标原点为原图左上角，x 向右、y 向下。四点框按左上、右上、右下、左下排列，以整数像素标出边界，满足 `0 ≤ x ≤ width_px`、`0 ≤ y ≤ height_px`。这批是人工选取的近似框。需要更紧边界时可复核原件并修订。
- `reading_order` 为本次选区内的稳定行序，从 1 开始。优先沿菜单栏或图卡阅读，同行先菜名再价格，规格折行随其图卡登记。在全页标注完成前，选区之外属于未标注范围。

## C. 菜品、规格与价格

| 对象 | 字段与写法 |
|---|---|
| `dishes` | `dish_id`、`name`、`category_name`、`name_region_id`、`category_region_id`、`pricing_method`、`price_missing`、`is_free`、`has_multiple_prices`、`field_status`。菜名可去字间排版空隙，区域保留所见原文。分类行未标注或归属不清时用 `null` |
| `specs` | `spec_id`、`name`、`role`（`variant` 或 `option`）、`spec_region_id`、`price_id`、`extra_minor`、`field_status`。规格可和价格共用一个原文区域。无依据时附加价为 `null` |
| `prices` | `price_id`、`price_region_id`、`raw_text`、`displayed_number`、`amount_minor`、`currency`、`sales_unit`、`billing_unit`、`pricing_method`、`pricing_quantity`、`pricing_quantity_unit`、`price_status`、`is_free`、`field_status` |

1. `pricing_method` 对齐 `fixed/variant/measured/combo/options`，无法判断时填 `unknown`。可见的展示数字在 `displayed_number` 保留十进制文本。金额与 `元` 均可读时按 CNY 转成整数分。裸数字或币种被裁切用 `currency=null` 和 `amount_minor=null`，原样保留可见数字。
2. `price_status` 当前使用 `shown`、`missing`、`currency_unknown`、`unreadable` 和 `unknown`。明确没有金额才将 `price_missing` 填 `true`，例如菜名旁仅印 `元`。被反光遮住、未标到或无法判断时用 `null` 和待复核状态。`is_free` 在明确免费时才可填 `true`。整数 `0` 只用于原文明确零价或免费且币种与对应关系均核实的情形。
3. `billing_unit` 保留计价单位或档位的原文，例如 `半斤`、`大锅`、`5串`。`sales_unit` 为可辨识的基础单位，`pricing_quantity` 用十进制字符串记录报价所对应的量，`pricing_quantity_unit` 放基础单位。`10元/半斤` 的候选是 1000 分、0.5 斤、`measured`，原报价独立保留。`/份`、`/锅`、`/人` 或 `半只` 按各自证据处理。线上份价另行确认。
4. 同菜各价格均保留。明确第二档存在时 `has_multiple_prices=true`，即使一个或多个价格待复核。存在多价格线索与成功验证可用价格是两个不同状态。

## D. 证据和关系

所有 ID 均在单张图内有效。跨图引用时使用 `image_id` 和图内 ID。

| 关系 | 引用与状态 |
|---|---|
| `dish_prices` | `dish_id → price_id`，再沿双方区域 ID 回到原图。金额可见而菜名或配对不清时，关联标为 `needs_review` |
| `dish_specs` | `dish_id → spec_id`。规格通过 `spec_region_id` 或其 `price_id` 找到原文 |
| `combo_components` | 预留 `combo_dish_id → component_dish_id`、可选 `component_spec_id`、`quantity`、`source_region_ids` 与 `field_status`。套餐总价仍走 `dish_prices`。只有可辨认组成时登记 |
| `base_add_ons` | 预留 `base_dish_id → add_on_spec_id`、可选 `extra_price_id`、`source_region_ids` 与 `field_status`。原文没说明加价时保留未知 |
| `shared_price_options` | `dish_id`、`price_id`、`spec_ids`、`field_status`。同一价格可关联多个口味选项，附加价独立等待明确证据 |
| `name_aliases` | `dish_id → name_region_id`，另记 `language`。中英文双行指向同一菜品及其价格 |

本轮 `combo_components` 和 `base_add_ons` 均为空。现有图片缺少确认了组成与总价的套餐，亦缺少确认了加料与加价的样本。空数组只表示当前选区缺少足够证据。

## 与现有模型的对应

- 图片尺寸和哈希对应 `SourceAsset`。文字区域映射到 `RecognitionRegion` 的 `raw_text`、`polygon`、`reading_order` 和 `region_type`。转换到当前 Provider 时用 `x / width_px` 和 `y / height_px` 得到 `[0,1]` 区间的原图归一化坐标。[Menu Schema V1.0](../data/menu-schema-v1.0.md) · [OcrProvider](../../backend/src/main/kotlin/com/menuapp/backend/recognition/OcrProvider.kt) · [坐标校验](../../backend/src/main/kotlin/com/menuapp/backend/recognition/RecognitionWorker.kt)
- 可映射的价格对应 `RecognitionPriceCandidate` 的原文、价区 ID、菜名区 ID、`amount_minor`、`currency`、`billing_unit`。草稿允许币种、文字或关系留空。应用要求的非空字段待人工复核后才可映射，正式 `ProductSKU`、`ReferencePrice` 和 `SaleRule` 要求商家确认。文件的草稿标志仅表达数据集状态，和 `RecognitionTask` 的任务执行状态独立。[识别配对模型](../../backend/src/main/kotlin/com/menuapp/backend/recognition/MenuPairing.kt)
- 将来确认的套餐和附加选项可对应 `Combo`、`ComboItem`、`OptionGroup` 和 `OptionItem`。未知金额保持空值，数据集字段不改动业务 Schema。

## 复核与授权门槛

人工按哈希打开原件，核对框、读取顺序、字面与规范菜名、分类、金额、币种、单位、数量档和关联关系。所需范围完整后，由第二人复核并记录复核结论。来源权利、内部使用及云服务发送许可分别登记。当前授权表中 `unknown` 表示未确认，`cloud_ocr_allowed=false` 表示当前禁止发送。真实 OCR 对比只纳入授权明确、人工已复核的样本。
