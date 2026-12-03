# 三平台商品上传与格式适配研究总索引

2026-12-03 · R1 静态研究已通过负责人验收，[PR #19](https://github.com/ByElara/smart-menu-app/pull/19) 以 `30dcf56` 合入 main。R1 基线 `2af42a6cd1c2ecb537f50ca90646a92b186b6aba`，分支 `research/v1.1-platform-adaptation`。

[R2 商品业务链路](r2/README.md) 已验收，[PR #20](https://github.com/ByElara/smart-menu-app/pull/20) 以 `705daa5` 合入 main。[R3 实际商品导入渠道与格式](r3/README.md) 已核对公开资料与既有代码证据，研究交付待负责人审核，真实账号验证待安排。

## 报告与证据

- [美团外卖商家版](meituan-r1.md)
- [淘宝闪购商家端](taobao-r1.md)
- [京东京明管家](jd-r1.md)
- [R1 能力对照表](capability-matrix.md)
- [R1 结构化证据索引](evidence-index.json)
- [R2 待追踪清单](r2-followups.md)

## 样本与方法

| 样本原名 | 包名 | 版本 / 构建号 | 字节数 | SDK 最低 / 目标 | ABI | DEX / SO | Manifest 组件（Activity / Service / Receiver / Provider） |
|---|---|---|---:|---|---|---|---|
| 美团外卖商家版.apk.1 | com.sankuai.meituan.meituanwaimaibusiness | 7.45.0.1 / 700450001 | 130822252 | 21 / 30 | arm64-v8a | 15 / 74 | 465 / 86 / 12 / 32 |
| 1600943598574@NaposApp_13.10.1-arm64-v8a.apk.1 | me.ele.napos | 13.10.1 / 130101 | 83888650 | 21 / 30 | arm64-v8a | 9 / 104 | 415 / 69 / 22 / 21 |
| apk_jingmingguanjia.apk.1 | com.jd.mrd.jingming | 9.64.0 / 906400 | 65569651 | 21 / 33 | armeabi-v7a | 6 / 120 | 355 / 57 / 16 / 10 |

- 三个 APK 的 SHA-256 见结构化证据，均为本次指定样本版本。REA 把原文件的 `.apk.1` 后缀判为 ZIP。保留原文件，以逐个哈希匹配的 `.apk` 副本分析。Android Build Tools 35.0.0 的 apksigner 对三个副本均报告验证通过，v1、v2 可验证。签名证书归属未与官方分发链比对。
- 复用已有 REA MCP、JADX headless 0.7.1（工具报告 8,136 MiB 堆、单 worker）及 Android Build Tools 35.0.0。REA 解码三个 Manifest、枚举 DEX 类并定向生成方法代码。Apktool 3.0.3 连接探测成功，本轮基础资源分析用 AAPT2 与 .NET ZIP 目录读取完成，组件数取 AAPT2 的 XML 树声明。REA 部分组件视图存在容量或字段映射限制。
- 文件扫描对三个 APK 的根 ZIP 目录逐一检索 XLS、XLSX、CSV、TSV、ODS 及名称含 schema 的 JSON。额外检查美团内嵌的 `goods_home` ZIP。REA 原生会话导出为本地 `r1-local/r1-rea-evidence.json`，共 49 条记录（含工具探测、原始证据和摘要视图），SHA-256 `e2aaed0ceeb69619fe72ec51c8023624e36937d278965702ece8476183eaacb7`。仓库按三平台归档审核所需的来源 ID、样本哈希与结论摘要。
- 代码覆盖限于 Android DEX 入口与必要的方法体，Flutter AOT、动态 DSL、WebView/Weex 下发、线上商家权限和电脑端后台属于当前静态观察的边界。

## 重点能力边界

- 美团已确认单张菜单图片分析入口，多页菜单支持待确认。相册导入只确认图片 URI 处理入口，URI 具体来源待确认。
- 淘宝闪购已确认照片素材上传及 `Photo` 对象创建，正式商品保存待确认。

## 对 V1.1 的影响

平台客户端可提供商品字段、输入与校验的研究入口。正式导出仍需独立核对平台接收渠道、模板版本及适用商家类型。图片与上传后的资源引用、SKU 价格与库存、分类归属、套餐与自选加料分别进入后续验证问题，待字段和约束取得证据后再确定中央菜单契约。

## 历史成果

[美团管家历史研究](../../../前三阶段研究归档/美团管家菜单识别逆向研究总索引.md)与现有 V1.0 资料沿用原档。主线 PR #18 报告保留 86 道中央菜品及 5 条分类关系的只读复核证据。原始成功样本及识别配置的完整回溯未在本阶段复验。

工作区此前真机任务 `037cd1c6-7b3c-46db-9d1e-3d9a2d400567` 的中断报告仍在本地。记录显示 PaddleOCR 推理 34.973 秒、58 个区域，语义尝试 37.295 秒后报 `SEMANTIC_HTTP_ERROR` 并回退 30 条候选，22 条预填金额、8 条为空。供应商是否收到请求和底层异常仍未知。Android 校对连接超时，确认及保存均为 0。原图、原始区域及识别配置继续保留在本地，研究分支仅包含文档和安全索引。
