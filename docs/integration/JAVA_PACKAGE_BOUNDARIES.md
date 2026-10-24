# Java 包与扩展边界

本次整理在 `test` 分支进行。Java 根包使用 `gregtech`，游戏注册命名空间保持 `gt6ce`；二者不是同一个标识。

## 如何选择目录

| 范围 | 位置 | 职责 |
| --- | --- | --- |
| 纯 Java 对外契约 | `core/src/api/java/gregtech/api` | 附属使用的声明、查询、能源和传感器契约；不能依赖游戏或内部实现 |
| 平台对外契约 | `multiversion/src/api/java/gregtech/api` | 必须使用 Minecraft 或加载器类型的扩展契约，由 Stonecutter 生成两版 |
| 内部基础设施 | `core/src/main/java/gregtech/internal` | 材料注册、配方规则、能源计算、库存与结构算法等实现，不进入 SDK |
| 内部平台实现 | `multiversion/src/main/java/gregtech/internal` | 世界、能力、库存、流体、能源网络等适配实现，不进入 SDK |
| 具体游戏内容 | `gregtech.content` 及现有 block、blockentity、item、data、registry 等内容包 | 实际方块、物品、机器、配方和注册数据；不能成为 SDK 的依赖 |
| 平台接线和集成 | platform、client、jei、emi、jade 等包 | 加载器生命周期、客户端和第三方集成；不是对外 SDK |

这里的“内部”表示不承诺给附属稳定使用，不表示所有类都能改成 Java 的包私有：共享源码集和加载器代码仍需要跨包调用。

具体游戏内容当前存在多个历史包，后续整理会另行记录；不能仅把内部类换个包名就宣称整个内容目录已完全统一。

## 依赖约束

- 纯 Java SDK 只能引用自身和 JDK。
- 平台 SDK 可以引用纯 Java SDK、Minecraft 和对应加载器，不能引用 `gregtech.internal` 或具体游戏内容。
- 内部实现实现 SDK 定义的服务契约，在模组初始化时绑定。附属调用公开门面，不负责安装内部服务。
- 内容代码可以使用内部实现与 SDK；不得把具体内容类型放入新的公开方法签名。
- 两个版本共享能共享的逻辑；仅 Minecraft/加载器差异留在 Stonecutter 条件代码或版本目录。

构建中的 `addonApiClosureCheck` 检查编译产物依赖，并使用仅含 SDK 的类路径编译附属样例。它比检查 import 更严格，能发现字段类型、方法签名和泛型里的内部类型泄漏。

## 旧扩展入口

`GregTechMaterialContributor`、`GregTechMachineContributor`、`AddonMachineDefinition`、`AddonMachineLayout` 是已有弃用计划的旧入口。它们继续留在主模组的 `gregtech.api.addon`，不进入正式 SDK；ServiceLoader 仍然加载旧 contributor 类型。新附属使用 `AddonMaterialContributor`、`AddonMachineContributor` 等 SDK 声明。

旧入口的签名仍涉及实现类型，这是显式保留的兼容例外，不应复制到新 API。包名前缀从 `com.gregtech.gregtech` 改为 `gregtech` 本身已打破旧二进制引用，旧附属必须更新导入、服务描述文件并重新编译。此处保留的是迁移后的旧扩展机制，不是旧 JAR 的免修改兼容。

逐类迁移位置见 `PACKAGE_BOUNDARY_TYPES.tsv`。本文件记录边界决策；最终构建与验证进度见 `PACKAGE_BOUNDARY_MIGRATION.md`。
