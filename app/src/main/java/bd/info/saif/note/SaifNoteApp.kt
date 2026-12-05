package bd.info.saif.note

import android.app.Application
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import bd.info.saif.note.data.AppDatabase
import bd.info.saif.note.data.CleanupWorker
import bd.info.saif.note.data.NoOpSyncService
import bd.info.saif.note.data.NotesRepository
import java.util.concurrent.TimeUnit

/**
 * SaifNote application — wires Room, the repository, and the no-op sync.
 *
 * BUG-012 / BUG-004: a fresh install used to seed 3 sample notes whenever
 * the DB was empty — so the empty state was never reachable on first run,
 * and the seeded "Call the bank" reminder was created as a Room row only,
 * with no AlarmManager alarm, so it could never fire. Seeding is gone:
 * a fresh install shows the empty state, and no code path creates a
 * reminder without an alarm anymore (editor schedules, BootReceiver
 * re-schedules). The only reminder-creation points are the editor and
 * the boot re-schedule — both go through ReminderScheduler.
 */
class SaifNoteApp : Application() {

    val repository: NotesRepository by lazy {
        NotesRepository(AppDatabase.get(this).noteDao())
    }

    /** Phase 3 sync — no-op in v1; same signatures as the real sync. */
    val sync = NoOpSyncService()

    override fun onCreate() {
        super.onCreate()
        // BUG-015: purge soft-deleted notes older than 30 days, once a day.
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "saifnote-cleanup",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<CleanupWorker>(1, TimeUnit.DAYS).build()
        )
    }
}
