package bd.info.saif.note.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationCompat
import androidx.core.graphics.ColorUtils
import bd.info.saif.note.MainActivity
import bd.info.saif.note.R
import bd.info.saif.note.data.AppDatabase
import bd.info.saif.note.data.ChecklistItemEntity
import bd.info.saif.note.data.NoteEntity
import bd.info.saif.note.data.NotesRepository
import bd.info.saif.note.data.SaifPrefs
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
 * Redesign (2026-12-04, user direction — deliberately breaks S03/S05 parity):
 * a floating window shows ONLY minimise (—) + close (×) — no drag glyph, no
 * footer buttons, no "+ Add" row. The title bar is the drag area
 * (press-and-hold to move, clamped to the screen — BUG-019), a desktop-style
 * corner grip resizes it, and double-tapping the title bar opens the full
 * editor (the only path from a floating note to the editor). Minimising
 * leaves a slim edge pill. The always-on menu bubble is gone: it is opt-in
 * (default OFF) in Settings, "Floating menu bubble".
 *
 * - showNote(id): floating window over any app, edit in place, drag to move.
 * - Minimise: window becomes a slim edge pill (S04).
 * - Menu bubble (S05, opt-in): reach notes from any app, quick-create, hide/show all.
 * - Hide-all (F08): windows are removed; states stay in Room, showAll restores.
 */
class FloatingService : Service() {

    companion object {
        const val ACTION_SHOW = "bd.info.saif.note.overlay.SHOW"
        const val ACTION_HIDE_ALL = "bd.info.saif.note.overlay.HIDE_ALL"
        const val ACTION_SHOW_ALL = "bd.info.saif.note.overlay.SHOW_ALL"
        const val ACTION_RESTORE = "bd.info.saif.note.overlay.RESTORE"
        const val ACTION_TOGGLE_MENU = "bd.info.saif.note.overlay.MENU"
        const val ACTION_MENU_BUBBLE_ON = "bd.info.saif.note.overlay.MENU_BUBBLE_ON"
        const val ACTION_MENU_BUBBLE_OFF = "bd.info.saif.note.overlay.MENU_BUBBLE_OFF"
        const val EXTRA_NOTE_ID = "note_id"
        private const val NOTIF_ID = 1001
        private const val CHANNEL_ID = "saifnote_overlay"
        /** Resize limits for the corner grip, in dp. */
        private const val MIN_WIDTH_DP = 200
        private const val MIN_HEIGHT_DP = 160

        /**
         * Menu bubble (S05) is opt-in, default OFF (redesign 2026-12-04 — the
         * always-on bubble annoyed the user). Stored in SaifPrefs so it
         * survives process death; the service reads it before showing.
         */
        fun isMenuBubbleEnabled(context: Context): Boolean =
            SaifPrefs.isMenuBubbleEnabled(context)

        fun setMenuBubble(context: Context, enabled: Boolean) {
            SaifPrefs.setMenuBubbleEnabled(context, enabled)
            context.startService(
                Intent(context, FloatingService::class.java).apply {
                    action = if (enabled) ACTION_MENU_BUBBLE_ON else ACTION_MENU_BUBBLE_OFF
                }
            )
        }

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
    private val handler = Handler(Looper.getMainLooper())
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
        var dockView: View? = null,
        // Reader state (reader-first rebuild): the scroll view, the text,
        // the auto-hide control strip, and the auto-scroll runnables.
        var readerScroll: ScrollView? = null,
        var readerText: TextView? = null,
        var readerStrip: View? = null,
        var playPauseLabel: TextView? = null,
        var speedLabel: TextView? = null,
        var autoScrolling: Boolean = false,
        var fontSp: Float = SaifPrefs.READER_FONT_DEFAULT_SP,
        var speed: Int = 1,
        var scrollRunnable: Runnable? = null,
        var hideStripRunnable: Runnable? = null
    )

    override fun onCreate() {
        super.onCreate()
        // The service outlives the activity: apply the stored theme here so
        // classic views read the same palette as Compose.
        SaifTokens.applyTheme(SaifPrefs.isDark(this))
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
            ACTION_MENU_BUBBLE_ON -> {
                // Only show it if a window is actually floating; the pref
                // alone must never summon a bubble over other apps.
                if (windows.isNotEmpty()) ensureMenuBubble()
            }
            ACTION_MENU_BUBBLE_OFF -> {
                removeMenuBubble()
                removeMenu()
            }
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
            stopAutoScroll(w)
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
        stopAutoScroll(w)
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
            cornerRadius = dp(20).toFloat()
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
        SaifTokens.applyTheme(SaifPrefs.isDark(this))
        // FrameLayout root: content fills it, the resize grip floats over the
        // bottom-right corner. Soft shadow via elevation (rounded background
        // gives the outline); the window itself is the note colour.
        val root = FrameLayout(this).apply {
            background = noteBackground(note)
            elevation = dp(8).toFloat()
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val params = baseParams(dp(note.widthDp), dp(note.heightDp)).apply {
            // Clamp the restored position too — a stale off-screen posX/posY
            // (BUG-019) must never reopen the note where it can't be reached.
            val (cx, cy) = clampPosition(
                note.posX.toInt(), note.posY.toInt(), dp(note.widthDp), dp(note.heightDp)
            )
            x = cx
            y = cy
        }
        val window = FloatingWindow(note.id, root, params)

        // Header: ONLY the title + minimise (—) + close (×). No drag glyph,
        // no other icons. The title text itself is the drag area.
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val title = TextView(this).apply {
            text = noteHeadline(note)
            textSize = 14f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(SaifTokens.Text.toArgb())
            setPadding(dp(4), dp(8), dp(4), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val minimise = smallButton("—", "Minimise note") {
            dockWindow(window)
        }
        val close = smallButton("×", "Close note") {
            scope.launch { repo.setState(note.id, "in_app") }
            removeWindow(note.id)
        }
        header.addView(title)
        header.addView(minimise)
        header.addView(close)
        content.addView(header)

        // Body: the READER (text notes) or a checklist. No footer — the only
        // way from a floating note to the full editor is double-tapping the
        // title bar. The reader is read-only here: editing lives in the
        // editor, reading lives here.
        if (note.type == "checklist") {
            content.addView(buildChecklistBody(window, note))
        } else {
            content.addView(buildReaderBody(window, note))
        }
        root.addView(content)
        // Reader control strip on top of the content (added last = drawn last).
        window.readerStrip?.let { root.addView(it) }

        // Corner resize grip, desktop-window style: three diagonal lines,
        // not a button. Drag it to resize; limits + save on release.
        val grip = ResizeGripView(this).apply {
            contentDescription = "Resize note"
            layoutParams = FrameLayout.LayoutParams(
                dp(28), dp(28), Gravity.BOTTOM or Gravity.END
            )
        }
        var gripDownX = 0f
        var gripDownY = 0f
        var gripStartW = 0
        var gripStartH = 0
        grip.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    gripDownX = event.rawX
                    gripDownY = event.rawY
                    gripStartW = params.width
                    gripStartH = params.height
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val metrics = resources.displayMetrics
                    val maxW = (metrics.widthPixels - params.x)
                        .coerceAtLeast(dp(MIN_WIDTH_DP))
                    val maxH = (metrics.heightPixels - params.y)
                        .coerceAtLeast(dp(MIN_HEIGHT_DP))
                    params.width = (gripStartW + (event.rawX - gripDownX).toInt())
                        .coerceIn(dp(MIN_WIDTH_DP), maxW)
                    params.height = (gripStartH + (event.rawY - gripDownY).toInt())
                        .coerceIn(dp(MIN_HEIGHT_DP), maxH)
                    windowManager.updateViewLayout(root, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    scope.launch {
                        // Same fresh-read rule as the drag save (BUG-002):
                        // only the size changes.
                        val current = repo.getNote(note.id) ?: return@launch
                        val density = resources.displayMetrics.density
                        repo.updateNote(
                            current.copy(
                                widthDp = (params.width / density).toInt(),
                                heightDp = (params.height / density).toInt()
                            )
                        )
                    }
                    true
                }
                else -> false
            }
        }
        root.addView(grip)

        // Drag by the header (press-and-hold anywhere on the title bar);
        // touching the header also drops keyboard focus. A quick tap that
        // doesn't move is a tap, not a drag — two quick taps open the editor.
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        var lastTapUp = 0L
        header.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                    makeNotFocusable(window)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (abs(dx) > dp(8) || abs(dy) > dp(8)) moved = true
                    // BUG-019: clamp so the window can never leave the screen.
                    val (cx, cy) = clampPosition(
                        startX + dx, startY + dy, params.width, params.height
                    )
                    params.x = cx
                    params.y = cy
                    windowManager.updateViewLayout(root, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        val now = SystemClock.uptimeMillis()
                        if (now - lastTapUp < 350) openFullEditor(note.id)
                        lastTapUp = now
                    }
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

    /** BUG-019: keep the whole window on screen (fully, not just a corner). */
    private fun clampPosition(x: Int, y: Int, width: Int, height: Int): Pair<Int, Int> {
        val metrics = resources.displayMetrics
        val maxX = (metrics.widthPixels - width).coerceAtLeast(0)
        val maxY = (metrics.heightPixels - height).coerceAtLeast(0)
        return x.coerceIn(0, maxX) to y.coerceIn(0, maxY)
    }

    /** The only path from a floating note to the full editor: double-tap the title bar. */
    private fun openFullEditor(noteId: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            action = "bd.info.saif.note.OPEN_NOTE"
            putExtra("note_id", noteId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        startActivity(intent)
    }

    /** Desktop-style corner grip: three short diagonal lines, not a button. */
    private class ResizeGripView(context: Context) : View(context) {
        private val paint = Paint().apply {
            color = AndroidColor.argb(150, 154, 163, 176)
            strokeWidth = 5f
            strokeCap = Paint.Cap.ROUND
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            canvas.drawLine(w * 0.45f, h * 0.95f, w * 0.95f, h * 0.45f, paint)
            canvas.drawLine(w * 0.65f, h * 0.95f, w * 0.95f, h * 0.65f, paint)
            canvas.drawLine(w * 0.85f, h * 0.95f, w * 0.95f, h * 0.85f, paint)
        }
    }

    /**
     * The READER (reader-first rebuild) — the floating window's main job.
     * A scrollable, read-only text view: the user floats a script over
     * another app and scroll-reads it while recording. Tap the text to
     * show the slim control strip (play/pause auto-scroll, speed, text
     * size); it auto-hides after 4 seconds, so nothing persists on screen
     * except minimise (—) + close (×). Touching/dragging the text pauses
     * auto-scroll immediately.
     */
    private fun buildReaderBody(window: FloatingWindow, note: NoteEntity): View {
        window.fontSp = SaifPrefs.getReaderFontSp(this)
        window.speed = SaifPrefs.getReaderSpeed(this)

        val text = TextView(this).apply {
            this.text = note.bodyText.ifBlank { "Empty text" }
            setTextColor(SaifTokens.Text.toArgb())
            textSize = window.fontSp
            setLineSpacing(0f, 1.35f)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        window.readerText = text

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            isVerticalScrollBarEnabled = false
            addView(text)
        }
        window.readerScroll = scroll

        // Slim control strip, overlaid at the bottom of the window.
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(ColorUtils.setAlphaComponent(SaifTokens.SurfaceElevated.toArgb(), 235))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), SaifTokens.Border.toArgb())
            }
            setPadding(dp(4), dp(2), dp(4), dp(2))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply {
                bottomMargin = dp(36)
            }
            visibility = View.GONE
        }
        val playPause = stripControl("▶", "Play auto-scroll") {
            setAutoScroll(window, !window.autoScrolling)
        }
        val speed = stripControl(SaifPrefs.READER_SPEED_LABELS[window.speed], "Auto-scroll speed") {
            window.speed = (window.speed + 1) % 3
            SaifPrefs.setReaderSpeed(this, window.speed)
            window.speedLabel?.text = SaifPrefs.READER_SPEED_LABELS[window.speed]
            showStrip(window)
        }
        val smaller = stripControl("A−", "Smaller text") {
            window.fontSp = (window.fontSp - 2f)
                .coerceIn(SaifPrefs.READER_FONT_MIN_SP, SaifPrefs.READER_FONT_MAX_SP)
            SaifPrefs.setReaderFontSp(this, window.fontSp)
            window.readerText?.textSize = window.fontSp
            showStrip(window)
        }
        val larger = stripControl("A+", "Larger text") {
            window.fontSp = (window.fontSp + 2f)
                .coerceIn(SaifPrefs.READER_FONT_MIN_SP, SaifPrefs.READER_FONT_MAX_SP)
            SaifPrefs.setReaderFontSp(this, window.fontSp)
            window.readerText?.textSize = window.fontSp
            showStrip(window)
        }
        window.playPauseLabel = playPause
        window.speedLabel = speed
        strip.addView(playPause)
        strip.addView(speed)
        strip.addView(smaller)
        strip.addView(larger)
        window.readerStrip = strip
        // NOTE: the strip is attached to the root by createWindow AFTER the
        // content, so it draws on top of the scrolling text.

        // Tap toggles the strip; any touch pauses auto-scroll at once.
        var downX = 0f
        var downY = 0f
        var downTime = 0L
        scroll.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    downTime = SystemClock.uptimeMillis()
                    if (window.autoScrolling) setAutoScroll(window, false)
                }
                MotionEvent.ACTION_UP -> {
                    val moved = abs(event.rawX - downX) > dp(8) ||
                        abs(event.rawY - downY) > dp(8)
                    if (!moved && SystemClock.uptimeMillis() - downTime < 400) {
                        toggleStrip(window)
                    }
                }
            }
            false
        }
        return scroll
    }

    private fun stripControl(text: String, description: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            this.text = text
            contentDescription = description
            textSize = 16f
            setTextColor(SaifTokens.Text.toArgb())
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            minWidth = dp(44)
            minimumWidth = dp(44)
            minHeight = dp(36)
            minimumHeight = dp(36)
            setOnClickListener { onClick() }
        }

    private fun toggleStrip(window: FloatingWindow) {
        if (window.readerStrip?.visibility == View.VISIBLE) hideStrip(window)
        else showStrip(window)
    }

    private fun showStrip(window: FloatingWindow) {
        window.readerStrip?.visibility = View.VISIBLE
        window.hideStripRunnable?.let { handler.removeCallbacks(it) }
        val hide = Runnable { hideStrip(window) }
        window.hideStripRunnable = hide
        handler.postDelayed(hide, 4000)
    }

    private fun hideStrip(window: FloatingWindow) {
        window.hideStripRunnable?.let { handler.removeCallbacks(it) }
        window.readerStrip?.visibility = View.GONE
    }

    /** Auto-scroll (teleprompter): scrolls the reader a few px every 50ms.
     *  Stops by itself at the bottom. Speeds are app-wide reader defaults. */
    private fun setAutoScroll(window: FloatingWindow, play: Boolean) {
        window.autoScrolling = play
        window.playPauseLabel?.text = if (play) "⏸" else "▶"
        window.playPauseLabel?.contentDescription =
            if (play) "Pause auto-scroll" else "Play auto-scroll"
        window.scrollRunnable?.let { handler.removeCallbacks(it) }
        if (!play) return
        val tick = object : Runnable {
            override fun run() {
                val scroll = window.readerScroll ?: return
                val text = window.readerText ?: return
                val maxScroll = (text.height - scroll.height).coerceAtLeast(0)
                if (scroll.scrollY >= maxScroll) {
                    setAutoScroll(window, false)
                    return
                }
                scroll.scrollBy(0, SaifPrefs.READER_SPEED_PX[window.speed])
                handler.postDelayed(this, 50)
            }
        }
        window.scrollRunnable = tick
        handler.postDelayed(tick, 50)
        showStrip(window)
    }

    private fun stopAutoScroll(window: FloatingWindow) {
        window.autoScrolling = false
        window.scrollRunnable?.let { handler.removeCallbacks(it) }
        window.hideStripRunnable?.let { handler.removeCallbacks(it) }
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
                val list = repo.observeItems(note.id).first()
                container.post { renderChecklist(container, window, note, list) }
            }
        }
        // Rebuild when an item is ticked/edited from here. Adding items
        // lives in the full editor only — no "+ Add" row in the floating
        // window (redesign 2026-12-04: only minimise + close as controls).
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
        // No "+ Add" row here by design — adding checklist items is done in
        // the full editor (double-tap the title bar). Ticking and editing
        // existing items stay in the floating window.
    }

    // -- dock (S04) ----------------------------------------------------------

    private fun dockWindow(window: FloatingWindow) {
        try {
            windowManager.removeView(window.root)
        } catch (_: IllegalArgumentException) {
        }
        val note = runBlockingNote(window.noteId) ?: return
        // Slim, calm edge pill in the note colour — no icon, no glyph, just
        // a tab to tap to restore (redesign 2026-12-04).
        val dock = View(this).apply {
            background = GradientDrawable().apply {
                val base = SaifTokens.noteColor(note.color).toArgb()
                setColor(ColorUtils.setAlphaComponent(base, (note.transparency * 255).toInt()))
                cornerRadius = dp(8).toFloat()
                setStroke(dp(1), SaifTokens.Border.toArgb())
            }
            contentDescription = noteHeadline(note)
            setOnClickListener { expandWindow(window) }
        }
        val metrics = resources.displayMetrics
        val dockParams = baseParams(dp(16), dp(80)).apply {
            x = if (window.params.x < metrics.widthPixels / 2) 0 else metrics.widthPixels - dp(16)
            y = window.params.y.coerceIn(0, (metrics.heightPixels - dp(80)).coerceAtLeast(0))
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
        // Opt-in, default OFF (redesign 2026-12-04): the always-on bubble
        // annoyed the user. Also never show it with no windows floating.
        if (!isMenuBubbleEnabled(this)) return
        if (windows.isEmpty()) return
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
            val notes = repo.observeNotes().first()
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
                menu.addView(menuItem("New note") {
                    removeMenu()
                    scope.launch {
                        val id = repo.createNote()
                        addOrBringToFront(id)
                    }
                })
                menu.addView(menuItem("Hide all notes") {
                    removeMenu()
                    hiddenAll = true
                    removeAllWindows()
                })
                menu.addView(menuItem("Open SaifNote") {
                    removeMenu()
                    startActivity(Intent(this@FloatingService, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    })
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

    /** Small text icons for the header (— / ×): 24dp glyph, 32dp target.
     *  No Button chrome anywhere in the floating window. */
    private fun smallButton(text: String, description: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            this.text = text
            contentDescription = description
            textSize = 18f
            setTextColor(SaifTokens.TextMuted.toArgb())
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(2), dp(8), dp(2))
            minWidth = dp(32)
            minimumWidth = dp(32)
            minHeight = dp(32)
            minimumHeight = dp(32)
            setOnClickListener { onClick() }
        }

    /** Menu row — plain text, no Button chrome. */
    private fun menuItem(text: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            this.text = text
            textSize = 16f
            setTextColor(SaifTokens.Text.toArgb())
            setPadding(dp(8), dp(12), dp(8), dp(12))
            setOnClickListener { onClick() }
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
