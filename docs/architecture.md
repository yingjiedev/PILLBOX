# PILLBOX 技术方案

本文对应 Issue #2「确定移动端方案并搭建四栏导航」，记录首发平台、技术栈与取舍，
并说明目录布局、依赖清单和本地启动方式。

## 1. 首发平台

**Android 优先，iOS 暂不考虑。**

理由：

- 首版目标用户使用 Android 设备占多数，覆盖面优先。
- 本地通知、精确闹钟、后台计时等能力在 Android 上可通过系统 API 直接实现，
  不需要为跨平台运行时做额外适配。
- 后续如需 iOS，业务逻辑位于纯 Kotlin 的 `:core:model`，可复用；
  但 UI 层（Compose）与平台接入层需要重写，不在本轮承诺内。

最低系统版本为 Android 8.0（API 26）。该版本起 `java.time` 可直接使用，
日期与时间计算不需要额外 desugaring 依赖。

## 2. 技术栈

| 层面 | 选型 | 版本 |
| --- | --- | --- |
| 语言 | Kotlin | 2.2.21 |
| UI | Jetpack Compose + Material 3 | BOM 2026.06.01（Compose 1.11.4 / Material3 1.4.0） |
| 构建 | Gradle + Android Gradle Plugin | Gradle 8.14.3 / AGP 8.13.2 |
| 导航 | Navigation Compose | 2.9.8 |
| 最低/目标 SDK | API 26 / API 36 | |

> **版本约束**：Compose BOM 2026.09.00 及 2026.12.00（Compose 1.12+/1.13+）
> 的 AAR 元数据要求 compileSdk 37 与 AGP 9.1+，与当前 AGP 8.13.2 + compileSdk 36
> 工具链不兼容，会在 `checkDebugAarMetadata` 阶段失败。
> 因此锁定 BOM 2026.06.01。若后续升级到 AGP 9 与 SDK 37，再一并升级 Compose BOM。

### 为什么选原生 Kotlin + Compose

评估过 Flutter 与 React Native，最终选择原生方案，理由按用户关心的顺序排列：

1. **内存占用**：原生方案没有额外的 Dart 运行时或 JS 引擎，
   首屏不加载解释器。Flutter 典型情况下比原生多占用约 20–40 MB 常驻内存，
   React Native 还要叠加 JS 运行时开销。对一款需要长期后台挂计时器的工具型 App，
   这部分常驻开销是长期成本。
2. **性能**：Compose 直接编译为平台原生视图，
   药板 28 粒、月历 6×7 格这类密集列表不会出现跨平台通信开销。
3. **美观**：Material 3 主题、原生字体渲染、正确的系统栏与手势导航适配都是开箱即用，
   无需为了取悦渲染管线而妥协设计。
4. **易开发**：本仓库从零起步，没有既有代码需要迁移；
   Android Studio + Gradle 的编译-安装-调试链路最短，
   依赖 Android 官方仓库，国内网络可达。

### 取舍与已知代价

- **不覆盖 iOS**：这是本轮明确接受的代价。`:core:model` 保持纯 Kotlin，
  为将来可能的 KMP 迁移留出空间，但 UI 层不做承诺。
- **自建 UI 而非使用 Compose Material 3 默认组件库**：
  底部导航自行实现，是为了同时满足「图标 + 文字」「选中态有形状提示」
  「安全区域」「系统字号」「读屏」五项要求（见第 5 节）。
- **未引入依赖注入框架**：首版模块数量少，手工构造模块实例足够。
  引入 Hilt 会增加构建时间与学习成本，模块增多后再评估。
- **未引入 Compose Navigation 的嵌套导航**：首版四个 Tab 均为平级，
  深层导航在对应功能 Issue 中按需引入。
- **骨架阶段直接用 `:core:testing` 提供数据**：`app` 主源码依赖
  内存态模块与合成数据，便于先跑通四栏。`:core:data` 已提供真实存储与清除数据，
  药盒、经期与专注已分别通过 `RoomPillboxStore`、`RoomPeriodStore`、`RoomFocusStore`
  接入（#4 / #7 / #8），今日页聚合三个真实模块的摘要。`:core:testing`
  仅保留合成数据与测试替身，不再承担主源码的业务状态。

## 3. 关键能力的落地方式

| 能力 | 方案 | 归属 Issue |
| --- | --- | --- |
| 离线数据库 | Room 2.8.x + 版本化迁移，数据库位于 `:core:data` | #3 |
| 设置存储 | 当前板指针、提醒与隐私默认存于同一 Room 设置行，随清除数据原子复位 | #3 |
| 本地通知 | AlarmManager + WorkManager 兜底重排，锁定屏幕默认通用文案 | #5 |
| 后台计时 | 计时状态以绝对时点持久化，运行时从存储恢复而非依赖内存计时器 | #8 |
| 真机调试 | `adb install` + `adb shell am start`，USB 调试与无线调试均可 | 本 Issue |

### 周统计与历史会话

周统计的规则放在 `core/model/focus/FocusWeek.kt`，是纯 Kotlin 的计算：
周从周一开始，会话按开始日整段归属，只计已完成的会话。
规则独立于界面与存储，因此跨午夜、跨月、跨年与闰日都能用普通 JVM 测试覆盖。

专注页的周统计卡与历史会话卡在 `feature/focus/` 下：
周统计卡显示所在周的合计、段数与口径说明；
历史会话卡列出全部有记录的日期（不设上限，日期多时横向滚动），
选中后展示该日的会话明细，并支持更正归属日与时长、删除会话。
已完成的会话可更正也可删除；已取消的会话不能更正，但可以删除。
更正与删除都写回同一份持久化记录，今日页与周统计一起重算。

### 后台计时的关键约束

专注计时不依赖 `Handler` 或 `Timer` 保持存活。运行态由
`RunningSession` 描述，包含 `startedAt`、已累计的 `activeSeconds` 与运行/暂停状态。
计时用单调时钟推进；暂停时把已用秒数结算进 `activeSeconds`，
恢复后从该值继续累加，进程重启后从存储读回同一份累计值。
运行中由应用每 30 秒与退到后台时刷新一次 `activeSeconds`（不改变运行态），
把进程被杀时的丢失窗口限制在最近一个刷新周期内。
不按墙钟差重算 elapsed，因此用户改系统时间不会产生负值或跳变。
系统时间被回拨导致 `endedAt` 早于 `startedAt` 时，
按 `startedAt + activeSeconds` 兜底展示（见 `FocusSession.displayEndedAt`）。

### 通知与时区

服药提醒按本地日历日期调度，时区变化后需要重排（见 #5）。
提醒文案默认使用「你有一条提醒」一类通用措辞，
详细内容由用户在设置中开启。

排期规则在 `ReminderCoordinator`：把提醒设置和当前板计划换算成
一个 7 天的窗口，跳过已完成日期和触发时刻已过的今天。
`AlarmManager` 对待处理闹钟有数量上限，窗口之外的日期由打开应用、
设备重启、系统时间或时区变化后的重排，以及 12 小时一次的
`WorkManager` 兜底任务补上。同一日期始终复用同一个 `PendingIntent`
和通知 ID，改时间或换板时替换旧闹钟，计划里被移除的日期连同已发出的
通知一起撤销，因此不会重复通知。没有精确闹钟权限时退化为非精确闹钟，
界面提示用户去系统设置开启。

## 4. 目录布局

```
PILLBOX/
├── app/                     应用壳层：Activity、四栏导航、模块装配
├── core/
│   ├── model/               纯 Kotlin 业务模型与跨模块契约（无 Android 依赖）
│   ├── data/                本地存储：Room schema、Store 实现、迁移与清除数据
│   ├── designsystem/        主题、配色、形状、通用组件
│   └── testing/             测试替身：固定时钟、合成数据、内存态模块
└── feature/
    ├── today/               今日页：只读各模块摘要
    ├── medbox/              药盒页：药板计划与服药记录
    ├── period/              经期页：出血区间与症状快记
    └── focus/               专注页：计时运行态与会话记录
```

### 模块边界

- 每类可变状态由一个模块负责更新：药盒管药板与服药记录，
  经期管出血与症状，专注管计时与会话。
- 今日页从各模块读取摘要，不拥有业务数据；
  打卡、补记和计时操作交给对应模块。
- 跨模块通过 `core:model` 中的明确接口读写
  （`PillboxModule` / `PeriodModule` / `FocusModule`），
  不直接依赖彼此的实现。
- `:core:model` 不依赖 Android SDK，因此业务规则可以用普通 JVM 测试覆盖。

### 各模块接入位置

| 模块 | 接入文件 | 后续 Issue |
| --- | --- | --- |
| 药盒 | `feature/medbox/MedboxScreen.kt` | #4 #5 |
| 经期 | `feature/period/PeriodScreen.kt`、`SymptomPanel.kt` | #6 #7 |
| 专注 | `feature/focus/FocusScreen.kt`、`FocusStats.kt`、`FocusHistory.kt` | #8 #12 |
| 今日 | `feature/today/TodayScreen.kt` | #9 |
| 持久化 | 新增 `:core:data` | #3 |

`core/model/contract/Contracts.kt` 定义了今日页所需的三类摘要与动作，
是 #4 与各业务模块之间的共享入口。

今日页不拥有业务状态：`core/model/today/TodayOverview.kt` 把三个模块的摘要
与药板缩略图汇总成界面需要的结构，并派生「能不能标记 / 能不能撤销 /
有没有可补记的昨天」等规则。这些规则在纯 Kotlin 层，可以用普通 JVM 测试覆盖，
不需要界面测试。

三个模块实现 `ChangeSignal`（`version: Flow<Int>`）：写入成功后版本号自增。
今日页合并三个版本号，任一模块写入后都重新读取摘要，回到同一份持久化记录
（约定 §3.1）。

## 5. 界面与无障碍

底部栏每一项同时具备：

- **图标与文字**：选中与未选中都保留文字标签，不使用仅图标的紧凑形态。
- **形状提示**：选中时图标上方显示圆角指示条。
- **文字提示**：选中时标签加粗；读屏状态由 `Role.Tab` + `selected` 表达。

其他要点：

- 安全区域：底部栏使用 `WindowInsets.navigationBars`，
  适配手势导航条与三键导航。
- 系统字号：所有文字使用 `sp`，不设置固定高度包裹文本，
  避免大字号下截断。
- 触控区域：每个底部项最小高度 56dp，超过 48dp 建议值。
- 读屏：底部项使用 `Role.Tab`，图标 `contentDescription` 为 null
  （避免与文字重复朗读），整项提供描述与选中状态。
- 颜色只作辅助识别：药片类型、记录状态都同时提供文字或形状表达。
- 隐私：锁屏提醒默认通用文案；应用数据不参与云备份与设备迁移
  （`data_extraction_rules.xml` 全部排除）。

## 6. 依赖清单

| 依赖 | 版本 | 用途 |
| --- | --- | --- |
| androidx.core:core-ktx | 1.18.0 | AndroidX 基础 |
| androidx.activity:activity-compose | 1.12.4 | Activity 与 Compose 集成 |
| androidx.lifecycle:* | 2.9.4 | 生命周期与 ViewModel |
| androidx.compose:compose-bom | 2026.06.01 | Compose 版本统一 |
| androidx.compose.material3 | (BOM) | Material 3 组件 |
| androidx.compose.material:material-icons-extended | (BOM) | 底部栏图标 |
| androidx.navigation:navigation-compose | 2.9.8 | 四栏导航 |
| org.jetbrains.kotlinx:kotlinx-coroutines-android | 1.10.2 | 协程 |
| androidx.room:* | 2.8.5 | 离线数据库（#3 已接入） |
| androidx.work:work-runtime-ktx | 2.11.1 | 通知重排兜底（#5 接入） |

> 设置（当前板指针、提醒、隐私默认）与健康记录同库同事务，
> 清除数据可原子复位，因此未启用 DataStore。

## 7. 本地启动方式

### 前置条件

- JDK 17（`JAVA_HOME` 指向 JDK 17）
- Android SDK Platform 36 + Build-Tools 36
- `local.properties` 中 `sdk.dir` 指向本机 SDK 路径

### 命令

```bash
# 构建调试包
./gradlew :app:assembleDebug

# 安装到已连接的设备或模拟器
./gradlew :app:installDebug

# 单独安装
adb install -r app/build/outputs/apk/debug/app-debug.apk

# 启动
adb shell am start -n com.pillbox.app.debug/com.pillbox.app.MainActivity
```

首次运行 Gradle 需要下载依赖，之后使用 `~/.gradle` 缓存。

### 模拟器

```bash
# 创建 AVD
avdmanager create avd -n pillbox_api35 \
  -k "system-images;android-35;google_apis;x86_64" -d pixel_6

# 启动
emulator -avd pillbox_api35
```

### 真机调试

开启「开发者选项 → USB 调试」后连接设备，
`adb devices` 确认设备状态为 `device`，
再执行 `./gradlew :app:installDebug`。
无线调试使用 `adb pair` / `adb connect` 配对。

## 8. 本轮验证结果

| 项目 | 状态 | 说明 |
| --- | --- | --- |
| Gradle 构建 | 通过 | `./gradlew :app:assembleDebug` 成功 |
| 单元测试 | 通过 | `:core:model` 138 项、`:core:testing` 39 项、`:core:data` 22 项，共 199 项（覆盖月历与经期场景、快记合并与清除、经期日期估算的条件与边界、加载前拒绝写入与落库失败上报、药板与服药记录、药板缩略图、今日页派生规则、提醒排期、存储、清除与锁屏文案） |
| 本地存储 | 通过 | Room 2.8.5，schema v1 导出；仪器测试验证关闭重开后记录可读、自然键保留 id、暂停态恢复与 schema 一致 |
| 清除数据 | 通过 | 设置页二次确认；仪器测试与模拟器流程验证取消通知、单事务清空、摘要回到 S0 |
| 备份与隐私 | 通过（模拟器） | `BackupPolicyTest` 验证 `allowBackup = false` 且提取规则排除普通与设备保护存储全部目录；真机 E12 仍待 #10 验收 |
| 提醒调度 | 通过（模拟器） | 模拟器上开启提醒后按 7 天窗口排期，改时间只保留新时点；到点收到通知（默认文案「你有一条提醒」，不含药名、日期与粒序），点击直达当日打卡页；把时间改到当天已过去的时点再重排，当天已发出的通知不会被撤销。`ReminderSchedulerTest` 9 项覆盖排期状态、重排移除、取消全部、已询问权限的保留、文案与深链；重启与时区变化的真机条目 B8–B10、E6、E10 仍待验收 |
| 模拟器安装启动 | 通过 | Android 15 (API 35) x86_64 模拟器；`:core:data` 14 项、`:app` 30 项仪器测试通过 |
| 四个 Tab 切换 | 通过 | 今日 / 药盒 / 经期 / 专注 均可进入 |
| 今日页一屏摘要 | 通过 | 服药卡（粒序、类型、提醒时间、记录状态、打卡与撤销）、经期卡（当前出血或最近记录）、专注卡（当日累计与启动计时）、药板缩略图与顶部加号入口 |
| 底部栏图标 + 文字 | 通过 | 截图中四个标签文字可见 |
| 选中态形状与文字提示 | 通过 | 指示条 + 加粗标签 |
| 系统字号放大 | 通过 | 字体调至最大后文字换行不截断 |
| 读屏语义（合并节点） | 通过 | `PillboxBottomBarTest` 断言描述、`Role.Tab`、点击动作、`已选中` 状态在同一节点 |
| 读屏（真机 TalkBack 听读） | 待真机验证 | 语义树已由仪器测试验证，仍需在真机上听读确认语序 |
| 安全区域 | 通过 | 底部栏避让手势导航条 |

截图使用合成数据。`PillboxBottomBarTest` 通过
`./gradlew :app:assembleDebugAndroidTest` 构建后，
用 `adb shell am instrument -w com.pillbox.app.debug.test/androidx.test.runner.AndroidJUnitRunner`
执行（本机 `connectedDebugAndroidTest` 依赖的 UTP 组件下载受网络限制时可用此方式）。

`:core:data` 的仪器测试用同一方式执行：
先构建 `:core:data:assembleDebugAndroidTest`，安装
`core/data/build/outputs/apk/androidTest/debug/data-debug-androidTest.apk`，
再运行 `adb shell am instrument -w com.pillbox.core.data.test/androidx.test.runner.AndroidJUnitRunner`。
