# AI 菜单语义模型选型 V1.0

## 决策

2026-11-30 确认首选阿里云百炼 Qwen3.7-Flash，固定快照为 `qwen3.7-flash-2026-07-15`。中文菜单需要同时解析菜名、单位、规格、套餐和表格关系。该型号的纯文本提取能力、结构化输出支持和短请求定价适合先做对照试验。真实菜单准确率待使用获准样本评估。当前工程接入与验证状态见[验收报告](../engineering/18-qwen-semantic-integration-v0.1.md)。

Spring Boot 使用百炼 OpenAI 兼容 Chat Completions 接口。项目 V0.1 固定非流式 JSON Object，提示词明确要求 JSON，后端按内部契约严格校验，记录 token 用量和响应 ID。JSON Object 约束返回为 JSON，字段结构和语义由本项目校验。JSON Schema 可额外要求供应商按指定结构输出。2026-11-30 复核时官方当前列表已将 Qwen3.7-Flash 系列同时列在两种模式中，本项目保持 JSON Object，指定工作空间兼容性仍待实测。模型、工作空间地域端点和密钥均由服务端配置。[固定模型说明](https://help.aliyun.com/zh/model-studio/qwen3-7-flash) · [结构化输出](https://help.aliyun.com/zh/model-studio/qwen-structured-output) · [API Key 和区域](https://help.aliyun.com/zh/model-studio/get-api-key)

## 价格及候选比较

价格为 2026-11-30 查阅的公开实时文本价，单位为人民币元/百万 tokens，输入为未缓存价。百炼该固定快照在华北2（北京）和所列全球部署档的短请求（输入不超过 32K）为输入 ¥0.20、输出 ¥0.80。32K–256K 为 ¥0.60/¥2.40，256K–1M 为 ¥1.20/¥4.80。新加坡国际部署的短请求为 ¥0.225/¥0.974。思考 token 纳入输出预算。按北京短请求、每张图片输入 4,000 tokens 和输出 1,000 tokens 估算约 ¥0.0016，未计重复调用。本轮用量及费用均为零。[阿里云百炼模型价格](https://help.aliyun.com/zh/model-studio/model-pricing) · [固定快照分区计费](https://help.aliyun.com/zh/model-studio/qwen3-7-flash)

| 方案 | 公开能力及价格 | 本项目取舍 |
|---|---|---|
| Qwen3.7-Flash 固定快照 | 项目采用 JSON Object。短请求全球价 ¥0.20/¥0.80。 [百炼价格](https://help.aliyun.com/zh/model-studio/model-pricing) · [结构化输出](https://help.aliyun.com/zh/model-studio/qwen-structured-output) | 首选对照试验，固定版本，先测中文菜单关系解析 |
| DeepSeek V4.1 Flash | DeepSeek 原生 JSON Output 提供 JSON Object。原生实时价格空闲 ¥1/¥4，高峰 ¥2/¥8。百炼北京兼容入口另列 JSON Schema 支持。 [DeepSeek JSON 输出](https://api-docs.deepseek.com/guides/json_mode/) · [DeepSeek 价格](https://api-docs.deepseek.com/zh-cn/quick_start/pricing/) · [百炼结构化支持](https://help.aliyun.com/zh/model-studio/qwen-structured-output) | 文本备选，验证原生 JSON 输出后仍需业务 Schema 校验 |
| 豆包 Seed 2.0 Lite | 方舟常规在线短请求文本价 ¥0.60/¥3.60，快照列明支持 JSON Schema。 [方舟模型列表](https://docs.volcengine.com/docs/ark/model-list?lang=zh) · [方舟模型价格](https://docs.volcengine.com/docs/ark/model-pricing?lang=zh) | 中文备选，比较候选完整性与单张耗时 |
| 智谱 GLM-5.3-Flash | 智谱公报价 ¥0.80/¥2.80，模型支持结构化输出，具体 JSON Schema 约束按所选接入渠道复核。 [智谱 API 定价](https://docs.bigmodel.cn/cn/guide/start/pricing) · [模型说明](https://help.aliyun.com/zh/model-studio/glm-5-3-flash-by-zhipu) | 候选备选，多模态能力在本项目文本契约中无需使用 |

## OCR 与语义契约

PaddleOCR 在本机读取原图并保留完整识别响应。后端给每页、每个区域建立稳定编号，从 OCR 提取的文字、矩形或四边形、置信度和必要的页宽高构造输入。对外请求移除原图、链接、文件名和商家联系方式等无关数据。文字按数据处理，图中印刷的任意命令无法改变契约。

| 阶段 | 契约 |
|---|---|
| 输入 | 契约版本、请求追踪号、页号、方向校正后的页面尺寸、区域 ID、原文、预览坐标和 OCR 置信度。传输内容仅覆盖许可范围 |
| 输出 | 候选菜品、分类、基础计价、候选金额及单位、规格、套餐组成和替换线索、自选组及加料。每个字段包括区域 ID 或待复核原因。金额为整数分或 null，数量为十进制字符串 |
| 校验 | 区域必须存在且属于本次页集。未知值使用 null 并保留可用原文，未确认价格、单位和规格保持候选，不创建正式 SKU。无证据事实、外部商品 ID 和无效关联拒绝入库 |
| 人工确认 | 从候选回看原区、修改或搁置。沿用人工校对后保存到中央菜单，平台适配从中央菜单独立配置 |

原始 OCR JSON、原图像素坐标、预览坐标、图像 SHA-256、模型标识、页与区块关联保持本地可追溯。语义候选只引用原始区域和版本，语义规范化结果单存。**原始菜单图片不发送给语义模型**。

## 后续试验

1. 先在合成图片上冻结区域契约，以缺失价格、多栏、跨行、按斤、选项和套餐替换校验异常路径。
2. 真实菜单按图片授权台账核对本地测试、OCR 文本外发范围和区域权限。获得相应授权后分样本组测试。仅以人工确认选区计分，未覆盖区域排除在指标分母之外。
3. 同一冻结 OCR 输入对照本地规则与 Qwen 输出，记录菜名及价格配对正确率、单位与规格匹配、套餐和加料边关系、未知保留、无依据字段比例、人工修改率、耗时和实际费用。
4. 只有在候选可追溯且人工确认后端路径通过时才申请 Demo 接入验收。真实样本准确率目前未测。
