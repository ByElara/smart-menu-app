# 美团外卖商家版｜R1 基础静态分析

样本身份、版本、签名和环境见[总索引](README.md)。本包的 Manifest、应用标签及命名空间确认是美团外卖商家版。此前美团管家的整张菜单识别属于独立样本。

| 编号 | 状态与静态证据 | 范围与限制 |
|---|---|---|
| MT-PKG | 已确认。15 个 DEX、74 个 arm64 SO。存在 `lib/arm64-v8a/libapp.so`、`libflutter.so`、React Native 库及 KNB WebView 脚本。 | 可确认原生、多种跨端组件共存。未将所有路径归给同一业务架构。 |
| MT-UI | 已确认打包了 71 项 `assets/flutter_assets/images/goods_manage/` 资源，包括 `icon_camera.webp`。内嵌包索引列出 `mtf__waimai_e_flutter_goods__goods_home__7.20.2.zip`，内有 `metadata.json` 与 `dsl.bin`。 | Flutter/DSL 商品首页入口。相机图标本身不足以定性单件、整张菜单或拍照上传。在线下发及商家可见性待查。 |
| MT-PHOTO | 已确认 DEX 类 `com.sankuai.wme.wmproduct.exfood.picture.api.PictureRecognizeApi`；仅列出 `performSave(Map<String,String>)`，返回包装中的 `BoxFeeConfig`。 | 初步定位餐饮商品包内的拍照相关保存入口。返回包材配置不能证明识别的输入、结果或上传协议。 |
| MT-RETAIL | 已确认 `assets/ProductDynamicData.json` 的 `productStyle` 提供“有条码商品”“无条码商品”选项。 | 条码商品表单线索。实际使用该资源的页面与门店类型尚未确认。 |
| MT-FILE | 外层 ZIP 及指定 goods_home ZIP 未发现 XLS、XLSX、CSV、TSV、ODS。抽查 `default_group_save_food_template` 为打印指令，`default_retail_template` 为小票 XML。 | 在本次 APK 静态扫描范围内未发现实际模板文件，平台是否通过服务器下发模板或电脑端后台提供导入能力，仍待验证。 |

待复核推荐关联商品批量创建的选品来源、相册用途、图片校验和保存、分类、SKU、套餐、自选加料及其他业务校验。见 [R2 清单](r2-followups.md) 与 [证据索引](evidence-index.json)。

## DEX 入口与文件类型线索

- MT-SCAN 确认 `classes5.dex` 含 `ScanMenuActivity` 描述符。JADX 可见 `checkPicture`、`onActivityResult`、`uploadAndEncode`，以及 `mPicturePath`。另有 `PicturePreviewActivity` 和 `MenuSampleModel`。两段 Java 方法体确认 `onActivityResult` 的 URI 分支与另一图片结果分支均取得单张图的本地路径并调用 `uploadAndEncode`。默认实现成功时将返回的 data 和分类名称、ID 交给下一页面。由此确认有单张餐饮菜单图片分析入口。多页菜单支持、URI 具体来源及相册导入、相机启动器、返回数据结构、识别精度和批量保存结果仍待核查。
- MT-ADD、MT-IMG 分别定位 `exfood.fooditem.AddFoodItemApi`、`AddFoodItemView`，其中 `AddFoodItemApi` 声明 `addFoodItem`，另有 `exfood.request.ProductUpdateSpuPicsService` / `ProductUpdateSpuPicsResponse`。相关 DEX 字面量见结构化记录。
- MT-DEX 检出 `classes14.dex` 中的“推荐关联商品”，以及 `classes.dex`、`classes8.dex` 和 Flutter AOT 中的 `application/vnd.ms-excel`。命中尚未关联餐饮商品界面或处理器。MT-PHOTO 的 `performSave` 是抽象声明，无本地方法体。
