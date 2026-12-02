# 菜品与套餐批量加入分类 V0.1

2026-12-02（北京时间），Android 验收版本。

## 使用流程

- 在中央菜单打开「批量分类」，勾选菜品或套餐，再点「加入分类」并选择已有分类。
- 也可在「分类管理」的目标分类下点「添加菜品」，勾选后直接加入。列表可通过搜索和现有分类筛选。
- 新分类与已有分类同时展示和计数。单品编辑中的「主分类」沿用原分类输入，批量添加的分类在商品详情可查。

## 数据与验证

- Flyway V12 增加同门店、同菜单范围内的商品分类关系。旧的 `product.category_id` 继续作为主分类读写，新关系支持多分类。分类筛选、分类数量、商品详情及中央菜单修订均覆盖完整分类关系。
- 批量提交在一个事务中校验全部商品。重复添加返回已归类数量，商品及组合套餐仍使用原有记录。
- 后端 51 项通过。新增回归覆盖同批加入菜品和套餐、两类筛选、历史主分类保留、分类计数、修订快照和无效请求回滚。
- Android 16 真机使用合成菜和已配置的合成套餐，验证一次选择 2 项并加入新分类，两项在原分类和新分类均可查询，重复请求新增 0 项。合成测试完成后切回原验收库，保留 86 道中央菜品。
- 归档 Debug APK 为 `0.1.0`（`versionCode=1`），SHA-256 为 `2218acb19b047a493be5d3d4f486b7fceb578e32b64991a81cb787c2fb8217e6`。归档包不携带本地会话，真机联调使用本地安装包。
- 原始交付以 [PR #17](https://github.com/ByElara/smart-menu-app/pull/17) 的提交 `585e162` 为基线。原预发行及附件对应 PR #18 的历史交付提交 `294d22e`。项目负责人验收和平台分类映射待分阶段推进。[历史预发行](https://github.com/ByElara/smart-menu-app/releases/tag/delivery/2026-12-02-bulk-product-categories-v0.1)

## 主线整合与验收准备

2026-12-02（北京时间）。[PR #18](https://github.com/ByElara/smart-menu-app/pull/18) 的原分支 `codex/bulk-product-categories-v0.1` 通过普通 merge 整合主线 [`cacb25a`](https://github.com/ByElara/smart-menu-app/commit/cacb25ac040f653e02b7e79636ecba9dec3d5f10)，整合提交为 `b4db4af336113750270057c4ef6129b0dc0b8df0`。相对于该主线，PR 仅包含多分类功能、Flyway V12、测试和验收文档。PR #17 的 P1、P2 随主线完整保留。

### 后端与构建

- 本轮后端完整测试 **58 项通过、0 失败、0 跳过**，其中 37 项为 `MenuIntegrationTest`。首次整合运行有 1 项旧测试失败，原因是它假定外部租户的目录为空，而本轮新增夹具建立了有效的外部商品。将断言改为验证外部门店或租户看不到当前门店的商品，并用新空库完整复跑通过。
- 隔离合成空库 `menu_central_it_pr18_integrated_final_20261202` 成功应用 Flyway V1–V12。分类回归验证普通菜与套餐一次加入、同菜多分类、保持原主分类、筛选、计数、详情、修订快照、套餐组成保留、重复添加新增 0 和无效请求整批回滚。
- 本轮离线 Android `:app:assembleDebug` 构建成功。`com.menuapp.android` 的 `versionName=0.1.0`，`versionCode=1`，本地开发会话字段为空。APK SHA-256 为 `b995249a9fda769aaac7ae6de1aabd81033cd8deaefcaa664862287fe80408c3`。真机分类结果引用上节原 Android 16 合成数据验收，本轮未重新执行设备流程。
- 本轮千问和云 OCR 调用均为 0，沿用 PR #17 已合并的 OCR 复验证据。

### 批量分类权限负例

| 场景 | 实际结果 | 写入核对 |
|---|---|---|
| 同批提交本店商品和其他商家的有效商品 | HTTP 400。响应与使用不存在的商品 ID 一致，无外部商品名称或 ID | 分类关系、商品行和菜单修订均无变化，合法商品也未部分写入 |
| 用当前门店商品请求加入同商家另一门店的有效分类 | HTTP 404，`MENU_RECORD_NOT_FOUND` | 分类关系、商品行和菜单修订均无变化 |
| 现有只读角色调用批量加入接口 | HTTP 403，`MENU_READ_ONLY`。此前可正常读取分类 | 分类关系、商品行和菜单修订均无变化 |

### 原 86 道商品

- 在 `READ ONLY` 事务中检查原验收库 `menu_camera_review_features`（V12），与历史 V11 副本 `menu_camera_category_membership` 对照。两库均为 86 个商品，商品 ID 和逐商品主分类指纹一致。这批商品的主分类均为空。
- 原验收库测试前后指纹一致，现有 5 条分类关系全部保留，与最新修订快照逐条一致。重复商品 ID、重复有效商品名、重复分类关系及同菜单范围错误关联均为 0。
- 两个库的套餐及组成记录均为 0，因此原 86 道商品中没有存量套餐关系可对照。当前隔离集成测试已验证套餐批量分类后组成详情保持一致。

本机原始结果见 `.deps/pr18-integrated-backend-final.log`、`.deps/pr18-integrated-android-debug.log`、PR #18 工作副本的 `backend/build/test-results/test/`，以及 `.deps/pr18-final-validation/` 内的只读前后快照和最新修订比对。负责人最终验收及合并决定待处理。
