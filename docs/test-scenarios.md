# 合成数据与期望值

配套 [跨模块约定](module-contracts.md)。日期与记录取自 [首版验收合成数据](acceptance/synthetic-data.md)，本文件只补上各摘要的字段级期望，供模块做测试替身与断言。两处不一致时，接口语义以 [跨模块约定](module-contracts.md) 为准。

所有数据为合成值，不含真实个人记录。

## 1. 固定环境

| 项 | 值 |
| --- | --- |
| 基准日 | `2026-12-07`（周一），固定时钟 `2026-12-07T09:30:00+08:00` |
| 时区 | `Asia/Shanghai`（UTC+8） |
| 提醒设置 | `enabled = true`，`time = "21:00"` |
| 时区场景 | 时钟 `2026-12-07T14:30:00Z`，设备时区 `America/New_York`（UTC−5） |
| 记录 ID | 测试用可读固定串（`brd_a`、`log_01`）；生产用客户端生成的 UUID |

## 2. 数据结构

```json5
Board          { id, startDate, pillCount: 28, activeCount: 24, createdAt }
MedicationLog  { id, boardId, date, takenAt, offsetMinutes }
BleedingPeriod { id, startDate, endDate }          // endDate = null 表示仍在进行
SymptomDay     { date, pain, mood, energy, sleep } // 每项可 null
FocusSession   { id, date, startedAt, endedAt, activeSeconds, status }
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
| `PillTodaySummary` | `setup = NotConfigured`，其余字段 `null` |
| `PeriodTodaySummary` | `state = NoRecord` |
| `FocusTodaySummary` | `totalSeconds = 0`，`sessionCount = 0`，`running = null` |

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
| `PillTodaySummary` | `setup = Configured`，`pillIndex = 13`，`pillKind = Active`，`planDate = 2026-12-07`，`record = Taken`，展示时间 `09:12`，`reminderTime = 21:00` |
| 撤销后 | `record = NotRecorded`，该日记录被删除，`11-30` 不受影响 |
| 补记 12-05 | 写入 `date = 2026-12-05`，保留补记时的真实 `takenAt`，不写计划时间 |

### T2 正在出血（= 验收 S5 的 BL-2 + S6 的 12-07）

```json5
bleedingPeriods: [{ id: "bl_02", startDate: "2026-12-06", endDate: null }]
symptomDays: [{ date: "2026-12-07", pain: "none", mood: null, energy: null, sleep: null }]
```

| 摘要 | 期望 |
| --- | --- |
| `PeriodTodaySummary` | `state = Bleeding(startedOn = 2026-12-06, dayIndex = 2)` |
| 症状面板（`date = 2026-12-07`） | `pain = "none"`（已选无痛经），其余三项 `null`（未填写） |
| 再选 11-30 | 面板显示 `pain = "moderate"`，其余未填写，不沿用 12-07 的编辑态 |

### T3 基准日有专注会话（= 验收 S7）

```json5
focusSessions: [
  { id: "f_01", date: "2026-12-07", startedAt: "2026-12-07T01:30:00Z",
    endedAt: "2026-12-07T01:55:00Z", activeSeconds: 1500, status: "completed" },
  { id: "f_02", date: "2026-12-07", startedAt: "2026-12-07T06:00:00Z",
    endedAt: "2026-12-07T06:54:00Z", activeSeconds: 3000, status: "completed" },
  { id: "f_03", date: "2026-12-07", startedAt: "2026-12-07T08:00:00Z",
    endedAt: "2026-12-07T08:10:00Z", activeSeconds: 600, status: "cancelled" },
  { id: "f_04", date: "2026-12-07", startedAt: "2026-12-07T15:40:00Z",
    endedAt: "2026-12-07T16:20:00Z", activeSeconds: 2400, status: "completed" }
]
```

`f_02` 共 54 分钟墙钟时间，其中暂停 4 分钟，`activeSeconds = 3000`。

| 摘要 | 期望 |
| --- | --- |
| `FocusTodaySummary` | `totalSeconds = 6900`（115 分钟），`sessionCount = 3`，`running = null` |
| 不计入 | `f_03` 已取消，不参与合计 |

注意：验收 S7 记的「12-07 合计 75 分钟」不含 `f_04`。按本约定，`f_04` 属于跨午夜会话、按**开始日**归属，因此归属 12-07，合计为 115 分钟；12-08 合计为 0。验收清单需按此口径更新，或改为把 `f_04` 用在跨日用例中单独断言。

### T4 跨午夜会话（单列）

```json5
focusSessions: [
  { id: "f_04", date: "2026-12-07", startedAt: "2026-12-07T15:40:00Z",
    endedAt: "2026-12-07T16:20:00Z", activeSeconds: 2400, status: "completed" }
]
```

| 日期 | 期望 |
| --- | --- |
| 2026-12-07 | `totalSeconds = 2400`，`sessionCount = 1` |
| 2026-12-08 | `totalSeconds = 0`，`sessionCount = 0` |

本地时间 23:40–00:20，整段计入开始日，不拆分。

### T5 时区切换

记录在 `+08:00` 写入，之后设备改为 `America/New_York`。

```json5
boards: [{ id: "brd_a", startDate: "2026-11-25", pillCount: 28, activeCount: 24 }]
medicationLogs: [{ id: "log_14", boardId: "brd_a", date: "2026-12-08",
                   takenAt: "2026-12-07T23:00:00Z", offsetMinutes: 480 }]
```

| 读数 | 期望 |
| --- | --- |
| 今天（`2026-12-07T14:30Z` @ New York） | `2026-12-07`，`record = NotRecorded`，`pillIndex = 13` |
| 12-08 那一条 | `date` 仍为 `2026-12-08`，展示时间仍为 `07:00` |

界面：今日卡显示未记录；药盒里 12-08 仍为已服用，不因时区变化被改写。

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

| 日期 | 期望 |
| --- | --- |
| 2026-12-31 | `brd_b` 第 9 粒，`Active` |
| 2027-01-01 | `brd_b` 第 10 粒，`Active`，粒序不因跨年重置 |
| 2028-02-29 | `brd_c` 第 10 粒，`Active`，闰日单独占一格 |
| 2028-03-01 | `brd_c` 第 11 粒，`Active` |

## 5. 各模块的测试替身

| 替身 | 说明 |
| --- | --- |
| `FixedClock(instant, zone)` | 返回固定 `now` / `today`；可推进到下一午夜验证刷新 |
| `FakeMonotonicTimer` | 手动推进入，用于运行中的专注计时 |
| `FakeReminderScheduler` | 记录 `schedule` / `cancelAll` 调用与最后一次 `ReminderPlan` |
| `InMemoryPillBoardStore` 等 | 实现 [约定 §3.2](module-contracts.md) 的 Store 接口，可选模拟自然键冲突 |

## 6. 接线步骤（#2）

1. 外壳把四个 Tab 与 [路由表](module-contracts.md#41-路由) 对齐，`pillbox/date/*` 与 `period/date/*` 可被通知与卡片触发。
2. 外壳注入 `Clock`、`ReminderScheduler` 的平台实现；测试构建替换为替身。
3. 今日页依次调用三个模块的 `todaySummary()`，渲染顺序为服药卡、经期卡、专注卡。
4. 各模块先用自己的场景数据跑通摘要，再接真实 Store。
