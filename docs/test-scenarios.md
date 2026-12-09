# 合成数据与期望值

配套 [跨模块约定](module-contracts.md)。日期与记录取自 [首版验收合成数据](acceptance/synthetic-data.md)，本文件只补上各摘要的字段级期望，供模块做测试替身与断言。两处不一致时，接口语义以 [跨模块约定](module-contracts.md) 为准。

所有数据为合成值，不含真实个人记录。

## 1. 固定环境

| 项 | 值 |
| --- | --- |
| 基准日 | `2026-12-07`（周一），固定时钟 `2026-12-07T09:30:00+08:00` |
| 时区 | `Asia/Shanghai`（UTC+8） |
| 提醒设置 | `enabled = true`，`time = "21:00"` |
| 时区场景 | 设备时区 `America/New_York`（UTC−5），时钟见 T5 |
| 记录 ID | 测试用可读固定串（`brd_a`、`log_01`）；生产用客户端生成的 UUID |

默认时钟为上表的 `09:30`；T3、T4、T7、T8 在各节写明所需时钟，避免出现「数据里的会话或打卡发生在当前时刻之后」。

## 2. 数据结构

```json5
Board          { id, startDate, pillCount: 28, activeCount: 24, createdAt }
MedicationLog  { id, boardId, date, takenAt, offsetMinutes }
BleedingPeriod { id, startDate, endDate }          // endDate = null 表示仍在进行
SymptomDay     { date, pain, mood, energy, sleep } // 每项可 null
FocusSession   { id, date, startedAt, offsetMinutes, endedAt, activeSeconds, status, paused, targetSeconds }
ReminderSettings { enabled, time }
```

症状枚举只是示意，最终枚举由 #7 / #8 定义；这里只固定「`null` = 未填写，显式值 = 用户选择」。

## 3. 共用数据

| 药板 | 起始日 | 结束日 | 断言点 |
| --- | --- | --- | --- |
| `brd_a` | 2026-11-25 | 2026-12-22 | 第 13 粒 = 2026-12-07（Active）；第 28 粒 = 2026-12-22（Placebo） |
| `brd_b` | 2026-12-23 | 2027-01-19 | 第 9 粒 = 2026-12-31；第 10 粒 = 2027-01-01 |
| `brd_c` | 2028-02-20 | 2028-03-18 | 第 10 粒 = 2028-02-29（闰日） |

## 4. 场景与期望

每个场景 = 空库 + 该场景数据，可直接灌入内存 Store 跑断言。

### T0 无记录、未建药板（= 验收 S0）

```json5
{ boards: [], medicationLogs: [], bleedingPeriods: [], symptomDays: [], focusSessions: [] }
```

| 摘要 | 期望 |
| --- | --- |
| `PillTodaySummary` | `NotConfigured`（没有板与粒序字段） |
| `PeriodTodaySummary` | `state = NoRecord` |
| `FocusTodaySummary` | `totalSeconds = 0`，`sessionCount = 0`，`running = null`，`carryOver = null` |

### T1 基准日已服用

在验收 S4 的数据上把 12-07 打卡，即「待打卡 → 已服用」后的状态。

```json5
boards: [{ id: "brd_a", startDate: "2026-11-25", pillCount: 28, activeCount: 24 }]
medicationLogs: [
  { id: "log_06", boardId: "brd_a", date: "2026-11-30",
    takenAt: "2026-11-30T13:05:00Z", offsetMinutes: 480 },
  { id: "log_13", boardId: "brd_a", date: "2026-12-07",
    takenAt: "2026-12-07T01:12:00Z", offsetMinutes: 480 }
]
```

| 摘要 | 期望 |
| --- | --- |
| `PillTodaySummary` | `Configured`：`pillIndex = 13`，`pillKind = Active`，`planDate = 2026-12-07`，`record = Taken`，展示时间 `09:12`，`reminderTime = 21:00` |
| 撤销后 | `record = NotRecorded`，该日记录被删除，`11-30` 不受影响 |
| 补记 12-05 | 写入 `date = 2026-12-05`，保留补记时的真实 `takenAt`，不写计划时间 |

### T2 正在出血（= 验收 S5 的 BL-2 + S6 的 12-07）

```json5
bleedingPeriods: [{ id: "bl_02", startDate: "2026-12-06", endDate: null }]
symptomDays: [
  { date: "2026-12-07", pain: "none", mood: null, energy: null, sleep: null },
  { date: "2026-11-30", pain: "moderate", mood: null, energy: null, sleep: null }
]
```

| 摘要 | 期望 |
| --- | --- |
| `PeriodTodaySummary` | `state = Bleeding(startedOn = 2026-12-06, dayIndex = 2)` |
| 症状面板（`date = 2026-12-07`） | `pain = "none"`（已选无痛经），其余三项 `null`（未填写） |
| 再选 11-30 | 面板显示 `pain = "moderate"`，其余未填写，不沿用 12-07 的编辑态 |

### T3 基准日有专注会话（= 验收 S7）

时钟 `2026-12-07T17:00:00+08:00`（S7 的前三段已结束，F-4 尚未开始）。

```json5
focusSessions: [
  { id: "f_01", date: "2026-12-07", startedAt: "2026-12-07T01:30:00Z",
    offsetMinutes: 480, endedAt: "2026-12-07T01:55:00Z", activeSeconds: 1500,
    status: "completed" },
  { id: "f_02", date: "2026-12-07", startedAt: "2026-12-07T06:00:00Z",
    offsetMinutes: 480, endedAt: "2026-12-07T06:54:00Z", activeSeconds: 3000,
    status: "completed" },
  { id: "f_03", date: "2026-12-07", startedAt: "2026-12-07T08:00:00Z",
    offsetMinutes: 480, endedAt: "2026-12-07T08:10:00Z", activeSeconds: 600,
    status: "cancelled" }
]
```

`f_02` 共 54 分钟墙钟时间，其中暂停 4 分钟，`activeSeconds = 3000`。

| 摘要 | 期望 |
| --- | --- |
| `FocusTodaySummary` | `totalSeconds = 4500`（75 分钟），`sessionCount = 2`，`running = null`，`carryOver = null` |
| 不计入 | `f_03` 已取消，不参与合计 |

### T4 跨午夜会话（= 验收 S7 的 F-4）

时钟 `2026-12-08T00:30:00+08:00`，`f_04` 刚结束。

```json5
focusSessions: [
  { id: "f_04", date: "2026-12-07", startedAt: "2026-12-07T15:40:00Z",
    offsetMinutes: 480, endedAt: "2026-12-07T16:20:00Z", activeSeconds: 2400,
    status: "completed" }
]
```

| 断言 | 期望 |
| --- | --- |
| 会话归属 | `date = 2026-12-07`（本地 23:40 开始，整段不拆分） |
| 12-08 的今日合计 | `totalSeconds = 0`，`sessionCount = 0` |
| 12-08 的 `carryOver` | `f_04`，只读并标注「已计入昨日」，不进入合计 |
| 12-09 的 `carryOver` | `null`（只带最近一天，不变成历史列表） |

因此验收 S7 已按此口径：只含 F-1 至 F-3 时 75 分钟，加入 F-4 后 12-07 为 115 分钟。T3 的时钟停在 17:00，所以场景里只有前三段。

### T5 时区切换（= 验收 S9）

设备原在 `Asia/Shanghai` 的 `2026-12-07 10:00`，已有一条 12-06 08:15 的服药记录。随后切到 `America/New_York`，当地为 `2026-12-06 21:00`。

```json5
boards: [{ id: "brd_a", startDate: "2026-11-25", pillCount: 28, activeCount: 24 }]
medicationLogs: [{ id: "log_12", boardId: "brd_a", date: "2026-12-06",
                   takenAt: "2026-12-06T00:15:00Z", offsetMinutes: 480 }]
```

| 读数 | 期望 |
| --- | --- |
| 今天（@ New York） | `2026-12-06`，`pillIndex = 12`，`record = Taken`，展示 `08:15` |
| 12-06 那条记录 | `date` 仍为 `2026-12-06`，展示不换算成 `19:15` |
| 切回 Asia/Shanghai | 今天恢复 `2026-12-07`，`pillIndex = 13`，`record = NotRecorded` |

界面：不弹时区变更提示，按正常跨日刷新。

### T6 重复写入

```json5
// 第一次
{ id: "log_07", boardId: "brd_a", date: "2026-12-07",
  takenAt: "2026-12-07T00:10:00Z", offsetMinutes: 480 }
// 同日再次标记（不同 id，同一自然键）
{ id: "log_08", boardId: "brd_a", date: "2026-12-07",
  takenAt: "2026-12-07T01:00:00Z", offsetMinutes: 480 }
```

| 断言 | 期望 |
| --- | --- |
| 库内行数 | 1 行，`takenAt` 为 `09:00` |
| 今日摘要 | `record = Taken`，只出现一次 |
| 同一 `id` 连续写两次 | 仍为 1 行，不报错 |
| 重复提交会话结束 | 返回已结算会话，合计不增加 |

### T7 换板（= 验收 S1 → S2）

每条断言都在「该日期当天 09:30」的时钟下重放。

```json5
boards: [
  { id: "brd_a", startDate: "2026-11-25", pillCount: 28, activeCount: 24 },
  { id: "brd_b", startDate: "2026-12-23", pillCount: 28, activeCount: 24 }
]
```

| 日期 | 期望 |
| --- | --- |
| 2026-12-22 | `brd_a` 第 28 粒，`Placebo` |
| 2026-12-23 | `brd_b` 第 1 粒，`Active`；`brd_a` 与旧记录仍可回看 |
| 2026-12-07 | 不受影响，仍是 `brd_a` 第 13 粒 |

### T8 闰日与跨年（= 验收 S2 / S3）

每条断言都在「该日期当天 09:30」的时钟下重放。

| 日期 | 期望 |
| --- | --- |
| 2026-12-31 | `brd_b` 第 9 粒，`Active` |
| 2027-01-01 | `brd_b` 第 10 粒，`Active`，粒序不因跨年重置 |
| 2028-02-29 | `brd_c` 第 10 粒，`Active`，闰日单独占一格 |
| 2028-03-01 | `brd_c` 第 11 粒，`Active` |

### T9 出血区间增删改（= 验收 C2–C5）

基准时钟 `2026-12-07T09:30:00+08:00`，空库。

| 操作 | 期望 |
| --- | --- |
| 在 12-06 开始出血 | 写入 `startDate = 2026-12-06`、`endDate = null`；摘要 `Bleeding(2026-12-06, 2)` |
| 再次在 12-06 或 12-07 开始 | 返回同一段，库内仍为 1 段 |
| 在 12-08 开始或结束 | 拒绝写入，返回 `InvalidRange`；未来日期不能提前记录 |
| 结束于 12-07 | `endDate = 2026-12-07`，不写回更晚日期；摘要变为 `LastEnded(2026-12-06, 2026-12-07, 0)` |
| 再次结束于 12-07 | 幂等成功，不报错 |
| 编辑为 12-06 – 12-05 | 拒绝写入，返回 `InvalidRange`，原记录不变 |
| 编辑结束日晚于今天 | 拒绝写入，返回 `InvalidRange` |
| 删除该段 | 月历查询为空；摘要 `NoRecord`；重复删除仍成功 |
| 查询 11 月与 12 月 | 跨月区间 11-29 – 12-02 在两月都返回；1 月不返回 |
| 查询未来月份 | 进行中的区间不返回，避免把尚未发生的出血画到未来 |
| 两段进行中区间 | `todaySummary` 取开始日最晚的一段；`endBleeding` 结束开始日最晚的一段，另一段仍为进行中 |
| 已结束但覆盖今天的区间 | 摘要为 `Bleeding`，不落到 `NoRecord` |

日历布局（验收 F1–F3）：

| 月份 | 期望 |
| --- | --- |
| 2026-12 | 1 日为周二，留 1 格，31 天，5 行；31 日为周四 |
| 2028-02 | 29 天，含 2028-02-29 |
| 2027-02 | 1 日为周一，28 天，无留白，4 行 |
| 2026-12 → 2027-01 | 12-31 与 01-01 相邻，不跳月 |


### T10 经期日期估算（= #11）

基准时钟 `2026-12-07T09:30:00+08:00`。三次周期长度均为 28 天的历史记录。

```json5
bleedingPeriods: [
  { id: "bl_1", startDate: "2026-09-01", endDate: "2026-09-05" },
  { id: "bl_2", startDate: "2026-09-29", endDate: "2026-10-03" },
  { id: "bl_3", startDate: "2026-10-27", endDate: "2026-10-31" },
  { id: "bl_4", startDate: "2026-11-24", endDate: "2026-11-28" }
]
```

| 条件 | 期望 |
| --- | --- |
| 估算条件 | `SUFFICIENT`（周期 28–28 天，跨度 0 天） |
| 估算范围 | `2026-12-21` – `2026-12-23`（锚点 11-24 + 28 天，周期稳定时前后各补 1 天，不收敛成单日） |
| 估算依据 | 参考 3 个周期：09-01→09-29、09-29→10-27、10-27→11-24，周期长度 28–28 天 |
| 补录 2026-08-04 后 | 样本变 4 个，锚点与范围不变，依据改为参考 4 个周期 |
| 删除两段后 | 样本不足 3 个 → `INSUFFICIENT_HISTORY`，不给范围 |
| 建立药板后 | `ON_MEDICATION`：不给范围，月历不再标估算，说明改为以实际记录为主 |

周期长度只按开始日之差计算，结束日不参与；互相重叠的出血区间先合并成一段；跨度超过 7 天记为 `HIGHLY_VARIABLE`（正好 7 天仍按稳定处理）。
估算范围至少 3 天，起点不早于今天；区间结束日正好是今天时仍算有效。

### T11 周统计与历史会话（#12）

基准时钟 `2026-12-09T10:00:00+08:00`（周三），本周为 12-07（周一）至 12-13（周日）。

```json5
focusSessions: [
  { id: "f_1", date: "2026-12-07", startedAt: "2026-12-07T01:00:00Z",
    offsetMinutes: 480, endedAt: "2026-12-07T01:15:00Z", activeSeconds: 900,
    status: "completed" },
  { id: "f_2", date: "2026-12-09", startedAt: "2026-12-09T01:00:00Z",
    offsetMinutes: 480, endedAt: "2026-12-09T01:25:00Z", activeSeconds: 1500,
    status: "completed" },
  { id: "f_3", date: "2026-12-09", startedAt: "2026-12-09T06:00:00Z",
    offsetMinutes: 480, endedAt: "2026-12-09T06:10:00Z", activeSeconds: 600,
    status: "cancelled" }
]
```

| 断言 | 期望 |
| --- | --- |
| `weekSummary(2026-12-09)` | `weekStart = 2026-12-07`，`weekEnd = 2026-12-13`，`totalSeconds = 2400`（40 分钟），`sessionCount = 2` |
| 已取消的 `f_3` | 不计入合计，也不计入段数 |
| `weekSummary(2026-12-06)`（周日） | 属于上一周（11-30 至 12-06），不含上面三段 |
| `sessionDates()` | `[2026-12-09, 2026-12-07]`，按日期倒序 |
| `sessionsIn(2026-12-07, 2026-12-13)` | 三条会话，按开始时间升序 |
| 更正 `f_1` 时长为 45 分钟 | `totalSeconds` 变为 4200（70 分钟），`sessionCount` 不变 |
| 更正 `f_1` 归属日为 2026-12-08 | 会话平移到该日，开始钟点仍为 09:00，本周合计不变 |
| 更正归属日为 2026-12-14 | 归属下一周，原周合计减少，新周增加 |
| 更正归属日为明天 | 返回 `Error(FutureSession)`，不写入 |
| 删除 `f_1` | 今日与本周合计同步减少；`sessionCount` 减一 |
| 删除不存在的 `id` | 幂等成功 |
| 删除运行中的会话 | 返回 `Error(SessionRunning)`，运行态不变 |
| 更正后清除数据 | 周统计回到 `isEmpty`，`sessionDates()` 为空 |

跨午夜会话在周统计里的归属（T4 的 `f_04`，归属日 12-06）：

| 断言 | 期望 |
| --- | --- |
| 12-06 所在周（11-30 至 12-06） | 含整段 40 分钟 |
| 12-07 所在周 | 不含该会话（归属日决定归属，不在周界拆分） |

## 5. 各模块的测试替身

| 替身 | 说明 |
| --- | --- |
| `FixedClock(instant, zone)` | 返回固定 `now` / `today`；可推进到下一午夜验证刷新 |
| `FakeMonotonicTimer` | 手动推进入，用于运行中的专注计时 |
| `FakeReminderScheduler` | 记录 `schedule` / `cancelAll` 调用与最后一次 `ReminderPlan` |
| `InMemoryPillBoardStore` 等 | 实现 [约定 §3.2](module-contracts.md) 的 Store 接口，可选模拟自然键冲突 |
| `Room*Store` | #3 的真实实现；仪器测试覆盖关闭重开、自然键、运行中恢复与清除数据 |

## 6. 接线步骤（#2）

1. 外壳把四个 Tab 与 [路由表](module-contracts.md#41-路由) 对齐，`pillbox/date/*` 与 `period/date/*` 可被通知与卡片触发。
2. 外壳注入 `Clock`、`ReminderScheduler` 的平台实现；测试构建替换为替身。
3. 今日页依次调用三个模块的 `todaySummary()`，渲染顺序为服药卡、经期卡、专注卡。
4. 各模块先用自己的场景数据跑通摘要，再接真实 Store。
