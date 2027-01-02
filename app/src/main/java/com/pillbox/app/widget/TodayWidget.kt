package com.pillbox.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.pillbox.app.AppPrivacyPreferences
import com.pillbox.app.MainActivity
import com.pillbox.app.PillboxApplication
import com.pillbox.app.R
import com.pillbox.core.model.medbox.PillRecordState
import com.pillbox.core.model.medbox.PillTodaySummary
import com.pillbox.core.model.store.StorageState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** RemoteViews 和读屏只接收三种通用状态，禁止传递药品、计划日期、粒序、打卡类型或时间。 */
internal enum class WidgetStatus(val text: Int, val symbol: Int) {
    OPEN(R.string.widget_today_private, R.drawable.widget_private),
    WAITING(R.string.widget_today_waiting, R.drawable.widget_waiting),
    DONE(R.string.widget_today_done, R.drawable.widget_done),
}

internal fun widgetStatus(summary: PillTodaySummary?): WidgetStatus =
    when ((summary as? PillTodaySummary.Configured)?.state?.record) {
        null -> WidgetStatus.OPEN
        PillRecordState.NotRecorded -> WidgetStatus.WAITING
        PillRecordState.NotTaken, is PillRecordState.Taken -> WidgetStatus.DONE
    }

internal object TodayWidget {
    private const val PREFS = "today_widget_visibility"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val worker = Mutex()
    private val gate = Any()
    private var revision = 0L
    private var completed = 0L
    private var clearing = false
    private data class Face(val status: WidgetStatus, val hidden: Boolean, val locked: Boolean = false)
    // 锁定期间保留用户为每个小组件选择的显示方式，读取失败也不显示记录。
    private fun locked(context: Context) =
        runCatching { AppPrivacyPreferences.read(context).locked }.getOrDefault(true)
    private val rendered = mutableMapOf<Int, Face>()

    private fun preferences(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun provider(context: Context) = ComponentName(context, TodayWidgetProvider::class.java)
    private fun key(id: Int) = "hidden_$id"

    fun isHidden(context: Context, widgetId: Int): Boolean =
        runCatching { preferences(context).getBoolean(key(widgetId), false) }.getOrDefault(true)

    /** 只保存实例级隐私开关，不缓存健康记录。调用方在 IO 线程执行。 */
    fun setHidden(context: Context, widgetId: Int, hidden: Boolean): Boolean {
        val app = context.applicationContext
        val saved = changeVisibility(app, widgetId, hidden)
        refresh(app)
        return saved
    }

    internal suspend fun toggle(context: Context, widgetId: Int) {
        val app = context.applicationContext
        changeVisibility(app, widgetId, null)
        drain(app)
    }

    private fun changeVisibility(context: Context, id: Int, hidden: Boolean?): Boolean = synchronized(gate) {
        if (locked(context)) return@synchronized false
        val manager = AppWidgetManager.getInstance(context)
        val owner = provider(context)
        val valid = runCatching {
            id > 0 && id in manager.getAppWidgetIds(owner) && manager.getAppWidgetInfo(id)?.provider == owner
        }.getOrDefault(false)
        if (!valid) return@synchronized false
        val target = hidden ?: !isHidden(context, id)
        val written = runCatching { preferences(context).edit().putBoolean(key(id), target).commit() }.getOrDefault(false)
        if (!written) runCatching { preferences(context).edit().putBoolean(key(id), true).apply() }
        revision++
        rendered.remove(id)
        if (target || !written) publish(context, manager, id, Face(WidgetStatus.OPEN, true))
        written
    }

    internal fun restore(context: Context, oldIds: IntArray, newIds: IntArray) = synchronized(gate) {
        val prefs = preferences(context)
        val original = prefs.all
        val edit = prefs.edit()
        oldIds.forEach { edit.remove(key(it)) }
        newIds.forEachIndexed { index, id ->
            val old = oldIds.getOrNull(index)?.let { original[key(it)] as? Boolean }
            edit.putBoolean(key(id), old ?: true)
        }
        edit.apply()
        rendered.clear()
        revision++
        Unit
    }

    internal suspend fun remove(context: Context, ids: IntArray) {
        val app = context.applicationContext
        synchronized(gate) {
            val edit = preferences(app).edit()
            ids.forEach { id ->
                rendered.remove(id)
                edit.remove(key(id))
                privacyIntent(app, id, create = false)?.cancel()
            }
            edit.apply()
            revision++
        }
        drain(app)
    }

    fun beginClear(context: Context) {
        synchronized(gate) { clearing = true; revision++ }
        refresh(context)
    }

    fun finishClear(context: Context) {
        synchronized(gate) { clearing = false; revision++ }
        refresh(context)
    }

    /** 存储完成、失败与前台恢复均可调用。重复请求合并，未改变的卡片不重复发送。 */
    fun refresh(context: Context) {
        val app = context.applicationContext
        synchronized(gate) { revision++ }
        scope.launch { drain(app) }
    }

    /** 来自系统的更新和尺寸变化需要完整重绘，不能依赖宿主仍持有上次的 RemoteViews。 */
    suspend fun refreshNow(context: Context) = withContext(Dispatchers.IO) {
        synchronized(gate) {
            rendered.clear()
            revision++
        }
        drain(context.applicationContext)
    }

    private suspend fun drain(context: Context) = worker.withLock {
        while (true) {
            val ticket = synchronized(gate) { revision.takeIf { it != completed } } ?: break
            try {
                render(context, ticket)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // 宿主服务临时不可用时丢弃缓存，下一次刷新完整重绘。
                synchronized(gate) { rendered.clear() }
            }
            synchronized(gate) { completed = ticket }
        }
    }

    private suspend fun render(context: Context, ticket: Long) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(provider(context))
        val protected = locked(context)
        val read = synchronized(gate) {
            if (ticket != revision) return
            rendered.keys.retainAll(ids.toSet())
            !protected && !clearing && ids.any { !isHidden(context, it) }
        }
        runCatching { scheduleWidgetMidnight(context, read) }
        if (ids.isEmpty()) return

        fun show(status: WidgetStatus) = synchronized(gate) {
            // 慢查询返回前可能已切换隐私、清空或跨日，旧结果不能覆盖新版本。
            if (ticket != revision) return@synchronized
            ids.forEach { id ->
                val hidden = protected || isHidden(context, id)
                val safe = if (hidden || clearing) WidgetStatus.OPEN else status
                publish(context, manager, id, Face(safe, hidden, protected))
            }
        }

        if (!read || context !is PillboxApplication) return show(WidgetStatus.OPEN)
        val status = try {
            val service = context.pillbox
            if (service.storageState.value == StorageState.LOADING) {
                show(WidgetStatus.OPEN)
                withTimeoutOrNull(4_000) { service.awaitLoaded() }
            }
            if (service.storageState.value != StorageState.SAVED) return show(WidgetStatus.OPEN)
            val today = context.medicationClock.today()
            val summary = service.summaryOn(today)
            if (service.storageState.value == StorageState.SAVED && today == context.medicationClock.today()) {
                widgetStatus(summary)
            } else WidgetStatus.OPEN
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            WidgetStatus.OPEN
        }
        show(status)
    }

    private fun publish(context: Context, manager: AppWidgetManager, id: Int, face: Face) {
        if (rendered[id] == face) return
        try {
            manager.updateAppWidget(id, views(context, id, face.status, face.hidden, face.locked))
            rendered[id] = face
        } catch (_: Exception) {
            rendered.remove(id)
            // 单个宿主失败不阻断其他实例，也不要用旧的详细状态替代失败提示。
            runCatching { manager.updateAppWidget(id, views(context, id, WidgetStatus.OPEN, hidden = true)) }
        }
    }

    internal fun views(context: Context, id: Int, status: WidgetStatus, hidden: Boolean, locked: Boolean = false): RemoteViews {
        val visible = if (locked || hidden) WidgetStatus.OPEN else status
        val label = context.getString(visible.text)
        val description = if (visible == WidgetStatus.OPEN) context.getString(R.string.widget_today_open)
            else context.getString(R.string.widget_today_status_open, label)
        val open = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_TODAY
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val click = PendingIntent.getActivity(
            context, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return RemoteViews(context.packageName, R.layout.widget_today).apply {
            setTextViewText(R.id.widget_status, label)
            setImageViewResource(R.id.widget_symbol, visible.symbol)
            setContentDescription(R.id.widget_root, description)
            setOnClickPendingIntent(R.id.widget_root, click)
            setImageViewResource(R.id.widget_privacy, if (locked || hidden) R.drawable.widget_eye_off else R.drawable.widget_eye)
            val action = when {
                locked -> R.string.widget_today_open
                hidden -> R.string.widget_today_reveal
                else -> R.string.widget_today_hide
            }
            setContentDescription(R.id.widget_privacy, context.getString(action))
            setOnClickPendingIntent(R.id.widget_privacy, if (locked) click else privacyIntent(context, id, create = true))
        }
    }

    private fun privacyIntent(context: Context, id: Int, create: Boolean): PendingIntent? {
        val click = Intent(context, TodayWidgetProvider::class.java)
            .setAction(ACTION_TOGGLE_PRIVACY)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        val flags = PendingIntent.FLAG_IMMUTABLE or
            (if (create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE)
        return PendingIntent.getBroadcast(context, id, click, flags)
    }
}
