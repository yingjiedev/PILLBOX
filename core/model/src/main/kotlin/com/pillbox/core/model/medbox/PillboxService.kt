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
)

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
        boardView(records, date, today)

    fun observeBoard(date: LocalDate?, today: LocalDate): Flow<PillboxView> =
        store.records.map { boardView(it, date, today) }

    fun monthReview(month: YearMonth, today: LocalDate = clock.today()): PillMonthReview =
        records.monthReview(month, today)

    fun observeMonthReview(month: YearMonth, today: LocalDate): Flow<PillMonthReview> =
        store.records.map { it.monthReview(month, today) }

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

    override fun todaySummary(): PillTodaySummary = todaySummary(records, clock.today())

    /** 指定日期的摘要；界面用同一份日期取初值，避免与流错开一天。 */
    override fun summaryOn(date: LocalDate): PillTodaySummary = todaySummary(records, date)

    /**
     * 该日期是否落在服药计划内。
     *
     * 药板覆盖该日期即视为服药期间，包含药板内的安慰剂日：
     * 安慰剂日仍在服用包装内的药片，出血规律受整个包装影响。
     * 没有药板覆盖该日期时为 false。
     */
    override fun isOnMedication(date: LocalDate): Boolean =
        records.boardOn(date) != null

    /**
     * 当前药板在 [today] 这一天的缩略图。
     *
     * 今天落在刚换下的上一块板时优先显示那一块，
     * 与今日摘要里的粒序保持一致；没有药板时返回 null。
     */
    override fun thumbnail(today: LocalDate): PillboxThumbnail? {
        val data = records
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
        store.records.map { todaySummary(it, today) }

    @Synchronized
    fun previewBoardCorrection(boardId: String, date: LocalDate, index: Int = 1): WriteResult<BoardCorrection> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        return records.previewBoardCorrection(boardId, date, clock.today(), index)
    }

    @Synchronized
    fun confirmBoardCorrection(preview: BoardCorrection): WriteResult<PillBoard> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        val data = records
        return when (val result = data.confirmBoardCorrection(preview, clock.today())) {
            is WriteResult.Error -> result
            is WriteResult.Ok -> if (result.value === data) WriteResult.Ok(preview.corrected)
                else commit(result.value, preview.corrected)
        }
    }

    @Synchronized
    fun previewEndPlan(boardId: String, lastDate: LocalDate, scheduled: ReminderPlan?): WriteResult<EndPlanPreview> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        return records.previewEndPlan(boardId, lastDate, clock.now().atZone(clock.zone()), scheduled)
    }

    @Synchronized
    fun confirmEndPlan(preview: EndPlanPreview, scheduled: ReminderPlan?): WriteResult<PlanEnd> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        val data = records
        val result = data.confirmEndPlan(preview, clock.now().atZone(clock.zone()), scheduled)
        if (result is WriteResult.Error) return result
        if (data.currentBoard()?.lastPlannedDate == preview.end.lastDate) return result
        val boards = data.boards.map { board ->
            if (board.id == preview.board.id) board.copy(lastPlannedDate = preview.end.lastDate) else board
        }
        return commit(data.copy(boards = boards), preview.end)
    }

    /** [date] 对应第 [index] 粒，可从手头已开封的药板开始记录。 */
    @Synchronized
    fun createBoard(date: LocalDate, index: Int): WriteResult<PillBoard> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        if (index !in 1..PillBoard.DEFAULT_PILL_COUNT) return WriteResult.Error(Reason.INVALID_BOARD_START)
        val start = try {
            date.minusDays((index - 1).toLong())
        } catch (_: DateTimeException) {
            return WriteResult.Error(Reason.INVALID_BOARD_START)
        }
        val data = records
        data.currentBoard()?.let { current ->
            return if (current.startDate == start && data.boards.size == 1) {
                WriteResult.Ok(current)
            } else {
                WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
            }
        }
        return addBoard(data, start)
    }

    /** 使用发起确认时的药板 ID，重复确认同一次换板只返回已创建的新板。 */
    @Synchronized
    fun startNextBoard(previousBoardId: String, start: LocalDate): WriteResult<PillBoard> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        val data = records
        val current = data.currentBoard() ?: return WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
        if (current.id != previousBoardId) {
            val preceding = data.previousBoard()
            return if (preceding?.id == previousBoardId && current.startDate == start) {
                WriteResult.Ok(current)
            } else {
                WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
            }
        }
        if (clock.today() < current.endDate) return WriteResult.Error(Reason.BOARD_CHANGE_UNAVAILABLE)
        if (start <= current.endDate) return WriteResult.Error(Reason.OVERLAPPING_BOARD)
        return addBoard(data, start)
    }

    @Synchronized
    override fun markTaken(date: LocalDate): WriteResult<MedicationLog> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        val now = clock.now()
        val localNow = now.atZone(clock.zone())
        return saveLog(date, localNow.toOffsetDateTime(), localNow.toLocalDate(), now, explicitTime = false)
    }

    /** 补记或更正实际时点，保留原有归属日与记录 ID。 */
    @Synchronized
    fun recordTaken(date: LocalDate, actual: OffsetDateTime): WriteResult<MedicationLog> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        val now = clock.now()
        return saveLog(date, actual, now.atZone(clock.zone()).toLocalDate(), now, explicitTime = true)
    }

    @Synchronized
    override fun undo(date: LocalDate): WriteResult<Unit> {
        if (!store.isLoaded) return WriteResult.Error(Reason.WRITE_FAILED)
        val data = records
        val board = data.boardOn(date) ?: return WriteResult.Ok(Unit)
        // 没有记录时幂等成功：重复点击或过期重试都不该报错。
        val log = data.logOn(board.id, date) ?: return WriteResult.Ok(Unit)
        if (!data.isWritable(board, date, clock.today())) return WriteResult.Error(Reason.CLOSED_BOARD)
        return commit(data.copy(logs = data.logs - log), Unit)
    }

    override fun reminderPlan(from: LocalDate, through: LocalDate): ReminderPlan? {
        val data = records
        val current = data.currentBoard() ?: return null
        val settings = data.reminderSettings
        val time = settings.time?.takeIf { settings.enabled } ?: return null
        val today = clock.today()
        val first = maxOf(from, today)
        val byDate = buildMap {
            // 板末提前确认下一板后，今天仍归上一板。只带入可写的当天，避免时钟回拨重排历史。
            if (today in first..through && current.startDate > today) {
                val slot = data.todaySlot(today)
                if (slot != null && slot.editable && slot.log == null) put(today, slot.boardId)
            }
            val completed = data.logs.filter { it.boardId == current.id }.mapTo(mutableSetOf()) { it.date }
            for (index in 1..current.plannedCount) {
                val date = checkNotNull(current.dateOf(index))
                if (date in first..through && date !in completed) put(date, current.id)
            }
        }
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
        val data = records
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
    override fun onDataCleared() {
        store.clear()
    }

    private fun addBoard(data: PillboxRecords, start: LocalDate): WriteResult<PillBoard> {
        if (start > LocalDate.MAX.minusDays((PillBoard.DEFAULT_PILL_COUNT - 1).toLong())) {
            return WriteResult.Error(Reason.INVALID_BOARD_START)
        }
        val board = PillBoard(id = RecordId.newId(), startDate = start, createdAt = clock.now())
        if (data.boards.any { it.startDate <= board.endDate && it.endDate >= start }) {
            return WriteResult.Error(Reason.OVERLAPPING_BOARD)
        }
        return commit(data.copy(boards = data.boards + board, currentBoardId = board.id), board)
    }

    private fun saveLog(
        date: LocalDate,
        actual: OffsetDateTime,
        today: LocalDate,
        now: Instant,
        explicitTime: Boolean,
    ): WriteResult<MedicationLog> {
        val data = records
        val board = data.boardOn(date) ?: return WriteResult.Error(Reason.NO_BOARD_FOR_DATE)
        if (date > today || actual.toInstant() > now) return WriteResult.Error(Reason.FUTURE_MEDICATION)
        if (!data.isWritable(board, date, today, allowHistory = explicitTime)) {
            return WriteResult.Error(Reason.CLOSED_BOARD)
        }
        val existing = data.logOn(board.id, date)
        val log = MedicationLog(
            id = existing?.id ?: RecordId.newId(),
            boardId = board.id,
            date = date,
            takenAt = actual.toInstant().truncatedTo(ChronoUnit.MILLIS),
            offsetMinutes = actual.offset.totalSeconds / 60,
        )
        if (log == existing) return WriteResult.Ok(log)
        return commit(data.copy(logs = data.logs.filterNot { it.id == log.id } + log), log)
    }

    private fun <T> commit(data: PillboxRecords, value: T): WriteResult<T> {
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
        val record = data.logOn(board.id, today)?.let { PillRecordState.Taken(it.takenAt, it.offsetMinutes) }
        val canEdit = data.isWritable(board, today, today)
        val savedReminderTime = data.reminderSettings.time.takeIf { canEdit }
        return PillTodaySummary.Configured(
            PillState(
                boardId = board.id,
                pillIndex = index,
                pillKind = board.kindOf(index),
                planDate = today,
                record = record ?: PillRecordState.NotRecorded,
                reminderTime = savedReminderTime.takeIf { data.reminderSettings.enabled },
                canEditRecord = canEdit,
                savedReminderTime = savedReminderTime,
            ),
        )
    }

    private fun boardView(data: PillboxRecords, date: LocalDate?, today: LocalDate): PillboxView {
        val requested = date?.let { data.boardOn(it) }
        val board = requested ?: data.currentBoard()
        val isCurrent = board != null && board.id == data.currentBoardId
        val canStartNextBoard =
            board != null && isCurrent && today >= board.endDate && board.endDate < LocalDate.MAX
        return PillboxView(
            board = board,
            slots = board?.let { data.slotsOf(it, today) }.orEmpty(),
            todaySlot = data.todaySlot(today),
            history = data.boards.filterNot { it.id == data.currentBoardId }.sortedByDescending { it.startDate },
            isCurrent = isCurrent,
            canStartNextBoard = canStartNextBoard,
            hasRequestedDate = requested != null,
            reminderSettings = data.reminderSettings,
        )
    }

    private fun PillboxRecords.currentBoard(): PillBoard? = boards.firstOrNull { it.id == currentBoardId }

    /** 紧邻当前板的上一块板。 */
    private fun PillboxRecords.previousBoard(): PillBoard? =
        boards.filter { it.id != currentBoardId }.maxByOrNull { it.startDate }

    private fun PillboxRecords.boardOn(date: LocalDate): PillBoard? = boards.firstOrNull { it.indexOf(date) != null }

    private fun PillboxRecords.logOn(boardId: String, date: LocalDate): MedicationLog? =
        logs.firstOrNull { it.boardId == boardId && it.date == date }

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
        )
    }

    // 历史记录只能通过明确填写实际时间的编辑器更改，过期的一键打卡不能写入旧板。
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
