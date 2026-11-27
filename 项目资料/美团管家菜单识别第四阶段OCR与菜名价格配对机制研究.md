# 美团管家菜单识别第四阶段 OCR 与菜名价格配对机制研究

## 范围与基线

研究对象为美团管家 Android `com.sankuai.ngboss`，版本 6.32.1000，构建号 6321000，SHA-256 `7a9057351d82eab8ba7c58e6f18139a370f4d746a7db5bef30a5de8d50f2db37`。菜单识别业务位于 classes7.dex，相关网络转换和图片处理分别涉及 classes5.dex 与 classes4.dex。

第一阶段定位入口和业务代码。第二阶段确认单图选择、图片处理、URL 识别、结构化单价结果和人工校验保存。第三阶段确认响应包装解包、所选分类回写和批量成功分支。第四阶段复用这些结论，集中补查接口注册、网络 JSON 转换、未知字段处理和本地处理边界，并设计可独立验证的自研方案。

已读取总索引、三份报告及两份完整 Evidence JSON。两个导出与归档副本哈希一致，共 45 条记录。本次使用既有 Smali、Manifest、资源文件名与 Evidence 查询，未重新解码或扫描 APK，未执行应用、访问接口或做运行时测试。下文区分 **A 代码证实、B 合理推断、C 自研方案、D 待验证假设**。无法回答的竞品问题明确列为未知。

[研究总索引](../前三阶段研究归档/美团管家菜单识别逆向研究总索引.md) · [第一阶段报告](美团管家菜单识别第一阶段静态分析.md) · [第二阶段报告](美团管家菜单识别第二阶段定向代码追踪.md) · [第三阶段报告](美团管家菜单识别第三阶段静态研究.md) · [第一阶段 Evidence](../phase1-rea-evidence.json) · [第二阶段 Evidence](../phase2-rea-evidence.json)

## A · OCR 与 JSON 的客户端边界

### 定向检查方法与覆盖

沿 `RecognizeViewModel.q` 的接口实例来源反查 `ur8` 的服务注册和实际转换器；检查 `ubb.b`、请求体及应答包装、四个识别 DTO 的完整字段与注解、结果回调和页面 JSON 交接。对菜单页、模型、适配器、上传入口及直接图片处理方法检查显式 OCR、文字几何、布局分割、原生声明或库加载引用。另在已解码 Manifest 和目录名中用 OCR、文字识别与常见显式模型扩展名做候选检查，无匹配并不覆盖混淆命名、通用容器内模型、动态加载或未追踪的 SDK 内部。

### 接口注册与解析

识别仍沿 `ipc.onFragmentAdd → s → ee6.n → 上传回调 → q → ubb.b`。新增确认的是 `BossApplication.S` 将 `a62(lqa)` 注册到 `rmsAPI`，`ur8.b/c` 根据 `ubb` 上的 `UniqueKey` 取出提供者并创建服务。`a62.a → tf5.d` 构建 Retrofit 实例，安装 `kx3.d()` 生成的转换器，后者创建默认 Gson。`ubb.b` 声明 POST、`@Body RecognizeTO` 与 `Observable<qk<RecognizeDishListTO>>`。其方法注解没有专用响应格式覆盖。检查到的默认请求路径通过 Gson TypeAdapter 写 JSON，响应转换按照声明类型取适配器；随后 `qx3.d → r1.a → qk.getData` 检查外层业务状态并取出菜品列表。这是客户端静态接口与类型边界，实际线上字节和远端处理仍未知。

### 声明字段与映射

| 对象 | 全部业务字段 | 静态映射依据 |
|---|---|---|
| `RecognizeTO` | `menuImgUrl: String` | 无字段别名注解，默认名称 `menuImgUrl` |
| `qk<T>` | `code: int`、`data: T`、`message: String` | 三项有同名 `SerializedName`；`CODE_OK` 是静态常量 |
| `RecognizeDishListTO` | `categoryId: long`、`menuSpuList: List<RecognizeItemTO>` | 无字段别名，列表有 DEX 泛型签名 |
| `RecognizeItemTO` | `name: String`、`price: long`、`nameRepeated: boolean`、`newName: String`、`descripition: String`、`descrpitionBean: DescrpitionBean` | 默认同名，拼写照录；价格以人民币分存储 |
| `DescrpitionBean` | `isOK: boolean`、`show: boolean`、`string: String` | 默认同名；两种内部对象另有合成外部引用 `this$0`，Gson Excluder 排除合成字段 |

四个业务类有 `Keep` 声明，检查范围内没有 `SerializedName`、`JsonAdapter` 或字段级别名。默认 Gson 命名策略为 IDENTITY，反射适配器遇到无匹配绑定的字段会调用 `skipValue()`。**因此可确认客户端默认映射及丢弃未绑定字段的能力，无法由 DTO 推出服务端确实发送了额外字段或完整字段集合。** `nue.S1 → GsonUtils.toJson → tpc.E4 → cg9.b` 是响应对象的页面间再序列化，不能据此恢复已经在网络转换时跳过的字段。当前结果页 `hpc` 未看到对 `newName` 和 `descripition` 的专门呈现分支，不能把它们解释为规格或原始 OCR 文本。

### 本地 OCR、版面与图像处理

在上述业务路径和相关 DTO 中，未建立本地 OCR、坐标框、置信度、版面阅读顺序、区域分割、JNI 或模型文件与菜单识别的直接关联。识别页的 `scan_image` 由 `ipc.u4` 用 `ObjectAnimator` 驱动，代码证据支持界面动画。此结论限于已追踪流程，不代表整包没有 OCR 或原生图像能力。候选文件名检查只作辅助。

预处理路径可在条件满足时改变实际上传的像素。选图参数为宽高上限 1200×1600、压缩参数 75、缩放处理参数 5 MiB，关闭交互裁剪。`ka6.c → tf0.B/A` 在有处理结果时替换 URI，`tf0.h/i` 含采样与旋转，`tf0.p` 读取 EXIF 方向，`tf0.H/I` 重编码。分辨率降低或重编码可能损伤小字和细数字，方向修正可能改善可读性。这些影响是 **D 待实验验证**，当前没有实际 OCR 精度数据，也没有确认所有图片都会走同一处理分支。

## B · 合理推断与竞品未知

返回的菜名和价格已在同一条目，客户端按行绑定、校验和编辑。核心 OCR 与配对很可能在远端识别服务边界完成。现有证据无法区分同一服务直接产出、独立 OCR 与解析编排层组合等实现，也无从判断引擎版本、文字框、阅读顺序、折行、多价格和特殊计价的具体算法。线上响应是否有被 Gson 忽略的额外字段未知。

## 证据索引

本阶段无新 REA 导出。ID 标注的是复用证据及其直接范围；新增转换器、包装注解和动画结论来自列出的 Smali。Smali 目录名对应 DEX 编号，`smali/` 对应 classes.dex。

| 主张 | DEX、类与方法证据 | 可证范围与限制 |
|---|---|---|
| 识别以 URL 请求 | classes7.dex，`RecognizeViewModel.q`，`ev_2f7b57e6093838d0cbd4eef0d94db8a596c1356d90bd4f2215ba7d878dc8a029` · [接口 ubb.b](../phase1-decoded/smali_classes7/ubb.smali#L35) | 证明请求输入、方法与声明类型，远端算法未知 |
| 网络转换器归属 | classes6.dex，`BossApplication.S` · [注册](../phase1-decoded/smali_classes6/com/sankuai/ngboss/app/BossApplication.smali#L2355)；classes5.dex，`ur8.b/c`、`a62.a`、`tf5.d`、`kx3.a/b/d/f`、`lx3.d`、`mx3.c` · [注册表](../phase1-decoded/smali_classes5/ur8.smali#L138) · [工厂](../phase1-decoded/smali_classes5/a62.smali#L42) · [转换器安装](../phase1-decoded/smali_classes5/tf5.smali#L210) · [Gson 工厂](../phase1-decoded/smali_classes5/kx3.smali#L28) · [请求写入](../phase1-decoded/smali_classes5/lx3.smali#L139) · [响应转换](../phase1-decoded/smali_classes5/mx3.smali#L302) | 证明注册到类型转换的静态链，无法确认线上响应内容 |
| DTO 与默认映射 | classes7.dex，`RecognizeTO` 的 `ev_9904c22b38d7c38f30d16d18fc8d8a7d178b8beab719e2674b04817a3f70e364`、列表的 `ev_ac55dd943c0d9ef02082b6243c5da853b479f888252f2ec69a9279d6cf4e1a59` · [条目字段](../phase1-decoded/smali_classes7/com/sankuai/ngboss/mainfeature/dish/photo/model/bean/RecognizeDishListTO%24RecognizeItemTO.smali#L21) · [提示结构](../phase1-decoded/smali_classes7/com/sankuai/ngboss/mainfeature/dish/photo/model/bean/RecognizeDishListTO%24DescrpitionBean.smali#L21)；classes5.dex · [包装注解](../phase1-decoded/smali_classes5/qk.smali#L22)；classes.dex · [默认策略](../phase1-decoded/smali/com/google/gson/Gson.smali#L162) · [未知字段跳过](../phase1-decoded/smali/com/google/gson/internal/bind/ReflectiveTypeAdapterFactory%24Adapter.smali#L162) · [合成字段排除](../phase1-decoded/smali/com/google/gson/internal/Excluder.smali#L664) | 证明本地字段与默认映射，不能证明额外字段实际存在 |
| 已配对结果与页面交接 | classes5.dex，`qx3.d` · [解包](../phase1-decoded/smali_classes5/qx3.smali#L45)；classes7.dex，`nue.S1`、`tpc.E4`、`hpc.r/s` · [转 JSON](../phase1-decoded/smali_classes7/nue.smali#L183) · [读 JSON](../phase1-decoded/smali_classes7/tpc.smali#L371) · [行绑定](../phase1-decoded/smali_classes7/hpc.smali#L875)；行级校验锚点 `ev_8706bd2c253db2e6096adb5cf4a063df3f7527611ff7c4bf13656f824abd87c5` | 证明 UI 使用已配对条目，校验锚点本身不覆盖配对算法 |
| 分类、预处理与动画 | classes7.dex，`vr9.Q4` 的 `ev_2b4d08e08606ca9bd73b1433a0ffcd8bbcd2cc51eda357188e419e1aa409a2c0` · [动画 ipc.u4](../phase1-decoded/smali_classes7/ipc.smali#L189) · [布局](../phase1-decoded/res/layout/ng_dish_photo_recognize.xml#L5)；classes4.dex，`ka6.c` 的 `ev_f6e87a5d4ac43f6fedc488f44e162e10fddd03480a908f9a4f3ffb169b4f2a7f` · [采样与旋转](../phase1-decoded/smali_classes4/tf0.smali#L1439) · [EXIF](../phase1-decoded/smali_classes4/tf0.smali#L1917) · [重编码](../phase1-decoded/smali_classes4/tf0.smali#L681) | 证明静态处理路径和条件，无法量化 OCR 影响或排除全包 OCR |
| 保存衔接 | classes7.dex，`tpc.x4`，`ev_a7cf6b63626aacc25b4b0d7834f037f0add180f5d10ea9948911ea21cd3c6659` | 证明客户端提交门槛，无法证明识别机制 |

## C · 自研配对框架

### 输入与候选生成

1. 保留原图，按 EXIF 归一方向，估计倾斜与透视。将去畸变、分辨率和压缩配置记录为可回放变换。低对比页面可并行尝试原图和增强图，以验证集选择策略。
2. 检测文本多边形并识别字符，保留原文、检测和识别分数。在统一坐标系存多边形、基线、字号估计与页面变换。价格、规格、单位、标题和说明有多个分类候选时保留候选。
3. 在局部区域以基线距离和垂直重叠聚类成物理行，距离按中位字高归一化。分区、阅读顺序、名称合并和价格关联使用不同关系，保留调试依据。

### 场景与决策

| 场景 | 候选与约束 | 拒绝或复核条件 |
|---|---|---|
| 多栏 | 结合贯穿多行的空白带、反复出现的名称起点与价格右边界分区。跨栏标题先识别为独立区域。栏内按基线排序，跨栏顺序以标题和区域结构确定。同栏候选优先，禁止跨已确认栏边界配对。用垂直重叠、基线差、方向和重复对齐特征判定同一行。示例预期红烧肉 38、糖醋排骨 42、宫保鸡丁 32、鱼香肉丝 28。 | 仅有金额右对齐形成的窄列可属于同一菜品栏。分栏信号冲突时保留两种分区供复核。 |
| 菜名折行 | 仅对同栏相邻行生成合并候选，比较缩进、相对字号、行距与近邻基线，观察首行无价、次行带价及首行与下一菜之间的边界。联合比较独立菜品、折行和说明三类假设。价格边连至合并后的菜名节点，原两行可回溯。示例预期“蒜蓉粉丝蒸大虾”关联 68 元。 | 无价菜品可能独立存在。两行间有标题、分隔线或各自独立价格时降低合并得分。 |
| 多个候选价格 | 先建菜品组，再创建规格行。把重复出现的“小份／大份”标签、缩进、较小字级与共享名称作为规格证据。每个价格连到相应规格，规格均连到同一道菜，支持上下分行和表头规格。示例预期“招牌牛排”一条菜品，两条规格 58 与 88 元。 | 缺少标签或规格冲突时保留候选关联。带价格的行若有强独立菜名证据，可判为另一道菜。 |
| 特殊计价 | 将金额、币种、计价基准、规格和价格角色分别抽取。`68元/份` 与 `38元/斤` 分别保留份、斤；时价与面议使用枚举且金额为空；明确 0 元保留数值零；缺价独立表达。原价与优惠价并列保留角色与原位置，划线仅作辅助。名称旁说明保留为说明关系。 | 元素接近但角色或单位模糊时交给人工检查。像“二人份”可为说明或规格，需要结合位置和价格关系。 |

区内配对用带跳过选项的单调动态规划作为首个基线。候选边由栏、菜单区域和相对位置约束生成，对齐、行距与语义做加权；允许无价菜品、孤立价格和未决解。规格组在匹配前建立，组内允许多个价格边。跨页默认不连，只有人工标注的连续菜单区域才允许扩展。低置信度、首二名分差小或结构冲突时显示圈选证据和备选项。人工可以拆并名称、改价格角色、重连价格或保留缺价，修订作为独立事件记录。

### 统一中间数据结构

| 实体 | 最小字段 |
|---|---|
| `Page` | `pageId, imageId, width, height, transform, sourceImageRef, qualitySignals` |
| `TextRegion` | `regionId, pageId, polygon, regionGroupId, rowId, columnId, baseline, readingOrder, rawText, normalizedText, detectorScore, ocrScore, typeCandidates` |
| `Dish` | `dishId, rawNameParts[], normalizedName, sourceRegionIds[], sectionId, variantIds[], noteIds[]` |
| `Variant` | `variantId, dishId, rawLabel, normalizedLabel, sourceRegionIds[]` |
| `Price` | `priceId, rawText, amountMinor: integer-or-null, currency, pricingMode, billingUnit, role, sourceRegionIds[]` |
| `Relation` | `fromId, toId, type, score, evidenceRegionIds[], features, status, alternatives[]` |
| `ReviewEvent` | `targetId, reason, before, after, reviewerDecision, pipelineVersion` |

`pricingMode` 包含 fixed、market、negotiable、missing、unknown；`billingUnit` 独立存份、斤、例等；`role` 区分标准、原价、优惠及未知。金额为人民币分时与菜品计价单位分开存储。页坐标统一为方向修正后的归一坐标，并保留映射回原图的变换。名称合并、规格归属与价格归属均用独立关系，关系分数与文字置信度分开。

## D · 自有数据集与实验验证

### 数据集设计

首轮建议 300 张自有或有权使用图片，单栏、双栏、三栏及以上各 100 张；每类分层纳入折行、金额独立对齐、无价、大小份、多价、按斤或按份、时价或面议、原价与优惠价、相邻说明；同一页允许重叠标签。每个关键特殊标签先覆盖至少 20 页并统计实际数量，倾斜、模糊和复杂背景各至少 30 页。保留干净对照图，同一原图衍生版本单独标记。真实照片与人工构造边界用例分开报分。

标注员标出文字多边形、原文、阅读顺序边、页区、栏和行、菜名分片、规格、计价单位、价格角色和菜品—规格—价格的真值边。允许标注本身无法辨认或没有唯一归属，记录歧义并单独报覆盖率。抽 20% 双人标注，所有分歧裁决后冻结真值。按门店／模板／原图分组切分 60/20/20 开发、验证、测试，防止同模板及增强版本跨集合。固定测试集、模型版本、配置和随机种子。

### 可复现的实验顺序

1. **先隔离配对。** 用人工转录和坐标作为输入，跑最近邻基线和分栏约束的匹配基线。先测跨栏误配、折行和多价，再接入 OCR，区分识别与关联错误。
2. **再接入 OCR。** 同页对照原图、方向修正、缩放压缩、增强等预处理版本。固定识别器和配对逻辑，分别测指标、处理时间和输出大小。把 1200×1600 与质量 75 作为实验点，另保留原分辨率对照。
3. **逐项消融与校准。** 依次关闭分栏、折行与规格分组，比较关键场景变化。只用验证集选择配对阈值和人工复核阈值，冻结后一次评估测试集。记录低置信度原因，并报告复核比例与高置信输出准确率的变化。

| 指标 | 计算口径 |
|---|---|
| OCR 字符识别准确率 | `1 − (替换 + 删除 + 插入) / 真值字符数`。按人工阅读顺序对齐，漏检按删除，报告 CER 与样本量。 |
| 菜名提取准确率 | 以页面内标注实体一对一对齐，计规范化名称完全匹配的 P/R/F1。 |
| 价格提取准确率 | 一对一对齐行内价格证据，计金额、币种及计价方式正确的 P/R/F1。单位和角色另分项报告。 |
| 菜名与价格配对准确率 | 菜品—规格—价格真值边的 P/R/F1；另报跨栏错误边数占预测价格边的比例。缺价样本报告错配率。 |
| 多栏阅读顺序准确率 | 同页可比较真值节点对中次序正确的比例，漏节点对计错，另报栏数准确率。 |
| 折行合并准确率 | 名称行片段集合完全一致的 P/R/F1，并记录错误合并与漏合并。 |
| 多规格解析准确率 | 菜品下 `规格、金额、计价单位、角色` 组成的集合完全正确的比例，按所有有多规格真值的菜品计。额外报告规格边 F1。 |
| 需要人工复核的比例 | 标记复核菜品数除以候选菜品数，同时报告页面复核率及免复核输出的配对准确率。 |

按布局与难例切片报告分母、指标和页面级重采样置信区间。预先记录待检验假设：分栏约束能降低跨栏误配；联合折行和价格候选能改善折行 F1；规格分组能减少拆条；方向归一化可能有益而过度缩放可能降低小字准确率。以最简单基线为对照，保留失败样本和反例；以上方案与指标均未执行实验。

## 下一阶段优先项

优先构建人工转录加坐标的小样本和配对评测，先量化多栏跨列、折行与多价的关联错误，再决定 OCR 和图像增强的投入。若后续取得有权提供的脱敏历史响应，可确认竞品实际字段；OCR 引擎与配对规则仍需有权提供的服务端资料。
