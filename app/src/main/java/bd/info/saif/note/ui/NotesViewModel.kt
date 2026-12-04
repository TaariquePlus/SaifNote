package bd.info.saif.note.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import bd.info.saif.note.data.NoteEntity
import bd.info.saif.note.data.NoteWithItems
import bd.info.saif.note.data.NotesRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * NotesViewModel — thin wrapper over NotesRepository.
 * Screens collect flows; all writes go through here on viewModelScope.
 */
class NotesViewModel(private val repo: NotesRepository) : ViewModel() {

    val notes: Flow<List<NoteEntity>> = repo.observeNotes()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    /** Hide-all state (F08) — in-memory for v1; the overlay service owns the windows. */
    private val _hiddenAll = MutableStateFlow(false)
    val hiddenAll: StateFlow<Boolean> = _hiddenAll.asStateFlow()

    fun setSearch(q: String) { _searchQuery.value = q }
    fun setHiddenAll(hidden: Boolean) { _hiddenAll.value = hidden }

    fun observeNote(id: String): Flow<NoteWithItems> = repo.observeNoteWithItems(id)

    /** BUG-005: (done, total) checklist counts for a list card. */
    fun itemCounts(noteId: String): Flow<Pair<Int, Int>> = repo.observeItemCounts(noteId)

    fun createNote(onCreated: (String) -> Unit) {
        viewModelScope.launch {
            val id = repo.createNote()
            onCreated(id)
        }
    }

    fun saveNote(note: NoteEntity) {
        viewModelScope.launch { repo.updateNote(note) }
    }

    fun deleteNote(id: String) {
        viewModelScope.launch { repo.deleteNote(id) }
    }

    /** v4: duplicate a note from the editor overflow; opens the copy. */
    fun duplicateNote(
        note: NoteEntity,
        items: List<bd.info.saif.note.data.ChecklistItemEntity>,
        onCreated: (String) -> Unit
    ) {
        viewModelScope.launch {
            onCreated(repo.duplicateNote(note, items))
        }
    }

    /** Multi-select delete from the library. */
    fun deleteNotes(ids: Set<String>) {
        viewModelScope.launch {
            ids.forEach { repo.deleteNote(it) }
        }
    }

    fun setState(id: String, state: String) {
        viewModelScope.launch { repo.setState(id, state) }
    }

    fun bringToFront(id: String) {
        viewModelScope.launch { repo.bringToFront(id) }
    }

    fun toggleItem(item: bd.info.saif.note.data.ChecklistItemEntity) {
        viewModelScope.launch { repo.toggleItem(item) }
    }

    fun addItem(noteId: String, text: String) {
        viewModelScope.launch { repo.addChecklistItem(noteId, text) }
    }

    fun updateItemText(item: bd.info.saif.note.data.ChecklistItemEntity, text: String) {
        viewModelScope.launch { repo.updateItemText(item, text) }
    }

    fun deleteItem(item: bd.info.saif.note.data.ChecklistItemEntity) {
        viewModelScope.launch { repo.deleteItem(item) }
    }

    fun scheduleReminder(noteId: String, atEpochMs: Long, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repo.setReminder(noteId, atEpochMs)
            onDone()
        }
    }

    fun cancelReminder(noteId: String) {
        viewModelScope.launch { repo.cancelReminder(noteId) }
    }
}
