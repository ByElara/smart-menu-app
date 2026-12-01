# 本地与云端 API 凭证管理 V0.1

本轮交付 Windows 启动与凭证脚本。PR #10 已按普通 Merge Commit 合入 `main`，合并提交为 [`741d1c7be7a8b1d6cd5a10b1c9715e15c878d16b`](https://github.com/ByElara/smart-menu-app/commit/741d1c7be7a8b1d6cd5a10b1c9715e15c878d16b)，合并树与获批的 `047ed8d7a7d4538c1a3a85adec2ea15dfbc11c03` 文件树一致。凭证管理分支从该提交建立。Android、业务代码、Flyway V10 和 Qwen Provider 均沿用该基线。[PR #10](https://github.com/ByElara/smart-menu-app/pull/10)

## 在 Windows 首次配置

从仓库根目录打开 PowerShell 7（`pwsh`），使用将来运行后端的同一个 Windows 用户。执行：

```powershell
pwsh -NoProfile -File .\scripts\windows\setup-qwen-credential.ps1
pwsh -NoProfile -File .\scripts\windows\test-qwen-credential.ps1
```

第一条命令会隐藏输入，操作者将已保存的完整 Key 粘贴到提示框并回车。成功返回 `Credential configured`。第二条只检查 Windows 能否读取条目及其数据大小，成功返回 `Credential available`。检查不解码 Key，也不验证百炼 API 的远程授权。

保存位置在「控制面板 → 凭据管理器 → Windows 凭据 → 普通凭据」，目标名 `SmartMenuApp/DASHSCOPE_API_KEY`。凭证使用 `CRED_TYPE_GENERIC` 与 `CRED_PERSIST_LOCAL_MACHINE`，对当前 Windows 用户在本机后续登录会话持久化。脚本调用 Windows 的 `CredWriteW`、`CredReadW`、`CredDeleteW` 和 `CredFree`，运行无需额外凭证模块。[Microsoft CREDENTIALW](https://learn.microsoft.com/en-us/windows/win32/api/wincred/ns-wincred-credentialw) · [CredReadW](https://learn.microsoft.com/en-us/windows/win32/api/wincred/nf-wincred-credreadw) · [CredFree](https://learn.microsoft.com/en-us/windows/win32/api/wincred/nf-wincred-credfree)

## 后端日常启动

启动 PostgreSQL 并确认开发 JAR 已构建。默认监听本机端口 `18091`。在仓库根目录执行：

```powershell
pwsh -NoProfile -File .\scripts\windows\run-backend-local.ps1
```

默认语义关闭，启动器跳过 Windows 凭证查询，并从 Java 的继承环境中移除已有百炼 Key 和图片许可名单。另开终端运行 `Invoke-RestMethod http://127.0.0.1:18091/health` 核对服务与数据库均为 `UP`。

获准启用语义时，使用 `-EnableSemantic`，启动器自动读取已保存凭证，后续启动无需重复输入。真实单页调用仍需负责人另行明确批准，并按联调准备文档仅配置已批准图片哈希。此时由 Android 导入和识别操作触发原流程。[单页调用范围和验收](19-qwen-live-api-smoke-test-v0.1.md)

```powershell
pwsh -NoProfile -File .\scripts\windows\run-backend-local.ps1 -EnableSemantic
```

启动器检查 Java 可执行文件、开发 JAR 和数据库的本机端口。Java 使用 `-JavaPath`、`JAVA_HOME`、`PATH` 或现有开发 JDK 21。端口可用 `-Port` 更改，替代 JAR 可用 `-JarPath`。数据库默认使用 `127.0.0.1:55432/menu_qwen_live_call_20261201`，也可覆盖 `MENU_DB_URL`、`MENU_DB_USER` 和 `MENU_DB_PASSWORD`。如已存在项目的本地 `.deps/bootstrap-db.password` 和 `.deps/central-local-session.json`，启动器沿用它们提供的数据库口令及开发身份，这两个本地文件的用途保持不变。识别图片的默认本地目录为 `.deps/local-backend-objects`。

## 更新或移除本机 Key

- **更新**。重新运行 `setup-qwen-credential.ps1`，确认替换后在隐藏提示中输入新 Key。退出当前已启动的后端，再以 `-EnableSemantic` 重新启动，Java 进程才会读取新值。
- **删除**。运行 `pwsh -NoProfile -File .\scripts\windows\remove-qwen-credential.ps1`。选择 `y` 并键入 `DELETE` 后，脚本删除当前用户的该条普通凭证。已启动的后端需退出才能结束旧环境变量的使用。远端 Key 的撤销在百炼控制台单独办理。

## 本地与云端的统一配置

| 环境变量 | 本轮 Windows 启动值与云端合同 |
|---|---|
| `DASHSCOPE_API_KEY` | 仅启用语义时将 Windows 条目注入 Java 子进程。未来云端由平台密钥管理服务或运行时安全环境变量注入同名变量。 |
| `DASHSCOPE_BASE_URL` | `https://ws-qgyefay4nu4luni2.cn-beijing.maas.aliyuncs.com/compatible-mode/v1` |
| `MENU_SEMANTIC_MODEL` | `qwen3.7-flash-2026-07-15` |
| `MENU_SEMANTIC_TIMEOUT_SECONDS` | `30` |
| `MENU_SEMANTIC_MAX_OUTPUT_TOKENS` | `1500` |
| `MENU_SEMANTIC_ENABLED` | 默认 `false`。本机明确加 `-EnableSemantic` 才启用。 |
| `MENU_SEMANTIC_ALLOWED_SHA256` | 沿用 Provider 的获批图片许可名单。默认启动去掉继承的许可名单。 |

后端在两种环境中读取同一组环境变量。部署云端可直接从运行时注入，业务代码可沿用。本轮尚未创建或购买云资源。

## 凭证边界与故障处理

- Key 不进入命令行、普通配置、`.env`、Gradle、Git、GitHub Actions、APK、HTTP 返回或 Docker 镜像。启动器为 Java 单独构造环境，不修改当前用户或系统的环境变量。启动后立即移除启动器中保存的子进程环境副本，Java 进程退出后其环境失效。
- 原生写入使用 `SecureString`，完成后清零并释放临时非托管缓冲。读取缓冲尽快清零并用 `CredFree` 释放。注入 Java 环境必须短暂使用托管字符串，启动器会移除引用，.NET 无法保证立刻擦除对应内存。具有本机高权限或同账户调试权限的进程可访问运行中的进程环境。
- `Credential not found` 时，在运行后端的同一 Windows 用户下执行首次配置，再检查。若退出码提示数据无效，重新配置完整 Key。若出现 Windows 登录会话错误，使用已登录的当前用户启动脚本。
- `Java was not found` 或 `Backend JAR was not found` 时，核对 JDK 21 路径与 `backend/build/libs/menu-backend-0.1.0.jar`。可从仓库根目录运行 `backend\gradlew.bat -p backend bootJar --offline` 构建。数据库不可达时，检查 Docker PostgreSQL 已启动、本机 JDBC 地址正确且 `18091` 可用。`/health` 驱动实际 JDBC 检查。

## 免费验证与归档

| 验证 | 实际结果 |
|---|---|
| PowerShell 语法与原生凭证 | 6 个脚本通过语法解析。随机独立虚构条目写入、读取、子进程收到预期值、清理及删除均通过。 |
| 正式条目存在性 | 本次执行账户返回 `Credential not found`。检查仅查看条目状态，首次配置留给操作者在本机完成。 |
| Java 默认启动与失败 | 使用虚构的继承值运行 Java 探针，确认子进程语义为 `false`，继承的 Key 和许可名单均被移除，模型、URL、超时与输出上限正确。损坏 JAR 的启动失败正确返回退出码。 |
| 后端构建与 PostgreSQL | 开发 JAR 构建成功。后端 38 项测试全部通过，0 失败、0 跳过。独立空库 Flyway V1–V10 全部成功，`SELECT 1` 返回 `1`。 |
| 实际本地启动 | 使用新启动器在 `18093` 启动真实 Spring Boot JAR，语义保持关闭。`/health` 返回 `status=UP`、`database=UP`。Java 命令行与日志扫描通过。测试结束后已停止该实例。 |
| Android 与真实服务 | 本轮未重建 APK。核对既有 Debug 归档哈希并扫描 DEX，无百炼凭证配置标记。真实模型调用与费用均为零。 |

可复现的凭证 API 回归命令为 `pwsh -NoProfile -NonInteractive -File scripts/windows/test-qwen-credential-native.ps1`。仅操作随机虚构条目。当前已通过脚本验收前测试，真实 Key 写入及真实 API 联调仍分开记录。[本轮预发行及测试证据](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-01-qwen-credential-management-v0.1)

| 附件 | SHA-256 |
|---|---|
| `smart-menu-qwen-credential-management-v0.1-evidence.zip` | `25e142ef29286f60840b53d65200e809c262713ce58316da55bafa4358ea2af4` |
