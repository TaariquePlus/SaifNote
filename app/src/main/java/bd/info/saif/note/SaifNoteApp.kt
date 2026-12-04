package bd.info.saif.note

import android.app.Application
import bd.info.saif.note.data.AppDatabase
import bd.info.saif.note.data.NoOpSyncService
import bd.info.saif.note.data.NotesRepository
import bd.info.saif.note.data.SeedData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * SaifNote application — wires Room, the repository, and the no-op sync.
 * Seeds 3 sample notes (text, checklist, scheduled) only when empty.
 */
class SaifNoteApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val repository: NotesRepository by lazy {
        NotesRepository(AppDatabase.get(this).noteDao())
    }

    /** Phase 3 sync — no-op in v1; same signatures as the real sync. */
    val sync = NoOpSyncService()

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            val existing = repository.observeNotes().first()
            if (existing.isEmpty()) {
                SeedData.seedIfEmpty(repository)
            }
        }
    }
}
