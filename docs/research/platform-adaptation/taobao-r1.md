# 淘宝闪购商家端｜R1 基础静态分析

Manifest、应用标签“淘宝闪购商家版”及 `me.ele.napos` 包名共同确认本样本的产品身份和历史命名。版本和校验见[总索引](README.md)。

| 编号 | 状态与静态证据 | 范围与限制 |
|---|---|---|
| TB-PKG | 已确认 9 个 DEX、104 个 arm64 SO。可见 `assets/GoodsAnalysisView.weex.js`、`assets/NeedleWebViewJavascriptBridge.js` 和 `assets/nps-goods-worker.workerp`。 | 原生 DEX 和 WebView/Weex 资产共存。外层目录未发现 Flutter AOT 标志。 |
| TB-PHOTO | 已确认 `me.ele.napos.restaurant.photo.PhotoCreateActivity` 和 `PhotoCreatePresenter`。后者的 `onCreateFood(String, Uri, String)` 在本地实现分支把 URI 转为 File 并交给 `uploadImage`。该入口含热修复分支。 | 餐饮命名空间下已确认照片素材上传及 `Photo` 对象创建。正式商品保存、整张菜单识别、相册选择和线上开通状态待确认。 |
| TB-FOOD | 已确认 `me.ele.napos.api.FoodApi` 包含 `batchUpdateFood`（`BatchFood`）、`batchUpdateFoodsCategory`（ID 列表和数值参数）、`getFoodsByCategoryId`（返回 `Food` 列表）、`getCategoryModelList`、`createCategoryForSecondary`。 | 确认客户端类型与方法入口。收藏分类或多分类关系、适用门店、批量重分类具体行为仍待追踪。 |
| TB-IMG | 已确认 `FoodApi.uploadGoodPhoto` 返回 `UploadHashResult`，并有 `checkItemPhotoQuality`、`searchFoodPhoto`、`getItemsByPhoto` 方法签名。 | 图片资源关联、选择来源、主附图及数量限制停留在入口。 |
| TB-PRICE | 已确认 `verifySkuPriceModifyLimit` 接收 `FoodSpec` 列表，`setCategoryAndProperty` 接收 `ItemPropertyValueModel` 与 `ItemMaterial` 列表。 | SKU 价格校验、类目属性及原料类别的定位。加料、套餐和多规格实际约束待查。 |
| TB-FILE | 外层 ZIP 未发现 XLS、XLSX、CSV、TSV、ODS。 | 在本次 APK 静态扫描范围内未发现实际模板文件，平台是否通过服务器下发模板或电脑端后台提供导入能力，仍待验证。 |

“选择一个商品导入”、OSS 批量上传与外部文件导入的真实关系需结合调用者复核。见 [结构化证据](evidence-index.json)。

## 补充调用与商品对象

- TB-PHOTO 的 Java 方法体显示 `uploadImage` 将文件转 Base64，空值时结束。默认成功回调从 `UploadHashResult` 取图片 URL 传给 `createPhoto`。随后组装 `PhotoCreation(imageUrl, type, description)`，通过 `ShopApi.photoCreatePhoto` 取得 `Photo` 回调。已确认图片到照片对象的两个步骤。其后是否直接创建正式商品待查。
- TB-MODEL 确认 `me.ele.napos.model.food.Food` 提供 `name`、`description`、`categoryId`、`backCategoryId`、`price`（double）、`unit`、`specs`（FoodSpec 列表）、最小购买数量、`getImageUrl`、`getImageHash`、`getMinorImages`、`getSetMeal`、`getGarnishes` 等入口。金额单位、图片角色、组合与加料的真实保存语义仍待确认。
- TB-DEX 中 `PhotoCreateParam` 在 `classes8.dex` 命中，`batchUpdateFoodsCategory` 在 `classes7.dex` 命中。这是字节位置线索，精确定义和引用仍以 REA 结构为准。
