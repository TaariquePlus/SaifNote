package bd.info.saif.note.data

/**
 * Seed data — 3 sample notes on first launch, fresh copy, nothing from the
 * original app: one text note, one checklist, one scheduled note.
 * Only called when the database is empty (checked by the caller).
 */
object SeedData {
    suspend fun seedIfEmpty(repo: NotesRepository) {
        repo.createNote(
            body = "Welcome to SaifNote.\n\nWrite a note, float it over any app, and it stays with you.",
            type = "text", color = "yellow", icon = "note"
        )

        val listId = repo.createNote(
            body = "Groceries",
            type = "checklist", color = "green", icon = "cart"
        )
        repo.addChecklistItem(listId, "Rice")
        repo.addChecklistItem(listId, "Eggs")
        repo.addChecklistItem(listId, "Tea")

        val remindId = repo.createNote(
            body = "Call the bank before lunch.",
            type = "text", color = "blue", icon = "alarm"
        )
        // Scheduled one hour from first launch; the user can change or cancel it.
        repo.setReminder(remindId, System.currentTimeMillis() + 60 * 60 * 1000)
    }
}

/**
 * SyncStub — Phase 3 sync, not built yet. Same signatures the real sync will
 * have, all no-ops, so screens and the repository never depend on a server.
 * v1 is fully local: no account, no network, nothing leaves the device.
 */
interface SyncService {
    suspend fun pushNotes(): Int // returns number pushed (0 in v1)
    suspend fun pullNotes(): Int // returns number pulled (0 in v1)
    val isEnabled: Boolean
}

class NoOpSyncService : SyncService {
    override suspend fun pushNotes(): Int = 0
    override suspend fun pullNotes(): Int = 0
    override val isEnabled: Boolean = false
}
