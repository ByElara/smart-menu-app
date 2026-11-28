# Menu Schema V1.0 增补记录

## 2026-11-28 菜单图片导入

[V6 迁移](../../backend/src/main/resources/db/migration/V6__image_import_sessions.sql) 增加 `ImportSession` 和 `ImportPage`，保持 [Menu Schema V1.0](menu-schema-v1.0.md) 现有实体与历史迁移。

| 新增实体 | 必要字段与约束 |
|---|---|
| ImportSession | 服务端主键、Merchant、Store、创建者、创建及更新时间、版本、客户端稳定会话 UUID、可空取消时间。同商家、同店的客户端会话 UUID 唯一 |
| ImportPage | 会话、客户端稳定图片 UUID、页序、相机或相册、MIME、字节数、宽高、EXIF 方向、SHA-256、添加时间、可空 SourceAsset。会话内 UUID、哈希和页序各自唯一，复合外键约束店和商家 |

Android 在发送前持久化采集、草稿、文件引用和上传队列。服务端接收有序清单后锁定内容并按页上传。原图落盘并核验后才建立 `SourceAsset(kind=original)`，原有 `transform` JSON 中记录 `exif_orientation`。取消保留服务端已上传资产，活跃接口停止向已取消任务提供原图。

后续识别模块可从已上传导入会话按页序读取 `SourceAsset` 引用，再创建 `RecognitionTask` 与对应 `RecognitionPage.original_asset_id`。本轮上传阶段独立运作，没有创建 RecognitionTask、识别结果、Product 或 SKU。

## 2026-11-28 菜单识别与校对

[V7 迁移](../../backend/src/main/resources/db/migration/V7__menu_recognition_review.sql) 在既有 RecognitionTask / RecognitionPage 上增加会话关联、目标菜单、Provider 标识、时间、原图哈希及页租约。一个已上传 ImportSession 只对应一个 RecognitionTask，既有 V3 数据可继续读取。SourceAsset 保持原始图片契约。

- `recognition_ocr_attempt` 按页保留尝试、原始响应文本、Provider 和错误信息。OCR 文本和多边形保存在既有 `recognition_region`。
- `recognition_review_item` 保存候选菜名、来源坐标引用、分类和销售方式建议，以及独立的可版本化校对内容。价格候选新增所属校对条目、候选角色、规格提示与配对依据。校对修改前后值进入 `recognition_review_audit`。
- 正式数据走既有中央菜单服务，使用现有 Product 的识别来源 FK、现有 SKU 和价格模型。无价条目经确认可写为 `draft`，金额为空。称重参考价在来源候选保留，人工确认的线上每份价格和份量使用既有参考价及 `sale_rule` 字段。
