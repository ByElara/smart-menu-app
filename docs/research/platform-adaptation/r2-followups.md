# 三平台商品上传与格式适配｜R2 待追踪清单

按证据可获得性及对 V1.1 字段和导出判断的影响排序。当前阶段登记研究问题。

| 优先级 | 平台 | 追踪位置与已有证据 | 预期证据及产品价值 |
|---|---|---|---|
| P0 | 美团 | JADX 从 `exfood.picture.ScanMenuActivity`、`PicturePreviewActivity`、`PictureRecognizeApi.performSave` 查引用。MT-SCAN、MT-PHOTO | 核对相机或相册启动器、返回对象及保存路由，区分整张菜单识别与单品拍照。 |
| P0 | 美团 | `exfood.fooditem.AddFoodItemApi`、`ProductUpdateSpuPicsService`、`SaveCategoryRequestBuilder`。MT-ADD、MT-IMG | 核对保存模型、图片主附关系、价格单位、规格和分类边界。 |
| P1 | 美团 | `goods_home` ZIP 的 `metadata.json` 和 `dsl.bin`。MT-UI、MT-FILE、MT-RETAIL | 定向追踪商品首页到推荐关联建品与导入入口。DSL 解析范围需匹配版本。 |
| P0 | 淘宝 | `PhotoCreateActivity`、`PhotoCreatePresenter`、`PhotoCreation`、`ShopApi.photoCreatePhoto`。TB-PHOTO | 确认选图、上传结果及回填页面，区分图片素材创建与商品正式保存。 |
| P0 | 淘宝 | `FoodApi`、`Food`、`FoodSpec`、`BatchFood`、`SFoodCategoryWithChild`。TB-FOOD、TB-PRICE | 追踪字段、分类层级、规格价格及批量更新的输入。确定哪些字段可能映射到中央菜单。 |
| P1 | 淘宝 | `FoodApi.uploadGoodPhoto`、`checkItemPhotoQuality`、`getItemsByPhoto` 与“选择一个商品导入”。TB-IMG、TB-FILE | 追踪图片哈希或 URL 关联和实际导入对象。确认 OSS 批处理是否只处理素材。 |
| P0 | 京东 | `MethodChannelBatchCreateGoodsList.onMethodCall`、`JMRouter.toGoodCreateBySelf`、价格库存页、结果页。JD-BATCH、JD-ROUTE | 找到查询或手工录入入口、UPC 来源、价格库存和失败结果结构。 |
| P1 | 京东 | `lib/armeabi-v7a/libapp.so`、批量建品页资产、DEX 路由。JD-PKG、JD-UI | 追踪 `batchCreateSearchGoods`、`toPhotoCreatePage`；仅在确有证据时定向核对 Flutter AOT，查明零售与餐饮覆盖。 |

三个平台均需保留一个 R3 验证点，核对获准访问的官方导入模板及商家后台。文件扩展名扫描结果无法回答服务器下发、账号权限或电脑端入口。
