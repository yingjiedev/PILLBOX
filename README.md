# 有时

「有时」是一款中文 Android 应用，把优思悦服药提醒、经期与症状记录、专注计时放在一起。

[下载 Android 安装包](https://github.com/yingjiedev/PILLBOX/releases/latest) · 支持 Android 8.0 及以上。正式版与调试版独立保存数据，安装正式版不会迁移调试版记录。

正式版启动时会自动检查更新，发现兼容的新版本时在「今日」提示。也可在「今日 → 设置 → 关于有时 → 应用更新」手动检查。发布与镜像配置见 [Android 应用内更新](docs/android-updates.md)。

| 页面 | 首版功能 |
| --- | --- |
| 今日 | 查看今日药片、提醒时间、经期摘要和专注时长。点「＋」选择补记日期、记录经期或填写症状，点周历可查看当天的药盒。 |
| 药盒 | 根据用户设置显示当前 28 粒药板和每日服药日期，区分活性片和安慰剂，支持补记、更正与换板。点今日页的铃铛或药盒的提醒入口可进入提醒设置，按月查看服药记录时可跨板查看详情。 |
| 经期 | 在周历或月历上记录出血日期、痛经、情绪、精力与睡眠。按月回顾实际记录，单独显示出血日期估算及其依据和不确定性。 |
| 专注 | 自定义计时，可暂停、继续、结束并计入或确认放弃，在「专注回顾」按周展开每天的记录，或按月点选日期查看明细。点记录右侧的「···」可更正或删除。跨午夜的会话计入开始日。 |

药盒、经期和专注分别保存记录。读取失败时，可在今日页或对应页面重试，其他模块仍可使用。保存、删除或清除失败时，请在退出前点相应的重试按钮，无需重新打卡或录入。应用进程结束后，未写入本机的操作会丢失。

## 首版范围

- 采用四栏底部导航。今日页以服药卡为主，经期页以月历和状态快记为主。参考图中的药板按实际 28 粒绘制，月历按真实日期和星期生成。
- 首版优先支持离线使用，无需注册。服药、经期和专注记录保存在设备上，用户可清除记录。服药通知默认使用通用措辞。
- 服药计划由用户设置。漏记时可补记，涉及漏服、补服和用药调整时提示查阅当地药品说明书或咨询药师。经期页面记录出血与症状，激素趋势、排卵推断和结合周期的专注建议留待后续评估。
- 目标平台和技术栈：Android 首发（API 26+），Kotlin + Jetpack Compose。

## 开发

页面布局、配色、字号、交互状态和模拟器验收见 [前端设计规范](docs/design/frontend.md)。

技术选型、目录布局、依赖清单与验证结果见 [技术方案](docs/architecture.md)。
本地库表结构、迁移策略与清除流程见 [本地存储与隐私默认](docs/storage.md)。故障恢复和月度回顾的测试范围见 [模拟器验收记录](docs/acceptance/health-recovery.md)。快速记录、提醒投递和锁屏计时见 [M6 验收记录](docs/acceptance/daily-interactions-reliability.md)。

### 本地启动

需要 JDK 17 与 Android SDK（Platform 36 + Build-Tools 36），
并在 `local.properties` 中配置 `sdk.dir`。

```bash
./gradlew :app:assembleDebug     # 构建调试包
./gradlew :app:installDebug      # 安装到已连接的设备或模拟器
```

启动后底部为「今日、药盒、经期、专注」四个入口。

开发顺序、依赖关系与验收条件见 [Issue 规划](docs/issue-plan.md)。跨模块的日期规则、记录标识、存储与时钟边界、今日页接口见 [跨模块约定](docs/module-contracts.md)，可接线的样例见 [合成数据与期望值](docs/test-scenarios.md)。首版真机验收使用 [验收清单](docs/acceptance/checklist.md) 与 [合成数据](docs/acceptance/synthetic-data.md)，结果记入 [Android 发布记录](docs/release-record.md)。进度在 GitHub 跟踪，见 [产品路线图](https://github.com/yingjiedev/PILLBOX/issues/1) 和 [里程碑](https://github.com/yingjiedev/PILLBOX/milestones)。

## 协议

本项目采用 GNU General Public License v3.0（`GPL-3.0-only`）。完整条款见 [LICENSE](LICENSE)。
