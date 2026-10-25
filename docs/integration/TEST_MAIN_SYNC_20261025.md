# test 同步 main 与 CI 路径修复

本轮仅更新 test，不将重构合并回 main。继续使用独立工作树 `C:/Dev/GregTech6-package-boundary`，没有通知或修改另一个聊天的工作区。

## 合并范围

- test 基线：`d6945e3f2e95bd082b1532369850b4364e7836f5`。
- GitHub 核实并获取的 main：`4b3db53b7b5eed181fbe23671e334904c2d420d4`。
- 接入 main 的多方块增量结构追踪、区块卸载生命周期处理及对应回归要求。
- 接入矿粉／筛粉／溜槽／磁选／浆液回收／砧台目标和分数单位冶炼等源码对齐改动。
- 对新增源码、导入、工具及反射引用应用 test 的 gregtech 包名与 internal/content 归属。38 个冲突路径包含 Git 目录移动提示；真实内容冲突采用包名归一后的三方合并，不以一侧覆盖整个文件。
- 保留 main 的功能和回归检查；未修改游戏资源命名空间，未删除失败检查。

## 原 Actions 失败原因

运行 `40131573223` 的两个构建都在 `:core:radiationConsumableContracts` 失败：测试仍读取 `multiversion/src/main/java/gregtech/item/RadawayItem.java`，迁移后的实际路径是 `gregtech/content/item/RadawayItem.java`。

上一轮本地选择的契约检查没有覆盖该任务，因此本地构建通过不代表完整 CI 通过。本轮修正测试中的相对路径，并执行与 CI 相同的 `:core:check` 和双版 `build`，不跳过检查。

## 验证

- Java 17 启动下，`:verifyStonecutterSources :core:check :core:addonApiJar`、Forge／NeoForge `build` 和 `sourcePolicyCheck` 全部通过：8 分 49 秒，200 个任务。使用已有同版本 EMI 本地缓存，未跳过检查。
- Radaway 原失败任务通过 138 项检查；SDK 独立样例与闭包通过，两版仍各 156 个 API 编译类。
- 与 Actions 相同的 Python 语言／资源测试 131 项通过；491 个 Reliable EMI 分类与沉积世界生成注册检查通过。
- 两版最终 JAR 验包通过，包含相同的 1049 个当前 core 类；元数据、Mixin/refmap、当前平台字节码、资源命名空间与 CRC 通过。
- 完整日志：`work/test-main-ci-build.log`、`work/ci-python-checks.log`；验包回执：`work/test-main-artifacts.json`。

以上为本地证据。远端 Actions 成功后才报告远端通过。编译与自动检查均不等于客户端或旧存档验收。

## 第二次同步与 1.21.1 交付

合并 main `2bc693d2d`（包括结构认领表及后续修正），保持 test 包名与接口边界。适配新增 StructureClaimTable、PhysicalItemMass、ProgressSources 内部包名；同步新增 API 文档校验的类型分类和双语目录。NeoForge 1.21.1 完整 build 成功（14m42s，176 任务），含 core:check、源码边界、API 文档、SDK 样例及旧声明客户端编译；验包通过 1052 个当前共享类。日志 work/test-neo-latest-complete.log，验包回执 work/test-neo-delivery-artifact.json。未运行游戏，Forge 本批未构建。
