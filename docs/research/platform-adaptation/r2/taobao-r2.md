# 淘宝闪购商家版 R2

样本为 `me.ele.napos` 13.10.1。来源、完整哈希与 REA 原生 Evidence ID 见 [R2 证据索引](evidence-index-r2.json)。已用原始 DEX 类定义核对位置，照片 Activity 在 `classes8.dex`，照片与商品对象和 `FoodApi` 在 `classes7.dex`。

## 图片素材与商品保存

```mermaid
flowchart LR
    I["图片 URI"] --> U["上传图片文件"]
    U --> H["UploadHashResult 的图片 URL"]
    H --> P["创建 PhotoCreation 并接收 Photo"]
    P -. "关联入口待核查" .-> F["Food 商品保存与回读"]
```

R2-TB-001（A）复核了 R1 保存的图片链方法体。默认分支把图片 URI 转为文件，编码后交给上传处理，成功回调取得图片 URL，再组装 `PhotoCreation`。照片创建调用使用 `RestaurantRepo.getId()` 返回的餐厅标识，回调类型为 `Photo`，同时发布 `CreatePhotoEvent`。证据覆盖到照片素材及回调，随后如何关联商品仍需直接调用证据。商品多图结构另见 `Food.minorImages`。

## 商品、规格和批量更新

R2-TB-002（B）确认 `Food` 具备 `id:long`、`restaurantId:String`、`categoryId:String`、`backCategoryId:String`、`name:String`、`description:String`、`unit:String`、`saleStatus:Food.SaleStatus`、`onShelf:boolean`、`minPurchaseQuantity:int`、`price/originalPrice/minimumPrice:double` 及 `stock:int`。多个类目字段需要分别核对语义，已有字段形态无法证明同时挂多个前台分类。独立菜单 ID、账户权限及货币刻度尚待确认。

R2-TB-002（B）还确认 `Food.specs:List<FoodSpec>`、`imageHash/imageUrl:String`、`minorImages:List<MinorImage>`、`extendPhoto:ExtendPhoto`、`setMeal:int`、`existCombo:boolean`、`garnishes:List<String>` 与 `properties:List<FoodProperty>`。这是单一图片字段与附图列表、规格集合及套餐和配菜信息同时存在的证据。附图上限、排序保留、加料分组和选择价格规则待追踪。

R2-TB-003（B）确认 `BatchFood` 有 `itemIds:List<String>`、`specifications:List<FoodSpec>`、`properties:List<FoodPropertyBatch>`、`unit:String`、`description:String`、`minPurchaseQuantity:int` 和 `setMeal:int`。 `FoodApi` 暴露 `batchUpdateFood`、`batchUpdateFoodsCategory`、`getFoodsByCategoryId` 和 `createFoodList`。方法的客户端参数和接口存在可核对，批量异常语义、商品与规格 ID 的返回、正式保存后的列表更新需补调用证据。

## 照片素材、附图与规格字段

R2-TB-004（B）从 `classes7.dex` 的字段声明确认 `Photo` 包含 `photoId:int`，以及字符串 `description`、`imageUrl`、`remark`、`status`、`type`。客户端另声明审核相关状态常量。请求形态 `PhotoCreation` 只有三个字符串字段 `description`、`imageUrl`、`type`。当前证据未显示商品 ID 进入该素材创建请求，也未建立 `photoId` 与 `Food` 的连接。

R2-TB-005（B）确认 `FoodSpec` 的 `id/pid/name/barCode:String`、`price/originalPrice/packageFee:double`、`stock/maxStock:int`、`specAttribute:SpecAttributeBean`、`packageType:PackageType` 与 `packageGroupList`。价格、库存和套餐组合相关数据进入规格对象。商品的 `unit`、`minPurchaseQuantity` 在已定位的商品和批量更新层可见，规格独立的销售单位和起售数量待验证。R2-TB-006（B）确认 `SFoodCategoryWithChild` 用 `id/parentId/name:String`、`leaf:boolean` 和 `children:List<SFoodCategoryWithChild>` 表达层级。父子层级与同一商品是否能保留多个分类是两个问题。

## 菜单照片候选提交

R2-TB-007（A）在 `classes7.dex` 确认 `ShopEditFoodFromPhotoPresenter` 有两条提交路径：

- `saveFoodUpload` 在 DEX 代码项 `0x3a22d8` 组装 `CreateFoodListRequest`，设置 `defaultGroupId:long`、`defaultPackageFee:double`、`itemList` 和辅助上下文字段，在代码单元 `+0x0094` 调用 `FoodApi.createFoodList`。同一 DEX 中 `NaposFoodImpl.createFoodList` 的默认分支把该请求交给 `GoodsModule.createFoodList`。
- `saveFoodUploadV2` 在 DEX 代码项 `0x3a2418` 组装 `CreateFoodListV2ByMenuPhotoRequest`，写入 `shopId:String`、`defaultPackageFee:double`、`resourceId:String`、`groupList`，在代码单元 `+0x00dc` 调用 `PhotoV2Api.createFoodListV2ByMenuPhoto`。 `classes8.dex` 的 `PhotoV2ApiImpl` 将请求交给对应模块。这里确认的是菜单照片候选的商品提交入口，照片素材链得到的 `Photo` 是否进入这两条路径仍待确认。一次请求所含页数、服务端逐项结果及最终商品和 SKU ID 回读均需要进一步证据。

```mermaid
flowchart LR
    C["菜单照片商品候选"] --> E["ShopEditFoodFromPhotoPresenter"]
    E --> V1["CreateFoodListRequest"]
    E --> V2["CreateFoodListV2ByMenuPhotoRequest"]
    V1 --> G["GoodsModule 创建调用"]
    V2 --> M["PhotoV2Module 创建调用"]
    G -. "回读待核查" .-> R["商品与 SKU 结果"]
    M -. "回读待核查" .-> R
```

## 提交结果与已定位的断点

- R2-TB-008（A）确认两条调用的页面发起点为 `ShopEditFoodFromPhotoActivity.confirmAndSaveOperate`（`classes7.dex`，代码项 `0x3a1284`）。在 V1 结果回调 `$4.onSuccess(CreateFoodListResponse)`，客户端读取 `failItems` 与 `failMsg`。V1 响应模型另声明 `successCount:int`，该字段声明为 R2-TB-008（B）。V2 结果回调 `$3.onSuccess(CreateFoodListV2ByMenuPhotoRes)` 读取 `failList`。已定位失败清单处理，商品和规格 ID 返回、保存后自动回读及服务端事务语义仍待验证。
- R2-TB-009（A）确认 `PhotoCreateActivity$3.onCreatePhotoResult(Photo)` 的默认成功分支关闭照片录入页（`classes8.dex`，代码项 `0x2a8aa0`）。照片对象回调仍缺直达 `ShopEditFoodFromPhotoActivity` 或 `FoodApi.createFoodList` 的调用证据。本轮核对到的菜单图片提交路径使用商品候选列表，V2 路径另带 `resourceId`。
- R2-TB-010（A）从两个直接 DEX 引用确认 `FoodAttributePresenter.batchUpdateFood` 与 `FoodSpecificationPresenter.batchUpdateFood` 均转到 `FoodApi.batchUpdateFood`。另在 `NaposFoodImpl.batchUpdateFoodsCategory` 核对到对 `GoodsModule` 的调用，包含数值范围参数、商品 ID 列表和目标分类参数形态。当前不能证明分类追加、多个分类并存或重分类后自动列表刷新。
