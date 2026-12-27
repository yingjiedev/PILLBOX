# 专注周统计与跨模块验收（#39）

## 第二阶段 · 2026-12-27 集成复测

在 `origin/main` 的 `496b1f9` 上集成 #35、#36、#38，受测提交为 `51b4ae6cbab9ef8b04efe6b021b183b7cddc6307`。调试包为 `0.1.0-debug`，使用合成数据。设备为 `pillbox9_api35` 模拟器，Android 15 / API 35，AE3A.240806.043，x86_64，1080 × 2400，420 dpi，Asia/Shanghai。

### 操作与实测结果

| 验收项 | 方法与输入 | 实测结果 |
| --- | --- | --- |
| B3–B6、B9 | TodayFlowTest 使用 S1、S4，在 12 月 7 日连点 5 日未记录入口 | 固定打开第 11 粒，打开不写入。保存 18:42 后候选改为 4 日，第 13 粒仍未记录。重复打卡只有一条，撤销恢复原记录。取消、跨午夜、换板、通知直达与返回均通过 |
| #34 与 #35 联测 | 在系统设置关闭每日提醒渠道，回到药盒，从提示进入系统设置重开。将模拟器调至 12 月 8 日 20:59:48，等待 21:00 | 渠道提示随开关变化。收到一条通用通知，点击直达 8 日第 14 粒。回拨至 20:59:54 再经过 21:00 无重复通知。打卡后今日已服用，排期移除当天，仍能补记 7 日 |
| C1–C5 | PeriodEstimateFlowTest、PeriodMonthReviewFlowTest，S5 跨月、跨年、持续中及重叠区间 | 11 月 29 日至 12 月 2 日两月各计 2 天。叠加 2 日起持续中，7 日回顾为 7 天，删去后回到 2 天。编辑、删除、日历及今日摘要一致，跨年和闰日通过 |
| C6–C12 | PeriodSymptomFlowTest、PeriodEstimateFlowTest，S6 快记和估算 | 无痛经与未填写分开，同日多项只计 1 天，全部清空归零。跨月补记可定位，7、8 日四项不串日。估算未计入实际天数，服药时不显示范围 |
| D2-1 至 D2-10、#37 | 复跑第一阶段全部样本，并在周日 23:50 开始，周一 00:05 提前结束。分别定位 2025、2026 年 12 月 7 日及 2024 年闰日 | 原十项结果一致。两处运行中说明均指向开始日，周日计 15 分钟，周一为 0。跨年同日会话互不混淆，长列表可定位、移日、删除 |
| #38 故障注入 | FocusStorageFlowTest 通过今日、专注两页操作，使用实际 RoomFocusStore 队列和可控读写替身 | 读失败不显示空历史或开始按钮。开始、结束、更正、删除失败均有提示，切页可重试。5 分钟更正为 8 分钟后仍为同一条。清除使在途重试失效，清除自身失败可重试 |
| #38 数据库重开 | RoomFocusStorePersistenceTest 在真实 Room 提交结束与更正后分别模拟确认失败，重复重试，关闭并重开 | 跨周更正后原周无该会话，前一周仅一条 480 秒记录，无运行态。迁移、删除与清除重开通过 |
| D6、E2 | 主界面开始计时，录入出血和无痛经。退至后台后用 ADB 强制结束进程并重开 | 恢复时仍在计时，提前结束后今日和本周均为 1 分钟 1 段。月度回顾显示实际出血 1 天、快记 1 天。再次重开可见药板、第 14 粒打卡和本周合计 |
| E7–E9 | 新开一段计时，设置中检查清除确认并执行，检查排期、通知栏，跳过次日提醒时间再重开 | 确认框列明删除范围。排期和已通知日期清空，未再收到提醒。今日回到未建板、无记录、零会话，历史为空，旧计时未恢复 |
| 读屏 | 字号 1.0，TalkBack 15.0 键盘导航与 Display speech output | 读出「2026 年 12 月 5 日未记录，去补记」和按钮角色，激活定位到第 11 粒。月度回顾的出血、快记入口按顺序读出日期和按钮角色。月度标题、统计和更新语义另由 Compose 断言 |

首次复测中，连点补记会把第 11 粒切到第 4 粒。第二次触摸落在下层药板，现已在详情关闭前锁定计划日。月度回顾的快记按钮实测高度为 40 dp，现将两项入口都设为至少 48 dp。大字号下的测试先滚动到目标再操作。

### 验证范围

- Windows、JDK 17，Gradle 使用 `--offline --no-parallel --max-workers=1`。执行 `:core:model:test --rerun :core:testing:test --rerun :core:data:testDebugUnitTest --rerun`，165 + 39 + 34 共 238 项通过，无跳过。
- `:app:assembleDebug :app:assembleDebugAndroidTest :core:data:assembleDebugAndroidTest` 构建通过。安装后串行执行 AndroidJUnitRunner，字号 1.0 完整应用 81 项、Room 21 项全部通过。
- 字号 2.0 复跑 TodayFlowTest、PeriodMonthReviewFlowTest、PeriodEstimateFlowTest、PeriodSymptomFlowTest、FocusWeekAcceptanceTest、FocusStorageFlowTest 和 FocusHistoryJumpTest，44 项全部通过。完成后恢复字号 1.0，关闭测试用读屏输出和 TalkBack。
- `:app:lintDebug` 为 0 错误、27 条警告，`git diff --check` 通过。数据库沿用版本 2，进程退出后未确认的操作无法从内存队列恢复。
- [#10](https://github.com/yingjiedev/PILLBOX/issues/10) 仍跟踪真机锁屏、省电策略、通知、中文发音与手势、备份和迁移。模拟器结果不作为正式发布结论。

## 第一阶段 · 专注周统计与历史会话

**D2-1 至 D2-10 全部通过。** 另在前台跨周倒计时中发现一处提示冲突，结算读数正确，复现步骤见下文。

2026-12-27 在分支 `test/next-acceptance` 上按[验收清单 D2](checklist.md)执行。被测应用为 `7d3c59c3fe37b476aecfe6693bfa736a28de50e5` 的 `0.1.0-debug`（versionCode 1）。仅新增[独立仪器测试](../../app/src/androidTest/java/com/pillbox/app/navigation/FocusWeekAcceptanceTest.kt)和本记录。

## 环境和输入

- 表内每行均在相同基线上执行。模拟器为全新 AVD `pillbox39`（Pixel 6，Android 15 / API 35，AE3A.240806.043，x86_64，1080 × 2400，420 dpi）。系统 en-US，应用简体中文，时区 Asia/Shanghai。系统字号 1.0、2.0 各跑一次，放大字号检查的是可滚动到的内容与操作。
- **可控时钟**用于合成会话。每个场景从空存储开始，通过 `FocusService` 开始、暂停、恢复、完成或取消，同时推进 `MutableClock` 和 `FakeMonotonicTimer`。用例在指定时刻加载页面，三个视图共用同一份 `InMemoryFocusStore` 记录。重复删除通过服务接口验证。
- **模拟器**上用 Compose 操作 `PillboxApp` 的底栏、周切换、历史日期和编辑弹窗，检查屏幕文字、位置、选中与禁用状态。**真机**未执行，首版真机结论仍由 [#10](https://github.com/yingjiedev/PILLBOX/issues/10) 跟踪。

沿用[合成数据 S0、S7](synthetic-data.md)，日期均为 2026 年 12 月。各项的更正与删除互不继承。

| 输入 | 结算和打开页面的时刻 | 预期归属 |
| --- | --- | --- |
| S0 | 7 日 09:30，无记录 | 日合计 0 分钟，周与历史为空 |
| F-1～F-3 | 7 日 09:30–09:55 完成，14:00–14:54 中途暂停 4 分钟，16:00–16:10 后取消。16:10 查看 | 7 日 25 + 50 = 75 分钟，2 段 |
| S7 | 在前三段后完成 F-4，7 日 23:40 至 8 日 00:20，结束后查看 | 7 日 115 分钟，3 段。8 日 0 段 |
| S7 + F-5 | 追加周日 13 日 23:50 至周一 14 日 00:20，结束后查看 | 13 日 30 分钟，上一周 145 分钟、4 段。14 日及新一周无完成会话 |

## 逐项结果

| 编号 | 应用提交 / 系统 / 字号 | 输入和验证方法 | 预期 | 实测 |
| --- | --- | --- | --- | --- |
| D2-1 | 7d3c59c / API 35 / 1.0、2.0 | S7，底栏切到专注，读周统计标题、范围、时长和段数 | 7–13 日，115 分钟、3 段 | 通过。12 月 7 日至 13 日，1 小时 55 分钟、3 段，与今日页一致 |
| D2-2 | 7d3c59c / API 35 / 1.0、2.0 | S7，滚到周统计下方核对说明全文 | 周一起算，跨午夜按开始日，取消不计 | 通过。三条均可见，另明确写出周日到周一不拆分 |
| D2-3 | 7d3c59c / API 35 / 1.0、2.0 | S7 + F-5，点上一周、下一周，检查按钮状态 | 能往返，不能进入未来周 | 通过。14–20 日 → 7–13 日 → 14–20 日。「下一周」在上周可用，回本周后禁用 |
| D2-4 | 7d3c59c / API 35 / 1.0、2.0 | S0，对照今日卡、周统计和历史，查找周累计文字 | 空周有提示，不报 0 分钟周合计 | 通过。「这一周还没有完成的专注记录。」可见，无「本周累计」。历史为空，日合计 0 分钟 |
| D2-5 | 7d3c59c / API 35 / 1.0、2.0 | S7 + F-5，比较日期位置，依次选 12/7、12/13 | 日期倒序，选中后仅该日明细可见 | 通过。12/13 在 12/7 左边。7 日四段起止与样本一致，依次为 25、50、取消前 10、40 分钟。13 日显示 23:50–00:20、30 分钟 |
| D2-6 | 7d3c59c / API 35 / 1.0、2.0 | F-1～F-3，在历史中把 F-1 从 25 改为 35 分钟，保存后返回今日 | 日、周从 75 变 85 分钟，段数不变 | 通过。历史改为 09:30–10:05，目标仍为 25 分钟。专注和今日均为 1 小时 25 分钟、2 段 |
| D2-7 | 7d3c59c / API 35 / 1.0、2.0 | F-1～F-3，先将 F-2 改到 8 日，再改到 6 日，核对历史和两周 | 拒绝未来日，平移保留钟点和暂停跨度 | 通过。提示「归属日期不能晚于今天。」且日期未变。改到 6 日后为 14:00–14:54、50 分钟，上周 1 段。7 日不再列出该段，今日与本周均为 25 分钟、1 段 |
| D2-8 | 7d3c59c / API 35 / 1.0、2.0 | F-1～F-3，在历史确认删除 F-1，再用同一 ID 调用删除 | 日、周各减 25 分钟，重复删除成功且不再扣减 | 通过。日、周均为 50 分钟、1 段。历史仍有 F-2、F-3。重试返回成功，两条记录未变 |
| D2-9 | 7d3c59c / API 35 / 1.0、2.0 | 接 D2-8，底栏返回今日，比较当日与本周 | 今日卡与专注页相同 | 通过。今日卡日、周均为 50 分钟、1 段 |
| D2-10 | 7d3c59c / API 35 / 1.0、2.0 | 分别在 F-4、F-5 结束后对照今日、专注、历史和上周 | 40、30 分钟整段计入各自开始日，跨周无拆分或重复 | 通过。8 日为 0 段，本周 115 分钟。14 日为 0 段，本周为空，上周 145 分钟。两页均提示已计入昨日，历史分别在 7 日和 13 日 |

## D2-10 补充实测 · 前台跨周

同一提交、同一模拟器，字号 1.0。从 S0 启动调试包的主界面，使用系统时钟与 Room。通过 ADB 点按、滚动并读取 UI Automator 的界面文字。

1. 在「专注 → 自由计时」输入 1 分钟。将模拟器调至 2026-12-13 周日 23:59:28，点「开始专注」。
2. 保持专注页在前台，自然经过午夜，在倒计时结束前查看「提前结束」下方与「取消本次」下方的说明。

**运行中提示失败。** 预期两处均指向开始日。周一 00:00:06 同屏出现「开始于 12 月 13 日，跨午夜会话仍按开始日归属。」和「结束会计入今日合计；取消不记录时长。」后一句可能让用户误以为会计入周一。问题位于[基线版本的计时说明](https://github.com/yingjiedev/PILLBOX/blob/7d3c59c3fe37b476aecfe6693bfa736a28de50e5/feature/focus/src/main/java/com/pillbox/feature/focus/FocusScreen.kt#L401)，本轮未改功能代码。

**结算通过。** 自然倒计时结束，专注页显示今日 0 分钟、0 段，14–20 日空周。点「上一周」显示 7–13 日累计 1 分钟、1 段，全部在 13 日。历史显示 12/13、23:59–00:00、1 分钟。返回今日页显示「上一段 1 分钟 已计入昨日」。结束进程后重开，今日页和历史读数保持一致。

## 复跑和检查

从仓库根目录执行以下命令，`$serial` 指向专用 Android 测试模拟器。每次调整系统字号后等界面稳定再运行。省去 `-e class` 及其参数可跑完整应用套件。

```powershell
.\gradlew.bat --offline :app:assembleDebug :app:assembleDebugAndroidTest :core:data:assembleDebugAndroidTest
adb -s $serial install -r -t app/build/outputs/apk/debug/app-debug.apk
adb -s $serial install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s $serial shell am instrument -w -e class com.pillbox.app.navigation.FocusWeekAcceptanceTest com.pillbox.app.debug.test/androidx.test.runner.AndroidJUnitRunner
```

- 本地单测 `:core:model:test --rerun :core:testing:test --rerun :core:data:testDebugUnitTest --rerun` 共 225 项通过（160 + 39 + 26），无跳过。
- AndroidJUnitRunner 在字号 1.0 下执行完整应用套件和 Room 套件，分别通过 60 项和 17 项。字号 2.0 单跑上述 6 个场景全部通过。
- `:app:lintDebug` 结果为 0 错误、26 条警告。`git diff --check` 通过。
- 试用 `androidx.compose.ui.test.junit4.v2.createComposeRule` 时，字号 2.0 跑全类，前两个跨日场景退出时出现 `Receiver not registered`（`observeLocalDate` 注销监听器）。本次沿用仓库现有的 `junit4.createComposeRule`，编译器仍提示该 API 已弃用。迁移测试规则时需复查退出时序。

本次只记录 [#39](https://github.com/yingjiedev/PILLBOX/issues/39) 第一阶段。第二阶段需在相应改动合入后的提交上另记结果，尤其是写入失败重试、跨年同日、进程重开和清除后的会话恢复。
