# 三平台商品上传与格式适配｜R1 能力对照表

“证”表示确认样本中的静态代码结构、入口或逻辑，实际开通情况均待验证。“线”表示仅有初步线索。“未”表示尚未确认。“未发现”限制在报告的扫描范围。证据编号见[结构化索引](evidence-index.json)。

| 研究项目 | 美团外卖商家版 | 淘宝闪购商家端 | 京东京明管家 |
|---|---|---|---|
| 餐饮商品手动录入 | 证 MT-ADD，新增 API 与表单类，交互待查 | 未 | 未，JD-ROUTE 为零售式自建商品 |
| 单商品拍照建品 | 线 MT-PHOTO | 证 TB-PHOTO，餐饮单图片入口 | 线 JD-UI / JD-DEX，业务与输入待查 |
| 整张菜单拍照识别 | 证 MT-SCAN，菜单图识别入口 | 未 | 未 |
| 相册导入 | 证 MT-SCAN，选图 URI 分支 | 未，TB-PHOTO 仅确认 URI | 未 |
| 批量创建商品 | 线 MT-PHOTO，MT-DEX 命中推荐关联商品，批创调用链待查 | 未 | 证 JD-BATCH / JD-ROUTE，零售式入口 |
| 批量修改商品 | 未 | 证 TB-FOOD，批改和分类方法 | 线 JD-BATCH，价格库存页 |
| Excel 文件导入 | 未 MT-FILE | 未 TB-FILE | 未 JD-FILE |
| CSV 文件导入 | 未 MT-FILE | 未 TB-FILE | 未 JD-FILE |
| 其他文件导入 | 未 MT-FILE | 未 TB-FILE | 未 JD-FILE |
| 商品导入模板 | 未发现 MT-FILE | 未发现 TB-FILE | 未发现 JD-FILE |
| 商品库导入 | 未 | 未 | 未 JD-ROUTE，商品源未知 |
| 门店商品复制 | 未 | 未 | 未 |
| 商品图片上传 | 证 MT-SCAN 菜单图片，商品图线 MT-IMG | 证 TB-PHOTO / TB-IMG，上传入口 | 未 |
| 多图片及主附图 | 线 MT-IMG | 证 TB-MODEL，主图相关字段及附图列表 | 未 |
| 商品分类 | 证 MT-ADD，新增 API 与表单类，交互待查，分类 Builder | 证 TB-FOOD，查询和二级分类入口 | 线 JD-UI，分类页图标 |
| 多分类关系 | 未 | 未，TB-FOOD 批量重分类签名无法判定 | 未 |
| 多规格及 SKU | 未 | 证 TB-PRICE，规格列表签名 | 未 |
| 称重销售 | 未 | 未 | 未 |
| 套餐 | 未 | 证 TB-MODEL，套餐对象入口 | 未 |
| 自选与加料 | 未 | 证 TB-MODEL 配菜入口，线 TB-PRICE 属性和原料，自选约束待核 | 未 |
| 商品资料校验 | 未 | 证 TB-IMG / TB-PRICE，图片质量及 SKU 价格校验入口 | 未 |
| 外部商品资料上传能力 | 未 MT-FILE | 未 TB-FILE，图片上传单独记录 | 未 JD-FILE |

平台能力仅对应[三个样本的具体版本](README.md)。跨平台迁移、复制其他门店、已有商品选取和商品库导入在 R1 均未形成可确认的输入链。
