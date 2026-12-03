# 美团外卖商家版商品业务链路

样本 `com.sankuai.meituan.meituanwaimaibusiness` 7.45.0.1，SHA-256 `809c0c48c5ea78bb3b92e786c7f75936da2754d29e484071154ec3b04b503627`。证据来自 R1 已核验样本的 REA/JADX headless 0.7.1 及 Android Build Tools 35.0.0 dexdump。方法体结论针对 APK 附带的默认分支，未验证热修复替换及账号侧开通。

## 三条可复核路径

```mermaid
flowchart LR
    A["相册或相机回调"] --> B["ScanMenuActivity 检查并上传单图"]
    B --> C["识别返回数据与分类交给路由"]
    C -. "后续正式保存待查" .-> D["商品保存"]
    E["AddFoodItemView 表单"] --> F["Presenter 填充 SPU 与首个 SKU"]
    F --> G["AddFoodItemApi 提交 SPU"]
    G --> H["成功回调传出本地 SPU"]
    I["商品图返回 PicUrls"] --> J["按 spuId 构造图片更新参数"]
    J --> K["ProductUpdateSpuPicsService"]
```

**菜单图分析。** `ScanMenuActivity.onActivityResult` 将输入归一为单张本地文件路径，其中一支读取 Intent 的 URI。R2 从 `FoodUtil.uploadMenuPicturePopup` 定位到两条监听器。`FoodUtil$6.onClick` 调用相册启动器并传入请求码 10006，`FoodUtil$7.onClick` 调用相机启动器并传入 10007。两者对应 `ScanMenuActivity` 接收逻辑的相册 URI 和相机本地路径分支。运行时提供 URI 的具体内容提供方及面对商家的可见性仍待确认。`uploadAndEncode` 经 `checkPicture` 后把图文件和 `tagId` 交给上传器。返回 `code == 0` 时，将 `data`（以字符串读取）、分类名和 `tag_id` 继续传给混淆路由。请求中出现的 `imgSize` 值属于这个调用路径，尚未证实其校验语义。R2 核实 `PicturePreviewActivity.onCreate` 只读取 Intent 中默认值为 0 的整型资源 ID，存在有效资源时用 `ImageView.setImageResource`，否则退出。这一预览页不承接已观察的识别响应数据。识别结果如何转成编辑表单或提交模型、多页菜单支持均待核验。证据 R2-MT-001、R2-MT-002。

**新增保存。** `exfood.fooditem.b.h()` 读取表单名称和价格。在已观察分支中，名称为空或数值价格为负即中止。通过后写入 `WmProductSpuVo.name:String` 与 `price:double`，取 `wmProductSkuVos` 中第一个 `WmProductSkuVo` 调用填充方法。该方法使用同一价格设置 `WmProductSkuVo.price:double`，并设置 `spec:String` 为空串，以及 `boxNum`、`stock`、`limitStock`、`maxStock` 等整数字段。示例路径只有首个 SKU，不能外推全部商品 SKU 数量及组合规则。金额的业务单位、库存单位及起售数量未从该路径确定。证据 R2-MT-003。

`b.a()` 在准备提交时将该 SPU 的 `category_id:long` 设为 0，属性映射 `properties_values` 与自定义属性列表 `customPropertiesValues` 初始化为空，再以 Gson 序列化为 JSON 字符串，作为 `AddFoodItemApi.addFoodItem` 六个字符串参数中的第一个。该路径的初始化行为无法证明分类在平台中的可空性、全局默认值及分类数量。回调 `b$1.a(BaseResponse)` 在 DEX 代码项 `0x122328` 的 `+0x006d` 将本地 SPU 传给 `AddFoodItemView$a.b`，在已观察回调内未提取服务器新商品 ID。上游 UI 如何接收这次动作以及刷新列表仍待接通。上述方法行为为 R2-MT-003（A）。`classes5.dex` 中 `AddFoodItemApi.addFoodItem`（`method@0x15f4`）的接口泛型签名声明返回 `Observable<BaseResponse<BoxFeeConfig>>`，为 R2-MT-003（B）。

**商品图片。** Flutter 商品桥接的 `com.sankuai.wme.flutter.plugins.business.goods.b` 存有商品 ID，图像处理回调 `a(String, PicUrls)` 读取 `PicUrls.getPicLargeUrl():String` 和 `getPicType():int`。更新请求把该 URL 放入 `pics` JSON 数组并序列化成字符串，`picType` 与 `spuId` 也转换为字符串，再调用 `ProductUpdateSpuPicsService.updateSpuPics(Map)`。这段代码实证商品图引用与已有 SPU 关联，且被追踪分支只放入一条 URL。接口响应为 `ProductUpdateSpuPicsResponse`，观察到回调检查 `data:Object`。多图一起提交、主附图角色、顺序、数量上限、图片 ID 及上传重试契约仍待确认。菜单图分析的输入文件和这里的商品图 URL 位于不同代码路径。证据 R2-MT-004。

## 边界与待核验问题

| 主题 | 当前证据 | 待验证 |
|---|---|---|
| 账号、门店、菜单 | 识别调用读取 `UserParams`。独立表单入口中可见当前 `PoiInfo` 的读取。 | 具体归属字段、权限、菜单实体及其与门店的关联。 |
| 分类 | 识别入口从 Intent 读取分类 ID（`long`，缺省 0）和分类显示名，请求传 `tagId`，结果路由传 `tag_id`。新增路径另外设置 `category_id=0`（R2-MT-005，A）。`category_id` 的 `long` 类型及独立分类请求声明为 R2-MT-005（B）。 | 两个字段的业务相互关系、实际归类请求、分类层级排序和多分类。 |
| 商品、规格、价格与库存 | SPU 内含 SKU 列表。在这条新增路径中 SPU 与首 SKU 均写入同一表单价格。SKU 存在 `spec`、库存及限额字段。 | 售价计价单位、商品描述、销售单位、SKU ID 和多规格组合、起售数量、库存单位与更新语义。 |
| 套餐与加料 | 此新增路径的日志使用 `ComboSpu`，另有组合表单路由。 | 套餐子项、数量、价格与加料组合的提交结构。日志与路由只作为入口线索。 |
| 批量操作与目录回读 | R1 已保留推荐关联商品与 Flutter 商品首页线索。 | 批量建品、修改、复制及逐项结果，正式保存后新 ID 与列表刷新，线上模板和允许导入的商品类型。 |

R3 可在另行取得授权后核验官方导入模板、平台接收渠道和商家类型。客户端价格与图片字段只能作为对照依据，无法确认正式导入约束。证据编号、REA 原生编号与 DEX 位置见[结构化索引](evidence-index-r2.json)。
