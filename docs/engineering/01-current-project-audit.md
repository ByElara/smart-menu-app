# 现有工程与环境核查

## 工程状态

根目录未被 Git 识别为仓库，分支和提交状态不存在，未发现自研工程清单。现有内容为 `项目资料/`、`前三阶段研究归档/`、竞品 APK、`phase1-decoded/`、`phase1-apktool/`、`.phase1-framework/` 与两个 Evidence 导出。Smali 和资源属于竞品解码资料。

未发现自研 Android 客户端、后端、数据库迁移、构建入口或项目依赖锁定文件。当前没有可运行的自研 APP，自研代码与既有技术栈均未建立。保留现有目录。启动阶段在本地新增独立源码目录，先明确 Git 远端及研究样本排除范围。

## 工具实测

| 工具 | 观察 | 工程含义 |
|---|---|---|
| Git | 2.52.0.windows.1 | 可用于后续工程初始化 |
| JDK | Microsoft OpenJDK 21.0.8，以绝对路径可执行；JAVA_HOME 为空，PATH 未找到 java | 初始化前按 AGP 兼容性选择并验证 Gradle JDK |
| Android SDK、ADB、Gradle | PATH 未找到 ADB、Gradle，SDK 环境变量为空，常见本地 SDK 路径未确认 | 工程启动需要定位或安装 SDK、配置 Gradle Wrapper 和真机 |
| Node/npm | 24.11.1 / 11.6.2 | 当前未用于已有工程 |
| Python、.NET | Python 3.14.0、.NET SDK 11.0.100 | 已装工具不构成项目栈 |
| Docker | CLI 28.4.0；desktop-linux 上下文无法连接引擎 | 本机容器依赖尚未可用 |
| PostgreSQL | PATH 未找到 psql；未发现应用数据配置或迁移 | 本机数据库服务及可连接性尚未确认 |

工程启动验收包括 Android Wrapper 构建、真机安装并启动自研空壳、后端健康检查和 PostgreSQL 迁移验证。当前只实际核查环境，未初始化 Git、安装依赖、启动容器或运行竞品。
