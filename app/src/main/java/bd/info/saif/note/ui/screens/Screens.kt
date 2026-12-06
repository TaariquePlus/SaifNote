package bd.info.saif.note.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AlarmAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Minimize
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bd.info.saif.note.R
import bd.info.saif.note.data.ChecklistItemEntity
import bd.info.saif.note.data.NoteEntity
import bd.info.saif.note.data.SaifPrefs
import bd.info.saif.note.design.AppTopBar
import bd.info.saif.note.design.ChecklistRow
import bd.info.saif.note.design.ColourPicker
import bd.info.saif.note.design.EmptyState
import bd.info.saif.note.design.IconPicker
import bd.info.saif.note.design.NoteCard
import bd.info.saif.note.design.SaifTokens
import bd.info.saif.note.design.SmallIconButton
import bd.info.saif.note.design.TransparencySlider
import bd.info.saif.note.design.formatTime
import bd.info.saif.note.design.headline
import bd.info.saif.note.overlay.FloatingService
import bd.info.saif.note.reminders.ReminderScheduler
import bd.info.saif.note.reminders.hasNotificationPermission
import bd.info.saif.note.ui.NotesViewModel
import bd.info.saif.note.ui.ThemeState
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class SortOrder { NEWEST, OLDEST, TITLE }
private enum class ViewMode { LIST, GRID }

/** v4: sort lives inside ONE "Sort" option (single-choice dialog); the
 *  choice is persisted so it survives process death. */
private fun sortFromPrefs(value: String): SortOrder = when (value) {
    SaifPrefs.SORT_OLDEST -> SortOrder.OLDEST
    SaifPrefs.SORT_TITLE -> SortOrder.TITLE
    else -> SortOrder.NEWEST
}

private fun sortToPrefs(sort: SortOrder): String = when (sort) {
    SortOrder.OLDEST -> SaifPrefs.SORT_OLDEST
    SortOrder.TITLE -> SaifPrefs.SORT_TITLE
    else -> SaifPrefs.SORT_NEWEST
}

private fun sortLabel(sort: SortOrder): String = when (sort) {
    SortOrder.NEWEST -> "Newest"
    SortOrder.OLDEST -> "Oldest"
    SortOrder.TITLE -> "Title"
}

// ---------------------------------------------------------------------------
// Library — saved texts. Multi-select is the standard modern pattern:
// long-press enters selection, the top bar becomes a contextual action bar
// (count + copy / share / select-all / delete), tap toggles, × cancels.
// ---------------------------------------------------------------------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesListScreen(
    vm: NotesViewModel,
    onOpenEditor: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val query by vm.searchQuery.collectAsState()
    val notes by vm.notes.collectAsState(initial = emptyList())
    var searchActive by remember { mutableStateOf(false) }
    var viewMode by remember { mutableStateOf(ViewMode.LIST) }
    var sort by remember { mutableStateOf(sortFromPrefs(SaifPrefs.getSort(context))) }
    var showOverflow by remember { mutableStateOf(false) }
    var showSortDialog by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val selectionMode = selected.isNotEmpty()
    val overlayAllowed = remember { FloatingService.canDrawOverlays(context) }

    // Prune selection when the underlying list changes (e.g. after delete).
    LaunchedEffect(notes) {
        val ids = notes.map { it.id }.toSet()
        if (selected.any { it !in ids }) selected = selected.intersect(ids)
    }

    val shown = remember(notes, query, sort) {
        val filtered = if (query.isBlank()) notes
        else notes.filter {
            it.title.contains(query, ignoreCase = true) ||
                it.bodyText.contains(query, ignoreCase = true)
        }
        when (sort) {
            SortOrder.NEWEST -> filtered.sortedByDescending { it.updatedAt }
            SortOrder.OLDEST -> filtered.sortedBy { it.updatedAt }
            SortOrder.TITLE -> filtered.sortedBy { it.headline().lowercase() }
        }
    }

    // v4: saved scroll position per note — the card shows "Reading • NN%".
    // Read once per list change; the floating reader writes it as you read.
    val readProgress = remember(notes) {
        notes.associate { it.id to SaifPrefs.getScrollFraction(context, it.id) }
    }

    Scaffold(
        topBar = {
            if (selectionMode) {
                AppTopBar(
                    title = "${selected.size} selected",
                    onBack = { selected = emptySet() },
                    // No theme toggle here — 4 selection actions already
                    // fill the bar; a 5th icon would clip Delete on a
                    // narrow phone (audit fix, 1.2.0).
                    showThemeToggle = false,
                    actions = {
                        SmallIconButton(
                            icon = Icons.Filled.ContentCopy,
                            description = "Copy selected",
                            onClick = {
                                val text = notes
                                    .filter { it.id in selected }
                                    .joinToString("\n\n") {
                                        it.bodyText.ifBlank { it.headline() }
                                    }
                                clipboard.setText(AnnotatedString(text))
                                Toast.makeText(
                                    context,
                                    "Copied ${selected.size} text(s)",
                                    Toast.LENGTH_SHORT
                                ).show()
                                selected = emptySet()
                            }
                        )
                        SmallIconButton(
                            icon = Icons.Filled.Share,
                            description = "Share selected",
                            onClick = {
                                val text = notes
                                    .filter { it.id in selected }
                                    .joinToString("\n\n") {
                                        it.bodyText.ifBlank { it.headline() }
                                    }
                                context.startActivity(
                                    Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, text)
                                    }
                                )
                            }
                        )
                        SmallIconButton(
                            icon = Icons.Filled.SelectAll,
                            description = "Select all",
                            onClick = { selected = shown.map { it.id }.toSet() }
                        )
                        SmallIconButton(
                            icon = Icons.Filled.Delete,
                            description = "Delete selected",
                            onClick = { showDeleteConfirm = true },
                            tint = SaifTokens.Danger
                        )
                    }
                )
            } else {
                AppTopBar(
                    title = "SaifNote",
                    actions = {
                        SmallIconButton(
                            icon = Icons.Filled.Add,
                            description = "New text",
                            onClick = { vm.createNote(onOpenEditor) }
                        )
                        SmallIconButton(
                            icon = Icons.Filled.Search,
                            description = "Search",
                            onClick = { searchActive = !searchActive }
                        )
                        SmallIconButton(
                            icon = if (viewMode == ViewMode.LIST) Icons.Filled.GridView
                            else Icons.Filled.List,
                            description = if (viewMode == ViewMode.LIST) "Grid view" else "List view",
                            onClick = {
                                viewMode = if (viewMode == ViewMode.LIST) ViewMode.GRID
                                else ViewMode.LIST
                            }
                        )
                        Box {
                            SmallIconButton(
                                icon = Icons.Filled.MoreVert,
                                description = "More options",
                                onClick = { showOverflow = true }
                            )
                            DropdownMenu(
                                expanded = showOverflow,
                                onDismissRequest = { showOverflow = false }
                            ) {
                                // v4: ONE "Sort" entry — the three choices live
                                // inside a single-choice dialog, not as three
                                // separate menu rows.
                                DropdownMenuItem(
                                    text = { Text("Sort: ${sortLabel(sort)}") },
                                    onClick = { showOverflow = false; showSortDialog = true }
                                )
                                DropdownMenuItem(
                                    text = { Text("Settings") },
                                    onClick = { showOverflow = false; onOpenSettings() }
                                )
                                DropdownMenuItem(
                                    text = { Text("About") },
                                    onClick = { showOverflow = false; onOpenAbout() }
                                )
                            }
                        }
                    }
                )
            }
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            if (!overlayAllowed) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    Text(
                        text = "Floating reader needs the overlay permission.",
                        fontSize = 13.sp,
                        color = SaifTokens.TextMuted,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                        )
                    }) { Text("Allow", fontSize = 13.sp, color = SaifTokens.Accent) }
                }
            }
            if (searchActive) {
                OutlinedTextField(
                    value = query,
                    onValueChange = vm::setSearch,
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        SmallIconButton(
                            icon = Icons.Filled.Clear,
                            description = "Clear search",
                            onClick = { vm.setSearch(""); searchActive = false }
                        )
                    },
                    placeholder = { Text("Search texts") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
            }
            Box(Modifier.weight(1f)) {
                if (shown.isEmpty()) {
                    EmptyState(
                        title = if (query.isBlank()) "No texts yet" else "No matches",
                        body = if (query.isBlank()) "Tap + to add text to read later."
                        else "Try a different search."
                    )
                } else if (viewMode == ViewMode.LIST) {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(shown, key = { it.id }) { note ->
                            val counts by vm.itemCounts(note.id)
                                .collectAsState(initial = 0 to 0)
                            NoteCard(
                                note = note,
                                doneCount = counts.first,
                                totalCount = counts.second,
                                readFraction = readProgress[note.id] ?: 0f,
                                selected = note.id in selected,
                                onClick = {
                                    if (selectionMode) {
                                        selected = if (note.id in selected) selected - note.id
                                        else selected + note.id
                                    } else onOpenEditor(note.id)
                                },
                                onLongClick = { selected = selected + note.id }
                            )
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        // v4: adaptive columns — 2 on a phone, more on a
                        // tablet/landscape, never cramped on a small phone.
                        columns = GridCells.Adaptive(minSize = 160.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(shown, key = { it.id }) { note ->
                            val counts by vm.itemCounts(note.id)
                                .collectAsState(initial = 0 to 0)
                            NoteCard(
                                note = note,
                                doneCount = counts.first,
                                totalCount = counts.second,
                                readFraction = readProgress[note.id] ?: 0f,
                                selected = note.id in selected,
                                onClick = {
                                    if (selectionMode) {
                                        selected = if (note.id in selected) selected - note.id
                                        else selected + note.id
                                    } else onOpenEditor(note.id)
                                },
                                onLongClick = { selected = selected + note.id }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete ${selected.size} text(s)?", color = SaifTokens.Text) },
            text = { Text("This can't be undone.", color = SaifTokens.TextMuted) },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteNotes(selected)
                    selected = emptySet()
                    showDeleteConfirm = false
                }) { Text("Delete", color = SaifTokens.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }

    // v4: one "Sort" option — a single-choice dialog with all three.
    if (showSortDialog) {
        AlertDialog(
            onDismissRequest = { showSortDialog = false },
            title = { Text("Sort by", color = SaifTokens.Text) },
            text = {
                Column {
                    for (option in SortOrder.entries) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    sort = option
                                    SaifPrefs.setSort(context, sortToPrefs(option))
                                    showSortDialog = false
                                }
                                .padding(vertical = 8.dp)
                        ) {
                            RadioButton(
                                selected = sort == option,
                                onClick = {
                                    sort = option
                                    SaifPrefs.setSort(context, sortToPrefs(option))
                                    showSortDialog = false
                                }
                            )
                            Text(sortLabel(option), fontSize = 15.sp, color = SaifTokens.Text)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSortDialog = false }) { Text("Cancel") }
            }
        )
    }
}

// ---------------------------------------------------------------------------
// Editor — one consistent top bar: back ← far left, title, then small icons
// far right (float, delete, ⋮). Everything else lives in the slim icon bar
// at the bottom or in the overflow — no big buttons anywhere.
// ---------------------------------------------------------------------------
@Composable
fun NoteEditorScreen(
    noteId: String,
    vm: NotesViewModel,
    fullscreen: Boolean = false,
    onBack: () -> Unit,
    onFloat: (NoteEntity) -> Unit,
    onOpenFullscreen: (String) -> Unit = {},
    onOpenEditor: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val withItems by vm.observeNote(noteId).collectAsState(
        initial = bd.info.saif.note.data.NoteWithItems(NoteEntity(id = noteId), emptyList(), null)
    )
    val note = withItems.note
    var body by remember(noteId) { mutableStateOf(note.bodyText) }
    var type by remember(noteId) { mutableStateOf(note.type) }
    var color by remember(noteId) { mutableStateOf(note.color) }
    var icon by remember(noteId) { mutableStateOf(note.icon) }
    var transparency by remember(noteId) { mutableStateOf(note.transparency) }
    var showDelete by remember { mutableStateOf(false) }
    var showPickers by remember { mutableStateOf(false) }
    var showOverflow by remember { mutableStateOf(false) }
    var newItemText by remember { mutableStateOf("") }

    // BUG-017: the editor only saves when something actually changed.
    // The old autosave re-stamped updatedAt 500ms after every open, so
    // merely reading a note bumped it to the top of the list. And the
    // body is synced from Room ONCE when the note loads — a later Room
    // emission must not resurrect text the user just cleared (T02).
    var syncedBody by remember(noteId) { mutableStateOf(false) }
    LaunchedEffect(note.type, note.color, note.icon, note.transparency) {
        type = note.type; color = note.color; icon = note.icon; transparency = note.transparency
    }
    LaunchedEffect(note.bodyText) {
        if (!syncedBody && note.bodyText.isNotEmpty()) {
            body = note.bodyText
            syncedBody = true
        }
    }
    val dirty = body != note.bodyText || type != note.type || color != note.color ||
        icon != note.icon || transparency != note.transparency
    // Autosave, debounced 500ms — no save button to miss.
    LaunchedEffect(body, type, color, icon, transparency) {
        kotlinx.coroutines.delay(500)
        if (dirty) {
            vm.saveNote(note.copy(bodyText = body, type = type, color = color, icon = icon, transparency = transparency))
        }
    }

    val doneCount = withItems.items.count { it.done }
    val totalCount = withItems.items.size
    val title = note.headline().ifBlank { "New text" }

    fun currentNote() = note.copy(
        bodyText = body, type = type, color = color,
        icon = icon, transparency = transparency
    )

    // BUG-012: backing out saves dirty edits first — a just-typed note
    // would still look empty in Room (autosave is debounced 500ms) and
    // be wrongly deleted — then deletes the note if it is truly empty,
    // so no "Empty note" cards are left behind. Covers the top-bar back
    // AND the system back button (BackHandler).
    fun goBack() {
        scope.launch {
            if (dirty) vm.saveNoteNow(currentNote())
            vm.deleteNoteIfEmpty(noteId)
            onBack()
        }
    }
    BackHandler(onBack = ::goBack)

    // BUG-011: switching type converts the content — the body's lines
    // become items (text -> checklist) and the items become the body's
    // lines (checklist -> text) — instead of only flipping a flag and
    // hiding the text. (Done states do not survive a round trip.)
    fun toggleType() {
        if (type == "checklist") {
            val lines = withItems.items.joinToString("\n") { it.text }
            vm.convertToText(noteId, withItems.items)
            body = lines
            type = "text"
        } else {
            vm.convertToChecklist(noteId, body)
            type = "checklist"
        }
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = title,
                onBack = ::goBack,
                actions = {
                    if (!fullscreen) {
                        SmallIconButton(
                            icon = Icons.Filled.PictureInPictureAlt,
                            description = "Float as reader",
                            onClick = {
                                scope.launch {
                                    val current = currentNote()
                                    vm.saveNote(current)
                                    onFloat(current)
                                }
                            }
                        )
                    }
                    SmallIconButton(
                        icon = Icons.Filled.Delete,
                        description = "Delete text",
                        onClick = { showDelete = true },
                        tint = SaifTokens.Danger
                    )
                    Box {
                        SmallIconButton(
                            icon = Icons.Filled.MoreVert,
                            description = "More options",
                            onClick = { showOverflow = true }
                        )
                        DropdownMenu(
                            expanded = showOverflow,
                            onDismissRequest = { showOverflow = false }
                        ) {
                            // v4: duplicate + share a single note.
                            DropdownMenuItem(
                                text = { Text("Duplicate") },
                                onClick = {
                                    showOverflow = false
                                    vm.duplicateNote(currentNote(), withItems.items) { newId ->
                                        onOpenEditor(newId)
                                    }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Share") },
                                onClick = {
                                    showOverflow = false
                                    val text = currentNote().bodyText.ifBlank { title }
                                    context.startActivity(
                                        Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, text)
                                        }
                                    )
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(if (type == "checklist") "Switch to text" else "Make checklist")
                                },
                                onClick = {
                                    toggleType()
                                    showOverflow = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Remind me…") },
                                onClick = {
                                    showOverflow = false
                                    pickDateTime(context) { epochMs ->
                                        vm.scheduleReminder(noteId, epochMs) {
                                            ReminderScheduler(context).schedule(noteId, epochMs)
                                        }
                                    }
                                }
                            )
                            if (withItems.reminder != null) {
                                DropdownMenuItem(
                                    text = { Text("Cancel reminder") },
                                    onClick = {
                                        showOverflow = false
                                        vm.cancelReminder(noteId)
                                        ReminderScheduler(context).cancel(noteId)
                                    }
                                )
                            }
                            if (!fullscreen) {
                                DropdownMenuItem(
                                    text = { Text("Full-screen editor") },
                                    onClick = { showOverflow = false; onOpenFullscreen(noteId) }
                                )
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (type == "checklist") {
                LazyColumn(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 16.dp)
                ) {
                    items(withItems.items, key = { it.id }) { item ->
                        ChecklistRow(
                            item = item,
                            onToggle = { vm.toggleItem(item) },
                            onTextChange = { vm.updateItemText(item, it) },
                            onDelete = { vm.deleteItem(item) }
                        )
                    }
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = newItemText,
                                onValueChange = { newItemText = it },
                                placeholder = { Text("Add an item") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            SmallIconButton(
                                icon = Icons.Filled.Add,
                                description = "Add item",
                                onClick = {
                                    if (newItemText.isNotBlank()) {
                                        vm.addItem(noteId, newItemText.trim())
                                        newItemText = ""
                                    }
                                }
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "$doneCount of $totalCount done",
                            fontSize = 12.sp,
                            color = SaifTokens.TextMuted
                        )
                    }
                }
            } else {
                BasicTextField(
                    value = body,
                    onValueChange = { body = it },
                    textStyle = TextStyle(fontSize = 16.sp, color = SaifTokens.Text),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    decorationBox = { inner ->
                        if (body.isEmpty()) {
                            Text("Write or paste the text to read…", fontSize = 16.sp, color = SaifTokens.TextMuted)
                        }
                        inner()
                    }
                )
            }

            withItems.reminder?.let { reminder ->
                Row(
                    Modifier.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Appears ${formatTime(reminder.scheduledAt)}",
                        fontSize = 12.sp,
                        color = SaifTokens.TextMuted,
                        modifier = Modifier.weight(1f)
                    )
                    SmallIconButton(
                        icon = Icons.Filled.Close,
                        description = "Cancel reminder",
                        onClick = {
                            vm.cancelReminder(noteId)
                            ReminderScheduler(context).cancel(noteId)
                        }
                    )
                }
            }

            if (showPickers) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text("Colour", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = SaifTokens.Text)
                    Spacer(Modifier.height(8.dp))
                    ColourPicker(selected = color, onSelect = { color = it })
                    Spacer(Modifier.height(12.dp))
                    Text("Icon", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = SaifTokens.Text)
                    Spacer(Modifier.height(8.dp))
                    IconPicker(selected = icon, onSelect = { icon = it })
                    Spacer(Modifier.height(12.dp))
                    TransparencySlider(value = transparency, onChange = { transparency = it })
                }
            }

            if (!fullscreen) {
                // Slim icon bar — 48dp, icons only. Colour/icon/transparency
                // live behind the palette icon; reminder behind the alarm.
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SmallIconButton(
                        icon = Icons.Filled.Checklist,
                        description = if (type == "checklist") "Switch to text" else "Make checklist",
                        onClick = { toggleType() },
                        tint = if (type == "checklist") SaifTokens.Accent else SaifTokens.Text
                    )
                    SmallIconButton(
                        icon = Icons.Filled.Palette,
                        description = "Colour and icon",
                        onClick = { showPickers = !showPickers },
                        tint = if (showPickers) SaifTokens.Accent else SaifTokens.Text
                    )
                    SmallIconButton(
                        icon = Icons.Filled.AlarmAdd,
                        description = "Remind me",
                        onClick = {
                            pickDateTime(context) { epochMs ->
                                vm.scheduleReminder(noteId, epochMs) {
                                    ReminderScheduler(context).schedule(noteId, epochMs)
                                }
                            }
                        }
                    )
                }
            }
        }
    }

    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text("Delete this text?", color = SaifTokens.Text) },
            text = { Text("This can't be undone.", color = SaifTokens.TextMuted) },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteNote(noteId)
                    showDelete = false
                    onBack()
                }) { Text("Delete", color = SaifTokens.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { showDelete = false }) { Text("Keep it") }
            }
        )
    }
}

/** Reminder picker: platform date + time dialogs; past time is an error. */
fun pickDateTime(context: android.content.Context, onPicked: (Long) -> Unit) {
    val now = Calendar.getInstance()
    var errorShown = false
    DatePickerDialog(
        context,
        { _, year, month, day ->
            TimePickerDialog(
                context,
                { _, hour, minute ->
                    val cal = Calendar.getInstance().apply {
                        set(year, month, day, hour, minute, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    if (cal.timeInMillis <= System.currentTimeMillis() && !errorShown) {
                        errorShown = true
                        android.widget.Toast.makeText(
                            context,
                            "Pick a time in the future.",
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    } else {
                        onPicked(cal.timeInMillis)
                    }
                },
                now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), false
            ).show()
        },
        now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH)
    ).show()
}

// ---------------------------------------------------------------------------
// Settings — Appearance (theme), Reader defaults, Floating, About.
// Small controls only: radio rows, switches, one slider.
// ---------------------------------------------------------------------------
@Composable
fun SettingsScreen(
    vm: NotesViewModel,
    onOpenAbout: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val hiddenAll by vm.hiddenAll.collectAsState()
    var menuBubble by remember { mutableStateOf(SaifPrefs.isMenuBubbleEnabled(context)) }
    // Shared theme (1.2.0): the SAME value the top-bar toggle and the
    // floating panel toggle write — changing it here updates the toggle
    // icon everywhere, and vice versa. No local copy.
    val theme by ThemeState.theme.collectAsState()
    var readerFontSp by remember { mutableStateOf(SaifPrefs.getReaderFontSp(context)) }
    var readerSpeed by remember { mutableStateOf(SaifPrefs.getReaderSpeed(context)) }
    var defaultTransparency by remember { mutableStateOf(SaifPrefs.getDefaultTransparency(context)) }
    val overlayAllowed = remember { FloatingService.canDrawOverlays(context) }
    val alarmAllowed = remember { ReminderScheduler(context).canScheduleExactAlarms() }
    // v5: reader font + line spacing defaults, backup export/import.
    var readerFont by remember { mutableStateOf(SaifPrefs.getReaderFont(context)) }
    var readerSpacing by remember { mutableStateOf(SaifPrefs.getLineSpacing(context)) }
    // 1.2.0: the reader defaults that used to live in the floating panel
    // (dim, fade, mirror, focus, volume-key scroll) — the panel is
    // minimal now, so Settings → Reader is their only home. The floating
    // window reads these when it opens (FloatingService.createWindow).
    var readerDim by remember { mutableStateOf(SaifPrefs.isReaderDimEnabled(context)) }
    var idleDim by remember { mutableStateOf(SaifPrefs.isIdleDimEnabled(context)) }
    var readerMirror by remember { mutableStateOf(SaifPrefs.isMirrorEnabled(context)) }
    var readerFocus by remember { mutableStateOf(SaifPrefs.isFocusModeEnabled(context)) }
    var volumeScroll by remember { mutableStateOf(SaifPrefs.isVolumeScrollEnabled(context)) }
    val scope = rememberCoroutineScope()
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    val text = vm.exportBackup()
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(text.toByteArray(Charsets.UTF_8))
                    }
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Backup exported", Toast.LENGTH_SHORT).show()
                    }
                }.onFailure {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Export failed", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    val content = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader()?.use { it.readText() } ?: ""
                    val fileName = uri.lastPathSegment
                        ?.substringAfterLast(":")?.substringAfterLast("/") ?: "backup.txt"
                    val count = vm.importBackup(content, fileName)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            context,
                            if (count > 0) "Imported $count texts" else "Nothing to import",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }.onFailure {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Import failed", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    val uriHandler = LocalUriHandler.current
    Scaffold(
        topBar = { AppTopBar(title = "Settings", onBack = onBack) }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Appearance", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = SaifTokens.TextMuted)
            Text(
                "System default follows your phone's dark/light mode.",
                fontSize = 12.sp,
                color = SaifTokens.TextMuted
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // 1.2.0: Dark is the default; System follows the phone
                // (Device-follow). Same setting as the top-bar toggle.
                for ((value, label) in listOf(
                    SaifPrefs.THEME_SYSTEM to "System default",
                    SaifPrefs.THEME_DARK to "Dark",
                    SaifPrefs.THEME_LIGHT to "Light"
                )) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { ThemeState.set(context, value) }
                    ) {
                        RadioButton(
                            selected = theme == value,
                            onClick = { ThemeState.set(context, value) }
                        )
                        Text(label, fontSize = 15.sp, color = SaifTokens.Text)
                    }
                }
            }
            Text("Reader", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = SaifTokens.TextMuted)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Text size", fontSize = 15.sp, color = SaifTokens.Text, modifier = Modifier.weight(1f))
                SmallIconButton(
                    icon = Icons.Filled.Remove,
                    description = "Smaller text",
                    onClick = {
                        readerFontSp = (readerFontSp - 2f)
                            .coerceIn(SaifPrefs.READER_FONT_MIN_SP, SaifPrefs.READER_FONT_MAX_SP)
                        SaifPrefs.setReaderFontSp(context, readerFontSp)
                    }
                )
                Text(
                    "${readerFontSp.toInt()}sp",
                    fontSize = 14.sp,
                    color = SaifTokens.Text,
                    modifier = Modifier.width(44.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                SmallIconButton(
                    icon = Icons.Filled.Add,
                    description = "Larger text",
                    onClick = {
                        readerFontSp = (readerFontSp + 2f)
                            .coerceIn(SaifPrefs.READER_FONT_MIN_SP, SaifPrefs.READER_FONT_MAX_SP)
                        SaifPrefs.setReaderFontSp(context, readerFontSp)
                    }
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Auto-scroll speed", fontSize = 15.sp, color = SaifTokens.Text, modifier = Modifier.weight(1f))
                for (i in 0..2) {
                    val selected = readerSpeed == i
                    Box(
                        Modifier
                            .padding(horizontal = 2.dp)
                            .border(
                                1.dp,
                                if (selected) SaifTokens.Accent else SaifTokens.Border,
                                RoundedCornerShape(8.dp)
                            )
                            .background(
                                if (selected) SaifTokens.Accent.copy(alpha = 0.15f)
                                else androidx.compose.ui.graphics.Color.Transparent,
                                RoundedCornerShape(8.dp)
                            )
                            .clickable {
                                readerSpeed = i
                                SaifPrefs.setReaderSpeed(context, i)
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            SaifPrefs.READER_SPEED_LABELS[i],
                            fontSize = 13.sp,
                            color = if (selected) SaifTokens.Accent else SaifTokens.TextMuted
                        )
                    }
                }
            }
            // v5: reader font + line spacing defaults (same chips as speed).
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Font", fontSize = 15.sp, color = SaifTokens.Text, modifier = Modifier.weight(1f))
                for (i in 0..2) {
                    val selected = readerFont == i
                    Box(
                        Modifier
                            .padding(horizontal = 2.dp)
                            .border(
                                1.dp,
                                if (selected) SaifTokens.Accent else SaifTokens.Border,
                                RoundedCornerShape(8.dp)
                            )
                            .background(
                                if (selected) SaifTokens.Accent.copy(alpha = 0.15f)
                                else androidx.compose.ui.graphics.Color.Transparent,
                                RoundedCornerShape(8.dp)
                            )
                            .clickable {
                                readerFont = i
                                SaifPrefs.setReaderFont(context, i)
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            SaifPrefs.READER_FONT_LABELS[i],
                            fontSize = 13.sp,
                            color = if (selected) SaifTokens.Accent else SaifTokens.TextMuted
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Line spacing", fontSize = 15.sp, color = SaifTokens.Text, modifier = Modifier.weight(1f))
                for (i in 0..2) {
                    val selected = readerSpacing == i
                    Box(
                        Modifier
                            .padding(horizontal = 2.dp)
                            .border(
                                1.dp,
                                if (selected) SaifTokens.Accent else SaifTokens.Border,
                                RoundedCornerShape(8.dp)
                            )
                            .background(
                                if (selected) SaifTokens.Accent.copy(alpha = 0.15f)
                                else androidx.compose.ui.graphics.Color.Transparent,
                                RoundedCornerShape(8.dp)
                            )
                            .clickable {
                                readerSpacing = i
                                SaifPrefs.setLineSpacing(context, i)
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            SaifPrefs.LINE_SPACING_LABELS[i],
                            fontSize = 13.sp,
                            color = if (selected) SaifTokens.Accent else SaifTokens.TextMuted
                        )
                    }
                }
            }
            // 1.2.0: reader defaults that left the floating panel — they
            // stay available here as app-wide defaults (same values the
            // floating window reads when it opens).
            for ((label, checked, onChange) in listOf(
                Triple("Dim background", readerDim) { v: Boolean ->
                    readerDim = v; SaifPrefs.setReaderDimEnabled(context, v)
                },
                Triple("Fade when idle", idleDim) { v: Boolean ->
                    idleDim = v; SaifPrefs.setIdleDimEnabled(context, v)
                },
                Triple("Mirror text", readerMirror) { v: Boolean ->
                    readerMirror = v; SaifPrefs.setMirrorEnabled(context, v)
                },
                Triple("Focus mode", readerFocus) { v: Boolean ->
                    readerFocus = v; SaifPrefs.setFocusModeEnabled(context, v)
                },
                Triple("Volume keys scroll", volumeScroll) { v: Boolean ->
                    volumeScroll = v; SaifPrefs.setVolumeScrollEnabled(context, v)
                }
            )) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        label,
                        fontSize = 15.sp,
                        color = SaifTokens.Text,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(checked = checked, onCheckedChange = onChange)
                }
            }
            Text(
                "Tip: in the floating reader, tap the text to show the controls — play, speed, text size. The gear in the window's top strip opens the reader settings — text size, speed, transparency and the theme toggle (Dark / Light / Device-follow). Font, line spacing, mirror, focus, volume-key scrolling, dim and fade live here, under Reader. Touching the text pauses auto-scroll.",
                fontSize = 12.sp,
                color = SaifTokens.TextMuted
            )
            Text("Floating", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = SaifTokens.TextMuted)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Hide all floating texts", modifier = Modifier.weight(1f), fontSize = 15.sp, color = SaifTokens.Text)
                Switch(
                    checked = hiddenAll,
                    onCheckedChange = { hidden ->
                        vm.setHiddenAll(hidden)
                        if (hidden) FloatingService.hideAll(context)
                        else FloatingService.showAll(context)
                    }
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Floating menu bubble", modifier = Modifier.weight(1f), fontSize = 15.sp, color = SaifTokens.Text)
                Switch(
                    checked = menuBubble,
                    onCheckedChange = { enabled ->
                        menuBubble = enabled
                        SaifPrefs.setMenuBubbleEnabled(context, enabled)
                        FloatingService.setMenuBubble(context, enabled)
                    }
                )
            }
            Text(
                "Off by default — the little ≡ bubble over other apps. Turn it on only if you want quick access from anywhere.",
                fontSize = 12.sp,
                color = SaifTokens.TextMuted
            )
            TransparencySlider(
                value = defaultTransparency,
                onChange = {
                    defaultTransparency = it
                    SaifPrefs.setDefaultTransparency(context, it)
                }
            )
            Text("Default transparency for new floating texts.", fontSize = 12.sp, color = SaifTokens.TextMuted)
            Text(
                text = if (overlayAllowed) "Overlay permission: on"
                else "Overlay permission: off — floating texts can't appear until it's on.",
                fontSize = 14.sp,
                color = SaifTokens.TextMuted
            )
            if (!overlayAllowed) {
                TextButton(onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                    )
                }) { Text("Turn on overlay permission", color = SaifTokens.Accent, fontSize = 14.sp) }
            }
            // BUG-008: show the notification permission state and a path
            // to grant it — without it, reminder notifications silently
            // never appear on Android 13+.
            val notificationsAllowed = remember { hasNotificationPermission(context) }
            Text(
                text = if (notificationsAllowed) "Notifications: on — reminders can alert you."
                else "Notifications: off — reminders float the note but can't alert you.",
                fontSize = 14.sp,
                color = SaifTokens.TextMuted
            )
            if (!notificationsAllowed) {
                TextButton(onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        }
                    )
                }) { Text("Turn on notifications", color = SaifTokens.Accent, fontSize = 14.sp) }
            }
            Text(
                text = if (alarmAllowed) "Exact alarms: on — reminders appear on time."
                else "Exact alarms: off — reminders may be late.",
                fontSize = 14.sp,
                color = SaifTokens.TextMuted
            )
            if (!alarmAllowed) {
                TextButton(onClick = {
                    // BUG-009: in-app path to grant exact alarms, instead
                    // of sending the user to find the toggle unaided.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        context.startActivity(
                            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                        )
                    }
                }) { Text("Turn on exact alarms", color = SaifTokens.Accent, fontSize = 14.sp) }
            }
            // v5: backup export/import — one readable .txt file for all texts.
            Text("Backup", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = SaifTokens.TextMuted)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { exportLauncher.launch("saifnote-backup.txt") }
                    .padding(vertical = 8.dp)
            ) {
                Icon(
                    Icons.Filled.Download,
                    contentDescription = null,
                    tint = SaifTokens.TextMuted,
                    modifier = Modifier.size(24.dp)
                )
                Text(
                    "Export all texts",
                    fontSize = 15.sp,
                    color = SaifTokens.Text,
                    modifier = Modifier.weight(1f).padding(start = 12.dp)
                )
                Icon(
                    Icons.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = SaifTokens.TextMuted,
                    modifier = Modifier.size(24.dp)
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { importLauncher.launch(arrayOf("text/plain")) }
                    .padding(vertical = 8.dp)
            ) {
                Icon(
                    Icons.Filled.Upload,
                    contentDescription = null,
                    tint = SaifTokens.TextMuted,
                    modifier = Modifier.size(24.dp)
                )
                Text(
                    "Import texts",
                    fontSize = 15.sp,
                    color = SaifTokens.Text,
                    modifier = Modifier.weight(1f).padding(start = 12.dp)
                )
                Icon(
                    Icons.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = SaifTokens.TextMuted,
                    modifier = Modifier.size(24.dp)
                )
            }
            Text(
                "Export saves every text to one readable .txt file; import reads it — or any .txt file — back in.",
                fontSize = 12.sp,
                color = SaifTokens.TextMuted
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenAbout)
                    .padding(vertical = 8.dp)
            ) {
                Text("About SaifNote", fontSize = 15.sp, color = SaifTokens.Text, modifier = Modifier.weight(1f))
                Icon(
                    Icons.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = SaifTokens.TextMuted,
                    modifier = Modifier.size(24.dp)
                )
            }
            // v4: developer website — tapping opens saif.info.bd in the browser.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { uriHandler.openUri("https://saif.info.bd") }
                    .padding(vertical = 8.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Developer website", fontSize = 15.sp, color = SaifTokens.Text)
                    Text("saif.info.bd", fontSize = 13.sp, color = SaifTokens.Accent)
                }
                Icon(
                    Icons.Filled.OpenInNew,
                    contentDescription = "Open saif.info.bd",
                    tint = SaifTokens.TextMuted,
                    modifier = Modifier.size(24.dp)
                )
            }
            Text(
                text = "SaifNote 1.2.0 • bd.info.saif.note",
                fontSize = 12.sp,
                color = SaifTokens.TextMuted
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

// ---------------------------------------------------------------------------
// Splash — minimal: small centred logo + name only. No swoosh, no tagline.
// ---------------------------------------------------------------------------
@Composable
fun SplashScreen() {
    Box(
        Modifier
            .fillMaxSize()
            .background(SaifTokens.Bg),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(bd.info.saif.note.R.drawable.logo_mark),
                contentDescription = "SaifNote logo",
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                modifier = Modifier.size(96.dp).padding(10.dp)
            )
            Spacer(Modifier.height(8.dp))
            Text("SaifNote", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = SaifTokens.Text)
        }
    }
}

// About screen — premium layout (1.2.0): logo + name + version chip +
// tagline on top, features as small-icon rows (not a bullet list),
// developer card, tidy app-info rows at the bottom. Every fact from
// replica/about.md is kept — only the arrangement changed.
// ---------------------------------------------------------------------------
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    Scaffold(
        topBar = { AppTopBar(title = "About SaifNote", onBack = onBack) }
    ) { padding ->
        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header: logo mark, name, version chip, one-line tagline.
            item {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    Image(
                        painter = painterResource(R.drawable.logo_mark),
                        contentDescription = "SaifNote logo",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(96.dp).padding(10.dp)
                    )
                    Text(
                        "SaifNote",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SaifTokens.Text
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .border(1.dp, SaifTokens.Border, RoundedCornerShape(50))
                            .background(SaifTokens.Surface, RoundedCornerShape(50))
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text(
                            "v1.2.0",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = SaifTokens.TextMuted
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Your floating reader — keep text over any app and read while you work.",
                        fontSize = 14.sp,
                        color = SaifTokens.TextMuted
                    )
                }
            }
            // Features: small-icon rows in one card — the 11 facts from
            // about.md, reader-first wording, no long bullet list.
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SaifTokens.Surface, RoundedCornerShape(16.dp))
                        .border(1.dp, SaifTokens.Border, RoundedCornerShape(16.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    for ((icon, label) in listOf(
                        Icons.Filled.PictureInPictureAlt to
                            "Floating reader — text over any app",
                        Icons.Filled.PlayArrow to
                            "Auto-scroll teleprompter while you record",
                        Icons.Filled.SelectAll to
                            "Saved texts — long-press to copy, share or delete",
                        Icons.Filled.Checklist to
                            "Checklists to track your progress",
                        Icons.Filled.AlarmAdd to
                            "Reminders that appear on time",
                        Icons.Filled.Palette to
                            "Colours and icons to organise",
                        Icons.Filled.Opacity to
                            "Adjustable transparency",
                        Icons.Filled.Fullscreen to
                            "Full-screen editor for long texts",
                        Icons.Filled.GridView to
                            "Home-screen widget — see and create in a tap",
                        Icons.Filled.Minimize to
                            "Minimise notes to the edge as small icons",
                        Icons.Filled.MoreVert to
                            "Floating menu to reach notes from anywhere",
                        Icons.Filled.VisibilityOff to
                            "Hide notes while you watch or play",
                        Icons.Filled.Lock to
                            "Texts stay on your device — no account, no ads",
                        Icons.Filled.DarkMode to
                            "Dark, Light and Device-follow themes"
                    )) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                icon,
                                contentDescription = null,
                                tint = SaifTokens.Accent,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(label, fontSize = 14.sp, color = SaifTokens.Text)
                        }
                    }
                }
            }
            // Developer card.
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SaifTokens.Surface, RoundedCornerShape(16.dp))
                        .border(1.dp, SaifTokens.Border, RoundedCornerShape(16.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Saif Al-Islam",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SaifTokens.Text
                    )
                    Text(
                        "Full-Stack Software Engineer & Digital Solutions Developer — Bangladesh",
                        fontSize = 13.sp,
                        color = SaifTokens.TextMuted
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (chip in listOf("Web", "Software", "APIs", "Automation")) {
                            Box(
                                modifier = Modifier
                                    .border(1.dp, SaifTokens.Border, RoundedCornerShape(50))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(chip, fontSize = 12.sp, color = SaifTokens.Text)
                            }
                        }
                    }
                    Text(
                        "English • বাংলা",
                        fontSize = 13.sp,
                        color = SaifTokens.TextMuted
                    )
                    Text(
                        "\"I engineer digital solutions — from idea to production: websites, " +
                            "applications, software, APIs and automation built around real needs.\"",
                        fontSize = 13.sp,
                        fontStyle = FontStyle.Italic,
                        color = SaifTokens.Text
                    )
                    Text(
                        "Builds: websites and web apps, custom software, e-commerce " +
                            "platforms, APIs and integrations, automation tools, and Android apps.",
                        fontSize = 13.sp,
                        color = SaifTokens.TextMuted
                    )
                    Text(
                        "How he works: Discover → Architect → Design → Develop → Test → Launch.",
                        fontSize = 13.sp,
                        color = SaifTokens.TextMuted
                    )
                    // Website link — tapping opens saif.info.bd in the browser.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clickable { uriHandler.openUri("https://saif.info.bd") }
                            .padding(vertical = 4.dp)
                    ) {
                        Text(
                            "saif.info.bd",
                            fontSize = 15.sp,
                            color = SaifTokens.Accent,
                            textDecoration = TextDecoration.Underline
                        )
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            Icons.Filled.OpenInNew,
                            contentDescription = "Open saif.info.bd",
                            tint = SaifTokens.Accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            // App info rows.
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SaifTokens.Surface, RoundedCornerShape(16.dp))
                        .border(1.dp, SaifTokens.Border, RoundedCornerShape(16.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    for ((label, value) in listOf(
                        "Version" to "1.2.0",
                        "Developer" to "saif.info.bd",
                        "Application ID" to "bd.info.saif.note",
                        "Platform" to "Android 8.0+"
                    )) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(label, fontSize = 13.sp, color = SaifTokens.TextMuted)
                            Text(value, fontSize = 13.sp, color = SaifTokens.Text)
                        }
                    }
                }
            }
            item {
                Text(
                    "SaifNote is free and open-source. No ads, no subscriptions, " +
                        "no account. Notes stay on your device.",
                    fontSize = 12.sp,
                    color = SaifTokens.TextMuted
                )
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}
