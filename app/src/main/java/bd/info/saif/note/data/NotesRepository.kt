package bd.info.saif.note.data

import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * NotesRepository — the only way screens and the overlay touch Room.
 * Signatures match replica/architecture.md. Screens never touch the DAO.
 * Sync is a no-op stub with the same signatures (SyncStub.kt); swapping in
 * the real Phase 3 Supabase sync changes no screen code.
 */
class NotesRepository(private val dao: NoteDao) {

    companion object {
        /** BUG-016: the only legal values for the schema.sql CHECKs. */
        val VALID_TYPES = setOf("text", "checklist")
        val VALID_STATES = setOf("floating", "docked", "hidden", "in_app")
    }

    /**
     * BUG-016: Room annotations cannot express the schema.sql CHECKs
     * (state/type/transparency), so they are enforced here — the single
     * choke point every write passes through. Bad values are coerced to
     * the safe default, never thrown: a corrupt row must not crash the app.
     */
    private fun sanitize(note: NoteEntity): NoteEntity {
        val type = if (note.type in VALID_TYPES) note.type else "text"
        val state = if (note.state in VALID_STATES) note.state else "in_app"
        val transparency = note.transparency.coerceIn(0.10f, 1.0f)
        return if (type == note.type && state == note.state &&
            transparency == note.transparency
        ) note else note.copy(type = type, state = state, transparency = transparency)
    }

    fun observeNotes(): Flow<List<NoteEntity>> = dao.observeNotes()

    fun searchNotes(query: String): Flow<List<NoteEntity>> =
        if (query.isBlank()) observeNotes() else dao.searchNotes(query)

    suspend fun getNote(id: String): NoteEntity? = dao.getNote(id)

    fun observeItems(noteId: String): Flow<List<ChecklistItemEntity>> = dao.observeItems(noteId)

    suspend fun getItems(noteId: String): List<ChecklistItemEntity> = dao.getItems(noteId)

    /** v5: everything the backup export needs — all notes with items. */
    suspend fun getAllNotesWithItems(): List<NoteWithItems> =
        dao.observeNotes().first().map { note ->
            NoteWithItems(note, dao.getItems(note.id), dao.getPendingReminder(note.id))
        }

    /** BUG-005: checklist progress for the list card — (done, total). */
    fun observeItemCounts(noteId: String): Flow<Pair<Int, Int>> =
        dao.observeItems(noteId).map { items -> items.count { it.done } to items.size }

    fun observeNoteWithItems(noteId: String): Flow<NoteWithItems> = combine(
        dao.observeNotes(), dao.observeItems(noteId)
    ) { notes, items ->
        val note = notes.firstOrNull { it.id == noteId }
            ?: NoteEntity(id = noteId)
        NoteWithItems(note, items, dao.getPendingReminder(noteId))
    }

    suspend fun createNote(
        body: String = "",
        type: String = "text",
        color: String = "yellow",
        icon: String = "note",
        // BUG-006: new notes use the Settings default transparency.
        transparency: Float = 1.0f
    ): String {
        // BUG-016: z-order is assigned inside the DAO transaction, so two
        // concurrent creates can no longer read the same maxZOrder().
        val note = sanitize(
            NoteEntity(bodyText = body, type = type, color = color, icon = icon,
                transparency = transparency)
        )
        return dao.insertNoteAssigningZOrder(note).id
    }

    suspend fun updateNote(note: NoteEntity) {
        dao.updateNote(sanitize(note).copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun setState(id: String, state: String) {
        // BUG-016: an illegal state is ignored, not written.
        if (state !in VALID_STATES) return
        val note = dao.getNote(id) ?: return
        updateNote(note.copy(state = state))
    }

    /** Move a note to the front; docked notes keep their order (recon v3.56). */
    suspend fun bringToFront(id: String) {
        // BUG-016: transactional — same maxZOrder race as createNote.
        dao.bringToFrontTx(id)
    }

    suspend fun deleteNote(id: String) = dao.softDeleteNote(id)

    /**
     * BUG-012: backing out of an untouched note leaves no note behind.
     * Deletes the note only if it is truly empty — no body text, no
     * checklist items, no pending reminder. Returns true if deleted.
     * Callers must save dirty edits FIRST, or a just-typed note would
     * look empty in Room (autosave is debounced 500ms).
     */
    suspend fun deleteNoteIfEmpty(id: String): Boolean {
        val note = dao.getNote(id) ?: return false
        if (note.bodyText.isNotBlank()) return false
        if (dao.getItemCount(id) > 0) return false
        if (dao.getPendingReminder(id) != null) return false
        dao.softDeleteNote(id)
        return true
    }

    // -- BUG-011: real type conversion (lines <-> items) --------------------
    /** Text -> checklist: the body's non-blank lines become the items. */
    suspend fun convertToChecklist(noteId: String, body: String) {
        val items = body.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapIndexed { i, line ->
                ChecklistItemEntity(noteId = noteId, text = line, sortOrder = i)
            }.toList()
        dao.convertToChecklist(noteId, items)
    }

    /** Checklist -> text: the items become the body's lines. The items
     *  stay in the DB; switching back regenerates them from the edited
     *  text. (Done states do not survive a round trip — documented.) */
    suspend fun convertToText(noteId: String, items: List<ChecklistItemEntity>) {
        dao.convertToText(noteId, items.joinToString("\n") { it.text })
    }

    /** v4: duplicate a note (editor overflow) — new id, same text/type/
     *  colour/icon/transparency, checklist items copied with new ids.
     *  Takes the in-memory note so unsaved editor edits are included. */
    suspend fun duplicateNote(note: NoteEntity, items: List<ChecklistItemEntity>): String {
        val now = System.currentTimeMillis()
        val copy = sanitize(
            note.copy(
                id = UUID.randomUUID().toString(),
                createdAt = now,
                updatedAt = now
            )
        )
        // BUG-016: z-order assigned inside the DAO transaction.
        dao.insertNoteAssigningZOrder(copy)
        items.forEach {
            dao.insertItem(
                it.copy(id = UUID.randomUUID().toString(), noteId = copy.id)
            )
        }
        return copy.id
    }

    suspend fun toggleItem(item: ChecklistItemEntity) {
        dao.updateItem(item.copy(done = !item.done, updatedAt = System.currentTimeMillis()))
    }

    suspend fun addChecklistItem(noteId: String, text: String) {
        // Order is the count of existing items; Room enforces (noteId, sortOrder) unique.
        val order = dao.getItemCount(noteId)
        dao.insertItem(ChecklistItemEntity(noteId = noteId, text = text, sortOrder = order))
    }

    suspend fun updateItemText(item: ChecklistItemEntity, text: String) {
        dao.updateItem(item.copy(text = text, updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteItem(item: ChecklistItemEntity) = dao.deleteItem(item)

    suspend fun setReminder(noteId: String, atEpochMs: Long): String {
        dao.getPendingReminder(noteId)?.let {
            dao.updateReminder(it.copy(status = "cancelled"))
        }
        val reminder = ReminderEntity(noteId = noteId, scheduledAt = atEpochMs)
        dao.insertReminder(reminder)
        return reminder.id
    }

    suspend fun cancelReminder(noteId: String) {
        dao.getPendingReminder(noteId)?.let {
            dao.updateReminder(it.copy(status = "cancelled"))
        }
    }

    suspend fun getVisibleNotes(): List<NoteEntity> = dao.getVisibleNotes()

    suspend fun purgeDeletedOlderThan(days: Int = 30) {
        val before = System.currentTimeMillis() - days * 24L * 60 * 60 * 1000
        dao.purgeDeleted(before)
    }
}
