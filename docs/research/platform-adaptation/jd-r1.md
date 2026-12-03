# 京东京明管家｜R1 基础静态分析

样本显示标签“京东秒送商家”，包名 `com.jd.mrd.jingming`。版本和校验见[总索引](README.md)。APK 内可见零售式 UPC 建品线索，完整商家类型映射尚待确认。

| 编号 | 状态与静态证据 | 范围与限制 |
|---|---|---|
| JD-PKG | 已确认 6 个 DEX、120 个 armeabi-v7a SO，含 `libapp.so`、`libflutter.so`、Hermes 与 React Native 相关库。 | Flutter 批量建品入口有 DEX 侧桥接。AOT 页面内部处理仍待查。 |
| JD-BATCH | 已确认定位 `com.jd.mrd.jingming.flutter.activity.batchcreate` 下的 `FlutterBatchCreateGoodsListActivity`、`FlutterBatchCreatePriceStockListActivity`、`FlutterBatchCreateResultActivity`。 | 三个批量建品界面声明及类名可定位，创建数据完整来源和真实结果未知。 |
| JD-ROUTE | 已确认 `com.jd.mrd.jingming.flutter.channel.MethodChannelBatchCreateGoodsList.onMethodCall`。方法收到 `toBatchPriceStockPage` 时转交参数 Map 给 `JMRouter.toBatchCreatePriceStockPage`。收到 `toGoodsSelfCreate` 时读 `batchPName`、`batchUpc`、`actionType`，设置 `isBatchSelf`，由 Activity 启动自建页面。 | 确认零售式商品名、UPC、价格库存的桥接线索。被分析的两条分支中观察到结构化参数 Map，完整 Flutter 上游输入来源、餐饮覆盖、真实商家开通待核对。 |
| JD-UI | 已确认 `assets/flutter_assets/packages/djsj_business_component/images/goods/` 内含 `icon_manual.png`、`icon_photo.png`、`icon_scan.png`、`icon_tab_category.png`。DEX 顶层名搜索 `PhotoCreate` 无命中。 | 资源提供手工、拍照、扫码、分类线索，拍照路由和图像用途未确认。 |
| JD-FILE | 外层 ZIP 未发现 XLS、XLSX、CSV、TSV、ODS。 | 在本次 APK 静态扫描范围内未发现实际模板文件，平台是否通过服务器下发模板或电脑端后台提供导入能力，仍待验证。 |

`batchCreateSearchGoods` 和 `toPhotoCreatePage` 仍待追踪其所属层和真实输入。详见 [R2 清单](r2-followups.md) 与 [证据索引](evidence-index.json)。

## Dart AOT 与 DEX 字面量互证范围

JD-DEX 确认 `batchCreateSearchGoods` 字面量出现在 `classes3.dex` 与 `classes4.dex`，`toPhotoCreatePage` 同时出现在 `classes3.dex` 和 `lib/armeabi-v7a/libapp.so`。字面量定位了 R2 的跨端追踪位置。触发条件、照片内容、搜索来源及是否连通仍需跟进。
