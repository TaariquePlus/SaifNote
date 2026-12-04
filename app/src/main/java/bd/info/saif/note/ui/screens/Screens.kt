package bd.info.saif.note.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.res.painterResource
import bd.info.saif.note.R
import bd.info.saif.note.design.SwooshGraphic
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bd.info.saif.note.data.ChecklistItemEntity
import bd.info.saif.note.data.NoteEntity
import bd.info.saif.note.design.ChecklistRow
import bd.info.saif.note.design.ColourPicker
import bd.info.saif.note.design.EmptyState
import bd.info.saif.note.design.IconPicker
import bd.info.saif.note.design.NoteCard
import bd.info.saif.note.design.SaifButton
import bd.info.saif.note.design.SaifDangerButton
import bd.info.saif.note.design.SaifSecondaryButton
import bd.info.saif.note.design.SaifTokens
import bd.info.saif.note.design.TransparencySlider
import bd.info.saif.note.design.formatTime
import bd.info.saif.note.overlay.FloatingService
import bd.info.saif.note.reminders.ReminderScheduler
import bd.info.saif.note.ui.NotesViewModel
import java.util.Calendar
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------
// S01 — Notes list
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
    val scope = rememberCoroutineScope()
    val query by vm.searchQuery.collectAsState()
    val notes by vm.notes.collectAsState(initial = emptyList())
    val shown = remember(notes, query) {
        if (query.isBlank()) notes
        else notes.filter {
            it.title.contains(query, ignoreCase = true) ||
                it.bodyText.contains(query, ignoreCase = true)
        }
    }
    val overlayAllowed = remember { FloatingService.canDrawOverlays(context) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("SaifNote", fontWeight = FontWeight.Bold, color = SaifTokens.Text) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Settings")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { vm.createNote(onOpenEditor) },
                containerColor = SaifTokens.Accent,
                contentColor = SaifTokens.OnAccent
            ) { Icon(Icons.Filled.Add, contentDescription = "New note") }
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            // No-permission state (recon F01 edge): overlay not granted yet.
            if (!overlayAllowed) {
                NoOverlayBanner(onGrant = {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                    )
                })
                Spacer(Modifier.height(12.dp))
            }
            OutlinedTextField(
                value = query,
                onValueChange = vm::setSearch,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                placeholder = { Text("Search notes") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            if (shown.isEmpty()) {
                EmptyState(
                    title = if (query.isBlank()) "No notes yet" else "No matches",
                    body = if (query.isBlank()) "No notes yet — write your first one."
                    else "Try a different search."
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(shown, key = { it.id }) { note ->
                        // BUG-005: pass the live checklist counts so the
                        // progress bar on the card actually renders.
                        val counts by vm.itemCounts(note.id)
                            .collectAsState(initial = 0 to 0)
                        NoteCard(
                            note = note,
                            doneCount = counts.first,
                            totalCount = counts.second,
                            onClick = { onOpenEditor(note.id) }
                        )
                    }
                    item { Spacer(Modifier.height(72.dp)) }
                }
            }
            // About is reached from Settings; keep the list clean.
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onOpenAbout) {
                Text("About SaifNote", color = SaifTokens.TextMuted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun NoOverlayBanner(onGrant: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
    ) {
        Text(
            text = "Floating notes need one permission",
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = SaifTokens.Text
        )
        Text(
            text = "SaifNote needs permission to float over other apps to work. Turn it on in Settings.",
            fontSize = 14.sp,
            color = SaifTokens.TextMuted
        )
        Spacer(Modifier.height(8.dp))
        SaifButton(text = "Turn on overlay permission", onClick = onGrant)
    }
}

// ---------------------------------------------------------------------------
// S02 (+ S06 full-screen) — Note editor
// ---------------------------------------------------------------------------
@Composable
fun NoteEditorScreen(
    noteId: String,
    vm: NotesViewModel,
    fullscreen: Boolean = false,
    onBack: () -> Unit,
    onFloat: (NoteEntity) -> Unit,
    onOpenFullscreen: (String) -> Unit = {}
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
    var newItemText by remember { mutableStateOf("") }

    // Keep local state in sync when the note first loads from Room.
    LaunchedEffect(note.bodyText, note.type, note.color, note.icon, note.transparency) {
        if (body.isEmpty() && note.bodyText.isNotEmpty()) body = note.bodyText
        type = note.type; color = note.color; icon = note.icon; transparency = note.transparency
    }
    // Autosave, debounced 500ms — no save button to miss. LaunchedEffect
    // restarts on each keystroke, so the save only fires after a pause.
    LaunchedEffect(body, type, color, icon, transparency) {
        kotlinx.coroutines.delay(500)
        vm.saveNote(note.copy(bodyText = body, type = type, color = color, icon = icon, transparency = transparency))
    }

    val doneCount = withItems.items.count { it.done }
    val totalCount = withItems.items.size

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(
                text = if (fullscreen) "Full-screen editor" else "Edit note",
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = SaifTokens.Text,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { showDelete = true }) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete note", tint = SaifTokens.Danger)
            }
        }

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
                        SaifButton(text = "Add", onClick = {
                            if (newItemText.isNotBlank()) {
                                vm.addItem(noteId, newItemText.trim())
                                newItemText = ""
                            }
                        })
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
                        Text("Write a note…", fontSize = 16.sp, color = SaifTokens.TextMuted)
                    }
                    inner()
                }
            )
        }

        if (!fullscreen) {
            Column(Modifier.padding(16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SaifButton(
                        text = if (type == "checklist") "Switch to text" else "Make checklist",
                        onClick = { type = if (type == "checklist") "text" else "checklist" }
                    )
                    SaifSecondaryButton(text = "Colours & icon", onClick = { showPickers = !showPickers })
                }
                if (showPickers) {
                    Spacer(Modifier.height(12.dp))
                    Text("Colour", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = SaifTokens.Text)
                    Spacer(Modifier.height(8.dp))
                    ColourPicker(selected = color, onSelect = { color = it })
                    Spacer(Modifier.height(12.dp))
                    Text("Icon", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = SaifTokens.Text)
                    Spacer(Modifier.height(8.dp))
                    IconPicker(selected = icon, onSelect = { icon = it })
                    Spacer(Modifier.height(12.dp))
                    TransparencySlider(value = transparency, onChange = { transparency = it })
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SaifButton(text = "Float this note", onClick = {
                        scope.launch {
                            val current = note.copy(
                                bodyText = body, type = type, color = color,
                                icon = icon, transparency = transparency
                            )
                            vm.saveNote(current)
                            onFloat(current)
                        }
                    })
                    SaifSecondaryButton(text = "Remind me…", onClick = {
                        pickDateTime(context) { epochMs ->
                            vm.scheduleReminder(noteId, epochMs) {
                                ReminderScheduler(context).schedule(noteId, epochMs)
                            }
                        }
                    })
                }
                TextButton(onClick = { onOpenFullscreen(noteId) }) {
                    Text("Open full-screen editor", color = SaifTokens.Accent, fontSize = 14.sp)
                }
                withItems.reminder?.let { reminder ->
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "This note will appear at ${formatTime(reminder.scheduledAt)}.",
                            fontSize = 12.sp,
                            color = SaifTokens.TextMuted,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            vm.cancelReminder(noteId)
                            ReminderScheduler(context).cancel(noteId)
                        }) { Text("Cancel", color = SaifTokens.Danger, fontSize = 12.sp) }
                    }
                }
            }
        }
    }

    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text("Delete this note?", color = SaifTokens.Text) },
            text = { Text("Delete this note? This can't be undone.", color = SaifTokens.TextMuted) },
            confirmButton = {
                SaifDangerButton(text = "Delete", onClick = {
                    vm.deleteNote(noteId)
                    showDelete = false
                    onBack()
                })
            },
            dismissButton = {
                TextButton(onClick = { showDelete = false }) { Text("Keep it") }
            }
        )
    }
}

/** S07 — Reminder picker: platform date + time dialogs; past time is an error. */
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
// S10 — Settings
// ---------------------------------------------------------------------------
@Composable
fun SettingsScreen(
    vm: NotesViewModel,
    onOpenAbout: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val hiddenAll by vm.hiddenAll.collectAsState()
    var menuBubble by remember { mutableStateOf(FloatingService.isMenuBubbleEnabled(context)) }
    val overlayAllowed = remember { FloatingService.canDrawOverlays(context) }
    val alarmAllowed = remember { ReminderScheduler(context).canScheduleExactAlarms() }
    var defaultTransparency by remember { mutableStateOf(1.0f) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("Settings", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = SaifTokens.Text)
        }
        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Floating notes", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = SaifTokens.Text)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Hide all notes", modifier = Modifier.weight(1f), color = SaifTokens.Text)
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
                Text("Floating menu bubble", modifier = Modifier.weight(1f), color = SaifTokens.Text)
                Switch(
                    checked = menuBubble,
                    onCheckedChange = { enabled ->
                        menuBubble = enabled
                        FloatingService.setMenuBubble(context, enabled)
                    }
                )
            }
            Text(
                "Off by default — the little ≡ bubble over other apps. Turn it on only if you want quick access to your notes from anywhere.",
                fontSize = 12.sp,
                color = SaifTokens.TextMuted
            )
            Text(
                "Tip: double-tap a floating note's title bar to open it in the full editor.",
                fontSize = 12.sp,
                color = SaifTokens.TextMuted
            )
            Text(
                text = if (overlayAllowed) "Overlay permission: on"
                else "Overlay permission: off — floating notes can't appear until it's on.",
                fontSize = 14.sp,
                color = SaifTokens.TextMuted
            )
            if (!overlayAllowed) {
                SaifButton(text = "Turn on overlay permission", onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                    )
                })
            }
            TransparencySlider(value = defaultTransparency, onChange = { defaultTransparency = it })
            Text(
                "Default transparency for new notes.",
                fontSize = 12.sp,
                color = SaifTokens.TextMuted
            )
            Text("Reminders", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = SaifTokens.Text)
            Text(
                text = if (alarmAllowed) "Exact alarms: on — reminders will appear on time, even in battery saving mode."
                else "Exact alarms: off — reminders may be late. Turn on exact alarms in Settings.",
                fontSize = 14.sp,
                color = SaifTokens.TextMuted
            )
            Text("Sync", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = SaifTokens.Text)
            Text(
                text = "Sync is not available yet — your notes stay on this device. No account needed.",
                fontSize = 14.sp,
                color = SaifTokens.TextMuted
            )
            SaifSecondaryButton(text = "About SaifNote", onClick = onOpenAbout)
            Spacer(Modifier.height(8.dp))
            Text(
                text = "SaifNote 1.0.0 • bd.info.saif.note",
                fontSize = 12.sp,
                color = SaifTokens.TextMuted
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Splash screen — brand mark + S swoosh motif, shown briefly on launch.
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
            Image(
                painter = painterResource(R.drawable.logo_mark),
                contentDescription = "SaifNote logo",
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(160.dp).padding(12.dp)
            )
            Spacer(Modifier.height(12.dp))
            SwooshGraphic(Modifier.width(200.dp).height(72.dp))
            Spacer(Modifier.height(16.dp))
            Text("SaifNote", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = SaifTokens.Text)
            Spacer(Modifier.height(4.dp))
            Text("Notes that follow you.", fontSize = 14.sp, color = SaifTokens.TextMuted)
        }
    }
}

// About screen — copy from replica/about.md
// ---------------------------------------------------------------------------
@Composable
fun AboutScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("About SaifNote", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = SaifTokens.Text)
        }
        LazyColumn(
            Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item {
                // The SaifNote mark (background removed) on white — padding
                // + Fit so the near-edge-to-edge mark is never clipped.
                Image(
                    painter = painterResource(R.drawable.logo_mark),
                    contentDescription = "SaifNote logo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(120.dp).padding(10.dp)
                )
            }
            item {
                SwooshGraphic(Modifier.width(160.dp).height(56.dp))
            }
            item {
                Text(
                    "SaifNote keeps your notes floating over any app you use, so what you need to remember is always at hand — without switching away from what you are doing.",
                    fontSize = 16.sp,
                    color = SaifTokens.Text
                )
            }
            item {
                Text(
                    "Floating notes over any app • Floating menu • Minimise to the edge • Checklists • Reminders • Colours and icons • Adjustable transparency • Full-screen editor • Home-screen widget • Hide for movies and games • Notes stay on your device, no account needed.",
                    fontSize = 14.sp,
                    color = SaifTokens.TextMuted
                )
            }
            item {
                Text(
                    "SaifNote is free and open-source. No ads, no subscriptions, no account required.",
                    fontSize = 14.sp,
                    color = SaifTokens.Text
                )
            }
            item {
                Text("About the developer", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = SaifTokens.Text)
            }
            item {
                Text(
                    "Saif Al-Islam — Full-Stack Software Engineer & Digital Solutions Developer, Bangladesh. \"I engineer digital solutions — from idea to production: websites, applications, software, APIs and automation built around real needs.\" Focus: Web • Software • APIs • Automation. Communication: English • বাংলা. Website: saif.info.bd",
                    fontSize = 14.sp,
                    color = SaifTokens.TextMuted
                )
            }
            item {
                Text(
                    "SaifNote 1.0.0 • bd.info.saif.note • Android 8.0+",
                    fontSize = 12.sp,
                    color = SaifTokens.TextMuted
                )
                Spacer(Modifier.height(48.dp))
            }
        }
    }
}
