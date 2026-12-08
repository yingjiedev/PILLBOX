# 本地存储、迁移与隐私默认

本文对应 Issue #3「本地存储、数据清除与隐私默认设置」，记录本机数据库结构、迁移与失败恢复策略、清除数据流程和备份策略。字段语义以 [跨模块约定](module-contracts.md) 为准，本文只说明落库方式。

存储实现在 `:core:data`，Store 接口在 `:core:model` 的 `com.pillbox.core.model.store`。

## 1. 数据库

- Room 2.8.5，数据库文件 `pillbox.db`，位于应用内部存储。
- 当前版本 2；1→2 为专注会话增加目标时长 `target_seconds`，历史行为 `NULL`。schema 导出到 `core/data/schemas/com.pillbox.core.data.db.PillboxDatabase/` 并随代码提交。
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
- 首次加载完成前不接收写入：`save()` 返回 `false`，调用方提示稍后重试。此时快照还是空的，接受写入会用默认值覆盖库里的设置，差集删除也会对着空基线算。清除不受此限，清除先于加载时已载快照不回填。
- 落库失败不抛出到进程：store 捕获后经 `onWriteError` 上报（应用记一条日志），并让下一次 `save()` 返回 `false`，调用方据此提示「保存失败，请重试」，下一次写入再试。

## 2. 迁移与失败恢复

- 结构变更必须新增 `Migration` 并追加到 `PillboxMigrations.ALL`，按 `MIGRATION_1_2` 命名；同时在 `core/data/schemas` 保留旧版本 schema。
- 不启用破坏性回退（`fallbackToDestructiveMigration`）。迁移失败时 Room 抛出异常，旧库保持原样，上层可提示重试；不会悄悄清空记录。
- 新增字段必须为历史记录定义默认值或缺省语义（跨模块约定 §2.3）。
- 清除数据是单事务；任一步失败回滚，可直接重试。
- 写入使用自然键与事务，重复提交不会产生重复行。
- `PillboxSchemaTest` 用 `MigrationTestHelper` 校验导出的 schema 与当前结构一致；后续迁移在该测试中补充 `runMigrationsAndValidate`。
- 版本 1 尚无升级路径，因此「用旧版记录验证升级、覆盖迁移中断与重试」只能随第一次 schema 升级补上，当前列为 #3 遗留项，不阻塞首版。

## 3. 清除数据

入口在设置页，点击后先弹出确认对话框，说明将删除药板、服药、出血、症状、专注记录与提醒设置。

确认后按固定顺序执行（`PillboxDataOwner`）：

1. 取消全部已排期通知。
2. 单事务清空全部业务表与 `app_settings`。
3. 回调各模块的 `onDataCleared()`，复位内存缓存与摘要。

结果：

- 今日页、药盒、经期与专注摘要回到 S0 / T0 空状态。
- 提醒设置与隐私默认复位；锁屏文案回到通用措辞。
- 清除流程可重复执行，不会产生重复通知或半清状态。
- 当前板指针随设置行删除，`currentBoard()` 返回 `null`。
- 记录与设置已清空、但某个模块复位失败时，其余模块仍继续复位，界面提示「已清除但摘要复位失败」；重试只重跑复位，不会恢复已删除的数据。

## 4. 隐私与备份

- `AndroidManifest.xml` 设置 `android:allowBackup="false"`、`android:fullBackupContent="false"`，并提供 `data_extraction_rules.xml`。
- `data_extraction_rules.xml` 在云备份与设备迁移中排除 `root`、`file`、`database`、`sharedpref`、`external` 以及设备保护存储的 `device_root`、`device_file`、`device_database`、`device_sharedpref`，健康记录不复制到云端或其他设备。
- `BackupPolicyTest` 在设备上确认备份开关关闭、Android 12+ 的提取规则已声明；真机验收清单 E12 以该策略为准。
- 锁屏通知默认使用「你有一条提醒」一类通用措辞，不含药名、剂量、日期、粒序或症状；详细内容需用户主动开启（`PrivacySettings`）。
- 应用不写健康明细到日志或分析事件；数据库查询回调未启用。

## 5. 与业务模块的接口

- 业务模块通过 `:core:model` 的 Store 接口读写，不直接依赖 Room。
- 所有 Store 方法为 `suspend`，由 Room 在自身 IO 线程执行；不要在 Compose 主线程直接调用。
- 模块实现 `DataClearTarget.onDataCleared()`，清除数据时复位自身缓存。
- 提醒模块使用 `ReminderScheduler.cancelAll()` 配合清除流程；排期、权限和深链由 #5 接入。

药盒已通过 `RoomPillboxStore` 接入 #3 的 Store：首次读取在后台加载快照，写入按提交顺序串行落库，清除数据走存储层事务。经期已通过 `RoomPeriodStore` 接入同一套 Store，快记与出血区间在同一份快照里，界面从快照重算，不再依赖本地修订号。专注与今日动作仍用 `:core:testing` 的内存模块，待 #8 / #9 接入后替换，页面与清除流程不需要改动。

清除数据时，经期模块只清自己的表（`bleeding_periods`、`symptom_days`）：它的写队列与其他模块独立，清除自己的数据不应波及其他模块的记录。
