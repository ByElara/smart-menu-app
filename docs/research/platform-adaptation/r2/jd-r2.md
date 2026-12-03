# 京东京明管家｜R2 商品业务链路

样本为 R1 的京东秒送商家端 `com.jd.mrd.jingming` 9.64.0，SHA-256 `1b92ba70568d501eeaaf4a029f231da4c66fd21b9a6273cbd3eb9beddf2d33ff`。本轮通过 REA/JADX 方法与类检查、DEX 定义表定位，沿着 R1 的 Flutter 批量建品分支及独立原生商品模块追踪。下文的“已确认”限于给出的客户端代码行为。

## 批量建品的客户端边界

`JMRouter.toBatchGoodsListCreatePage` 根据 `getNativeBusinessCenterActionType()` 选择原生 `PCGActivity` 或 Flutter 路由。原生分支把参数中的 `tid`、`actionType` 和 `CommonBase.getStoreId()` 得到的 `sno` 放入 Intent。这里确认了功能旗标与当前门店上下文；`tid` 的业务含义及服务端门店权限待验证。R2-JD-001

R1 锚点 `MethodChannelBatchCreateGoodsList.onMethodCall` 已确认两条 Flutter 到 Android 的分支。自建分支读取 `batchPName`、`batchUpc`，向自建商品 Activity 写入 `qpnam`、`upc`、`actionType`、`sno` 和 `isBatchSelf=true`；另一分支把 Map 送入 `JMRouter.toBatchCreatePriceStockPage`。名称及 UPC 在该边界已经存在，得到它们的上游操作仍未连通。R1 JD-ROUTE

`JMRouter.toBatchCreatePriceStockPage` 将参数 Map 和 `actionType` 写入 `FlutterBatchCreatePriceStockListActivity` 的 Intent。价格库存桥接的 `toBatchCreateResult` 分支把 Map 转给 `JMRouter.toBatchCreateResult`，随后同样把 Map 和 `actionType` 写入结果页并启动它。已确认页面间传递；Flutter 内发送正式保存的代码、价格库存 Map 字段层级和结果 Map 原始内容仍待核对。R2-JD-007

`MethodChannelBatchCreateResult.onMethodCall` 的 `setGoodsCategories` 分支从 Map 读取 `skus` 列表，把其中 Integer 或 Long 转成 Long，再经 `JMRouter.toInnerCatePage` 发起设置分类。另两个分支 `finish` 和 `continueCreate` 在 Activity 上均执行关闭。由此确认结果界面可以把一组 SKU ID 带入分类设置入口，客户端提交什么分类关系、一个 SKU 可关联多少分类仍待验证。R2-JD-002

```mermaid
flowchart TD
  A["批量建品路由"] --> B["原生 PCGActivity：tid、actionType、sno"]
  A --> C["Flutter 建品列表"]
  C --> D["自建入口：商品名、UPC、门店"]
  C --> E["价格库存页：参数 Map"]
  E -->|"Flutter 提供结果 Map，保存触发待核"| F["Flutter 结果页"]
  F --> G["设置分类：SKU ID 列表"]
```

## 搜索、模型与正式保存

- **原生搜索。** `GoodsCreateSelectPriceVm.initSearchAndSecondData` 构造 `ServiceProtocol.batchCreateSearchGoods` 请求，使用 `CreateGoodsData` 作为响应类型。`onLoadSuccess` 把 `result.plst` 加入或替换商品显示列表，并把 `result.sclst` 写入类目相关列表状态。另一个原生搜索 VM `SearchCreateGoodsVm.onLoadSuccess` 同样将 `plst` 放进显示列表。请求构造可见 `sc`、`tp`、`caid`、`scid`、`needCategoryData` 等参数。`GoodsSearchModel` 持有 String `searchConent`（原拼写）和 int `searchType`，与上述请求的绑定未证实。候选由客户端搜索响应提供；服务器如何检索、Flutter 是否复用同一路径仍待确认。R2-JD-003
- **提交模型。** `GoodsSubmitModel` 在 `classes3.dex` 定义字符串 `goodsNo`、`sku`、`pri`、`ps`、`ct`、`superId`、`spuSumPrice` 和 `List<SpuPrices>` 类型的 `spuPrices`。保留原名，短字段含义、金额单位、可空性、默认值和请求必填性须由实际构造点或序列化验证。R2-JD-004
- **原生结果状态与回读。** `GoodsCreateSelectPriceVm` 声明 `createSucList`、`createFailList` 和计数字段（R2-JD-005，B）。独立详情路径 `GoodsInfoVm.requestGoodsInfo` 检查 `sku` 非空，再构造按 SKU 查询请求；`handleGoodsInfo` 将 `GoodsInfoData.result` 保存为 `GoodsInfo` 并发送页面事件。批次提交是否逐项报告结果、保存后是否自动调用该详情链路仍待核验。R2-JD-005（A）。
- **商家、图片与销售模型。** 自建分支和结果页分别能看到门店上下文和 SKU ID，但菜单、商家账号、正式类目关系仍待确认。自建原生 VM 持有图片大小有关的可观察字段、单项及多项列表、称重设置相关状态和 `upc`。这些客户端字段不足以确定图片上传或主附图的保存形态，也未建立餐饮套餐、配菜及加料的链路。R2-JD-006

UPC、门店及 SKU 分类路由共同支持零售式建品语境。样本中餐饮门店是否能使用同一入口、是否有专门的餐饮菜单处理路径仍待验证。R3 可核对获许可门店的商家类型、实际导入渠道和模板。批量提交、图片上传与结果回读的客户端连接继续保留为当前证据缺口。

[字段对照表](field-matrix-r2.md) · [结构化证据索引](evidence-index-r2.json)
