# 智能识别菜单 APP

小餐馆商家可以拍照或导入多页菜单，核对识别出的菜名、规格和价格，保存到中央菜单。**V1.1** 面向美团外卖、淘宝闪购和京东秒送，目标是生成供商家人工参考的商品文件。目前流程走到导出前检查，未接入平台直发。

**阶段四 · A08 已验收并合入 main，下一项为 A09 文件生成。** [状态与证据](PROJECT_STATUS.md) · [文档总导航](docs/README.md) · [版本变更](CHANGELOG.md)

## 已能完成的操作

1. 支持多图导入和恢复上传。启用本地 PaddleOCR 后可提取文字，商家可回查来源、校对并分批保存。
2. 管理多份菜单、分类、SKU、套餐、加料和图片，复制或删除菜单。缺价可保留为空。
3. 从当前菜单选品，按范围临时调价、恢复中央价、查看待处理项。平台操作不回写中央价。

**Qwen 语义识别默认关闭**（`MENU_SEMANTIC_ENABLED=false`），默认使用本地规则整理候选。仅在获得 OCR 文本外发授权、配置好模型服务和凭证并显式启用后，才可对通过样本哈希授权校验的本地 PaddleOCR 实测结果调用 Qwen。

## 从哪里开始

| 目的 | 入口 |
| --- | --- |
| 看产品 | [V1.1 PRD](https://github.com/ByElara/smart-menu-app/blob/e16dc42bd1e715371690a7ed673a0af5940c1f16/docs/product/v1.1-reviewed/01_完整PRD.md) · [原型](https://github.com/ByElara/smart-menu-app/blob/e16dc42bd1e715371690a7ed673a0af5940c1f16/docs/product/v1.1-reviewed/prototype/智能菜单APP_交互原型_V1.1.html) · [导出契约](https://github.com/ByElara/smart-menu-app/blob/e16dc42bd1e715371690a7ed673a0af5940c1f16/docs/product/v1.1-reviewed/03_数据与导出契约.md)。资料在开放草稿 [#23](https://github.com/ByElara/smart-menu-app/pull/23)，禁止采用已撤回的 #22 |
| 跑工程 | [Android](android/) 使用 Kotlin 与 Jetpack Compose，[后端](backend/) 使用 Kotlin、Spring Boot、PostgreSQL 和 Flyway。见[启动说明](docs/engineering/07-development-bootstrap.md)、[本地 OCR](scripts/ocr/) |
| 查验证 | [测试资料](docs/testing/) · [A12 真机](docs/engineering/30-v11-a12-qwen-diagnostics.md) · [A08 模拟器](docs/engineering/31-v11-a08-platform-adaptation.md) |
| 查交付 | [交付总索引](交付资料库/项目交付版本总索引.md) · [APK 与预发行附件](https://github.com/ByElara/smart-menu-app/releases) |
| 接续工作 | [目录地图](docs/repository/REPOSITORY_MAP.md) · [PR 和分支](docs/repository/PR_BRANCH_INDEX.md) · [协作规则](AGENTS.md) |

仓库长期保持 Public。凭证、真实原图、OCR 原文和联调包不得提交到公开仓库。
