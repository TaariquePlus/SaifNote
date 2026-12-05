package bd.info.saif.note.data

/**
 * BUG-012 / BUG-004: the seed data (3 sample notes, one with a reminder)
 * is deleted. A fresh install used to seed whenever the DB was empty, so
 * the empty state was never reachable — and the seeded reminder was a
 * Room row only, with no AlarmManager alarm, so it could never fire.
 * A fresh install now shows the empty state, and no code path creates a
 * reminder without an alarm anymore.
 */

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
