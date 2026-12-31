# H0a 离线内容底座（#73）

基于 main 0c7414a，新增 core:model 的纯 Kotlin 类型化目录、校验与读取门禁；不新增依赖、权限、联网、存储或 UI。暂以 Kotlin 静态类型为 schema v1 的本地单一数据来源，避免当前阶段新增 JSON 解析依赖；若后续引入 JSON 文件，则须单独实现解析失败/未知字段测试并保留相同门禁。编辑者可根据 [实施手册](women-health-development-plan.md) 审校每条候选，不得直接将草稿设为可发布。

- 17 条 DRAFT 候选，42 个可追溯来源 ID。实际可展示建议为 0。来源日期为既有研究日期，不代表编辑审批或独立临床认证。
- 校验 schema、版本、locale、重复/非法 ID、空文案、HTTPS 来源、引用存在、日期关系；非法目录整体关闭。
- READY_GENERAL 只在明确编辑审批、未到复核日期、适用信息匹配时可手动浏览。DRAFT / WITHDRAWN 及过期不可见；地区依据用户确认（不从语言推断）；无个人数据或风险预测。实际地区专属医疗指引仍不提供。
- 验证不通过、无目录、空目录均返回独立于目录的固定“仅供参考、专业医疗及用药遵医嘱”及通用求助文案。此层不做自动推荐、诊断、分诊、用药调整或病情评估。
- H0b 经用户确认后在对应现有模块接入，绑定固定 notice/help；实际 Android 及读屏验收单独记录。不把本层测试当作 App 危急提示可达性或完整 H0 验收。

Android 官方依据：[离线优先数据层](https://developer.android.com/topic/architecture/data-layer/offline-first)、[架构建议](https://developer.android.com/topic/architecture/recommendations)、[减少权限申请](https://developer.android.com/privacy-and-security/minimize-permission-requests)。将只读目录放在 core:model 中，由未来 UI 通过门禁读取；不向业务模块写入。

## 验证

JVM 测试新增六项测试方法，覆盖候选溯源、审批与到期、缺失/未知 schema、来源与重复、明确适用范围及日期边界。开发环境为只读，未发现 Kotlin/Gradle/Android SDK 可执行工具，未运行编译或测试。应在可写构建环境执行 `./gradlew :core:model:test`，再由 H1 单独执行应用集成与真机验证。对应 C01 核心部分，C02–C12 尚未完成。

2026-12-31 H0 集成：最新 main c0b55af 的 core:model 经 Kotlin 2.2.21 / JVM target 17 编译，26 类 204 项 JUnit 通过（包括 H0a 六项、主题四项）。这不是完整 Gradle 或 Android 验收。
