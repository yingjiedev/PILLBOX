# 跨模块约定：日期、标识、边界与接口

本文件是 Issue #14 的交付物，供 #2–#9 并行开发时对齐。技术栈由 #2 确定，这里的类型写成语言无关的伪代码；映射到具体语言只改写法，不改语义。若要调整语义，先改本文件，并在 PR 说明原因。

合成数据与期望值见 [合成数据与期望值](test-scenarios.md)。

## 1. 日期与时间

### 1.1 五类值

| 概念 | 名称 | 表示 | 出现位置 |
| --- | --- | --- | --- |
| 本地日历日期 | `LocalDate` | ISO 8601 日期 `YYYY-MM-DD`，无时区 | 服药归属日、出血区间首尾、症状日、月历格、提醒目标日 |
| 实际事件时点 | `Instant` | ISO 8601 UTC，毫秒精度 | 服药实际时间、专注会话起止、记录写入时刻 |
| 写入时的本地偏移 | `offsetMinutes` | 整数分钟，相对 UTC | 与 `Instant` 成对保存，仅用于按当时钟点展示历史 |
| 时长 | `Duration` / 秒整数 | 秒 | 专注累计、会话详情、统计 |
| 每日提醒时间 | `LocalTime` | `HH:mm`，本地时区 | 用户提醒设置 |

- `LocalDate` 表示「哪一天」；任何归属判断都用它，不从 `Instant` 反推历史归属。
- `Instant` 表示「那一刻」；只用于展示、排序与审计，不参与归属计算。
- 需要「现在」「今天」「本地时区」的代码一律从时钟端口取（见 3.3），不直接读系统。

### 1.2 归属规则

| 记录 | 归属日如何确定 | 保存哪些字段 |
| --- | --- | --- |
| 服药 | 标记时取「标记那一刻」的本地日期；补记与更正由调用方显式传入 `date` | `date`、`takenAt`、`offsetMinutes` |
| 出血 | 用户选定的日历日期，不涉及时点 | `startDate`、`endDate`（含首尾，`null` 表示仍在进行） |
| 症状 | 被编辑的那一天 | `date` + 四项各自可空 |
| 专注 | 会话**开始**时刻所在的本地日期，整段归属，不拆分 | `date`、`startedAt`、`endedAt`、`activeSeconds`、`targetSeconds` |

专注按开始日归属的理由：一次会话只结算一次；按天拆分会把一段 23:50–00:20 的会话写进两天合计，并让今日卡在午夜后自行改变数值。v0.2 的每周统计沿用同一口径（#12）。

### 1.3 跨午夜

- 专注：23:50 开始、00:20 结束的会话整体计入开始日；次日的今日合计不含它。
- 服药：23:59 标记算当天，00:01 标记算次日。用户午夜后补记昨晚的药时，补记入口显式传前一天的 `date`，`takenAt` 仍写真实时点。
- 经期：出血区间只按日期存在，跨午夜不做拆分，`endDate = null` 表示「今天仍在出血」，不写死成某个日期。
- 今日页订阅日期变化：跨过午夜时重新读取摘要，而不是只在启动时计算一次。

### 1.4 时区切换

- 已保存的 `LocalDate` 不因设备时区变化重算。
- 「今天」按新时区的本地日期计算。切换后今日页可能落到另一个日期，这是预期行为，不弹提示，按正常跨日刷新处理。
- 历史 `Instant` 按保存的 `offsetMinutes` 格式化：出国后「昨晚 22:30 服用」仍显示 22:30，而不是换算后的 10:30。
- 提醒按当前时区的 `LocalTime` 触发；时区变化后由 #5 重排后续提醒，历史记录不动。

### 1.5 系统时间调整与计时

- 运行中的专注计时用单调时钟推进。Android 同次开机内的倒计时包含锁屏、深度休眠和进程被回收的时间。应用前台统一检查到点，切换页面后仍会自动结算，挂起后回到前台立即核对。
- 运行中的会话以 `endedAt = null` 落盘。开始、暂停和恢复时保存快照；运行中在前台周期性保存整秒进度，切到后台时核对到点并保存。同次开机重开倒计时，从 `deadlineNanos` 和剩余整秒还原当前运行段。自由正计时和缺少截止点的旧记录从已落盘的 `activeSeconds` 继续。设备启动次数变化时，在落盘进度暂停。已保存的暂停会话保持暂停。
- 倒计时提醒按单调截止点安排一次。暂停、取消、提前结束、关闭提醒和清除数据时撤销。继续、恢复授权和应用更新后重新核对。广播校验会话标识和本次截止点，前后台共用同步结算入口，只有自然到点才能发送完成通知。通知关闭不影响时长统计。
- 专注页从系统通知渠道读取响铃和振动配置。试发使用独立的通知 ID，10 秒后自动撤下，不访问会话或更改闹钟。关闭提醒或清除数据时同时撤下试发与完成通知。
- `targetSeconds` 是预设或自定义倒计时的目标。到点只结算一次，活跃时长最多记到目标；提前结束记实际活跃时长。暂停期间不消耗目标时间，取消不计入统计。`null` 表示自由计时，没有倒计时上限。
- 应用的计时检查和页面操作携带对应会话标识。结束后保存同一会话的 `endedAt`（自然到点扣除检查迟到的时间，提前结束取操作时点）与 `activeSeconds`（单调累计的秒数）。保存失败沿用存储队列的重试入口，清除数据使旧操作失效。
- 归属日固定为开始时的本地日期，跨午夜、跨月的会话整段计入开始日。既有历史会话沿用已保存的时长和归属日。
- 若期间系统时间被往回调整，`endedAt` 可能早于 `startedAt`；会话不因此丢弃，按 `activeSeconds` 结算，展示时以 `startedAt + activeSeconds` 兜底。

## 2. 标识、幂等与缺省值

### 2.1 记录标识

- 每条记录在创建时由客户端生成 `id`，字符串，建议 UUID（版本由 #2 定）。不用数据库自增：设备离线，且今日卡、药盒、补记等多个入口会并发创建。
- 记录之间用 `id` 引用（如 `MedicationLog.boardId`）。父对象变化不改变历史含义：换板只移动「当前板」指针，旧板与旧记录保留。

### 2.2 幂等与自然键

| 记录 | 幂等策略 | 重复写入的结果 |
| --- | --- | --- |
| 服药 | `(boardId, date)` 唯一 | 同一天再次标记覆盖同一行的 `takenAt`，不新增行 |
| 症状 | `date` 唯一一行 | 按字段合并，未提交的字段保持原值 |
| 出血 | 按 `id` upsert，同一天允许多段；开始与结束幂等 | 同一 `id` 重复提交 = 覆盖；重复点击开始返回已覆盖该日的进行中区间 |
| 专注 | 按 `id` upsert；结算依赖 `endedAt: null → 非 null` 的一次状态转换 | 重复提交结束返回已结算会话，不二次累加 |
| 提醒设置 | 单例 | 覆盖 |

- 所有写接口必须可安全重试。接口不假设调用方先读后写原子完成；自然键校验在存储层事务内完成。
- 自然键命中时保留库内原有 `id`。`MedicationLogStore.upsertLog` 返回库内实际行，调用方用返回值的 `id` 撤销，不能使用刚构造的临时 `id`。
- 撤销 = 删除该条记录（硬删除），该日随后回到「未记录」。

### 2.3 缺省值语义

| 值 | 含义 | 不要这样用 |
| --- | --- | --- |
| `null` / 字段缺失 | 没有记录，或用户没填这一项 | 用 `0` 表示没记录 |
| 症状字段 `null` | 该项未填写 | 用 `"none"` 表示未填写 |
| 症状字段显式「无」 | 用户主动选了「无痛经」「无情绪波动」等 | 与 `null` 显示成同一种状态 |
| `sessionCount = 0` | 今天没有已结算会话 | 用 `totalSeconds = 0` 推断没有记录 |
| 出血 `endDate = null` | 区间仍在进行 | 用「今天」补齐结束日 |
| 提醒 `time = null` | 从未设置过提醒 | 用默认时间假装已设置；关闭提醒时可保留上次时间 |
| 药板 `null` | 尚未建立药板 | 造一个假药板让界面有内容 |

- 未记录是记录状态，不等于未服用。状态由模块派生，不落库为字段，避免与记录不一致。

## 3. 模块边界

### 3.1 状态归属

| 模块 | 拥有的状态 | 对应 Issue |
| --- | --- | --- |
| 药盒 | 药板、服药记录、提醒时间设置 | #4 #5 |
| 经期 | 出血区间、每日症状 | #6 #7 |
| 专注 | 专注会话、运行中的计时 | #8 |
| 今日 | 不拥有状态；聚合读 + 转发动作 | #9 |
| 存储 | schema、迁移、清除数据 | #3 |
| 外壳 | 路由、Tab、平台通知能力 | #2 |

- 今日页不缓存可变状态：每次渲染从模块读摘要，动作转给提供方模块。
- 模块之间不互相写。需要他模块数据时调它的只读接口，不读它的存储表。
- 界面层只依赖本模块的模型与命令，不依赖存储实现。

### 3.2 存储边界（#3 提供）

业务模块声明自己需要的 Store 接口，#3 负责实现、schema、迁移与清除；两边共同确认字段。

```text
PillBoardStore
  currentBoard(): Board?                 # 当前板指针；未建立时为 null
  boards(): List<Board>                  # 含当前板，按开始日期倒序
  upsertBoard(board)
  setCurrentBoard(boardId)               # 换板只移动指针，旧板与旧记录保留

MedicationLogStore
  logOn(boardId, date: LocalDate): MedicationLog?
  logsIn(from: LocalDate, to: LocalDate): List<MedicationLog>
  upsertLog(log): MedicationLog          # 事务内按自然键 upsert，返回保留原 id 的库内行
  deleteLog(id)

BleedingPeriodStore
  periodsOverlapping(from: LocalDate, to: LocalDate): List<BleedingPeriod>
  upsertPeriod(period)
  deletePeriod(id)

SymptomDayStore
  symptomOn(date: LocalDate): SymptomDay?
  symptomsIn(from: LocalDate, to: LocalDate): List<SymptomDay>
  upsertSymptom(day)
  deleteSymptom(date)

FocusSessionStore
  sessionsOn(date: LocalDate): List<FocusSession>
  runningSession(): FocusSession?        # 可能开始于昨天，恢复计时不能只查今天
  upsertSession(session)
  deleteSession(id)

ReminderSettingsStore
  settings(): ReminderSettings
  upsertSettings(settings)

PrivacySettingsStore
  settings(): PrivacySettings
  upsertSettings(settings)
```

约定：

- 实现中所有 Store 方法为 `suspend`（#3 落地时确定）：真实实现要读盘，调用方不得在主线程阻塞。语义不变。
- 所有范围查询都用显式 `LocalDate` 闭区间，Store 不提供「今天」这种隐式参数。
- `BleedingPeriodStore` 把 `endDate = null` 视为开放区间；经期模块在返回给界面前按今天截断，未来月份不出现尚未发生的出血。
- 排序、聚合、状态派生在业务模块完成，Store 只负责存取。
- 共享字段（`id`、`date`、`takenAt`、`offsetMinutes`、`createdAt`）由业务模块与 #3 共同确认；新增字段必须定义历史记录的缺省值。
- 结构变更走版本化迁移；迁移中断后可重试（#3）。
- 当前板指针、提醒设置与隐私设置存于同一设置行，便于清除数据时与业务记录一起原子复位（#3）。
- #4 用 `PillboxStore` 提交并观察药板、当前板指针、服药记录与提醒设置的一致快照。换板原子写入新药板和当前板指针，旧药板与记录保留。`RoomPillboxStore` 将快照映射到 #3 的 Store：首次读取异步加载，写入在单线程队列中按提交顺序串行落库；清除数据由存储层事务负责。

### 3.3 时钟与通知边界

```text
Clock
  now(): Instant
  zone(): ZoneId
  today(): LocalDate            # 等价于 now() 在当前时区下的日期，便于替换与测试

MonotonicTimer
  elapsed(since: Handle): Duration   # 运行中的专注计时用

ReminderScheduler               # 由药盒声明，平台层（#2）实现
  schedule(plan: ReminderPlan): ReminderPlan  # 返回排期结果，排除已投递日期
  cancelAll()
  requestPermission(): PermissionState
```

- 业务代码不直接调用系统时间、系统时区或系统通知 API。
- 测试替身：`FixedClock(instant, zone)`、`FakeMonotonicTimer`、`FakeReminderScheduler`、各 Store 的内存实现（见 test-scenarios.md）。

### 3.4 清除数据

```text
DataOwner（#3）
  clearAll():
    1. 取消全部已排期通知            # 幂等，先取消避免清除后仍有提醒
    2. 单事务清空所有业务记录与设置   # 含当前板指针、提醒与隐私默认
    3. 调用各模块的 onDataCleared()  # 复位内存缓存与摘要

Module.onDataCleared()
  清空本模块缓存，把摘要复位为「无记录」；不重复取消通知
```

- 清除前由界面层确认（#3 的验收条件）。
- 三步都可整段重试：任一步失败时按 1→2→3 重跑，不会出现重复通知，也不会留下半清状态。
- 记录与设置清空后，某个模块复位失败时其余模块仍继续复位，并报告「已清除但复位失败」；重试只重跑复位流程，不会恢复已删除的数据。
- #3 不直接调用各模块的界面代码，只回调该钩子。
- 清除完成后各模块的 `todaySummary()` 必须回到 T0 的状态（见 [合成数据与期望值](test-scenarios.md)）。
- 隐私默认随设置行一起复位：`showReminderDetailsOnLockScreen = false`，锁屏文案回到通用措辞。

## 4. 跨模块接口

### 4.1 路由

| 路由 | 打开 | 携带 |
| --- | --- | --- |
| `today` | 今日页 | — |
| `pillbox` | 药盒当前板 | — |
| `pillbox/date/{LocalDate}` | 药盒并定位到该日期所在药板 | 日期 |
| `period` | 经期月历 | — |
| `period/date/{LocalDate}` | 月历选中该日期，症状面板同步 | 日期 |
| `focus` | 专注页 | — |

`pillbox/date/*` 的落地规则：日期属于当前板 → 定位当前板对应粒序；属于历史板 → 打开该历史板，核对计划日期与粒序后可补记、更正或撤销；不属于任何板 → 打开当前板，提示该日期没有计划。

首版约定药板区间不重叠：建立药板时若与已有板重叠，由药盒拒绝并提示调整起始日，保证「一个日期最多对应一个粒序」。

### 4.2 今日页三类摘要

今日页只调用下列只读摘要与命令，不直接访问存储。

```text
PillboxModule
  todaySummary(): PillTodaySummary
  summaryOn(date: LocalDate): PillTodaySummary   # 指定日期，供跨日切换时按同一份日期取初值
  markTaken(date: LocalDate): Result<MedicationLog>
  undo(date: LocalDate): Result                 # 无记录时幂等成功
  refreshReminders()                            # 换板 / 改时间后由药盒调用
  reminderPlan(from: LocalDate, through: LocalDate): ReminderPlan?   # 供 #5 排程
  reminderSettings(): ReminderSettings               # 未设置过时为 enabled = false、time = null
  updateReminder(enabled: Boolean, time: LocalTime?): Result
    # time = null 表示不改动时间；关闭时保留上次时间
  thumbnail(today: LocalDate): PillboxThumbnail?    # 药板缩略图；未建板时为 null

PillTodaySummary
  NotConfigured                                 # 未建立药板，界面显示设置入口
  | NoPlanForToday                              # 已建板，今天没有任何对应的粒序
  | Configured(PillState)

PillState
  boardId:      BoardId
  pillIndex:    Int                # 1…28
  pillKind:     Active | Placebo
  planDate:     LocalDate          # 该粒对应的日期，等于今天
  record:       NotRecorded | Taken(takenAt: Instant, offsetMinutes: Int)
  reminderTime: LocalTime?         # 未设置提醒时为 null
  canEditRecord: Boolean           # 今天落在可写药板时为 true（含换板当天的上一板）

PillboxThumbnail                               # 药板缩略图，只读
  boardId, startDate, endDate, pillCount, activeCount
  todayIndex: Int?                              # 今天对应的粒序；今天不在本板内时为 null
  slots: List<PillboxThumbnailSlot(index, date, kind, state, writable)>
  PillboxThumbnailSlot.state: TAKEN | NOT_RECORDED | PLANNED
  PillboxThumbnailSlot.writable: Boolean       # 该粒可否编辑，过去日期可补记，未来计划不可写
```

- `markTaken(date)`：`date` 不属于任何药板时返回 `Error(NoBoardForDate)`，不写记录；属于当前板的过去日期允许补记；换板当天仍可打卡上一板最后一粒。已结束的药板需要经编辑器明确填写实际时间，不能使用一键打卡。
- `undo(date)` 删除该日记录；无记录时也返回成功，便于重复点击。已结束板上无记录时同样幂等成功。
- 药盒的 `recordTaken(date, actual)` 接收归属日与带偏移的实际服用时点，用于补记和更正。归属日与实际事件时点允许跨过午夜；未来日期和未来实际时点不可保存。历史补记按原计划日定位药板，允许编辑已结束的药板。更正保留记录 ID 和归属日，原样保存保留原偏移与毫秒。编辑历史不改变当前板，也不为过去的日期安排通知。
- #4 的建板日期对应用户输入的粒序，第 1 粒的计划日期由该日期向前推算。当前板最后一个计划日开始可以确认下一板，下一板第 1 粒的计划日期须在当前板结束之后。
- `thumbnail(today)` 的粒状态与药盒页一致：已服用为 `TAKEN`，计划日期已到但没有记录为 `NOT_RECORDED`，未来计划日为 `PLANNED`。每粒还带 `writable`：过去的计划日可编辑，今天按当前药板和换板当天的归属规则判定。今日页用它显示药板概览，并据此找出最近一天「仍可写入且未记录」的日期作为补记入口，避免提示可以补记而实际写入被拒；该图只含粒序、日期、类型、状态与可写性，不含服用时点等明细。
- `summaryOn(date)` 与 `todaySummary()` 的区别只在于归属日：界面在跨过午夜或时区切换后用同一份日期取初值，避免与流错开一天（约定 §1.3）。

```text
PeriodModule
  todaySummary(): PeriodTodaySummary
  periodsOverlapping(from: LocalDate, to: LocalDate): List<BleedingPeriod>
  startBleeding(date: LocalDate): Result<BleedingPeriod>
  endBleeding(date: LocalDate): Result
  upsertPeriod(period: BleedingPeriod): Result<BleedingPeriod>
  deletePeriod(id: String): Result

PeriodTodaySummary
  state: NoRecord
       | Bleeding(startedOn: LocalDate, dayIndex: Int)          # dayIndex 从 1 起，按今天计
       | LastEnded(startDate, endDate, daysSinceEnd: Int)
```

- 导航由外壳负责：月历选中日期后走 `period/date/{LocalDate}`，经期模块不提供导航方法。
- 出血只记录已经发生的事实：`startBleeding`、`endBleeding` 的日期与 `upsertPeriod` 的起止日都不得晚于今天，否则返回 `Error(InvalidRange)`。
- `startBleeding(date)`：该日期已被进行中的区间覆盖时返回那一段，不新建，便于重复点击重试。
- `endBleeding(date)`：把覆盖该日的进行中区间结束在该日；多个进行中区间时结束开始日最晚的一段；没有进行中的区间时幂等成功。
- `upsertPeriod(period)`：按 `id` 覆盖；`endDate` 早于 `startDate` 时返回 `Error(InvalidRange)`，不写入。
- `deletePeriod(id)`：删除区间；不存在时幂等成功。
- `periodsOverlapping`：进行中的区间按今天截断，未来月份不会返回；已结束的区间按记录的首尾返回。
- `todaySummary`：今天落在区间内（`endDate = null` 或 `endDate` 晚于今天）即为 `Bleeding`；多个区间覆盖今天时取开始日最晚的一段。`LastEnded` 只统计结束日不晚于今天的区间。

```text
FocusModule
  todaySummary(): FocusTodaySummary
  sessionsOn(date): List<FocusSession>          # 指定日期的会话，只读
  sessionsIn(from, to): List<FocusSession>      # 闭区间内的会话，只读
  sessionDates(): List<LocalDate>               # 有记录的日期，倒序，只读
  weekSummary(date): FocusWeekSummary           # date 所在周的统计，只读
  start(presetSeconds: Int): Result<FocusSession>
  pause() / resume() / finish() / cancel()
  updateSession(edit): Result<FocusSession>     # 更正归属日与时长
  deleteSession(id): Result<Unit>              # 删除一段会话

FocusTodaySummary
  totalSeconds: Int                # 归属日为今天、status = completed 的会话合计
  sessionCount: Int                # 同上口径的会话数
  running: RunningSession?         # 运行中或暂停中
  carryOver: FocusSession?         # 归属日为昨天、结束于今天的会话，只读
RunningSession
  id, startedAt: Instant, elapsedSeconds: Int, state: Running | Paused
FocusWeekSummary
  weekStart: LocalDate             # 本周的周一
  weekEnd: LocalDate               # 本周的周日
  totalSeconds: Int                # 本周已完成会话的合计秒数
  sessionCount: Int                # 本周已完成会话的段数
  days: List<FocusDayStat>         # 周一到周日七天的每日合计
  isEmpty: Boolean                 # 本周没有已完成会话
```

跨午夜会话结束后归属的是昨天，次日的今日合计为 0。为让用户看到刚完成的会话，`carryOver` 只带最近一条这类会话，展示为一行只读记录并标注「已计入昨日」；它不进入今天的合计，也不构成历史列表（历史会话在 #12）。超过一天后不再返回，避免 `todaySummary` 变成查询接口。

#### 4.2.1 周统计口径（#12）

- 周从**周一**开始，到周日结束，共七天。统计落在 `FocusWeek.startOf(date)` 所在的周。
- 只计 `status = completed` 的会话；已取消与进行中的会话既不计入时长，也不计入段数。
- 会话按归属日（开始日）整段归属，跨午夜会话不在周界拆分：
  周日 23:40 开始、跨到周一 00:20 结束的一段，整段计入周日的那个周，下一周不含它。
- 没有记录时 `totalSeconds` 与 `sessionCount` 都是 0，同时 `isEmpty` 为真；
  界面显示「这一周还没有完成的专注记录。」，不把 0 分钟当成一个统计结果。
- 今日页与专注页读同一份记录：会话被更正或删除后，两处的今日合计与本周合计同步重算。

#### 4.2.2 会话的更正与删除（#12）

- `updateSession(edit)` 只开放两项：归属日与累计时长。
  - 改归属日时整段会话平移到该日期，开始钟点不变，
    因此「归属日 = 开始时刻所在的本地日期」仍然成立。
  - 改累计时长时结束时刻按「开始 + 新时长」重算；暂停时间不单独还原。
  - 归属日不得晚于今天，否则返回 `Error(FutureSession)`。
  - 运行中的会话返回 `Error(SessionRunning)`；已取消的会话返回 `Error(SessionNotEditable)`。
  - 会话不存在时返回 `Error(SessionNotFound)`。
- `deleteSession(id)` 删除一段会话；删除不存在的会话幂等成功。
  运行中的会话不能删除，返回 `Error(SessionRunning)`。
  已取消的会话虽然不能更正，但仍可删除；界面对已取消的会话只给「删除」入口。
- 历史会话卡列出**全部**有记录的日期，不设上限，日期多时横向滚动；更早的记录同样可以回看与删除。
- 两种操作都写回同一份持久化记录，写后今日页与周统计一起重算，不留派生缓存。

提供方与调用方：

| 接口 | 提供方 | 调用方 | 语义 |
| --- | --- | --- | --- |
| `PillboxModule.todaySummary` / `summaryOn` | 药盒 | 今日页 | 只读 |
| `PillboxModule.thumbnail` | 药盒 | 今日页 | 只读 |
| `PillboxModule.markTaken` / `undo` | 药盒 | 今日页、药盒 | 写；幂等；调用后刷新提醒 |
| `PeriodModule.todaySummary` | 经期 | 今日页 | 只读 |
| `FocusModule.todaySummary` | 专注 | 今日页 | 只读 |
| `FocusModule.weekSummary` | 专注 | 今日页、专注页 | 只读 |
| `FocusModule.sessionsOn/sessionsIn/sessionDates` | 专注 | 专注页 | 只读 |
| `FocusModule.start/pause/resume/finish/cancel` | 专注 | 今日页、专注页 | 写 |
| `FocusModule.updateSession/deleteSession` | 专注 | 专注页 | 写；幂等 |

### 4.3 写入信号与今日页刷新

```text
ChangeSignal
  version: Flow<Int>       # 写入信号：数据变化后发出新计数；首次收集时立即发出当前计数
```

- 药盒、经期、专注三个模块都实现 `ChangeSignal`；写入成功后发出新的计数。
- 计数只用于判断「有没有变过」，不承诺跨收集者可比或严格单调：药盒与专注模块跟随存储快照（首次异步加载也会发出），经期模块用持久计数。
- 专注的周统计与今日合计都从同一份快照派生，因此会话被更正或删除后，
  专注页与今日页会在同一次刷新里一起更新。
- 今日页把三个写入信号合并为一个刷新信号，任一模块写入后都重新读取摘要，
  回到同一份持久化记录，不缓存可变状态（约定 §3.1）。
- 今日页不缓存摘要：每次渲染都调用三个模块的 `todaySummary()`，
  派生出的「能不能标记 / 能不能撤销 / 有没有可补记的昨天」等规则
  放在 `core:model` 的 `TodayOverview` 中，可以用普通 JVM 测试覆盖。

### 4.4 药盒提醒的计划与跳转

```text
ReminderPlan                       # 药盒提供，#5 计算并交平台层调度
  enabled: Boolean                 # 关闭时 schedule 用于取消
  time:    LocalTime               # 用户设置时间
  boardIdsByDate: Map<LocalDate, BoardId>  # 按计划日升序，跳过已完成日期，保留换板当天的原药板
  nextDate(now: ZonedDateTime): LocalDate? # 跳过已到点的日期

ReminderNotification               # 通知负载，#5 提供给深链
  localDate: LocalDate
  boardId:   BoardId
  # 不含药名、剂量、症状；锁屏文案为通用措辞，详情由用户开启后才带日期与粒序

ReminderControl                    # 界面到提醒模块的入口，由 #5 组合 coordinators
  scheduledPlan: StateFlow<ReminderPlan?> # 排期失败或关闭后置空
  settings() / update(enabled, time)      # 转发药盒的提醒设置
  permissionState() / requestPermission() # 通知权限，结果经回调返回
  exactAlarmAllowed() / requestExactAlarmPermission()
  refresh()                               # 幂等重排，清除数据后也会调用
```

- 点击通知 → `pillbox/date/{localDate}`。
- 换板、修改时间、关闭提醒、清除数据后，#5 重新计算 `ReminderPlan` 并重排，避免重复通知（#5 验收）。
- 锁屏文案由 `core:model` 的 `ReminderNotificationText` 按 `PrivacySettings` 生成：默认只输出「你有一条提醒」一类通用措辞，用户开启后才带日期与粒序。
- `dates` 只覆盖未来一个窗口，不能一次排完整块药板：平台对待处理本地通知有数量上限，超出的会被丢弃。窗口大小由 #5 定，并在每次改设置、换板、打开 App 时补排。当前实现取「今天起 7 天」。
- `dates` 保留今天，即使今天的触发时刻已经过去：平台层跳过排闹钟，但把今天算在计划内，重排时才不会把当天已经发出的通知当成「计划被移除」而撤掉。通知只在日期真的离开计划（换板、已服用、关提醒）时撤销。
- 已完成日期不再提醒；仍保留在 `dates` 中的日期必须能在药盒里定位。
- 药盒试发由 `ReminderControl.sendTest()` 发起，复用「每日提醒」渠道，使用独立通知标签。提醒关闭、通知不可用或清除数据期间拒绝试发。试发只含通用文案，不携带日期入口，不写入服药记录、已通知日期或排期。
- `updateReminder(enabled, time)` 是提醒设置的唯一写入口：开启但没有可用的时间时返回 `Error(INVALID_REMINDER_TIME)` 且不写入，关闭时保留上次设置的时间，便于重新开启。写入成功后药盒照常回调 `refreshReminders()` 触发重排。
- `PillboxModule.reminderPlan(from, through)` 按调用方指定的闭区间返回当前板计划，过滤已完成和已过去的日期。未启用提醒、缺少时间或未建板时返回 `null`，由提醒模块处理取消。使用者决定排程窗口和同日触发时点。

### 4.5 月历 → 症状面板

```text
SymptomPanelInput
  date: LocalDate                  # 由月历的选中日期传入，是唯一输入

PeriodModule.symptoms(date: LocalDate): SymptomDay?
PeriodModule.setSymptom(date: LocalDate, field: SymptomField, value: Level | null)
  # value = null 表示清除该项；其他字段不受影响
PeriodModule.symptomsIn(from: LocalDate, to: LocalDate): List<SymptomDay>
  # 回看历史：闭区间内已填写的快记，按日期升序
```

- 月历只负责选中与路由，不拥有症状状态；症状面板只读写被传入的那一天。
- 切换日期必须重新读取，不能沿用上一天的本地编辑态。
- 四个字段各自可空，且区分「未填写」与用户主动选的「无」（见 2.3）。
- 同一项可重复写入：后写覆盖先写，同一天始终只有一行（自然键为 `date`）。
- 四项都清除后该日不再有记录，读取时等同于没有这一行。
- 清除一项只影响该项，其余三项保持原值。
- 快记只记录已经发生的事实：`date` 晚于今天时返回 `FUTURE_SYMPTOM`，不写入。
- 今日页的经期卡与月历选中互不影响：经期卡只读 `todaySummary`。

### 4.5 快记字段与取值

| 字段 | 取值 |
| --- | --- |
| `PAIN` 痛经 | 无痛经、轻度痛经、中度痛经、重度痛经 |
| `MOOD` 情绪 | 平稳、低落、烦躁 |
| `ENERGY` 精力 | 精力充沛、一般、偏低 |
| `SLEEP` 睡眠 | 睡眠好、一般、睡眠差 |

- 「无痛经」是用户主动选择的状态，与未填写是两件事，界面必须分别表达。
- 字段与取值类型不匹配时返回 `INVALID_SYMPTOM_VALUE`，不写入。
- 字段、取值与标签的映射集中在 `core:model` 的 `SymptomFields.kt`，界面与业务模块共用一份。

### 4.6 经期日期估算（#11）

```text
PeriodEstimator.estimate(periods, today, onMedication) -> PeriodEstimate

PeriodEstimate
  condition: SUFFICIENT | HIGHLY_VARIABLE | INSUFFICIENT_HISTORY | ON_MEDICATION
  range:     DateRange?        # 可能的开始日期范围；历史不足时为 null
  basis:     EstimateBasis?    # 参考了哪些历史记录与不确定性
  sampleCount / requiredSamples

DateRange(start, end)          # 闭区间，至少 3 天
CycleSample(start, nextStart, length)
EstimateBasis
  samples:        List<CycleSample> # 参与计算的周期样本
  referenceStarts: List<LocalDate>   # 派生：样本涉及的全部开始日
  cycleLengths:   List<Int>         # 派生：相邻两次开始日之间的天数
  spreadDays:     Int               # 最短与最长周期之差
  lastStart:      LocalDate         # 估算锚点

MedicationStatus.isOnMedication(date): Boolean   # 药盒提供，只读
```

- 估算只回答「下次出血可能从哪一天开始」，不推断排卵期或生育窗口。
- 周期样本只取相邻两次出血**开始日**之间的天数；出血区间的结束日不参与周期长度。
  互相重叠的出血区间先合并成一段，取最早的开始日，避免同一次出血被记成两段。
- 四种显示条件互斥，按固定优先级判定：
  1. 服药期间 → `ON_MEDICATION`，即使历史不足或过时，也只提示以实际记录为准。
  2. 样本不足（少于 3 个完整周期）→ `INSUFFICIENT_HISTORY`，不给范围。
  3. 估算区间已整体过去 → `INSUFFICIENT_HISTORY`（记录过时），提示补录。
  4. 周期长度跨度超过 7 天 → `HIGHLY_VARIABLE`：给范围并说明不确定性更高。
  5. 其余 → `SUFFICIENT`。
- 范围取锚点之后的最短与最长周期之间；周期完全稳定时前后补足到至少 3 天，
  不把估算说成某个确定日期。起点不早于今天，窗口已开始时只给出剩下的可能日期。
- 服药期间由药盒模块的只读端口 `MedicationStatus.isOnMedication` 判断：药板覆盖该日期即为服药期间，
  包括药板内的安慰剂日。补录、删除记录或服药计划变化后重算。
- 实际出血与估算是两类信息：月历上用不同形状与读屏文案区分，估算另起一张卡片说明依据。
- 估算不落库：结果完全由当前记录与服药状态派生，不新增存储结构。

### 4.7 与其他模块的确认项

| 事项 | 确认方 |
| --- | --- |
| 共享字段与 Store 签名 | 业务模块 + #3 |
| 深链路由常量与通知负载格式 | 药盒 + #5 + #2 |
| 今日页摘要字段与命令 | 今日 + 药盒 / 经期 / 专注 |
| 时钟与单调计时替身 | 全部模块 + #2 |
| 服药状态只读端口 | 药盒 + 经期 |

## 5. 验证要求

- 业务逻辑层测试使用固定时钟、内存 Store 与假通知调度器，不依赖真实系统时间、时区、通知或数据库。
- 每个模块至少跑通 [合成数据与期望值](test-scenarios.md) 中与自身相关的场景，包括跨午夜、时区切换、重复写入。
- 药盒与经期额外覆盖跨月、闰日、跨年；专注额外覆盖暂停恢复、进程重启、时长只结算一次。
