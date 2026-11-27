# Android 工具链与最小运行验收

核查日期 2026-11-28。Android Debug 构建、模拟器安装、冷启动、退出、重新启动、Spring Boot 健康检查和后端不可用提示均已实测通过。测试复用现有 Spring Boot 与本地 PostgreSQL。

## 官方兼容性与准备结果

| 项目 | 选型或实测 |
|---|---|
| JDK 与 Gradle | 用项目 Wrapper 执行 `android\gradlew.bat -p android --version`，实测 Gradle 8.14.3、Microsoft JDK 21.0.8、Windows amd64。后端 Wrapper 和依赖未调整 |
| Android 插件与 SDK | 按既有架构采用 AGP 8.13.2、Kotlin 与 Compose 编译器插件 2.2.21。AGP 8.13 要求 Gradle 8.13 或更新版本并支持 API 36。最小验证配置 compileSdk/targetSdk 36、Build-Tools 35.0.0、JVM 字节码目标 17；minSdk 23 是本次骨架值，正式支持范围待设备验收 |
| Android Studio | 官方 Rabbit 2 2026.2.2 Patch 3 Windows ZIP 已按公布 SHA-256 核验并解压，构建号 `AI-262.10968.63.2622.17032966`。可执行文件为 `.deps/studio-rabbit2-patch3/android-studio/bin/studio64.exe`。IDE 图形界面没有单独运行验收 |
| SDK 与 Emulator | 授权后用 JDK 21 执行 `sdkmanager --licenses`。SDK Manager 下载 Emulator 时停滞，改用 Google 官方 SDK 清单校验归档。实测 `--list_installed` 已识别 API 36 r2、Build-Tools 35.0.0、Platform-Tools 37.0.3、Emulator 37.3.10、API 36 AOSP x86_64 r2。ADB 1.0.41 可运行。SDK 位于 `.deps/android-build-sdk`，由当前项目的 `android/local.properties` 指定 |
| Windows 加速条件 | 虽然系统功能清单中的 `HypervisorPlatform` 显示禁用，官方 `emulator -accel-check` 返回 0，显示 `WHPX(10.0.26200) is installed and usable.` 实际 Emulator 启动日志也显示加速可用。未启用系统功能、提升管理员权限或重启 |

[Android Studio 官方下载与许可](https://developer.android.com/studio/) · [AGP 兼容矩阵](https://developer.android.com/build/releases/agp-8-13-0-release-notes) · [Gradle 完整兼容矩阵](https://docs.gradle.org/8.14.3/userguide/compatibility.html) · [Emulator 加速要求](https://developer.android.com/studio/run/emulator-acceleration)

## 最小工程

`android/` 为独立 Gradle 工程，复用已校验的 8.14.3 标准 Wrapper。Compose 页面仅展示项目名称和 Debug 健康检查入口。Debug 版通过 ADB reverse 访问 `http://127.0.0.1:18080/health`，展示实际 HTTP 状态码和响应；连接失败时提示重试。明文 HTTP 只允许 Debug 版回环，Release 移除网络权限与检查入口。未引入菜单、图片采集、OCR 或平台业务。

## 已执行的 Android 构建

| 命令 | 结果 |
|---|---|
| `android\gradlew.bat -p android --version` | 成功，确认原 JDK 21.0.8 和 Gradle 8.14.3 |
| `android\gradlew.bat -p android :app:assembleDebug --no-daemon --console=plain` | AGP 已解析并加载。Windows 下的中文路径检查拒绝继续，未执行编译 |
| 复制新工程至 `C:\Users\ztq\AppData\Local\Temp\menu-android-smoke-aa7c2b19`，以其 Wrapper 执行 `-p <副本路径> :app:assembleDebug "-Dorg.gradle.jvmargs=-Xmx2g -Dfile.encoding=COMPAT" --offline --no-daemon --console=plain` | 通过 AGP 路径检查，因 `SDK location not found` 停在依赖准备。未关闭 AGP 路径检查，未移动原目录 |

装齐构建组件并写入被忽略的 `local.properties` 后，纯 ASCII 副本中的 `:app:assembleDebug :app:testDebugUnitTest "-Dorg.gradle.jvmargs=-Xmx2g -Dfile.encoding=COMPAT" --no-daemon --console=plain` 返回 `BUILD SUCCESSFUL`（2 分 31 秒，42 个任务已执行）。`testDebugUnitTest` 为 `NO-SOURCE`，无 JVM 单测用例。唯一构建提示是 Compose 图形库保留原生符号，不影响 APK 生成。通过文件哈希核对了副本中的应用源文件与工作区源文件一致。

[Debug APK](../../.deps/smart-menu-android-debug.apk)为 9,323,758 字节，SHA-256 为 `bf15512e91fe5b06ed8172e24efdf7d0806a97e338864671e91be7a61aedcd87`。`apksigner verify --verbose` 验证调试包签名通过（v1、v2），`aapt dump badging` 核对包名 `com.menuapp.android`、入口 `com.menuapp.android.MainActivity`、minSdk 23、targetSdk 36 和 x86_64 ABI。

[原目录构建日志](../../.deps/android-build-initial.log) · [缺 SDK 复测日志](../../.deps/android-build-ascii.log) · [成功构建日志](../../.deps/android-build-with-sdk.log)

另外，用 `New-Item -ItemType Junction` 建立纯 ASCII 临时目录联接 `C:\Users\ztq\AppData\Local\Temp\menu-android-source-4a91b8c0`，目标是工作区内原 `android/`。通过联接执行 `:app:tasks` 和 `:app:assembleDebug --offline` 均成功。Android Studio 可通过此入口打开同一份源码。若该临时入口被系统清理，可在用户可写的纯 ASCII 路径重新创建联接。[原源码构建日志](../../.deps/android-source-alias-build.log)

## 模拟器运行与联通验收

本轮使用 Pixel 7 AVD `MenuSmoke_API36_20261128-015004`、Android 16（API 36）AOSP x86_64 镜像，序列号为 `emulator-5580`。Emulator 以无窗口模式运行并启用 WHPX。以下为本轮实际执行的关键命令。完整顺序和输出见[命令日志](../../.deps/android-device-20261128-015004/commands.log)，环境变量和自动化断言见[验收脚本](../../.deps/android-device-smoke.ps1)。脚本从项目根目录运行，使用本地 SDK、既有后端 JAR 和既有测试数据库，数据库连接凭证取自本地忽略文件。

```powershell
emulator -accel-check
avdmanager create avd -n MenuSmoke_API36_20261128-015004 -k 'system-images;android-36;default;x86_64' --device pixel_7
emulator -avd MenuSmoke_API36_20261128-015004 -port 5580 -accel on -gpu swiftshader -no-window -no-audio -no-snapshot -no-boot-anim -no-metrics
adb -s emulator-5580 shell getprop sys.boot_completed
adb -s emulator-5580 install .deps/smart-menu-android-debug.apk
adb -s emulator-5580 shell am start -W -n com.menuapp.android/.MainActivity
adb -s emulator-5580 shell input keyevent KEYCODE_BACK
adb -s emulator-5580 shell dumpsys activity activities
adb -s emulator-5580 shell am force-stop com.menuapp.android
adb -s emulator-5580 shell am start -W -n com.menuapp.android/.MainActivity
java -jar backend/build/libs/menu-backend-0.1.0.jar
Invoke-WebRequest http://127.0.0.1:18080/health
adb -s emulator-5580 reverse tcp:18080 tcp:18080
adb -s emulator-5580 shell input tap 236 412
adb -s emulator-5580 shell uiautomator dump /sdcard/menu-smoke-ui.xml
adb -s emulator-5580 logcat -d -s ActivityTaskManager AndroidRuntime
```

| 验收项 | 实测结果 | 证据 |
|---|---|---|
| 系统启动及安装 | `sys.boot_completed=1`，ADB 安装返回 `Success` | [Emulator 启动日志](../../.deps/android-device-20261128-015004/emulator.log) · [命令日志](../../.deps/android-device-20261128-015004/commands.log) |
| 首次启动 | `Status: ok`、`LaunchState: COLD`，设备界面显示「智能识别菜单」 | [首启 UI](../../.deps/android-device-20261128-015004/first-start.xml) |
| 退出并重新打开 | 按返回键后 Launcher 恢复到前台。随后强制结束 APP 进程，重新启动得到 `Status: ok` 和 `LaunchState: COLD`，标题正常显示 | [设备日志](../../.deps/android-device-20261128-015004/device-logcat.txt) · [重启 UI](../../.deps/android-device-20261128-015004/restart.xml) |
| APP 访问真实后端 | Spring Boot 监听 Windows 本地 `127.0.0.1:18080`。主机 GET 和模拟器 APP 点击「检查后端连接」均取得 HTTP 200，APP 显示 `{"status":"UP","database":"UP","version":"0.1.0"}` | [后端日志](../../.deps/android-device-20261128-015004/backend.log) · [成功界面](../../.deps/android-device-20261128-015004/health-200.png) · [UI 记录](../../.deps/android-device-20261128-015004/health-200.xml) |
| 后端不可用 | 停止本轮 Spring Boot 进程并再次点击检查，APP 显示「无法连接本地后端，请重试。」 | [失败界面](../../.deps/android-device-20261128-015004/health-unavailable.png) · [UI 记录](../../.deps/android-device-20261128-015004/health-unavailable.xml) |

验收脚本以退出码 0 结束，并记录 `ANDROID ACCEPTANCE: PASS`。本轮专用模拟器和后端进程测试结束后关闭。构建日志、APK、脚本和设备证据保留在项目本地 `.deps/`。本轮新增 Android 工程及本报告，沿用原 JDK、Gradle 和后端依赖，环境变量仅作用于测试或构建进程。
