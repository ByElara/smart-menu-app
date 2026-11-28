# Menu Schema V1.0 增补记录

## 2026-11-28 菜单图片导入

[V6 迁移](../../backend/src/main/resources/db/migration/V6__image_import_sessions.sql) 增加 `ImportSession` 和 `ImportPage`，保持 [Menu Schema V1.0](menu-schema-v1.0.md) 现有实体与历史迁移。

| 新增实体 | 必要字段与约束 |
|---|---|
| ImportSession | 服务端主键、Merchant、Store、创建者、创建及更新时间、版本、客户端稳定会话 UUID、可空取消时间。同商家、同店的客户端会话 UUID 唯一 |
| ImportPage | 会话、客户端稳定图片 UUID、页序、相机或相册、MIME、字节数、宽高、EXIF 方向、SHA-256、添加时间、可空 SourceAsset。会话内 UUID、哈希和页序各自唯一，复合外键约束店和商家 |

Android 在发送前持久化采集、草稿、文件引用和上传队列。服务端接收有序清单后锁定内容并按页上传。原图落盘并核验后才建立 `SourceAsset(kind=original)`，原有 `transform` JSON 中记录 `exif_orientation`。取消保留服务端已上传资产，活跃接口停止向已取消任务提供原图。

后续识别模块可从已上传导入会话按页序读取 `SourceAsset` 引用，再创建 `RecognitionTask` 与对应 `RecognitionPage.original_asset_id`。本轮上传阶段独立运作，没有创建 RecognitionTask、识别结果、Product 或 SKU。
