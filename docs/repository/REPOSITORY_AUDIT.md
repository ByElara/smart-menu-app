# 仓库审计 · 2026-12-12

## 只读基线与方法

GitHub [main](https://github.com/ByElara/smart-menu-app/commit/97b1b7570990614b83e6063e1902752d74a64f6f) 为 97b1b7570990614b83e6063e1902752d74a64f6f。REST 递归树未截断，305 项含 72 个目录和 233 个文件。与本地 origin/main 00d2e065 的逐路径 Blob 比对仅 README 不同，使用远端新版复核。原工作区 codex/qwen-review-central-closure-v0.1 @ 8452bdd5 有 36 条状态记录，保持原样。审计后独立克隆并创建 codex/repository-housekeeping-2026-12。

[目录和标签](REPOSITORY_MAP.md) 覆盖全部原目录、21 个标签与 17 个预发行。[PR 表](PR_BRANCH_INDEX.md) 覆盖 30 个远端分支和 29 个 PR，其中已合并 23 个、开放 5 个、已关闭未合并 1 个。核对的是可见元数据，未下载附件或复测业务。

## 变更与状态冲突

| 文件 | 原状 | 本轮处理 |
| --- | --- | --- |
| README.md | 仍称多平台待开发，描述直接发布 | 标示 A08 边界、A09、人工参考文件及 Qwen 默认关闭和启用条件 |
| PROJECT_STATUS.md | 顶部待归档，正文仍有 A12 只读诊断安排 | 拆分六种状态，链接不可变旧版 |
| CHANGELOG.md | 阶段二合并记录后缺少近期合并结论 | 追加 #24–28 日期、提交、验证与纠错 |
| AGENTS.md | 要求私有归档和推送 | 确认长期 Public，取消默认提交与推送，逐项授权 |
| 交付资料库/项目交付版本总索引.md | 尾条为阶段二合并 | 追加 #27、#28，区分源码与附件 |
| docs/README.md | 无总导航 | 分流产品、工程、测试与交付 |
| docs/repository/REPOSITORY_MAP.md | 无统一目录表 | 建立路径及版本清单 |
| docs/repository/PR_BRANCH_INDEX.md | 无统一分支表 | 标识开放、合并与撤回 |
| docs/repository/REPOSITORY_AUDIT.md | 无本轮基线 | 记录冲突、重复和路径检查 |

报告 30 的待合并、31 的待归档均为历史时间点，后续以 [#27](https://github.com/ByElara/smart-menu-app/pull/27)、[#28](https://github.com/ByElara/smart-menu-app/pull/28) 为准。产品 V1.0 与早期路线保留原范围。V1.1 资料来自 [#23](https://github.com/ByElara/smart-menu-app/pull/23)，尚未进入 main。[#22](https://github.com/ByElara/smart-menu-app/pull/22) 已撤回，禁止作为研发依据。

## 内容相同的文件

按 Git Blob SHA 分组，main 共 9 组，每组两份。前两阶段证据及前三份报告推荐从前三阶段研究归档查阅，其他入口保留。Gradle 启动文件由两工程各自保留。相同字节不代表可互删。

| Blob SHA | 路径 |
| --- | --- |
| 1b33c55baabb587c669f562ae36f953de2481846 | android/gradle/wrapper/gradle-wrapper.jar · backend/gradle/wrapper/gradle-wrapper.jar |
| da8b469554f42bffbcb468b1a3dcaed180757e71 | android/gradle/wrapper/gradle-wrapper.properties · backend/gradle/wrapper/gradle-wrapper.properties |
| 23d15a9367071145e9c79bb4ddf879d1fbe78b5d | android/gradlew · backend/gradlew |
| 5eed7ee8452842305a18a4eb967442683808226a | android/gradlew.bat · backend/gradlew.bat |
| 0baedb04c41cd31898c1dbe32ae2293506fd603a | phase1-rea-evidence.json · 前三阶段研究归档/phase1-rea-evidence.json |
| 76cfd81c0923f63d96ec10ec187ead21c62e5841 | phase2-rea-evidence.json · 前三阶段研究归档/phase2-rea-evidence.json |
| de5c64f26c3bc8977ca97aae6a0ccbbf603d4c76 | 前三阶段研究归档/美团管家菜单识别第一阶段静态分析.md · 项目资料/美团管家菜单识别第一阶段静态分析.md |
| 5f9841bf6aa37baa163348780458e46c9a5c7008 | 前三阶段研究归档/美团管家菜单识别第三阶段静态研究.md · 项目资料/美团管家菜单识别第三阶段静态研究.md |
| 762524e38a544fa3261b174015c5352ef7e383c9 | 前三阶段研究归档/美团管家菜单识别第二阶段定向代码追踪.md · 项目资料/美团管家菜单识别第二阶段定向代码追踪.md |

### 独立资料

main 内以下产品与总索引均无同 Blob 副本。另比对 #23 固定头 e16dc42b 下 docs/product 的 30 个文件，与 main 无同 Blob。下列 V1.1 路径仅存在于该快照。

| 资料 | Blob SHA |
| --- | --- |
| 交付资料库/项目交付版本总索引.md | 69f01990adfd4b983db8c28a6fd8bb4a6426ec3b |
| 项目资料/智能菜单APP_交互原型_V1.0.html | 9bf53aa61d8c30dd644d5b864b6add1cc06e5846 |
| 项目资料/智能识别菜单APP_立项与完整PRD_V1.0.md | 638f80bb581e517a29a5071184ebccf8282e63a2 |
| docs/product/v1.1-reviewed/01_完整PRD.md | 29d8edbfe45675a4e0e67986dd2f292d26b5dd61 |
| docs/product/v1.1-reviewed/prototype/智能菜单APP_交互原型_V1.1.html | 2697abc90448ca1e12587533d102aeec1ace22bd |

## 相对链接复核

检查 Markdown 行内链接、图片及 HTML 引号内 href、src，按源目录解析、解码 URL、核对大小写与目录。排除外链、页内锚点及原型动态表达式。原树 594 个匹配中 1 个动态，593 个静态引用中 400 个命中、193 个缺目标。整理后 695 个静态引用中 502 个命中，193 个缺目标，逐项与基线相同。九份整理文档没有缺失的相对目标。

下表列原文件及行号，同一行可有多处引用。工程 10–13 涉及本地 .deps，测试复核表引用未入库 PDF 和对照稿，研究报告涉及本地 APK、解码目录等。缺目标仅指 Git 树中不存在，不推断本机文件已删除。未改原文，未检查页面锚点或外部网站可达性。

| 来源 | 缺目标次数 | 原行号 |
| --- | --- | --- |
| docs/engineering/10-android-environment-verification.md | 17 | 31、33、35、39、62、63、64、65、66 |
| docs/engineering/11-central-menu-round-one.md | 14 | 69、75、89 |
| docs/engineering/12-image-capture-import-session.md | 23 | 80、81、82、97、99、101、103 |
| docs/engineering/13-ai-menu-recognition-and-review.md | 20 | 88、92、94、110、112、114 |
| docs/testing/gold-standard-v0.1/source-materials/final-review-checklist.md | 2 | 18 |
| 前三阶段研究归档/美团管家菜单识别第一阶段静态分析.md | 13 | 20、21、36、37、38、48 |
| 前三阶段研究归档/美团管家菜单识别第三阶段静态研究.md | 16 | 11、21、31、43 |
| 前三阶段研究归档/美团管家菜单识别第二阶段定向代码追踪.md | 14 | 31、49、58 |
| 前三阶段研究归档/美团管家菜单识别逆向研究总索引.md | 8 | 21、23、25、26、27、28 |
| 项目资料/美团管家菜单识别第一阶段静态分析.md | 13 | 20、21、36、37、38、48 |
| 项目资料/美团管家菜单识别第三阶段静态研究.md | 16 | 11、21、31、43 |
| 项目资料/美团管家菜单识别第二阶段定向代码追踪.md | 14 | 31、49、58 |
| 项目资料/美团管家菜单识别第四阶段OCR与菜名价格配对机制研究.md | 23 | 51、52、53、54、55 |

## 已确认事项

负责人已确认仓库长期保持 Public，无需修改。GitHub API 复核结果为 public，本轮未修改权限。

## 未完成检查与交付边界

1. **敏感信息检查尚未完成**。仍需只读核查公开仓库及历史提交中是否意外泄露凭证、密钥、个人信息或未授权真实商家数据。已对基线 main 可达的 106 个提交及 604 个文本对象做模式初筛，未命中所查私钥头、常见令牌前缀或指定格式的明文凭证赋值。文件中的疑似手机号或身份证号片段均位于长十六进制串内。提交署名邮箱的公开意愿、26 个二进制对象、其他分支独有内容、发布附件及商家数据授权仍未核实。初筛不能排除泄露，后续仅只读核查，不修改仓库权限。
2. **历史分支** 分别审阅 #12、#15、#16、#23。未关闭、合并或清理。#23 未合入前使用固定链接。
3. **缺失资料** 如需修复，先核对许可和公开性，优先另建脱敏说明。保留全部副本、原报告和产品原型。
4. **交付状态** 九份 Markdown 文档已提交（`32e655c`）并推送至 GitHub。[PR #29](https://github.com/ByElara/smart-menu-app/pull/29) 已创建，当前为开放草稿，尚未合入 main，未发布 Release。业务代码、SQL、原型、样本、截图、原始证据及发布资产均未修改。A09 未开发，业务测试 NOT RUN。
