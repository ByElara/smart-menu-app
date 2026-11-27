# 当前环境阻塞

## Android 构建与安装

未在检查位置找到 Android Studio、Android SDK、SDK Manager、Platform-Tools、ADB 或 Emulator。JDK 可用。按任务要求，Android 工程创建以 SDK 环境可用为前置条件；因此暂未创建验证客户端，未开始 Android Gradle 构建，也未生成 APK。需要项目负责人提供可用 SDK 路径，或批准按 [安装与兼容步骤](07-development-bootstrap.md#android-配置)配置 Android Studio 及 SDK。无真机时一并确认 Emulator 与系统镜像方案；有真机时准备 USB 调试授权。此项也阻塞客户端访问健康接口和断连错误 UI 的现机验证。

## 后续阶段的外部依赖

OCR 服务和数据授权、美团应用权限及试点门店仍待确认。两者与当前本地后端、数据库及客户端骨架的验收分开。未使用真实商家数据。

后端和 PostgreSQL 的实际状态以 [本地运行验证](08-minimal-runtime-smoke-test.md) 为准。
