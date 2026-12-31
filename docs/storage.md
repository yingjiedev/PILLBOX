# 本地存储、迁移与隐私默认

本文对应 Issue #3「本地存储、数据清除与隐私默认设置」，记录本机数据库结构、迁移与失败恢复策略、清除数据流程和备份策略。字段语义以 [跨模块约定](module-contracts.md) 为准，本文只说明落库方式。

存储实现在 `:core:data`，Store 接口在 `:core:model` 的 `com.pillbox.core.model.store`。

## 1. 数据库

- Room 2.8.5，数据库文件 `pillbox.db`，位于应用内部存储。
- 当前版本 3。1→2 为专注会话增加目标时长 `target_seconds`，历史行取 `NULL`。2→3 新增可空的 `running_since_nanos` 和 `boot_count`。schema 导出到 `core/data/schemas/com.pillbox.core.data.db.PillboxDatabase/` 并随代码提交。
- 所有表只存本机数据，不联网、不写日志、不进入分析事件。

| 表 | 主键 / 唯一约束 | 说明 |
| --- | --- | --- |
| `boards` | `id`；`start_date` 唯一 | 药板计划。`pill_count`、`active_count` 固定药板结构，`created_at` 为创建时点。 |
| `medication_logs` | `id`；`(board_id, date)` 唯一 | 服药记录。外键指向 `boards`，删除药板受 `RESTRICT` 保护。 |
| `bleeding_periods` | `id` | 出血区间。`end_date` 为 `NULL` 表示仍在进行。 |
| `symptom_days` | `date` | 每日四项症状，各自可为 `NULL`（未填写）。 |
| `focus_sessions` | `id` | 专注会话，含 `paused` 标记与目标时长 `target_seconds`（`NULL` = 自由计时）；索引 `date` 与 `status`，用于今日列表与运行中/暂停中恢复。 |
| `app_settings` | `id = 0` 单行 | 当前板指针、提醒设置与隐私默认；行不存在时读取各自默认值。 |

日期与时间编码：

- `LocalDate` 存 ISO-8601 字符串（`YYYY-MM-DD`），可直接按字典序比较。
- `Instant` 存 UTC 毫秒；展示时用记录自带的 `offset_minutes`，不按当前时区换算历史。
- `LocalTime` 存 `HH:mm` 字符串。
- 枚举存名称。未知名称读取失败而不是静默变成 `NULL`，避免与症状「未填写」混淆。

自然键与幂等：

- 服药记录以 `(board_id, date)` 唯一；同日重复写入覆盖同一行并保留原 `id`，`upsertLog` 返回库内实际行，撤销使用返回值的 `id`。
- 症状以 `date` 唯一；四项合并由业务模块完成后整体写入。四项都清除后该行删除，不再留下空记录。
- 出血、专注与药板按 `id` upsert。
- 药板更新按主键插入/更新，不用 `REPLACE`：起始日冲突会报错，由药盒拒绝并提示调整，而不是静默删掉旧板。
- 所有写操作可安全重试。
- 药盒和经期各自拥有一个 `SnapshotQueue`。读取中（`LOADING`）和读取失败（`LOAD_FAILED`）均拒绝写入。重试读取成功后才显示历史，任一模块尚未读到时暂停出血日期估算。
- 保存返回成功表示已接收快照。等待写入时为 `PENDING`，写入失败时为 `SAVE_FAILED`。重试直接提交最新快照，连续操作会取代尚未落库的旧意图。每次提交在 Room 事务内核对实际行，避免回执丢失后重复建板、打卡或遗漏删除。错误回调只报告操作类型。
- 药盒排期只在 `SAVED` 时重算。读取失败或写入未确认时保留原排期，实际投递前再次检查日期、药板、时间和当前记录。月度回顾由已有计划日和会话开始日计算，不写入额外汇总表。
- 专注由 `RoomFocusStore` 串行写入。界面操作成功只代表内存快照已更新，只有 `storageState` 为 `SAVED` 时快照才与本机数据库一致。读取中或读取失败时，两页隐藏专注统计和计时入口，确保历史加载完成后才允许开始、更正或删除。
- 今日和专注页共用 `FocusService.retryStorage()`。同一会话只重放仍有效的最后一次变更。重试队列只存在于当前进程，重开时以数据库为准。清除会撤销旧重试，等待已开始的写入结束后再次清空专注表，清空失败可单独重试。
- 到点闹钟只重试对应会话的保存，系统重排可重试全部会话的保存。其他记录的删除失败仍在界面提示，等待用户重试。开始新会话后，上一段的结算仍可补存，成功后不再发出旧提醒。

## 2. 迁移与失败恢复

- 结构变更必须新增 `Migration` 并追加到 `PillboxMigrations.ALL`，按 `MIGRATION_1_2` 命名；同时在 `core/data/schemas` 保留旧版本 schema。
- 不启用破坏性回退（`fallbackToDestructiveMigration`）。迁移失败时 Room 抛出异常，旧库保持原样，上层可提示重试；不会悄悄清空记录。
- 新增字段必须为历史记录定义默认值或缺省语义（跨模块约定 §2.3）。
- 清除数据是单事务；任一步失败回滚，可直接重试。
- 写入使用自然键与事务，重复提交不会产生重复行。
- `PillboxSchemaTest` 校验当前结构、版本 1 到 2 的历史会话保留以及中断后重试。2→3 把旧库中尚未暂停的运行记录改为暂停，保留目标、时长、日期和全部已结束记录。1→3 顺序执行两段迁移。旧应用不能直接打开 v3，回退代码时需保留 v3 读写和迁移，禁止删库或破坏性降级。

## 3. 清除数据

入口在设置页，点击后先弹出确认对话框，说明将删除药板、服药、出血、症状、专注记录与提醒设置。

确认后按固定顺序执行（`PillboxDataOwner`）：

1. 分别撤销服药与专注排期，清除期间阻止重排和新投递。
2. 单事务清空全部业务表与 `app_settings`。
3. 回调各模块的 `onDataCleared()`，复位内存缓存与摘要。专注撤销已发通知和待重试任务，清空独立的 `focus_reminders` 偏好。系统渠道的声音与振动仍由 Android 管理。

结果：

- 今日页、药盒、经期与专注摘要回到 S0 / T0 空状态。
- 提醒设置与隐私默认复位；锁屏文案回到通用措辞。
- 全局事务提交后，各模块清除先前待重试的任务，等待在途写入结束并仅清理本模块。后续快照排在清理之后。模块清理失败时进入 `CLEAR_FAILED`，可以单独重试。三处存储均确认完成后，设置页才显示成功。
- 重试队列只在内存中。退出前请等保存或清除完成。进程中断后以数据库实际提交结果为准，包括事务提交成功但确认丢失的情形。
- 当前板指针随设置行删除，`currentBoard()` 返回 `null`。
- 记录与设置已清空、但某个模块复位失败时，其余模块仍继续复位，界面提示「已清除但摘要复位失败」。再次执行全局清除需要重新确认，也会删除此后新增的记录。

## 4. 隐私与备份

- `AndroidManifest.xml` 设置 `android:allowBackup="false"`、`android:fullBackupContent="false"`，并提供 `data_extraction_rules.xml`。
- `data_extraction_rules.xml` 在云备份与设备迁移中排除 `root`、`file`、`database`、`sharedpref`、`external` 以及设备保护存储的 `device_root`、`device_file`、`device_database`、`device_sharedpref`，健康记录不复制到云端或其他设备。
- `BackupPolicyTest` 在设备上确认备份开关关闭、Android 12+ 的提取规则已声明；真机验收清单 E12 以该策略为准。
- 锁屏通知默认使用「你有一条提醒」一类通用措辞，不含药名、剂量、日期、粒序或症状；详细内容需用户主动开启（`PrivacySettings`）。
- 应用不写健康明细到日志或分析事件；数据库查询回调未启用。

## 5. 与业务模块的接口

- 业务模块通过 `:core:model` 的 Store 接口读写，不直接依赖 Room。
- 数据库读写使用挂起接口。界面通过业务服务更新内存快照，后台执行数据库操作。
- 模块实现 `DataClearTarget.onDataCleared()`，清除数据时复位自身缓存。
- 提醒模块使用 `ReminderScheduler.cancelAll()` 配合清除流程；排期、权限和深链由 #5 接入。

药盒、经期和专注分别使用 `RoomPillboxStore`、`RoomPeriodStore` 和 `RoomFocusStore`。今日页从三个模块读取摘要，操作交给对应模块，页面不维护额外的写入队列。

全局清除由 `PillboxDataOwner` 统一发起。药盒队列只删除服药记录和药板，复位当前板指针与提醒设置，保留隐私字段。经期队列只清理 `bleeding_periods` 和 `symptom_days`，专注队列只清理会话。
