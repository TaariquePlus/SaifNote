package bd.info.saif.note.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import bd.info.saif.note.data.ChecklistItemEntity
import bd.info.saif.note.data.NoteEntity
import bd.info.saif.note.data.NoteWithItems
import bd.info.saif.note.data.NotesRepository
import bd.info.saif.note.data.SaifPrefs
import bd.info.saif.note.reminders.fireDueReminders
import bd.info.saif.note.widget.SaifNoteWidget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * NotesViewModel — thin wrapper over NotesRepository.
 * Screens collect flows; all writes go through here on viewModelScope.
 *
 * BUG-018: hide-all used to be an in-memory flag here that disagreed with
 * the service's own flag and reset on process death. It is now read from
 * SaifPrefs (the one persisted source of truth) at startup, and every
 * change writes the pref.
 * BUG-010: every write below refreshes the widget, so edits made in the
 * app update the home-screen widget at once instead of on next resume.
 */
class NotesViewModel(
    private val repo: NotesRepository,
    context: Context
) : ViewModel() {

    private val appContext = context.applicationContext

    val notes: Flow<List<NoteEntity>> = repo.observeNotes()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    /** Hide-all state (F08) — persisted in SaifPrefs (BUG-018). */
    private val _hiddenAll = MutableStateFlow(SaifPrefs.isHiddenAll(appContext))
    val hiddenAll: StateFlow<Boolean> = _hiddenAll.asStateFlow()

    fun setSearch(q: String) { _searchQuery.value = q }

    fun setHiddenAll(hidden: Boolean) {
        SaifPrefs.setHiddenAll(appContext, hidden)
        _hiddenAll.value = hidden
    }

    /** BUG-010: no-op when no widget is placed (refreshAll checks ids). */
    private fun refreshWidget() = SaifNoteWidget.refreshAll(appContext)

    fun observeNote(id: String): Flow<NoteWithItems> = repo.observeNoteWithItems(id)

    /** BUG-005: (done, total) checklist counts for a list card. */
    fun itemCounts(noteId: String): Flow<Pair<Int, Int>> = repo.observeItemCounts(noteId)

    fun createNote(onCreated: (String) -> Unit) {
        viewModelScope.launch {
            // BUG-006: new notes use the Settings default transparency.
            val id = repo.createNote(
                transparency = SaifPrefs.getDefaultTransparency(appContext)
            )
            refreshWidget()
            onCreated(id)
        }
    }

    /** v5: share-to-SaifNote — a text shared from another app becomes a
     *  new saved text. The title is derived from its first line. */
    fun createNoteWithBody(body: String, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            val id = repo.createNote(
                body = body,
                transparency = SaifPrefs.getDefaultTransparency(appContext)
            )
            refreshWidget()
            onCreated(id)
        }
    }

    /** v5: backup export — one human-readable file with every saved text. */
    suspend fun exportBackup(): String =
        bd.info.saif.note.data.NoteBackup.export(repo.getAllNotesWithItems())

    /** v5: backup import — returns how many texts were created. */
    suspend fun importBackup(content: String, fileName: String): Int {
        val entries = bd.info.saif.note.data.NoteBackup.parse(content, fileName)
        var created = 0
        for ((title, body) in entries) {
            val id = repo.createNote(
                body = body,
                transparency = SaifPrefs.getDefaultTransparency(appContext)
            )
            if (title != "Untitled") {
                repo.getNote(id)?.let { repo.updateNote(it.copy(title = title)) }
            }
            created++
        }
        if (created > 0) refreshWidget()
        return created
    }

    fun saveNote(note: NoteEntity) {
        viewModelScope.launch {
            repo.updateNote(note)
            refreshWidget()
        }
    }

    /** Suspend version for the editor back handler: save, then check
     *  emptiness, then pop — in that order (BUG-012). */
    suspend fun saveNoteNow(note: NoteEntity) {
        repo.updateNote(note)
        refreshWidget()
    }

    /** BUG-012: delete the note if it is truly empty. Suspend so the
     *  editor back handler can run it before popping. */
    suspend fun deleteNoteIfEmpty(id: String) {
        if (repo.deleteNoteIfEmpty(id)) refreshWidget()
    }

    fun deleteNote(id: String) {
        viewModelScope.launch {
            repo.deleteNote(id)
            refreshWidget()
        }
    }

    /** v4: duplicate a note from the editor overflow; opens the copy. */
    fun duplicateNote(
        note: NoteEntity,
        items: List<ChecklistItemEntity>,
        onCreated: (String) -> Unit
    ) {
        viewModelScope.launch {
            onCreated(repo.duplicateNote(note, items))
            refreshWidget()
        }
    }

    /** Multi-select delete from the library. */
    fun deleteNotes(ids: Set<String>) {
        viewModelScope.launch {
            ids.forEach { repo.deleteNote(it) }
            refreshWidget()
        }
    }

    fun setState(id: String, state: String) {
        viewModelScope.launch {
            repo.setState(id, state)
            refreshWidget()
        }
    }

    fun bringToFront(id: String) {
        viewModelScope.launch {
            repo.bringToFront(id)
            refreshWidget()
        }
    }

    fun toggleItem(item: ChecklistItemEntity) {
        viewModelScope.launch {
            repo.toggleItem(item)
            refreshWidget()
        }
    }

    fun addItem(noteId: String, text: String) {
        viewModelScope.launch {
            repo.addChecklistItem(noteId, text)
            refreshWidget()
        }
    }

    fun updateItemText(item: ChecklistItemEntity, text: String) {
        viewModelScope.launch {
            repo.updateItemText(item, text)
            refreshWidget()
        }
    }

    fun deleteItem(item: ChecklistItemEntity) {
        viewModelScope.launch {
            repo.deleteItem(item)
            refreshWidget()
        }
    }

    /** BUG-011: text -> checklist — the body's lines become the items. */
    fun convertToChecklist(noteId: String, body: String) {
        viewModelScope.launch {
            repo.convertToChecklist(noteId, body)
            refreshWidget()
        }
    }

    /** BUG-011: checklist -> text — the items become the body's lines. */
    fun convertToText(noteId: String, items: List<ChecklistItemEntity>) {
        viewModelScope.launch {
            repo.convertToText(noteId, items)
            refreshWidget()
        }
    }

    fun scheduleReminder(noteId: String, atEpochMs: Long, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.setReminder(noteId, atEpochMs)
            refreshWidget()
            onDone()
        }
    }

    fun cancelReminder(noteId: String) {
        viewModelScope.launch {
            repo.cancelReminder(noteId)
            refreshWidget()
        }
    }

    /** BUG-007 safety net: fire reminders whose time passed while the app
     *  was not running (missed alarm for any reason, not just reboot). */
    fun fireDueReminders() {
        viewModelScope.launch { fireDueReminders(appContext) }
    }
}
