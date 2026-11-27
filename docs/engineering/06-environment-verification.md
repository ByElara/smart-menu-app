# V1 工程基础验证与开发环境检查

核查日期 **2026-11-28**。工作区为 `D:\Users\ztq\Documents\ChatGPT\智能识别菜单项目`。范围为 Android 单平台、核心 APP 和美团外卖适配准备。依据已确认的 PRD、HTML 原型、Menu Schema、十个业务示例、需求追踪、架构和路线图。REA 资料沿用既有结论。

[产品 PRD](../../项目资料/智能识别菜单APP_立项与完整PRD_V1.0.md) · [HTML 原型](../../项目资料/智能菜单APP_交互原型_V1.0.html) · [Menu Schema](../data/menu-schema-v1.0.md) · [技术架构](02-technical-architecture.md) · [需求追踪](03-requirement-traceability.md) · [路线图](04-development-roadmap.md)

## 1. 工程现状

| 路径 | 已有内容和可验证能力 |
|---|---|
| `docs/engineering/` | 工程设计与验收文档 |
| `docs/data/` | Menu Schema 和 10 个离线 JSON 场景。已通过解析、76 行顶层实体 ID 唯一性、场景根引用和本地外键引用检查，并确认缺价样例保留 null |
| `项目资料/` | PRD、HTML 交互原型和四阶段竞品研究报告。原型内联 JavaScript 经 `node --check` 语法检查通过。未执行浏览器交互，识别、授权和发布仍为原型演示 |
| `前三阶段研究归档/`、`phase1-rea-evidence.json`、`phase2-rea-evidence.json` | 已归档的报告与证据 |
| `phase1-apktool/`、`phase1-decoded/`、`.phase1-framework/`、竞品 APK | 竞品解码与研究样本 |

Git 2.52.0 可执行。工作区及父级未被 Git 识别为仓库，当前无分支、提交或可比较的未提交修改基线。排除竞品和解码目录后，文件清单未发现自研 Android 工程、后端工程、数据库配置、迁移、Dockerfile 或 Compose 文件、项目测试、环境配置或环境模板。当前无可安装的自研 APP，也无可启动的自研服务。

## 2. Android 开发环境

| 检查 | 实测 | 影响 |
|---|---|---|
| Java JDK | Microsoft OpenJDK 21.0.8，`C:\Program Files\Android\openjdk\jdk-21.0.8\bin` 中的 java 和 javac 均可运行。PATH 未发现 java，检查的 Process/User/Machine JAVA_HOME 均为空 | 后续须按选定 AGP 与 Gradle 的兼容性设置项目 JDK |
| SDK 位置和组件 | ANDROID_HOME、ANDROID_SDK_ROOT 在三个作用域均未设置。已脱离沙箱路径重定向核查真实用户标准 SDK 路径，该目录不存在。其余常见路径和 D 盘文件名定位未找到 SDK Platform、android.jar、Build Tools、Platform Tools、adb 或 sdkmanager | 无法确认已安装 SDK，当前 Android 构建缺环境条件 |
| Gradle、AGP、Kotlin | 未见 Gradle Wrapper、其标准用户缓存或 PATH 中的 Gradle，无项目 AGP 和 Kotlin 插件版本。IDE 的 `kotlinc.bat -version` 因 `ClassNotFoundException: org.jetbrains.kotlin.preloading.Preloader` 失败，直接调用同一 IDE 内的编译器类成功报告 `kotlinc-jvm 2.1.21` | IDE 内置编译器可识别，版本不代表将来的项目配置 |
| minSdk / targetSdk | 自研工程不存在，两个值均未配置 | 待目标设备和发行约束确认后在工程定义。竞品 SDK 值仅属于竞品 |
| 构建、依赖解析、测试、APK | 无自研 Gradle 工程与测试入口，未执行构建、依赖解析或单元测试；无新 APK | 缺工程与 SDK，构建和警告尚无实测 |
| ADB、真机与 USB 调试 | 真实系统 PnP 检查只见 `thinkplus` 的 WPD 设备记录，未识别 Android/ADB 接口；ADB 未找到，无法执行设备枚举、识别型号和系统版本或验证 USB 调试 | 当前没有可用的 ADB 真机验证条件。未安装、启动 APK，也未用模拟器代替真机 |

## 3. 后端环境

选型保持 Kotlin + Spring Boot 模块化单体。建议按架构在后续授权阶段建立 `backend/`，使用 Gradle Wrapper、Spring Boot 本地健康检查、结构化日志、OpenAPI 与 Flyway，模块按 identity、merchants、media、recognition、menu、meituan、publishing 划分。JDK 21 可运行，系统也有 Node 24.11.1、Python 3.14.0、.NET SDK 11.0.100。这些是本机工具，应用依赖版本尚无工程配置。

未发现后端依赖管理清单、启动命令、环境变量模板、路由、健康检查、日志实现、单测或集成测试。因此未做依赖下载、启动、localhost 健康请求或关闭测试。后续用合成数据验证 `bootRun`、经配置的健康端点、应用日志与正常关闭。

## 4. PostgreSQL 与迁移

- PATH、常见安装目录、D 盘目标可执行文件名、Windows 服务及 PostgreSQL 安装注册位置未发现可确认的本地 PostgreSQL 安装。未取得 PostgreSQL 版本。脱离沙箱后的本地 TCP 检查在 `127.0.0.1:5432` 超时，监听枚举未返回该端口。结果仅覆盖该默认地址和检查路径，无法判断其他端口或环境是否有数据库。
- Docker CLI 28.4.0 和 Compose v2.39.2-desktop.1 可报告版本。上下文为 `desktop-linux`，Docker 服务停止，`docker info` 连接 `dockerDesktopLinuxEngine` 命名管道失败，系统报告找不到指定文件。未启动引擎或创建容器。
- 未发现数据库连接定义、ORM、迁移脚本或 Flyway 工程集成，PATH 未找到 Flyway。未执行 SQL、连接认证、现有数据库枚举或迁移，也未触碰业务数据库。
- Menu Schema 可作为设计输入，涵盖租户外键、中央菜单与平台配置、缺价、人工确认 SKU、归档与发布查询。JSON 结构和部分业务例子已检查，数据库层约束与迁移顺序留待验证。下一步先明确可销毁实例，再通过空库迁移、重复启动和约束测试确认。

## 5. 图片与 AI 依赖

| 能力 | 当前可验证状态 | 工程缺口 |
|---|---|---|
| 图片选择与读取 | HTML 有本地文件选择和预览逻辑，语法已检查。自研 Android 实现尚无 | CameraX/系统 Photo Picker、URI 读取授权和多图队列 |
| 类型、大小、方向与压缩 | 已有产品要求和设计 | 客户端和服务端校验、EXIF 归一、下采样和压缩、原图与处理图的引用和坐标关系 |
| 临时存储、上传和管理 | 无自研实现，Schema 有媒体资源、识别任务和页面级恢复实体 | 私有缓存、进度与恢复、后端上传、受控访问、删除和清理 |
| OCR | 无服务商、外部 Key 或工程配置可验证；无真实识别 | 决定本地或获批外部 OCR。若外部服务要求 Key 或独立授权，通过批准的秘密管理接入。费用与保存期限、权限、数据用途由实际服务条款和批准方案确定 |

外部 OCR 试验需先确认预算、访问控制、真实商家数据是否允许外传，以及第三方保留、训练用途、删除和地域约束。服务商未定，本轮无价格结论，也未提交商家图片。后续使用自有或合成菜单验证本地文件处理和可替换识别契约。

## 6. 美团外卖适配准备

| 状态 | 核查结论 |
|---|---|
| 已有官方资料且已核实 | 在美团官方公开资料检索结果中核对到门店绑定与商品同步场景。商品批量创建/更新、分类映射相关能力及售卖状态更新有官方公开说明，门店映射由商家授权。此处验证的是文档层能力。 [商品同步指南](https://developer.waimai.meituan.com/home/guide/4) · [门店映射说明](https://developer.meituan.com/docs/biz/biz_waimaing_9168b881-c12c-42a7-97a2-55eb8ee88315) |
| 有官方资料，项目授权未证实 | 设计里已预留官方授权、门店绑定、能力检查和安全凭证引用。未见可确认开发者申请状态、应用获批能力、凭证已配置或商家授权的项目材料。账号后台未检查 |
| 尚未确认 | 适用于本项目绑定类型的商品查询端点、按商家商品码查询/去重语义、字段版本、复杂 SKU/套餐兼容性、失败响应和拟用测试门店；官方能力索引仅给出检索线索 |
| 当前不具备联调条件 | 无美团适配器代码，无已证实的应用和测试门店授权。需要先取得正式权限与文档，补齐创建、更新、查询和状态操作合同，才可验收真实发布。工作区已有的原型模拟和竞品静态证据不构成联调结果 |

本轮仅查公开文档，未请求美团业务接口，未执行授权或发布。平台权限未确认期间，核心 Android、中央菜单和本地测试基础可继续推进。

## 7. 安全检查

对 10 份自研资料、原型和 Schema 示例做静态模式检查，命中时只保留文件名、风险类别与数量。常见明文凭证赋值、嵌入用户密码的数据库 URI 和私钥标记均无命中。未找到应用环境配置或模板。原型未命中常见外部请求调用及外部脚本加载模式，该结果限静态检查及所用模式。没有自研运行服务可以验证实际出站行为、日志脱敏或数据隔离。

后续把数据库和平台凭证留在服务端秘密存储，模板只记录变量名与占位符。使用测试请求检查日志屏蔽令牌、数据库地址中的认证信息和签名图片链接。按 `merchant_id` 与 `store_id` 从会话验证访问，加入跨商家及跨门店媒体、菜单和任务的拒绝用例。第三方 OCR 与文件上传应分别验证授权和访问限制。

## 8. 问题与影响

| 问题 | 范围/严重度 | 研发影响 | 解决建议 | 负责人确认 |
|---|---|---|---|---|
| 自研工程与 Git 尚无 | 整体，高 | 阻塞构建和运行验证 | 下一阶段按既定栈交付最小工程，先明确 Git 远端与研究资料排除项 | 是，批准启动并确认远端 |
| Android SDK/ADB 未找到 | Android，高 | 阻塞构建及真机验收 | 提供已有 SDK 路径或批准安装 SDK、工具包与设备驱动，按兼容性锁定 Wrapper/AGP | 是，安装批准与目标设备范围 |
| 未建立 ADB 真机连接 | Android 真机，中 | 阻塞安装验收，基础设计可继续 | 提供已授权的 Android 测试机、数据线，ADB 显示 device 后记录型号与系统 | 是，安排真机 |
| Docker 引擎不可达，未验证本地 PostgreSQL | 后端与数据库，高 | 阻塞容器集成与空库迁移验收 | 启用已有 Docker Desktop，或提供明确可丢弃的本地 PostgreSQL 与连接方式 | 是，确认本地方案 |
| 无真实 OCR 选择及数据授权 | AI，高 | 阻塞真实识别联调，核心开发可继续 | 服务／成本与隐私审批后运行自有样本 | 是 |
| 无已证实美团应用/测试门店授权 | 美团，高 | 阻塞真实发布联调，核心开发可继续 | 确定开发者申请状态、授权范围与测试门店，验证创建后查询 | 是 |

## 9. 验收结论

| 问题 | 状态 | 依据 |
|---|---|---|
| Android 工具链正常？ | **存在问题** | JDK 可用，SDK、ADB 和 Gradle 工程条件不全 |
| 有可构建 Android 工程？ | **不具备条件** | 无自研源码和构建入口 |
| 能生成 APK？ | **不具备条件** | 无自研工程或 APK，未构建 |
| 真机安装与启动？ | **不具备条件** | 无自研 APK，无可核实 ADB 设备 |
| 后端能本地启动？ | **不具备条件** | 无后端项目 |
| PostgreSQL 可运行并连接？ | **存在问题** | 默认端口 TCP 未连通，未确认本地实例 |
| 迁移工具可用？ | **不具备条件** | 无 Flyway 配置及迁移文件 |
| Menu Schema 可指导数据库设计？ | **已验证通过** | 设计契约与 10 个示例经静态结构校验，物理约束及 SQL 仍待测试 |
| 图片/OCR 有可运行基础？ | **不具备条件** | 已有设计和演示，未发现自研客户端、媒体服务或 OCR 配置 |
| 美团适配可联调？ | **不具备条件** | 公开资料已查，项目权限、查询合同及测试门店待确认 |
| 开始核心开发的工程条件齐备？ | **存在问题** | 待启动工程并核实 Android SDK/平台工具及本地数据库。美团授权只影响其真实联调 |

## 10. 命令与变更记录

| 命令或检查 | 结果 |
|---|---|
| `Get-Location`、`Get-ChildItem`、`rg --files`、`Get-Command` | 已用实际目录、文件和可执行工具核对工程状态。筛选无匹配时 rg 返回 1 |
| `git --version`、`git status --short --branch`、`git branch --show-current`、`git diff --stat` | 版本成功，其余无 Git 仓库，无法得到工作树 diff |
| JDK 绝对路径 `java -version`、`javac -version`；IDE `kotlinc.bat -version`，以及直接 JVM 编译器类 `-version` | JDK 和直接类成功，IDE 启动脚本因找不到 Preloader 类失败 |
| `Get-PnpDevice -PresentOnly`、`Get-Service`、`Get-NetTCPConnection -State Listen`、`TcpClient.ConnectAsync(127.0.0.1, 5432)` | 初次服务与 TCP 检查受沙箱权限限制；只读主机复核得到 Docker 服务停止、未见 ADB 接口、无默认监听条目且 TCP 超时。另一次沙箱 CIM 枚举因资源不可访问失败 |
| `docker --version`、`docker compose version`、`docker context show`、`docker info` | 前三项成功，`docker info` 因引擎管道不存在失败 |
| `node --check`、`ConvertFrom-Json`、引用验证及 `Get-FileHash` | 原型语法和 JSON 引用校验通过，原始资料哈希用于改动核验 |

本轮仅新增本报告，无代码、原始 PRD、原型或 REA 文件改动。未安装软件或修改全局配置。因无 Git 仓库，变更用文件清单和无索引统计核对。

## 11. 下一阶段建议与验收

1. **建立运行基线。** 待负责人批准工程研发后，确认本地 SDK、JDK、Gradle/AGP 组合和测试真机。初始化自研项目与版本控制，构建 Debug APK，做授权真机安装、启动及最小单测。保留构建与 ADB 验证记录。
2. **建立后端与数据库最小链路。** 在明确可丢弃的本地库运行健康检查和初始迁移，验证冷启动、新数据库重复迁移、退出及租户隔离。再按 Schema 做中央菜单与私有媒体上传，不依赖外部平台授权。
3. **分开验收外部适配。** 先用合成数据验证上传恢复与识别边界；真实 OCR 需获批服务与数据范围。美团用获授权的测试门店独立验收商品读写、超时查询和防重复。所有外部接入仍按确认的 Android V1 范围。
