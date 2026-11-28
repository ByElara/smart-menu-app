# 智能识别菜单 APP

面向小餐馆商家的 Android 应用。商家拍摄或导入菜单图片，校对识别结果并整理中央菜单，后续通过美团外卖适配器发布。

## 当前进度

Android 使用 Kotlin 和 Jetpack Compose，后端使用 Kotlin、Spring Boot、PostgreSQL 和 Flyway。已验证中央菜单、多图采集、导入恢复以及使用标注夹具的识别任务和人工校对流程。真实 OCR 服务及美团外卖发布尚待联调。

GitHub 的 `main` 和 Releases 是项目正式主档案。[项目状态](PROJECT_STATUS.md)记录当前研发进度与验收边界，[变更日志](CHANGELOG.md)按阶段记录源码提交和交付结果。

## 从哪里开始

- [Android 工程](android/) 和 [后端工程](backend/)
- [工程启动与本地数据库](docs/engineering/07-development-bootstrap.md) 和 [Android 环境验收](docs/engineering/10-android-environment-verification.md)
- [产品需求](项目资料/智能识别菜单APP_立项与完整PRD_V1.0.md)、[交互原型](项目资料/智能菜单APP_交互原型_V1.0.html) 和 [Menu Schema V1.0](docs/data/menu-schema-v1.0.md)
- [识别与人工校对交付报告](docs/engineering/13-ai-menu-recognition-and-review.md) 和 [交付版本总索引](交付资料库/项目交付版本总索引.md)
- [GitHub Releases](https://github.com/ByElara/smart-menu-app/releases) 提供归档 APK 和历轮验收材料下载。
