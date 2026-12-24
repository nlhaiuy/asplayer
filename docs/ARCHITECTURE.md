# asplayer 架构（官方模板对齐审计）

对照 Android 官方推荐架构（Now in Android / Jetpack 指南）审计结果：

| 官方层 | 本项目 | 状态 |
|---|---|---|
| UI 层 Compose + Material 3 | ui/ 单 Activity、edge-to-edge | 对齐 |
| 状态持有 ViewModel + UiState StateFlow (UDF) | Library/Online/Playback ViewModel | 对齐 |
| 导航 Navigation 3 类型安全目的地、多返回栈 | ui/Navigation.kt @Serializable NavKey | 对齐（已是类型安全路由） |
| 数据层 Repository 单一数据源 | data/*Repository | 对齐 |
| 本地持久化 Room + DataStore | OnlineDb / Store | 对齐，旧数据迁移带完成标记 |
| 网络 OkHttp + 类型化序列化 | Http / OnlineClient DTO | 对齐，数字字段容错解析 |
| 分页 Paging 3 RemoteMediator 离线优先 | OnlineRepository pager | 对齐 |
| 图片 Coil（Compose 官方推荐） | SingletonImageLoader | 对齐 |
| 媒体 Media3 MediaSessionService | playback/ | 对齐 |
| 依赖注入 | 手动 AppContainer | 官方轻量方案；Hilt 评估见下 |
| 测试 | 单元测试 CI 运行 | 解析/迁移/导航栈已覆盖 |
| Lint | lint 配置 + lintVitalRelease 随 assembleRelease | 已接入 |

## Hilt 评估（未换）
官方指南：小应用可用手动 DI，Hilt 适合大型/多模块。当前单模块 158 个 Kotlin 文件（app/src，含测试；flavor 源集已无 Kotlin 文件），
AppContainer 已是构造注入、无 service locator 滥用。换 Hilt 需全仓注解改造 +
KSP 处理器，收益（编译期图校验）小于回归风险，且本地无法 Gradle 验证。
结论：保留手动 DI，结构变化时再评估。

## 截图/UI 测试（未接入 CI）
CI 工作流无模拟器步骤，androidTest 无法在现有 CI 运行
（workflow 经 PAT helper 可改，缺的是模拟器运行环境与时长预算）。关键页面以单元测试覆盖逻辑层，
真机清单见发布报告。工作流可改时再加 connectedAndroidTest / 截图测试。
