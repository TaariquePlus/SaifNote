package bd.info.saif.note.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.graphics.ColorUtils
import bd.info.saif.note.MainActivity
import bd.info.saif.note.R
import bd.info.saif.note.data.AppDatabase
import bd.info.saif.note.data.ChecklistItemEntity
import bd.info.saif.note.data.NoteEntity
import bd.info.saif.note.data.NotesRepository
import bd.info.saif.note.design.SaifTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * FloatingService (S03/S04/S05) — the vertical slice.
 *
 * Floating windows are classic Android views, not Compose: a ComposeView in a
 * service window needs manual recomposer/lifecycle wiring, while classic
 * views are robust here. Design tokens still apply (SaifTokens colours).
 *
 * - showNote(id): floating window over any app, edit in place, drag to move.
 * - Minimise: window becomes a 48dp dock icon at the screen edge (S04).
 * - Menu bubble (S05): reach notes from any app, quick-create, hide/show all.
 * - Hide-all (F08): windows are removed; states stay in Room, showAll restores.
 */
class FloatingService : Service() {

    companion object {
        const val ACTION_SHOW = "bd.info.saif.note.overlay.SHOW"
        const val ACTION_HIDE_ALL = "bd.info.saif.note.overlay.HIDE_ALL"
        const val ACTION_SHOW_ALL = "bd.info.saif.note.overlay.SHOW_ALL"
        const val ACTION_RESTORE = "bd.info.saif.note.overlay.RESTORE"
        const val ACTION_TOGGLE_MENU = "bd.info.saif.note.overlay.MENU"
        const val EXTRA_NOTE_ID = "note_id"
        private const val NOTIF_ID = 1001
        private const val CHANNEL_ID = "saifnote_overlay"

        fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

        fun showNote(context: Context, noteId: String) {
            context.startForegroundService(
                Intent(context, FloatingService::class.java).apply {
                    action = ACTION_SHOW
                    putExtra(EXTRA_NOTE_ID, noteId)
                }
            )
        }

        fun hideAll(context: Context) {
            context.startService(
                Intent(context, FloatingService::class.java).apply { action = ACTION_HIDE_ALL }
            )
        }

        fun showAll(context: Context) {
            context.startService(
                Intent(context, FloatingService::class.java).apply { action = ACTION_SHOW_ALL }
            )
        }

        /**
         * BUG-001: re-create floating windows lost when the service/app died
         * or the phone rebooted. Idempotent — restoreVisibleNotes() skips
         * notes that already have a window. Uses startForegroundService so
         * it also works from BootReceiver / MainActivity.
         */
        fun restoreFloatingNotes(context: Context) {
            context.startForegroundService(
                Intent(context, FloatingService::class.java).apply { action = ACTION_RESTORE }
            )
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var windowManager: WindowManager
    private lateinit var repo: NotesRepository
    private val windows = mutableMapOf<String, FloatingWindow>()
    private var menuBubble: View? = null
    private var menuBubbleParams: WindowManager.LayoutParams? = null
    private var menuWindow: View? = null
    private var menuWindowParams: WindowManager.LayoutParams? = null
    private var hiddenAll = false

    private data class FloatingWindow(
        val noteId: String,
        val root: View,
        val params: WindowManager.LayoutParams,
        var docked: Boolean = false,
        var dockParams: WindowManager.LayoutParams? = null,
        var dockView: View? = null
    )

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        repo = NotesRepository(AppDatabase.get(this).noteDao())
        ensureChannel()
        startForeground(NOTIF_ID, buildNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SHOW -> {
                val id = intent.getStringExtra(EXTRA_NOTE_ID) ?: return START_STICKY
                scope.launch { addOrBringToFront(id) }
            }
            ACTION_HIDE_ALL -> {
                hiddenAll = true
                removeAllWindows()
            }
            ACTION_SHOW_ALL -> {
                hiddenAll = false
                scope.launch { restoreVisibleNotes() }
            }
            ACTION_RESTORE -> {
                // BUG-001: restoreVisibleNotes() itself guards hiddenAll and
                // the overlay permission, so this never undoes a hide-all.
                scope.launch { restoreVisibleNotes() }
            }
            ACTION_TOGGLE_MENU -> toggleMenu()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        removeAllWindows()
        removeMenu()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // -- windows -------------------------------------------------------------

    private suspend fun addOrBringToFront(noteId: String) {
        val existing = windows[noteId]
        if (existing != null) {
            // If docked, remove the dock icon first.
            existing.dockView?.let {
                try {
                    windowManager.removeView(it)
                } catch (_: IllegalArgumentException) {
                }
            }
            existing.dockView = null
            existing.docked = false
            // Bring to front: re-add so it is topmost (z-order is add order).
            try {
                windowManager.removeView(existing.root)
            } catch (_: IllegalArgumentException) {
            }
            windowManager.addView(existing.root, existing.params)
            repo.bringToFront(noteId)
            return
        }
        if (hiddenAll) {
            repo.setState(noteId, "floating")
            return
        }
        val note = repo.getNote(noteId) ?: return
        val window = createWindow(note)
        windows[noteId] = window
        windowManager.addView(window.root, window.params)
        repo.setState(noteId, "floating")
        ensureMenuBubble()
    }

    private suspend fun restoreVisibleNotes() {
        // BUG-001: never restore while the user has hidden all notes, and
        // never try to add overlay windows without the permission (addView
        // would throw). Both guards also protect the ACTION_RESTORE path.
        if (hiddenAll) return
        if (!canDrawOverlays(this)) return
        repo.getVisibleNotes().forEach { note ->
            if (!windows.containsKey(note.id)) {
                val window = createWindow(note)
                windows[note.id] = window
                if (note.state == "docked") {
                    // Restore a docked note as its 48dp edge icon, not as a
                    // full window — getVisibleNotes() returns both states.
                    dockWindow(window)
                } else {
                    windowManager.addView(window.root, window.params)
                }
            }
        }
        if (windows.isNotEmpty()) ensureMenuBubble()
    }

    private fun removeAllWindows() {
        windows.values.toList().forEach { w ->
            try {
                windowManager.removeView(w.root)
            } catch (_: IllegalArgumentException) {
            }
            w.dockView?.let {
                try {
                    windowManager.removeView(it)
                } catch (_: IllegalArgumentException) {
                }
            }
        }
        windows.clear()
        removeMenuBubble()
    }

    private fun removeWindow(noteId: String) {
        val w = windows.remove(noteId) ?: return
        try {
            windowManager.removeView(w.root)
        } catch (_: IllegalArgumentException) {
        }
        w.dockView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    // -- window construction -------------------------------------------------

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics
        ).toInt()

    private fun noteBackground(note: NoteEntity): GradientDrawable {
        val base = SaifTokens.noteColor(note.color).toArgb()
        val withAlpha = ColorUtils.setAlphaComponent(base, (note.transparency * 255).toInt())
        return GradientDrawable().apply {
            setColor(withAlpha)
            cornerRadius = dp(16).toFloat()
            setStroke(dp(1), SaifTokens.Border.toArgb())
        }
    }

    private fun baseParams(widthPx: Int, heightPx: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            widthPx,
            heightPx,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            android.graphics.PixelFormat.RGBA_8888
        ).apply { gravity = Gravity.TOP or Gravity.START }

    private fun createWindow(note: NoteEntity): FloatingWindow {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = noteBackground(note)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val params = baseParams(dp(note.widthDp), dp(note.heightDp)).apply {
            x = note.posX.toInt()
            y = note.posY.toInt()
        }
        val window = FloatingWindow(note.id, root, params)

        // Header: drag handle, title, minimise, close.
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val dragHandle = TextView(this).apply {
            text = "⠿"
            textSize = 18f
            setPadding(dp(4), dp(4), dp(4), dp(4))
            contentDescription = "Move note"
        }
        val title = TextView(this).apply {
            text = noteHeadline(note)
            textSize = 14f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(SaifTokens.Text.toArgb())
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val minimise = smallButton("—", "Minimise note") {
            dockWindow(window)
        }
        val close = smallButton("×", "Close note") {
            scope.launch { repo.setState(note.id, "in_app") }
            removeWindow(note.id)
        }
        header.addView(dragHandle)
        header.addView(title)
        header.addView(minimise)
        header.addView(close)
        root.addView(header)

        // Body: text editor or checklist.
        if (note.type == "checklist") {
            root.addView(buildChecklistBody(window, note))
        } else {
            root.addView(buildTextBody(window, note))
        }

        // Footer: full editor + hide.
        val footer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val fullEditor = smallButton("Full editor", "Open full editor") {
            val intent = Intent(this, MainActivity::class.java).apply {
                action = "bd.info.saif.note.OPEN_NOTE"
                putExtra("note_id", note.id)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            startActivity(intent)
        }
        val hide = smallButton("Hide", "Hide this note") {
            scope.launch { repo.setState(note.id, "hidden") }
            removeWindow(note.id)
        }
        footer.addView(fullEditor)
        footer.addView(hide)
        root.addView(footer)

        // Drag by the header; touching the header also drops keyboard focus.
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        header.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    makeNotFocusable(window)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (event.rawX - downX).toInt()
                    params.y = startY + (event.rawY - downY).toInt()
                    windowManager.updateViewLayout(root, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    scope.launch {
                        // BUG-002: `note` is the snapshot captured when the
                        // window was created — saving it would overwrite any
                        // text/colour/icon/transparency edited since (e.g.
                        // the overlay autosave). Re-read fresh from Room
                        // first, exactly like the TextWatcher below does,
                        // and only change the position.
                        val current = repo.getNote(note.id) ?: return@launch
                        repo.updateNote(
                            current.copy(posX = params.x.toFloat(), posY = params.y.toFloat())
                        )
                    }
                    true
                }
                else -> false
            }
        }
        return window
    }

    private fun buildTextBody(window: FloatingWindow, note: NoteEntity): View {
        val edit = EditText(this).apply {
            setText(note.bodyText)
            hint = "Write a note…"
            setTextColor(SaifTokens.Text.toArgb())
            setHintTextColor(SaifTokens.TextMuted.toArgb())
            background = null
            textSize = 16f
            isSingleLine = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            // Tap to edit: make the window focusable so the keyboard opens.
            setOnTouchListener { v, _ ->
                makeFocusable(window)
                v.requestFocus()
                (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
                    .showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)
                false
            }
            addTextChangedListener(object : TextWatcher {
                private var pending: Runnable? = null
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    pending?.let { removeCallbacks(it) }
                    val save = Runnable {
                        scope.launch {
                            val current = repo.getNote(note.id) ?: return@launch
                            repo.updateNote(current.copy(bodyText = s?.toString().orEmpty()))
                        }
                    }
                    pending = save
                    postDelayed(save, 500)
                }
            })
        }
        return edit
    }

    private fun buildChecklistBody(window: FloatingWindow, note: NoteEntity): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        val rebuild: () -> Unit = {
            scope.launch {
                val list = kotlinx.coroutines.flow.first(repo.observeItems(note.id))
                container.post { renderChecklist(container, window, note, list) }
            }
        }
        // Rebuild when toggled/added from here; the app editor owns live sync.
        container.tag = rebuild
        rebuild()
        return container
    }

    private fun renderChecklist(
        container: LinearLayout,
        window: FloatingWindow,
        note: NoteEntity,
        items: List<ChecklistItemEntity>
    ) {
        container.removeAllViews()
        items.forEach { item ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val check = CheckBox(this).apply {
                isChecked = item.done
                contentDescription = "Tick off: ${item.text}"
                setOnCheckedChangeListener { _, _ ->
                    scope.launch { repo.toggleItem(item) }
                    container.postDelayed({ (container.tag as? () -> Unit)?.invoke() }, 150)
                }
            }
            val text = EditText(this).apply {
                setText(item.text)
                setTextColor(
                    if (item.done) SaifTokens.TextMuted.toArgb() else SaifTokens.Text.toArgb()
                )
                background = null
                textSize = 16f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnTouchListener { v, _ ->
                    makeFocusable(window)
                    v.requestFocus()
                    false
                }
                // Save item text on focus loss, so rebuilding rows never
                // steals focus mid-typing.
                setOnFocusChangeListener { _, hasFocus ->
                    if (!hasFocus) {
                        scope.launch { repo.updateItemText(item, text.toString()) }
                    }
                }
            }
            row.addView(check)
            row.addView(text)
            container.addView(row)
        }
        val addRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val addText = EditText(this).apply {
            hint = "Add an item"
            background = null
            textSize = 16f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnTouchListener { v, _ ->
                makeFocusable(window)
                v.requestFocus()
                false
            }
        }
        val addButton = smallButton("+", "Add item") {
            val text = addText.text.toString().trim()
            if (text.isNotEmpty()) {
                scope.launch { repo.addChecklistItem(note.id, text) }
                addText.setText("")
                container.postDelayed({ (container.tag as? () -> Unit)?.invoke() }, 150)
            }
        }
        addRow.addView(addText)
        addRow.addView(addButton)
        container.addView(addRow)
    }

    // -- dock (S04) ----------------------------------------------------------

    private fun dockWindow(window: FloatingWindow) {
        try {
            windowManager.removeView(window.root)
        } catch (_: IllegalArgumentException) {
        }
        val note = runBlockingNote(window.noteId) ?: return
        val dock = TextView(this).apply {
            text = "▣"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(SaifTokens.Text.toArgb())
            background = noteBackground(note)
            contentDescription = noteHeadline(note)
            setOnClickListener { expandWindow(window) }
        }
        val metrics = resources.displayMetrics
        val dockParams = baseParams(dp(48), dp(48)).apply {
            x = if (window.params.x < metrics.widthPixels / 2) 0 else metrics.widthPixels - dp(48)
            y = window.params.y
        }
        window.docked = true
        window.dockView = dock
        window.dockParams = dockParams
        windowManager.addView(dock, dockParams)
        scope.launch { repo.setState(window.noteId, "docked") }
    }

    private fun expandWindow(window: FloatingWindow) {
        window.dockView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: IllegalArgumentException) {
            }
        }
        window.dockView = null
        window.docked = false
        windowManager.addView(window.root, window.params)
        scope.launch { repo.bringToFront(window.noteId) }
    }

    private fun runBlockingNote(noteId: String): NoteEntity? =
        kotlinx.coroutines.runBlocking(Dispatchers.IO) { repo.getNote(noteId) }

    // -- menu bubble + menu (S05) --------------------------------------------

    private fun ensureMenuBubble() {
        if (menuBubble != null) return
        val bubble = TextView(this).apply {
            text = "≡"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(SaifTokens.OnAccent.toArgb())
            background = GradientDrawable().apply {
                setColor(SaifTokens.Accent.toArgb())
                shape = GradientDrawable.OVAL
            }
            contentDescription = "SaifNote menu"
            setOnClickListener { toggleMenu() }
        }
        val params = baseParams(dp(48), dp(48)).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 0
            y = dp(200)
        }
        menuBubble = bubble
        menuBubbleParams = params
        windowManager.addView(bubble, params)
    }

    private fun removeMenuBubble() {
        menuBubble?.let {
            try {
                windowManager.removeView(it)
            } catch (_: IllegalArgumentException) {
            }
        }
        menuBubble = null
        menuBubbleParams = null
    }

    private fun toggleMenu() {
        if (menuWindow != null) {
            removeMenu()
            return
        }
        val menu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(SaifTokens.SurfaceElevated.toArgb())
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), SaifTokens.Border.toArgb())
            }
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val params = baseParams(dp(320), WindowManager.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(8)
            y = dp(260)
        }
        menuWindow = menu
        menuWindowParams = params
        windowManager.addView(menu, params)
        scope.launch {
            val notes = kotlinx.coroutines.flow.first(repo.observeNotes())
            menu.post {
                menu.removeAllViews()
                if (notes.isEmpty()) {
                    menu.addView(TextView(this@FloatingService).apply {
                        text = "No notes yet — create your first one."
                        setTextColor(SaifTokens.TextMuted.toArgb())
                        textSize = 14f
                    })
                }
                notes.forEach { note ->
                    menu.addView(TextView(this@FloatingService).apply {
                        text = noteHeadline(note).ifBlank { "Empty note" }
                        setTextColor(SaifTokens.Text.toArgb())
                        textSize = 16.sp()
                        setPadding(dp(8), dp(12), dp(8), dp(12))
                        setOnClickListener {
                            removeMenu()
                            scope.launch { addOrBringToFront(note.id) }
                        }
                    })
                }
                menu.addView(Button(this@FloatingService).apply {
                    text = "New note"
                    setOnClickListener {
                        removeMenu()
                        scope.launch {
                            val id = repo.createNote()
                            addOrBringToFront(id)
                        }
                    }
                })
                menu.addView(Button(this@FloatingService).apply {
                    text = "Hide all notes"
                    setOnClickListener {
                        removeMenu()
                        hiddenAll = true
                        removeAllWindows()
                    }
                })
                menu.addView(Button(this@FloatingService).apply {
                    text = "Open SaifNote"
                    setOnClickListener {
                        removeMenu()
                        startActivity(Intent(this@FloatingService, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        })
                    }
                })
            }
        }
    }

    private fun removeMenu() {
        menuWindow?.let {
            try {
                windowManager.removeView(it)
            } catch (_: IllegalArgumentException) {
            }
        }
        menuWindow = null
        menuWindowParams = null
    }

    // -- focus + helpers -----------------------------------------------------

    private fun makeFocusable(window: FloatingWindow) {
        if (window.params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0) {
            window.params.flags = window.params.flags and
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
            windowManager.updateViewLayout(window.root, window.params)
        }
    }

    private fun makeNotFocusable(window: FloatingWindow) {
        if (window.params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE == 0) {
            window.params.flags = window.params.flags or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            windowManager.updateViewLayout(window.root, window.params)
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
                .hideSoftInputFromWindow(window.root.windowToken, 0)
        }
    }

    private fun smallButton(text: String, description: String, onClick: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            contentDescription = description
            setOnClickListener { onClick() }
            setPadding(dp(8), dp(4), dp(8), dp(4))
            minHeight = dp(48)
            minimumHeight = dp(48)
        }

    private fun noteHeadline(note: NoteEntity): String {
        val first = (note.title.ifBlank { note.bodyText }).lineSequence().firstOrNull()?.trim().orEmpty()
        return if (first.length > 60) first.take(60) + "…" else first
    }

    private fun Int.sp(): Float = this.toFloat()

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID, "Floating notes", NotificationManager.IMPORTANCE_LOW
        ).apply { description = "Keeps floating notes visible over other apps." }
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("SaifNote")
            .setContentText("Floating notes are on your screen.")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }
}
