# GTNHServerLocalization 开发约定

## 职责与事实入口
- 独立Minecraft1.7.10/Forge服务端本地化Mod，当前声明1.3.0，维护目标GTNH2.9.0正式版；没有Core或GT5U显式编译依赖，也没有测试维度或共享testlab包。
- 先读README、DEVELOPMENT及本次相关实现。入口 `ServerLocalization` 在物理服务端的preInit/postInit加载语言，聊天发送前由服务端Mixin解析翻译组件；客户端保留自身语言。
- `dependencies.gradle`、`gradle.properties`、`build.gradle.kts`决定编译事实。整包中的GT5U版本与本地参考源码分别核对，相邻版本源码只能旁证。

## 机制与兼容边界
- 加载顺序为原版、模组、TxLoader、GT配置、可选IC2、外部覆盖；来源选择和注入时点不能用旧“GT总在最后”的假设替代。
- 模组语言可跨assets命名空间；IC2 properties有专门前缀规则。本仓没有自己的lang键值对，不套中英语言键一一对应检查。
- 语言表及可用fallback表需要一致注入；普通数值占位符与外部规则的显式索引、精度分开处理。核对实际调用参数，保留聊天组件结构与客户端边界。
- 外部覆盖使用原始快照及expected守卫；默认文件只在初建规则目录时导出，不覆盖用户规则。修改加载、缓存和网络行为时保护已有配置，失败不能阻断其余有效来源。

## 验证与交付
- `.\gradlew.bat localizationRegressionTest`执行现有离线JavaExec回归；`check`已包含它，`build`带相应检查。它使用真实MC类但没有启动服务端世界，不能当作多人或当前整包验收。
- 目标字节码为Java8，构建JVM和测试Java26的要求分别看DEVELOPMENT和Gradle配置。不以“目标Java8”要求整个构建只用JDK8。
- 需要整包验证时才使用隔离服务端及明确的输入/配置；没有测试维度则不编造OP2命令、共享bundle或Core依赖。历史1.2.1/1.3.0证据保持原版本范围。
- 保留既有改动与当前分支。构建成功不自动提交、打Tag或发布；逐项遵循本次授权，不修改本地exclude掩盖未跟踪文件，不伪造clean状态。

## 记录与技能
- 当前机制入口为 `plan/sum/当前实现与验证边界.md`、`plan/method/语言加载与注入.md`；冻结历史稿不覆盖现行事实。按主题修正，不追加清理和交付流水。
- 使用 /gtnh-build-delivery 完成获准的构建与交付；本仓没有Core前置，不因附件惯例虚构Core依赖。使用 /gtnh-docs-sync 维护实际变化的说明与索引，公开站点范围须另核登记。
- 外部API或Mixin问题使用 /gtnh-api-core；有资源制作需求才使用 /gtnh-assets。实机验证可使用 /gtnh-testlab 的独立项目分支，不导入四核心专用协议。
- 跨项目宗旨、新技能及审阅入口见 `../开发基线校准/README.md`。AGENTS给常驻摘要、边界与任务入口，技能给详细步骤。

