package bd.info.saif.note.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/**
 * BUG-015: soft-deleted notes were never purged — `purgeDeletedOlderThan`
 * existed in the repository with zero callers, and the `CleanupWorker`
 * the architecture promised was never built. Deleted rows accumulated in
 * `saifnote.db` forever. This worker runs once a day (enqueued in
 * `SaifNoteApp`) and purges rows deleted more than 30 days ago. It is a
 * janitor: a failure is not retried, it just runs again tomorrow.
 */
class CleanupWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val dao = AppDatabase.get(applicationContext).noteDao()
            NotesRepository(dao).purgeDeletedOlderThan(30)
            Result.success()
        } catch (e: Exception) {
            Result.failure()
        }
    }
}
