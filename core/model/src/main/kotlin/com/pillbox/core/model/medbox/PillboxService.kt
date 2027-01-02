package com.pillbox.core.model.medbox

import com.pillbox.core.model.RecordId
import com.pillbox.core.model.clock.Clock
import com.pillbox.core.model.contract.PillboxModule
import com.pillbox.core.model.contract.WriteResult
import com.pillbox.core.model.contract.WriteResult.Reason
import com.pillbox.core.model.reminder.ReminderPlan
import com.pillbox.core.model.reminder.ReminderSettings
import com.pillbox.core.model.store.DataClearTarget
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan

data class PillSlot(
    val index: Int,
    val date: LocalDate,
    val kind: PillKind,
    val log: MedicationLog?,
    /** 该粒所属的药板。 */
    val boardId: String,
    /** 该粒的记录此刻是否还能写入。 */
    val editable: Boolean,
    val notTaken: Boolean = false,
) {
    val recorded: Boolean get() = log != null || notTaken
    val dayRecord: PillDayRecord? get() = log ?: if (notTaken) NotTakenMark(boardId, date) else null
}

data class PillboxView(
    val board: PillBoard?,
    val slots: List<PillSlot>,
    /** 今天对应的粒；今天落在刚换下的上一块板时，指向那一粒。 */
    val todaySlot: PillSlot?,
    val history: List<PillBoard>,
    val isCurrent: Boolean,
    val canStartNextBoard: Boolean,
    val hasRequestedDate: Boolean,
    val reminderSettings: ReminderSettings,
    val continuous: Boolean = false,
)

/** 计划日期和归属日始终按本地日历保存，实际服用时点独立记录。 */
class PillboxService(
    private val clock: Clock,
    private val store: PillboxStore,
    private val onRemindersChanged: () -> Unit = {},
) : PillboxModule, DataClearTarget {
    override val storageState get() = store.storageState
    fun retryStorage() = store.retry()

    private val records get() = store.records.value

    // 只读入口不能触发保存或重排。跨日投影使用稳定的占位时点，真正写入时再取当前时点。
    private fun PillboxRecords.project(today: LocalDate) = rollContinuous(today, Instant.EPOCH)

    /** 冷启动、前台恢复、本地跨日或时区变化时调用；未启用时保持原有药板与指针。 */
    @Synchronized
    fun rollContinuous(): WriteResult<Unit> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        val now = clock.now()
        return commit(records.rollContinuous(now.atZone(clock.zone()).toLocalDate(), now), Unit)
    }

    @Synchronized
    fun setContinuous(currentId: String, enabled: Boolean): WriteResult<Unit> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        val now = clock.now()
        val today = now.atZone(clock.zone()).toLocalDate()
        val data = records.rollContinuous(today, now)
        return when (val result = data.setContinuous(currentId, enabled, today, now)) {
            is WriteResult.Error -> result
            is WriteResult.Ok -> commit(result.value, Unit)
        }
    }

    /**
     * 写入信号：每次读到新的存储快照后计数加一。
     *
     * 直接跟随存储快照：换板、撤销与清除数据都会改变快照，
     * 首次异步加载完成时也会发出，界面据此重新读取摘要。
     *
     * 计数只用于判断「有没有变过」，不承诺跨收集者可比或严格单调
     * （约定 §4.3 的写入信号语义）。
     */
    override val version: Flow<Int> = store.records.scan(0) { acc, _ -> acc + 1 }

    fun boardView(date: LocalDate?, today: LocalDate = clock.today()): PillboxView =
        boardView(records.project(today), date, today)

    fun observeBoard(date: LocalDate?, today: LocalDate): Flow<PillboxView> =
        store.records.map { boardView(it.project(today), date, today) }

    fun monthReview(month: YearMonth, today: LocalDate = clock.today()): PillMonthReview =
        records.project(today).monthReview(month, today)

    fun observeMonthReview(month: YearMonth, today: LocalDate): Flow<PillMonthReview> =
        store.records.map { it.project(today).monthReview(month, today) }

    private fun PillboxRecords.monthReview(month: YearMonth, today: LocalDate): PillMonthReview {
        val range = month.atDay(1)..month.atEndOfMonth()
        val slots = boards.asSequence()
            .filter { it.startDate <= range.endInclusive && it.endDate >= range.start }
            .flatMap { slotsOf(it, today) }
            .filter { it.date in range }
            .sortedBy { it.date }
            .toList()
        return PillMonthReview(month, today, slots)
    }

    override fun todaySummary(): PillTodaySummary = summaryOn(clock.today())

    /** 指定日期的摘要；界面用同一份日期取初值，避免与流错开一天。 */
    override fun summaryOn(date: LocalDate): PillTodaySummary = todaySummary(records.project(date), date)

    /**
     * 该日期是否落在服药计划内。
     *
     * 药板覆盖该日期即视为服药期间，包含药板内的安慰剂日：
     * 安慰剂日仍在服用包装内的药片，出血规律受整个包装影响。
     * 没有药板覆盖该日期时为 false。
     */
    override fun isOnMedication(date: LocalDate): Boolean =
        records.project(clock.today()).boardOn(date) != null

    /**
     * 当前药板在 [today] 这一天的缩略图。
     *
     * 今天落在刚换下的上一块板时优先显示那一块，
     * 与今日摘要里的粒序保持一致；没有药板时返回 null。
     */
    override fun thumbnail(today: LocalDate): PillboxThumbnail? {
        val data = records.project(today)
        val board = data.boardOn(today) ?: data.currentBoard() ?: return null
        val logs = data.logs.filter { it.boardId == board.id }.associateBy { it.date }
        val slots = (1..board.plannedCount).map { index ->
            val planDate = checkNotNull(board.dateOf(index))
            PillboxThumbnailSlot(
                index = index,
                date = planDate,
                kind = board.kindOf(index),
                state = when {
                    planDate in logs -> PillboxThumbnailState.TAKEN
                    NotTakenMark(board.id, planDate) in data.notTaken -> PillboxThumbnailState.NOT_TAKEN
                    planDate.isAfter(today) -> PillboxThumbnailState.PLANNED
                    else -> PillboxThumbnailState.NOT_RECORDED
                },
                writable = data.isWritable(board, planDate, today),
            )
        }
        return PillboxThumbnail(
            boardId = board.id,
            startDate = board.startDate,
            endDate = board.endDate,
            pillCount = board.pillCount,
            activeCount = board.activeCount,
            todayIndex = board.indexOf(today),
            slots = slots,
        )
    }

    fun observeSummary(today: LocalDate): Flow<PillTodaySummary> =
        store.records.map { todaySummary(it.project(today), today) }

    // 多月离线时，预览所见的当前板可能尚未落盘。重建该快照时沿用预览的创建时点供一致性校验。
    private fun PillboxRecords.forPreview(now: ZonedDateTime, original: PillBoard? = null): PillboxRecords {
        val created = original?.takeIf { board -> boards.none { it.id == board.id } }?.createdAt ?: now.toInstant()
        return rollContinuous(now.toLocalDate(), created)
    }

    private fun PillboxRecords.withoutNext(next: PillBoard?): PillboxRecords =
        if (next == null) this else copy(boards = boards - next)

    private fun PillBoard.canContinueAfterCorrection(today: LocalDate): Boolean =
        startDate.year >= 1 && endDate >= today && endDate <= LocalDate.of(9999, 12, 31).minusDays(PillBoard.DEFAULT_PILL_COUNT.toLong())

    @Synchronized
    fun previewBoardCorrection(boardId: String, date: LocalDate, index: Int = 1): WriteResult<BoardCorrection> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        val now = clock.now().atZone(clock.zone())
        val today = now.toLocalDate()
        val data = records.forPreview(now)
        val next = data.plannedBoard(today)?.next
        if (next != null && data.dayRecords.any { it.boardId == next.id }) return WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
        val preview = data.withoutNext(next).previewBoardCorrection(boardId, date, today, index)
        if (next != null && preview is WriteResult.Ok && !preview.value.corrected.canContinueAfterCorrection(today)) {
            return WriteResult.Error(Reason.INVALID_BOARD_START)
        }
        return preview
    }

    @Synchronized
    fun confirmBoardCorrection(preview: BoardCorrection): WriteResult<PillBoard> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        val now = clock.now().atZone(clock.zone())
        val today = now.toLocalDate()
        val data = records.forPreview(now, preview.original)
        val next = data.plannedBoard(today)?.next
        val base = data.withoutNext(next)
        val result = base.confirmBoardCorrection(preview, today)
        if (result is WriteResult.Error) return result
        val updated = (result as WriteResult.Ok).value
        if (updated === base) return WriteResult.Ok(preview.corrected)
        if (next == null) return commit(updated, preview.corrected)
        if (data.dayRecords.any { it.boardId == next.id }) return WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
        if (!preview.corrected.canContinueAfterCorrection(today)) return WriteResult.Error(Reason.INVALID_BOARD_START)
        // 后继只移动首日，不变更其 ID 或创建时点，已有闹钟按新的日期归属重排。
        val moved = next.copy(startDate = preview.corrected.endDate.plusDays(1))
        return commit(updated.copy(boards = updated.boards + moved), preview.corrected)
    }

    @Synchronized
    fun previewEndPlan(boardId: String, lastDate: LocalDate, scheduled: ReminderPlan?): WriteResult<EndPlanPreview> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        val now = clock.now().atZone(clock.zone())
        return records.forPreview(now).endPreview(boardId, lastDate, now, scheduled)
    }

    private fun PillboxRecords.endPreview(
        boardId: String,
        lastDate: LocalDate,
        now: ZonedDateTime,
        scheduled: ReminderPlan?,
    ): WriteResult<EndPlanPreview> {
        val result = previewEndPlan(boardId, lastDate, now, scheduled)
        if (result is WriteResult.Error) return result
        val next = plannedBoard(now.toLocalDate())?.next ?: return result
        val base = (result as WriteResult.Ok).value
        val dates = (1..next.plannedCount).map { checkNotNull(next.dateOf(it)) }
        val alarms = if (scheduled?.enabled == true) dates.filter { date ->
            scheduled.boardIdsByDate[date] == next.id && date.atTime(scheduled.time).atZone(now.zone).isAfter(now)
        } else emptyList()
        return WriteResult.Ok(base.copy(
            cancelledPlanDates = base.cancelledPlanDates + dates,
            cancelledReminderDates = base.cancelledReminderDates + alarms,
            conflictingLogs = base.conflictingLogs + dayRecords.filter { it.boardId == next.id }.sortedBy { it.date },
        ))
    }

    @Synchronized
    fun confirmEndPlan(preview: EndPlanPreview, scheduled: ReminderPlan?): WriteResult<PlanEnd> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        val now = clock.now().atZone(clock.zone())
        val data = records.forPreview(now, preview.board)
        if (data.currentBoard()?.lastPlannedDate == preview.end.lastDate) {
            return data.confirmEndPlan(preview, now, scheduled)
        }
        if (!preview.canConfirm || data.endPreview(preview.board.id, preview.end.lastDate, now, scheduled) != WriteResult.Ok(preview)) {
            return WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
        }
        val next = data.plannedBoard(now.toLocalDate())?.next
        val boards = data.withoutNext(next).boards.map { board ->
            if (board.id == preview.board.id) board.copy(lastPlannedDate = preview.end.lastDate) else board
        }
        return commit(data.copy(boards = boards), preview.end)
    }

    /** [date] 对应第 [index] 粒，可从手头已开封的药板开始记录。 */
    @Synchronized
    fun createBoard(date: LocalDate, index: Int, continuous: Boolean = false): WriteResult<PillBoard> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        if (index !in 1..PillBoard.DEFAULT_PILL_COUNT) return WriteResult.Error(Reason.INVALID_BOARD_START)
        val start = try {
            date.minusDays((index - 1).toLong())
        } catch (_: DateTimeException) {
            return WriteResult.Error(Reason.INVALID_BOARD_START)
        }
        val data = records
        data.currentBoard()?.let { current ->
            return if (current.startDate == start && data.previousBoard() == null) {
                WriteResult.Ok(current)
            } else {
                WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
            }
        }
        return addBoard(data, start, continuous)
    }

    /** 使用发起确认时的药板 ID，重复确认同一次换板只返回已创建的新板。 */
    @Synchronized
    fun startNextBoard(previousBoardId: String, start: LocalDate): WriteResult<PillBoard> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        val now = clock.now()
        val today = now.atZone(clock.zone()).toLocalDate()
        val data = records.rollContinuous(today, now)
        val current = data.currentBoard() ?: return WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
        if (current.id != previousBoardId) {
            val preceding = data.previousBoard()
            return if (preceding?.id == previousBoardId && current.startDate == start) {
                WriteResult.Ok(current)
            } else {
                WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
            }
        }
        if (today < current.endDate || data.boards.any { it.startDate > current.startDate }) {
            return WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
        }
        if (start <= current.endDate) return WriteResult.Error(Reason.OVERLAPPING_BOARD)
        return addBoard(data, start)
    }

    // 不传预期值与明确要求「仍未记录」是两种不同的操作。
    private data class Expected(val record: PillDayRecord?)

    override fun markTaken(date: LocalDate) = saveLog(null, date, null)

    /** 绑定本板、今日的一键操作，防止跨日后仍以当前时点覆盖昨天。 */
    fun markTaken(boardId: String, date: LocalDate) = saveLog(boardId, date, null)

    fun markTaken(boardId: String, date: LocalDate, expected: PillDayRecord?) =
        saveLog(boardId, date, null, Expected(expected))

    /** 补记或更正实际时点，保留原有归属日与记录 ID。 */
    fun recordTaken(date: LocalDate, actual: OffsetDateTime) = saveLog(null, date, actual)

    fun recordTaken(boardId: String, date: LocalDate, actual: OffsetDateTime) = saveLog(boardId, date, actual)

    fun recordTaken(boardId: String, date: LocalDate, actual: OffsetDateTime, expected: PillDayRecord?) =
        saveLog(boardId, date, actual, Expected(expected))

    /** 仅接收用户确认后的明确命令。过去的计划日允许按原板更正，无须虚构服用时间。 */
    override fun markNotTaken(boardId: String, date: LocalDate) = saveMark(boardId, date, mark = true)

    fun markNotTaken(boardId: String, date: LocalDate, expected: PillDayRecord?) =
        saveMark(boardId, date, mark = true, expected = Expected(expected))

    override fun undo(date: LocalDate) = saveMark(null, date, mark = false)

    fun undo(boardId: String, date: LocalDate) = saveMark(boardId, date, mark = false)

    fun undo(boardId: String, date: LocalDate, expected: PillDayRecord?) =
        saveMark(boardId, date, mark = false, expected = Expected(expected))

    @Synchronized
    private fun saveMark(
        boardId: String?,
        date: LocalDate,
        mark: Boolean,
        expected: Expected? = null,
    ): WriteResult<Unit> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        val now = clock.now()
        val today = now.atZone(clock.zone()).toLocalDate()
        if (mark && date > today) return WriteResult.Error(Reason.FUTURE_MEDICATION)
        val data = records.rollContinuous(today, now)
        val board = data.boardOn(date)
            ?: return if (boardId == null) WriteResult.Ok(Unit) else WriteResult.Error(Reason.NO_BOARD_FOR_DATE)
        if (boardId != null && board.id != boardId) return WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
        val key = NotTakenMark(board.id, date)
        val existing = data.recordOn(key)
        if (existing == null && !mark) return WriteResult.Ok(Unit)
        if (!data.isWritable(board, date, today)) return WriteResult.Error(Reason.CLOSED_BOARD)
        if (mark && existing == key) return WriteResult.Ok(Unit)
        if (expected != null && expected.record != existing) return WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
        return commit(
            data.copy(
                logs = if (existing is MedicationLog) data.logs - existing else data.logs,
                notTaken = if (mark) data.notTaken + key else data.notTaken - key,
            ),
            Unit,
        )
    }

    override fun reminderPlan(from: LocalDate, through: LocalDate): ReminderPlan? {
        val data = records
        if (data.currentBoard() == null) return null
        val settings = data.reminderSettings
        val time = settings.time?.takeIf { settings.enabled } ?: return null
        val byDate = data.plannedReminderDates(clock.today(), from, through)
        return ReminderPlan(enabled = true, time = time, boardIdsByDate = byDate)
    }

    override fun refreshReminders() = onRemindersChanged()

    override fun reminderSettings(): ReminderSettings = records.reminderSettings

    /**
     * 启停提醒并修改提醒时间。
     *
     * 关闭时保留上次设置的时间，方便重新开启；开启时必须已有时间，
     * 否则不写入，避免出现「已开启但不知道什么时候提醒」的状态。
     */
    @Synchronized
    override fun updateReminder(
        enabled: Boolean,
        time: java.time.LocalTime?,
    ): WriteResult<ReminderSettings> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        val now = clock.now()
        val data = records.rollContinuous(now.atZone(clock.zone()).toLocalDate(), now)
        val current = data.reminderSettings
        val targetTime = time ?: current.time
        if (enabled && targetTime == null) {
            return WriteResult.Error(Reason.INVALID_REMINDER_TIME)
        }
        val updated = ReminderSettings(enabled = enabled, time = targetTime)
        if (updated == current) return WriteResult.Ok(current)
        return commit(data.copy(reminderSettings = updated), updated)
    }

    /** 等待存储首次加载完成；真实存储异步加载时需要先等它，否则读到空快照。 */
    suspend fun awaitLoaded() = store.awaitLoaded()

    /** 清除本机数据后复位为「未建药板」；通知由清除流程统一取消，这里不重复处理。 */
    @Synchronized
    override fun onDataCleared() {
        store.clear()
    }

    private fun addBoard(data: PillboxRecords, start: LocalDate, continuous: Boolean = false): WriteResult<PillBoard> {
        if (start > LocalDate.MAX.minusDays((PillBoard.DEFAULT_PILL_COUNT - 1).toLong())) {
            return WriteResult.Error(Reason.INVALID_BOARD_START)
        }
        val board = PillBoard(id = RecordId.newId(), startDate = start, createdAt = clock.now())
        if (data.boards.any { it.startDate <= board.endDate && it.endDate >= start }) {
            return WriteResult.Error(Reason.OVERLAPPING_BOARD)
        }
        val added = data.copy(boards = data.boards + board, currentBoardId = board.id)
        if (!continuous) return commit(added, board)
        val today = board.createdAt.atZone(clock.zone()).toLocalDate()
        return when (val result = added.setContinuous(board.id, true, today, board.createdAt)) {
            is WriteResult.Error -> result
            is WriteResult.Ok -> commit(result.value, board)
        }
    }

    @Synchronized
    private fun saveLog(
        boardId: String?,
        date: LocalDate,
        specified: OffsetDateTime?,
        expected: Expected? = null,
    ): WriteResult<MedicationLog> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        val now = clock.now()
        val localNow = now.atZone(clock.zone())
        val today = localNow.toLocalDate()
        val actual = specified ?: localNow.toOffsetDateTime()
        val data = records.rollContinuous(today, now)
        val board = data.boardOn(date) ?: return WriteResult.Error(Reason.NO_BOARD_FOR_DATE)
        if (boardId != null && board.id != boardId) return WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
        if (date > today || actual.toInstant() > now) return WriteResult.Error(Reason.FUTURE_MEDICATION)
        if (boardId != null && specified == null && date != today) return WriteResult.Error(Reason.CLOSED_BOARD)
        if (!data.isWritable(board, date, today, allowHistory = specified != null)) {
            return WriteResult.Error(Reason.CLOSED_BOARD)
        }
        val key = NotTakenMark(board.id, date)
        val existing = data.recordOn(key)
        val log = MedicationLog(
            id = (existing as? MedicationLog)?.id ?: RecordId.newId(),
            boardId = board.id,
            date = date,
            takenAt = actual.toInstant().truncatedTo(ChronoUnit.MILLIS),
            offsetMinutes = actual.offset.totalSeconds / 60,
        )
        if (log == existing) return WriteResult.Ok(log)
        if (expected != null && expected.record != existing) return WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
        return commit(data.copy(logs = data.logs.filterNot { it.id == log.id } + log, notTaken = data.notTaken - key), log)
    }

    private fun <T> commit(data: PillboxRecords, value: T): WriteResult<T> {
        if (data === records) return WriteResult.Ok(value)
        if (!store.save(data)) return WriteResult.Error(Reason.WRITE_FAILED)
        refreshReminders()
        return WriteResult.Ok(value)
    }

    private fun todaySummary(data: PillboxRecords, today: LocalDate): PillTodaySummary {
        val board = data.boardOn(today) ?: return if (data.currentBoard() == null) {
            PillTodaySummary.NotConfigured
        } else {
            PillTodaySummary.NoPlanForToday
        }
        val index = checkNotNull(board.indexOf(today))
        val record = when (val entry = data.recordOn(NotTakenMark(board.id, today))) {
            is MedicationLog -> PillRecordState.Taken(entry.takenAt, entry.offsetMinutes)
            is NotTakenMark -> PillRecordState.NotTaken
            null -> PillRecordState.NotRecorded
        }
        val canEdit = data.isWritable(board, today, today)
        val savedReminderTime = data.reminderSettings.time.takeIf { canEdit }
        return PillTodaySummary.Configured(
            PillState(
                boardId = board.id,
                pillIndex = index,
                pillKind = board.kindOf(index),
                planDate = today,
                record = record,
                reminderTime = savedReminderTime.takeIf { data.reminderSettings.enabled },
                canEditRecord = canEdit,
                savedReminderTime = savedReminderTime,
            ),
        )
    }

    private fun boardView(data: PillboxRecords, date: LocalDate?, today: LocalDate): PillboxView {
        val requested = date?.let { data.boardOn(it) }
        val current = data.currentBoard()
        val board = requested ?: current
        val isCurrent = board != null && board.id == data.currentBoardId
        val continuous = data.plannedBoard(today) != null
        val canStartNextBoard = board != null && isCurrent && today >= board.endDate &&
            board.endDate < LocalDate.MAX && data.boards.none { it.startDate > board.startDate }
        return PillboxView(
            board = board,
            slots = board?.let { data.slotsOf(it, today) }.orEmpty(),
            todaySlot = data.todaySlot(today),
            history = data.boards.filter { current != null && it.startDate < current.startDate }.sortedByDescending { it.startDate },
            isCurrent = isCurrent,
            canStartNextBoard = canStartNextBoard,
            hasRequestedDate = requested != null,
            reminderSettings = data.reminderSettings,
            continuous = continuous,
        )
    }

    private fun PillboxRecords.currentBoard(): PillBoard? = boards.firstOrNull { it.id == currentBoardId }

    /** 紧邻当前板的上一块板。 */
    private fun PillboxRecords.previousBoard(): PillBoard? {
        val current = currentBoard() ?: return null
        return boards.filter { it.startDate < current.startDate }.maxByOrNull { it.startDate }
    }

    private fun PillboxRecords.boardOn(date: LocalDate): PillBoard? = boards.firstOrNull { it.indexOf(date) != null }

    private fun PillboxRecords.logOn(boardId: String, date: LocalDate): MedicationLog? =
        logs.firstOrNull { it.boardId == boardId && it.date == date }

    private fun PillboxRecords.recordOn(key: NotTakenMark): PillDayRecord? =
        logOn(key.boardId, key.date) ?: key.takeIf { it in notTaken }

    private fun PillboxRecords.slotsOf(board: PillBoard, today: LocalDate): List<PillSlot> {
        val logs = logs.filter { it.boardId == board.id }.associateBy { it.date }
        return (1..board.plannedCount).map { index ->
            val planDate = checkNotNull(board.dateOf(index))
            PillSlot(
                index = index,
                date = planDate,
                kind = board.kindOf(index),
                log = logs[planDate],
                boardId = board.id,
                editable = isWritable(board, planDate, today),
                notTaken = NotTakenMark(board.id, planDate) in notTaken,
            )
        }
    }

    /** 今天对应的粒；今天落在刚换下的上一块板时，指向那一粒。 */
    private fun PillboxRecords.todaySlot(today: LocalDate): PillSlot? {
        val board = boardOn(today) ?: return null
        val index = board.indexOf(today) ?: return null
        return PillSlot(
            index = index,
            date = today,
            kind = board.kindOf(index),
            log = logOn(board.id, today),
            boardId = board.id,
            editable = isWritable(board, today, today),
            notTaken = NotTakenMark(board.id, today) in notTaken,
        )
    }

    // 历史记录通过明确填写时间、确认未服用或撤销更改，过期的一键打卡不能写入旧板。
    // 时间回拨后，今天仍只允许当前板或刚换下的板末日参与打卡和排期。
    private fun PillboxRecords.isWritable(
        board: PillBoard,
        date: LocalDate,
        today: LocalDate,
        allowHistory: Boolean = true,
    ): Boolean {
        if (date > today) return false
        if (allowHistory && date < today) return true
        if (board.id == currentBoardId) return today <= board.endDate
        val previous = previousBoard()
        return previous?.id == board.id && date == board.endDate && today == board.endDate
    }
}
