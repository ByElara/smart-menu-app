# 本地 PaddleOCR V0.1 验收

验证日期为 2026-11-30（北京时间）。开发基线为 [PR #6 的合并提交 `4d8b7af`](https://github.com/ByElara/smart-menu-app/commit/4d8b7af5f3d1fc3f59a23c97253d3b75e888f524)。本轮验证个人演示用的 Android 菜单识别闭环，使用两张新生成的合成图片。

## 本地安装与运行

实际安装组合为 Windows x64、隔离 Python 3.12.10、PaddleOCR 3.7.0、PaddleX 3.7.0、PaddlePaddle 3.2.0 CPU。模型为 `PP-OCRv6_medium_det` 和 `PP-OCRv6_medium_rec`，实测使用 4 个 CPU 线程。依赖和模型权重均保存于项目忽略的本地目录。权重下载完成后进行本地推理，云 OCR 费用为零。[官方模型文档](https://www.paddleocr.ai/latest/en/version3.x/pipeline_usage/OCR.html) · [CPU 安装指南](https://www.paddleocr.ai/latest/en/quick_start.html)

在项目根目录使用 [固定依赖清单](../../scripts/ocr/requirements-local.txt)复建虚拟环境。当前电脑通过安装在 `.deps` 的 uv 0.10.0 获取 Python 3.12.10，系统 Python 保持 3.14。

```powershell
$ocrRoot = Join-Path (Get-Location) '.deps/paddleocr-local-v01'
$env:UV_PYTHON_INSTALL_DIR = Join-Path $ocrRoot 'python-runtime'
$env:UV_CACHE_DIR = Join-Path $ocrRoot 'uv-cache'
python -m pip install --no-deps --target (Join-Path $ocrRoot 'uv-tools') 'uv==0.10.0'
$uv = (Get-ChildItem (Join-Path $ocrRoot 'uv-tools') -Recurse -Filter uv.exe | Select-Object -First 1).FullName
& $uv python install 3.12.10
& $uv venv --python 3.12.10 (Join-Path $ocrRoot 'venv')
$ocrPy = Join-Path $ocrRoot 'venv/Scripts/python.exe'
& $uv pip sync --python $ocrPy scripts/ocr/requirements-local.txt
& $ocrPy scripts/ocr/generate_local_samples.py
```

Windows 上通过 ASCII 路径访问模型缓存。因为 Paddle 的原生加载器在当前版本无法打开中文路径中的 `inference.json`，本次用 `New-Item -ItemType Junction` 将一个 ASCII 临时路径连接到 `$ocrRoot`。启动参数的 `--cache-dir` 指向该路径下的 `models`。

```powershell
$ocrAsciiPath = Join-Path ([IO.Path]::GetTempPath()) 'menu-paddle-ocr-v01'
if (-not (Test-Path $ocrAsciiPath)) {
    New-Item -ItemType Junction -Path $ocrAsciiPath -Target $ocrRoot
}
& $ocrPy scripts/ocr/local_service.py --cache-dir (Join-Path $ocrAsciiPath 'models')
& $ocrPy scripts/ocr/check_local_samples.py
```

第一个命令持续运行服务，在另一个终端执行第二个命令。服务监听 `127.0.0.1:18081`。首次启动需要下载权重。测量用的首次可用启动约 88 秒，其中包括识别模型下载和加载。

沿用后端本地会话、图片存储与数据库配置，启用 `SPRING_PROFILES_ACTIVE=local-menu,ocr-paddle` 及 `MENU_RECOGNITION_ENABLED=true`。Python 与后端默认模型均为 medium，可用 `--model small` 和 `MENU_PADDLE_OCR_MODEL=small` 同步切换。夹具继续使用独立的 `ocr-fixtures` 配置，同时启用两者时后端拒绝启动。真实 Provider 故障按原任务失败或重试路径处理。Android Debug 连接模拟器端口 18080。本轮宿主 18080 已被此前演示占用，因此用 `adb reverse tcp:18080 tcp:18082` 指向本轮 Spring Boot 服务。

## 两张合成菜单的实际推理

Python 仅对上传字节做解码、方向校正、缩放和文字推理。响应包含原文、置信度、原图尺寸与页码、原图四点像素坐标以及原图和预览两套归一化坐标。后端校验任务、页、原图哈希和模型标识，保留完整响应，继续用现有菜单几何算法和人工校对流程。原始证据坐标对应文件本身，配对使用纠正方向后的预览坐标。

| 图片 | 尺寸与方向 | 实际结果 | 实测模型耗时 |
|---|---|---|---|
| `01-two-columns.png` | 原图 2160 × 1280，推理前缩至 1920 × 1138 | 12 个文字区域，11 项正文与独立绘制位置吻合。识别到「红烧排骨」「38元/份」「凉拌黄瓜」「12元/份」「清炒时蔬」等 | 20.472 秒 |
| `02-options-exif6.jpg` | 原图 1120 × 1500，EXIF 6，预览 1500 × 1120 | 13 个文字区域，12 项正文与独立绘制位置吻合。识别到「酸菜鱼」「68元/斤」「小份」「大份」「双人套餐」「88元/套」「加料：煎蛋加3元」等 | 24.586 秒 |

原图四点坐标样例以左上为原点。第 1 页「红烧排骨」为 `(77.625,265.448) (282.375,265.448) (282.375,337.434) (77.625,337.434)`，置信度约 0.9999。第 2 页「68元/斤」为 `(236,545) (236,383) (293,383) (293,545)`，置信度约 1.0000。第 2 页坐标顺序反映预览到 EXIF 原图的逆变换。全量输出见验收证据。

该批测量两页请求总耗时 47.03 秒，OCR 进程累计 CPU 时间增加 167.22 秒。测前驻留内存约 548.4 MiB，测后约 614.0 MiB，进程峰值约 1743.0 MiB。机器报告 24 个逻辑处理器。模型置信度和合成样本检查计数用于确认引擎与坐标转换已运行，真实商家菜单准确率仍未评估。

## Android 与服务端闭环

- Pixel 7 Android 16 模拟器从图库导入这两张文件。Spring Boot 通过真实 `paddleocr-local` Provider 完成两页，PostgreSQL 持久化 12、13 个文字区域及各自的置信度和完整响应。此次两页在后台的模型耗时分别为 17.772 和 20.394 秒。
- 在原校对页核对双栏价格关系。红烧排骨关联 38 元/份，凉拌黄瓜关联 12 元/份。旋转页关联酸菜鱼 68 元/斤、手工饺子小份 18 元和大份 28 元，以及双人套餐 88 元/套。套餐组成与加料文字保留为关系候选。
- 人工确认入库红烧排骨和清炒时蔬。数据库读回红烧排骨 3800 分，清炒时蔬为 `draft`、参考价为 SQL `NULL`。两个菜品均关联同一识别任务。提交前中央菜单为空。
- 后端 21 项通过，含原识别流程回归。Python 坐标测试 2 项通过。Android Debug 构建成功，Release Lint 为 0 错误、10 条基线警告。独立演示库从空库迁移到 Flyway V8。本轮沿用 V1–V8，未新增迁移。

Demo 使用 medium，实际两页均在现有单页时限内完成。演示前建议启动服务并预热，首次下载模型会影响启动时间。合成页标题有时会成为额外待校对候选，本次两条标题均未入库。独立销售单位、套餐替换、生产连接与真实样本授权保持原阶段边界。

## 归档

[预发行交付](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-11-30-paddleocr-local-v0.1)包含 5 张模拟器截图、合成图片、OCR 原始响应、配对记录、日志和无本地联调凭据的 Debug APK。实际模拟器联调用独立的本地构建。模型权重、虚拟环境和未授权商家资料保留在本机。

| 附件 | SHA-256 |
|---|---|
| `smart-menu-paddleocr-v0.1-archive-debug.apk` | `4a1ff2fa1650b7a5528a06a1da658d61e1d7aaa74813f4bf27cfd2a79ce53729` |
| `smart-menu-paddleocr-v0.1-evidence.zip` | `3809459b02cb5c2a88bade979bc818c490d5deef273565fd0bd4e06cc43035b0` |

## PR #7 验收前复核

- 核对 [实现提交 `25e1ea5`](https://github.com/ByElara/smart-menu-app/commit/25e1ea505c781a165b470281d37b1f7fa3a4dce8) 与 `main` 的差异，共 17 个文件。PaddleOCR 仅在 `local-menu` 与 `ocr-paddle` 同时启用且未启用生产 Profile 时注册，通过回环地址发起识别。Fixture 使用独立的 `ocr-fixtures` 配置。两者同时配置时启动失败，识别错误进入原任务失败或重试流程。本次差异未改动 Flyway、Menu Schema、人工确认与中央菜单保存逻辑。
- 上述后端、Python、Android 构建与 Lint、迁移和模拟器结果均来自本机执行，复核沿用当时的日志和截图。GitHub API 显示当前仓库有 0 个 Actions 工作流，实现提交有 0 条 Actions 运行、0 条 Check Run 和 0 条提交状态记录。[GitHub Actions](https://github.com/ByElara/smart-menu-app/actions)
- 从 GitHub 重新下载 Debug APK 和证据 ZIP。两份附件的 SHA-256 均与上表一致，ZIP 完整性与内部 18 个归档文件的 SHA-256 均通过核对。预发行标签仍指向实现提交。[PR #7](https://github.com/ByElara/smart-menu-app/pull/7) 等待负责人验收。
