# R2 三平台商品字段对照

类型采用 APK 客户端观察值。表中“模型”表示数据对象字段，“桥接”表示页面或路由参数，“方法”表示已见局部处理。“待确认”包括未定位的字段，以及现有证据无法证明的所属业务、空值、默认值和正式提交规则。跨平台字段名相似只提供映射入口。服务端必填及真实导入约束留到 R3 验证。证据编号及代码位置见[结构化索引](evidence-index-r2.json)。

| 层级 | 美团外卖商家版 | 淘宝闪购商家版 | 京东秒送商家 |
|---|---|---|---|
| 商家账号 | 权限及对象归属待确认 | 照片请求使用餐厅仓库标识，账号权限待确认（R2-TB-001） | `sno` 来自当前店铺，`tid` 进入原生路由。账号权限待确认（R2-JD-001） |
| 门店 | 菜单图片路径使用分类标识，门店归属待确认（R2-MT-001） | `Food.restaurantId:String`，模型单值（R2-TB-002） | `sno` 从当前门店上下文填入建品 Intent（R2-JD-001，R1 JD-ROUTE） |
| 独立菜单 | 菜单图片识别的输入为图片，独立菜单实体待确认 | 独立菜单 ID 待确认 | 批量建品中的独立菜单实体待确认 |
| 分类 | 识别使用 `tagId`，回执路由传分类名和 ID。独立新增路径写 `category_id:long=0`，归类保存待确认（R2-MT-001、R2-MT-003） | `Food.categoryId/backCategoryId:String` 各为单值。`SFoodCategoryWithChild` 含 `id`、`parentId`、`children`。重分类调用接收商品 ID 列表（R2-TB-002、R2-TB-006、R2-TB-010） | 结果页将 `skus` 转成长整型 ID 列表交给分类页，分类保存基数待确认（R2-JD-002） |
| 商品 | `WmProductSpuVo.name:String`、`price:double`，SKU 列表首项填充后整件序列化提交（R2-MT-003） | `Food.id:long`，`name/description/unit:String`，`onShelf:boolean`、`saleStatus` 枚举（R2-TB-002） | 批量桥接 `batchPName:String`、`batchUpc:String`、`actionType:String`（R1 JD-ROUTE） |
| 商品图片 | 识别只传单张本地文件。另有商品图更新按 `spuId` 关联 `pics` JSON 数组，所见分支只放入一个 URL（R2-MT-001、R2-MT-004） | 上传响应取 URL，上传后创建 `Photo`；商品模型 `imageHash/imageUrl:String`、`minorImages:List<MinorImage>`（R2-TB-001/002） | 自建模型有图片大小相关状态。图片 URL、上传及正式关联待确认（R2-JD-006） |
| 规格 | `WmProductSkuVo.spec:String` 在已追踪新增路径置空，独立规格组待确认（R2-MT-003） | `Food.specs:List<FoodSpec>`、`BatchFood.specifications:List<FoodSpec>`（R2-TB-002/003） | `GoodsSubmitModel.spuPrices:List<SpuPrices>`，字段映射待确认（R2-JD-004） |
| SKU | 新增路径填充 `WmProductSpuVo` 下首个 `WmProductSkuVo`；多 SKU 组合及 ID 返回待确认（R2-MT-003、R2-MT-005） | 商品内规格集合；商品 ID 与 SKU ID 的返回关系待确认（R2-TB-002） | 批量结果页分类分支处理 SKU ID 列表。独立详情可按 `sku` 查询，提交后是否使用该链待确认（R2-JD-002、R2-JD-005） |
| 套餐 | 待确认 | `Food.setMeal:int`、`existCombo:boolean`。`FoodSpec.packageType`、`packageGroupList` 位于规格层（R2-TB-002、R2-TB-005） | 组合与餐饮套餐关系待确认 |
| 配菜及加料 | 待确认 | `Food.garnishes:List<String>`、`properties:List<FoodProperty>`；数量、价格、组约束待确认（R2-TB-002） | 待确认 |
| 价格 | `WmProductSpuVo.price` 与首 SKU `price` 均为 double，使用同一表单值，负价中止该路径（R2-MT-003） | 商品 `price/originalPrice/minimumPrice:double`。规格有 `price/originalPrice/packageFee:double`，货币刻度待确认（R2-TB-002、R2-TB-005） | `GoodsSubmitModel.pri/spuSumPrice:String`，短字段语义及货币刻度待确认（R2-JD-004） |
| 库存及起售量 | 首个 SKU 有 `stock/maxStock/limitStock:int`，库存单位及起售量待确认（R2-MT-003） | `Food.stock/minPurchaseQuantity:int`、`FoodSpec.stock/maxStock:int`、`BatchFood.minPurchaseQuantity:int`，真实库存单位待确认（R2-TB-002、R2-TB-003、R2-TB-005） | 价格库存页存在，真实数量单位及结果回读待确认 |
| 批量操作 | 推荐关联链及正式批量创建待确认 | `BatchFood.itemIds:List<String>`，规格和属性编辑均进入批改接口。菜单照片建品有两条提交链及失败列表处理（R2-TB-003、R2-TB-007、R2-TB-008、R2-TB-010） | 原生查询候选使用服务端响应。Flutter 价格库存和结果页传递 Map，提交细节与逐项结果待确认（R2-JD-003、R2-JD-005、R2-JD-007） |

## 初步共性与不可直接统一的差异

商品名称、分类或店铺上下文、售价、库存及图片关联是后续跨平台映射的共同核查维度。美团的菜单图识别、淘宝的照片素材创建与京东按 UPC 进入商品创建分别有独立状态与数据流。字段对照应保留每个阶段得到的是原始附件、素材回执、商品候选还是待提交 SKU。仍缺保存或回读证据的字段不得作为已验证导出字段。
