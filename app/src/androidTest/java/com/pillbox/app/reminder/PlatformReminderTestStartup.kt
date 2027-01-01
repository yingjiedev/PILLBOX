package com.pillbox.app.reminder

import android.content.Context
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.pillbox.app.PillboxApplication
import com.pillbox.core.model.focus.FocusStorageState
import com.pillbox.core.model.store.StorageState
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/**
 * A platform-only test constructs synthetic alarms without a corresponding Room plan.
 * The real startup worker/reconcile correctly removes such orphan alarms. Wait for
 * initial storage and the first real scheduled reconciliation before creating that
 * fixture; do not disable the worker or skip its real startup path.
 *
 * In the cold-start integration run the denied-permission scheduler test collided
 * with the real worker's initial SUCCESS, on the same shared scheduler state.
 */
internal fun awaitPlatformReminderTestStartup(context: Context) {
    val app = context.applicationContext as PillboxApplication
    runBlocking {
        withTimeout(10_000) {
            app.pillbox.awaitLoaded()
            app.focus.awaitLoaded()
            app.focusStore.awaitPendingWrites()
        }
    }
    assertEquals("Medication storage available before isolated test", StorageState.SAVED, app.pillbox.storageState.value)
    assertEquals("Focus storage available before isolated test", FocusStorageState.SAVED, app.focus.storageState.value)

    val workManager = WorkManager.getInstance(app)
    val deadline = SystemClock.elapsedRealtime() + 15_000
    fun initialRunCompleted(): Boolean {
        val active = workManager.getWorkInfosForUniqueWork(ReminderRescheduleWorker.WORK_NAME)
            .get(3, TimeUnit.SECONDS).filterNot { it.state.isFinished }
        // The initial periodic request is eligible immediately. Once it finishes,
        // its next eligible run is in the future, not competing with this fixture.
        return active.size == 1 && active.single().state == WorkInfo.State.ENQUEUED &&
            active.single().nextScheduleTimeMillis > System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(1)
    }
    var settled = initialRunCompleted()
    while (!settled && SystemClock.elapsedRealtime() < deadline) {
        SystemClock.sleep(50)
        settled = initialRunCompleted()
    }
    assertTrue("Startup periodic reminder reconciliation did not finish", settled)
    // Ensure the actual restored focus state is reconciled BEFORE synthetic alarm setup.
    app.focus.refreshAlert()
}

/** CI explicitly selects both states; do not let a granted-state test take the denial branch. */
internal fun assertExpectedNotificationPermission(allowed: Boolean) {
    when (InstrumentationRegistry.getArguments().getString("expectedNotificationPermission")) {
        "granted" -> assertTrue("Expected actual notification access", allowed)
        "denied" -> assertTrue("Expected notification access to be denied", !allowed)
    }
}
