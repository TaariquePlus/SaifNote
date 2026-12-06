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
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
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
import android.widget.SeekBar
import android.widget.Switch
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
import bd.info.saif.note.widget.SaifNoteWidget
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
 * footer buttons, no "+ Add" row. The slim header strip is the drag area
 * (press-and-hold to move, clamped to the screen — BUG-019), a desktop-style
 * corner grip resizes it, and double-tapping the header strip opens the full
 * editor (the only path from a floating note to the editor). Minimising
 * leaves a slim edge pill. The always-on menu bubble is gone: it is opt-in
 * (default OFF) in Settings, "Floating menu bubble".
 *
 * v4 (2026-12-05): NO title in the floating window at all — only the note
 * text. The header is a slim drag strip: empty drag area + a gear (⚙)
 * settings icon + minimise + close, all 24dp-ish small icons. The gear
 * opens an in-window settings panel (colour, transparency, text size,
 * auto-scroll speed, background dim, idle-dim toggle) that collapses back
 * on a second tap. The reader also gains a thin progress bar, per-note
 * scroll-position memory (restored on re-float, shown as "Reading • NN%"
 * on library cards), keep-screen-on while auto-scrolling, and idle
 * auto-dim (fades after 6s untouched, any touch restores).
 *
 * v5 (2026-12-06): the floating note has ONLY two ideal themes — Dark
 * (default) and White — chosen in the gear panel; the window background
 * is the theme surface (the note colour lives on as the accent: progress
 * bar, dock pill, card strip). New: share-to-SaifNote, teleprompter
 * mirror mode, volume-key scrolling while auto-scrolling, a 3-2-1
 * countdown before auto-scroll, current-line focus mode, reader fonts +
 * line spacing, backup export/import, and multiple floating windows
 * (the windows map already supports them — verified, no close-others
 * path exists on the float route).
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

    /**
     * v5: the floating note has ONLY two ideal themes — Dark (default) and
     * White — independent of the main app's System/Dark/Light setting.
     * Dark: deep dark surface, soft white text. White: clean white surface,
     * dark text. Both are AA: Dark text #F2F3F5 on #17191D ≈ 14.5:1, White
     * text #17191C on #FFFFFF ≈ 15.5:1; muted text is 7:1+ on both. The
     * note colour is NOT the background anymore — it survives as the
     * accent (progress bar, dock pill, card strip) via noteAccent().
     */
    private data class FloatColors(
        val bg: Int,
        val surface: Int,
        val text: Int,
        val muted: Int,
        val border: Int,
        val accent: Int,
        val onAccent: Int
    )

    private fun floatColors(): FloatColors =
        if (SaifPrefs.getFloatingTheme(this) == SaifPrefs.FLOATING_THEME_WHITE) {
            FloatColors(
                bg = 0xFFFFFFFF.toInt(),
                surface = 0xFFF6F7F9.toInt(),
                text = 0xFF17191C.toInt(),
                muted = 0xFF5B6470.toInt(),
                border = 0xFFE3E6EA.toInt(),
                accent = 0xFF0B3DCC.toInt(),
                onAccent = 0xFFFFFFFF.toInt()
            )
        } else {
            FloatColors(
                bg = 0xFF17191D.toInt(),
                surface = 0xFF202329.toInt(),
                text = 0xFFF2F3F5.toInt(),
                muted = 0xFF9AA3B0.toInt(),
                border = 0xFF2E333D.toInt(),
                accent = 0xFF6E96FF.toInt(),
                onAccent = 0xFF0A1230.toInt()
            )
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

    /**
     * BUG-018: hide-all has ONE source of truth — SaifPrefs (persisted).
     * The service used to keep its own in-memory `hiddenAll` flag that
     * disagreed with the ViewModel's and reset on process death.
     */
    private fun isHiddenAll(): Boolean = SaifPrefs.isHiddenAll(this)

    /** BUG-010: refresh the home-screen widget after overlay writes. */
    private fun refreshWidget() = SaifNoteWidget.refreshAll(this)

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
        var hideStripRunnable: Runnable? = null,
        // v4: live note appearance (panel edits these, then saves to Room),
        // the in-window settings panel + its swatches, the progress bar,
        // the background-dim scrim, and the idle-dim machinery.
        var noteColor: String = "yellow",
        var noteTransparency: Float = 1.0f,
        var settingsPanel: View? = null,
        var panelOpen: Boolean = false,
        // Panel fix (2026-12-06): the window grows when the panel opens
        // and shrinks back when it closes; these remember the sizes.
        var heightBeforePanel: Int = -1,
        var panelGrownHeight: Int = -1,
        var panelInner: View? = null,
        // Panel fix (BUG-021): always-visible accent strip + live preview.
        var accentStrip: View? = null,
        var previewText: TextView? = null,
        var panelSwatches: MutableList<Pair<View, String>> = mutableListOf(),
        var panelSpeedLabels: MutableList<Pair<TextView, Int>> = mutableListOf(),
        var panelSizeLabel: TextView? = null,
        var progressFill: View? = null,
        var scrim: View? = null,
        var readerDim: Boolean = false,
        var idleDimEnabled: Boolean = true,
        var idleDimRunnable: Runnable? = null,
        var scrollSaveRunnable: Runnable? = null,
        // v5: mirror mode, focus mode, volume-key scrolling, countdown.
        var mirrored: Boolean = false,
        var focusMode: Boolean = false,
        var volumeScrollEnabled: Boolean = true,
        var focusOverlay: View? = null,
        var countdownView: TextView? = null,
        var countdownRunnable: Runnable? = null,
        var countdownActive: Boolean = false,
        var panelFontLabels: MutableList<Pair<TextView, Int>> = mutableListOf(),
        var panelSpacingLabels: MutableList<Pair<TextView, Int>> = mutableListOf(),
        var panelThemeLabels: MutableList<Pair<TextView, String>> = mutableListOf()
    )

    /** Root view that reports every touch (down/move) so the idle-dim
     *  timer can reset — touches on children flow through here first.
     *  v5: also intercepts volume keys (dispatchKeyEvent) when the window
     *  has focus — the reader scrolls a page per press, hands-free. */
    private class DimAwareFrameLayout(context: Context) : FrameLayout(context) {
        var onUserTouch: (() -> Unit)? = null
        var onVolumeKey: ((Int) -> Boolean)? = null

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.action == MotionEvent.ACTION_DOWN ||
                event.action == MotionEvent.ACTION_MOVE
            ) {
                onUserTouch?.invoke()
            }
            return super.dispatchTouchEvent(event)
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.action == KeyEvent.ACTION_DOWN &&
                (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
                    event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) &&
                onVolumeKey?.invoke(event.keyCode) == true
            ) {
                return true
            }
            return super.dispatchKeyEvent(event)
        }
    }

    /**
     * v5: focus mode — dims everything except a band ~2.5 lines tall at
     * the vertical centre of the reader, with accent edges. The band is
     * the current reading line: during auto-scroll the text flows through
     * it. Not clickable, so touches fall through to the ScrollView below.
     */
    private class FocusOverlayView(context: Context) : View(context) {
        var lineHeightPx: Float = 0f
        var edgeColor: Int = 0xFF6E96FF.toInt()

        private val dimPaint = Paint().apply {
            color = AndroidColor.argb(150, 0, 0, 0)
        }
        private val edgePaint = Paint().apply {
            strokeWidth = 4f
            color = edgeColor
        }

        init {
            isClickable = false
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            edgePaint.color = edgeColor
            val bandH = (lineHeightPx * 2.5f).coerceAtLeast(80f)
            val top = (height - bandH) / 2f
            val bottom = top + bandH
            canvas.drawRect(0f, 0f, width.toFloat(), top, dimPaint)
            canvas.drawRect(0f, bottom, width.toFloat(), height.toFloat(), dimPaint)
            canvas.drawLine(0f, top, width.toFloat(), top, edgePaint)
            canvas.drawLine(0f, bottom, width.toFloat(), bottom, edgePaint)
        }
    }

    override fun onCreate() {
        super.onCreate()
        // v5: the floating window no longer uses SaifTokens at all — its
        // colours come from the Dark/White floating theme (floatColors()),
        // and noteAccent() is theme-independent. No applyTheme() here.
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
                // BUG-018: the persisted pref is the single source of truth.
                SaifPrefs.setHiddenAll(this, true)
                removeAllWindows()
            }
            ACTION_SHOW_ALL -> {
                SaifPrefs.setHiddenAll(this, false)
                scope.launch { restoreVisibleNotes() }
            }
            ACTION_RESTORE -> {
                // BUG-001: restoreVisibleNotes() itself guards hide-all and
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
            refreshWidget()
            return
        }
        if (isHiddenAll()) {
            repo.setState(noteId, "floating")
            refreshWidget()
            return
        }
        val note = repo.getNote(noteId) ?: return
        val window = createWindow(note)
        windows[noteId] = window
        windowManager.addView(window.root, window.params)
        repo.setState(noteId, "floating")
        refreshWidget()
        ensureMenuBubble()
    }

    private suspend fun restoreVisibleNotes() {
        // BUG-001: never restore while the user has hidden all notes, and
        // never try to add overlay windows without the permission (addView
        // would throw). Both guards also protect the ACTION_RESTORE path.
        if (isHiddenAll()) return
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

    /**
     * v5: the window background is the floating theme surface (Dark or
     * White) with the transparency applied — NOT the note's pastel colour
     * anymore. The note colour survives as the accent: progress bar fill,
     * dock pill, library card strip.
     */
    private fun floatBackground(transparency: Float): GradientDrawable {
        val colors = floatColors()
        val withAlpha = ColorUtils.setAlphaComponent(
            colors.bg, (transparency * 255).toInt()
        )
        return GradientDrawable().apply {
            setColor(withAlpha)
            cornerRadius = dp(20).toFloat()
            setStroke(dp(1), colors.border)
        }
    }

    /** Re-apply the window background after a panel edit (theme /
     *  transparency / accent colour). Uses the window's live values. */
    private fun refreshBackground(window: FloatingWindow) {
        window.root.background = floatBackground(window.noteTransparency)
        // The note colour is the accent now: progress bar follows it, and
        // so does the always-visible accent strip (BUG-021).
        val accent = SaifTokens.noteAccent(window.noteColor).toArgb()
        window.progressFill?.setBackgroundColor(accent)
        window.accentStrip?.setBackgroundColor(accent)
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
        // DimAwareFrameLayout root: content fills it, the resize grip floats
        // over the bottom-right corner. Soft shadow via elevation (rounded
        // background gives the outline); v5: the window is the floating
        // theme surface (Dark or White), not the note colour.
        val colors = floatColors()
        val root = DimAwareFrameLayout(this).apply {
            background = floatBackground(note.transparency)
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
        val window = FloatingWindow(
            note.id, root, params,
            noteColor = note.color,
            noteTransparency = note.transparency,
            readerDim = SaifPrefs.isReaderDimEnabled(this),
            idleDimEnabled = SaifPrefs.isIdleDimEnabled(this),
            mirrored = SaifPrefs.isMirrorEnabled(this),
            focusMode = SaifPrefs.isFocusModeEnabled(this),
            volumeScrollEnabled = SaifPrefs.isVolumeScrollEnabled(this)
        )
        // Any touch anywhere in the window wakes it from idle-dim.
        root.onUserTouch = { wakeWindow(window) }
        // v5: volume keys scroll the reader a page per press — but only
        // while auto-scroll is playing (see setAutoScroll), so the window
        // is NOT focusable the rest of the time and normal volume/back
        // behaviour is untouched. The handler itself lives here.
        root.onVolumeKey = { keyCode ->
            val scroll = window.readerScroll
            if (scroll == null) {
                false
            } else {
                val step = (scroll.height * 0.85).toInt().coerceAtLeast(1)
                when (keyCode) {
                    KeyEvent.KEYCODE_VOLUME_UP -> {
                        scroll.smoothScrollBy(0, -step)
                        true
                    }
                    KeyEvent.KEYCODE_VOLUME_DOWN -> {
                        scroll.smoothScrollBy(0, step)
                        true
                    }
                    else -> false
                }
            }
        }
        // Reader defaults up front — the gear panel (built below) shows them.
        window.fontSp = SaifPrefs.getReaderFontSp(this)
        window.speed = SaifPrefs.getReaderSpeed(this)

        // Panel fix (BUG-021): a thin ALWAYS-VISIBLE accent line at the
        // very top of the window, in the note colour. The accent used to
        // paint only the progress-bar fill, which is 0px wide on an empty
        // or short note — tapping a colour swatch changed nothing the
        // user could see. The strip proves the colour instantly.
        val accentStrip = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3)
            )
            setBackgroundColor(SaifTokens.noteAccent(note.color).toArgb())
        }
        window.accentStrip = accentStrip
        content.addView(accentStrip)

        // v4: thin reading-progress bar at the very top (text notes only).
        // v5: the fill is the NOTE colour accent (the theme owns the rest).
        if (note.type != "checklist") {
            val progressTrack = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(3)
                )
                setBackgroundColor(colors.border)
            }
            val progressFill = View(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(SaifTokens.noteAccent(note.color).toArgb())
            }
            progressTrack.addView(progressFill)
            window.progressFill = progressFill
            content.addView(progressTrack)
        }

        // v4 header: a slim drag strip with NO title — only the note text
        // shows in the window. Empty drag area (weight 1) + gear (⚙) +
        // minimise (—) + close (×), all small icons. The strip is the drag
        // area; double-tapping it opens the full editor.
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val dragArea = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(32), 1f)
        }
        val gear = smallButton("⚙", "Reader settings") {
            toggleSettingsPanel(window)
        }
        val minimise = smallButton("—", "Minimise note") {
            dockWindow(window)
        }
        val close = smallButton("×", "Close note") {
            scope.launch {
                repo.setState(note.id, "in_app")
                refreshWidget()
            }
            removeWindow(note.id)
        }
        header.addView(dragArea)
        header.addView(gear)
        header.addView(minimise)
        header.addView(close)
        content.addView(header)

        // v4: in-window settings panel (collapsed by default) — colour,
        // transparency, text size, speed, dim toggles. The gear toggles it.
        val panel = buildSettingsPanel(window, note)
        window.settingsPanel = panel
        content.addView(panel)

        // Body: the READER (text notes) or a checklist. No footer — the only
        // way from a floating note to the full editor is double-tapping the
        // strip. The reader is read-only here: editing lives in the editor,
        // reading lives here.
        if (note.type == "checklist") {
            content.addView(buildChecklistBody(window, note))
        } else {
            content.addView(buildReaderBody(window, note))
        }
        // v4: background-dim scrim — a dark veil over the note colour,
        // under the content, so text stays readable over bright apps.
        val scrim = View(this).apply {
            setBackgroundColor(AndroidColor.argb(115, 0, 0, 0))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            visibility = if (window.readerDim) View.VISIBLE else View.GONE
        }
        window.scrim = scrim
        root.addView(scrim)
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
                    // Panel fix: keep the open panel fitted to the new
                    // height while resizing (closing it then keeps the
                    // size the user chose — see closePanel()).
                    if (window.panelOpen) fitPanelToWindow(window)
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
                        refreshWidget()
                    }
                    true
                }
                else -> false
            }
        }
        root.addView(grip)

        // Drag by the header strip (press-and-hold anywhere on it);
        // touching the strip also drops keyboard focus. A quick tap that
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
                    // v5: dragging the strip dropped focus (makeNotFocusable
                    // on ACTION_DOWN) — if auto-scroll is playing, the
                    // volume keys must keep working, so take focus back.
                    if (window.autoScrolling && window.volumeScrollEnabled) {
                        refocusForVolume(window)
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
                        refreshWidget()
                    }
                    true
                }
                else -> false
            }
        }
        // v4: start the idle-dim clock for the new window.
        resetIdleTimer(window)
        return window
    }

    /** BUG-019: keep the whole window on screen (fully, not just a corner). */
    private fun clampPosition(x: Int, y: Int, width: Int, height: Int): Pair<Int, Int> {
        val metrics = resources.displayMetrics
        val maxX = (metrics.widthPixels - width).coerceAtLeast(0)
        val maxY = (metrics.heightPixels - height).coerceAtLeast(0)
        return x.coerceIn(0, maxX) to y.coerceIn(0, maxY)
    }

    /** The only path from a floating note to the full editor: double-tap the header strip. */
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
    /**
     * v5: apply the reader's look — font family, line spacing, mirror —
     * to the live TextView. Called at build time and on every panel change.
     */
    private fun applyReaderStyle(window: FloatingWindow) {
        val text = window.readerText ?: return
        text.typeface = when (SaifPrefs.getReaderFont(this)) {
            SaifPrefs.READER_FONT_SERIF -> Typeface.SERIF
            SaifPrefs.READER_FONT_MONO -> Typeface.MONOSPACE
            else -> Typeface.DEFAULT
        }
        text.setLineSpacing(
            0f, SaifPrefs.LINE_SPACING_VALUES[SaifPrefs.getLineSpacing(this)]
        )
        text.scaleX = if (window.mirrored) -1f else 1f
        // The focus band is ~2.5 lines tall — it follows the line height.
        (window.focusOverlay as? FocusOverlayView)?.let { overlay ->
            text.post {
                overlay.lineHeightPx = text.lineHeight.toFloat()
                overlay.invalidate()
            }
        }
    }

    private fun buildReaderBody(window: FloatingWindow, note: NoteEntity): View {
        window.fontSp = SaifPrefs.getReaderFontSp(this)
        window.speed = SaifPrefs.getReaderSpeed(this)
        val colors = floatColors()

        val text = TextView(this).apply {
            this.text = note.bodyText.ifBlank { "Empty text" }
            setTextColor(colors.text)
            textSize = window.fontSp
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        window.readerText = text

        val scroll = ScrollView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            isVerticalScrollBarEnabled = false
            addView(text)
        }
        window.readerScroll = scroll
        // v5: font / spacing / mirror apply here (and live, from the panel).
        applyReaderStyle(window)

        // v5: the reader area is a wrapper — ScrollView below, focus
        // overlay on top (not clickable, so touches fall through to the
        // ScrollView). The overlay is visible only in focus mode.
        val wrapper = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            addView(scroll)
        }
        val focusOverlay = FocusOverlayView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            edgeColor = colors.accent
            visibility = if (window.focusMode) View.VISIBLE else View.GONE
        }
        window.focusOverlay = focusOverlay
        wrapper.addView(focusOverlay)
        text.post {
            focusOverlay.lineHeightPx = text.lineHeight.toFloat()
            focusOverlay.invalidate()
        }

        // Slim control strip, overlaid at the bottom of the window.
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(ColorUtils.setAlphaComponent(colors.surface, 235))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), colors.border)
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
        // v5: play goes through the 3-2-1 countdown first; tapping again
        // while counting down cancels it.
        val playPause = stripControl("▶", "Play auto-scroll") {
            when {
                window.autoScrolling -> setAutoScroll(window, false)
                window.countdownActive -> cancelCountdown(window)
                else -> startCountdown(window)
            }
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

        // v4: track the scroll — the thin progress bar follows it, and the
        // position is saved (debounced) so the note reopens where you left
        // off. Restore the saved position once the text has laid out.
        scroll.viewTreeObserver.addOnScrollChangedListener {
            onReaderScrolled(window)
        }
        val savedFraction = SaifPrefs.getScrollFraction(this, note.id)
        if (savedFraction > 0f) {
            text.post {
                val max = (text.height - scroll.height).coerceAtLeast(0)
                scroll.scrollTo(0, (savedFraction * max).toInt())
                updateProgress(window)
            }
        }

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
                    if (window.countdownActive) cancelCountdown(window)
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
        return wrapper
    }

    // -- v5: 3-2-1 countdown --------------------------------------------------
    // When auto-scroll starts from the floating controls, a big number
    // counts 3-2-1 over the text first, so the user can get ready to
    // record. Tapping pause (or touching the text) cancels it.

    private fun startCountdown(window: FloatingWindow) {
        // Nothing to scroll — don't count down to a dead end.
        val scroll = window.readerScroll ?: return
        val text = window.readerText ?: return
        if ((text.height - scroll.height) <= 0) return
        val view = TextView(this).apply {
            // Explicit receiver: plain `text = ...` would resolve to the
            // outer local `val text` (the reader TextView), not this view.
            this.text = "3"
            textSize = 72f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(AndroidColor.argb(160, 0, 0, 0))
            }
            setPadding(dp(28), dp(28), dp(28), dp(28))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }
        window.countdownView = view
        window.countdownActive = true
        window.playPauseLabel?.text = "⏸"
        window.playPauseLabel?.contentDescription = "Cancel countdown"
        (window.root as? FrameLayout)?.addView(view)
        // "3" is already showing — the first tick shows "2".
        var n = 2
        val tick = object : Runnable {
            override fun run() {
                if (!window.countdownActive) return
                if (n <= 0) {
                    cancelCountdown(window, startScrolling = true)
                    return
                }
                view.text = "$n"
                n--
                handler.postDelayed(this, 700)
            }
        }
        window.countdownRunnable = tick
        handler.postDelayed(tick, 700)
        showStrip(window)
    }

    private fun cancelCountdown(window: FloatingWindow, startScrolling: Boolean = false) {
        window.countdownRunnable?.let { handler.removeCallbacks(it) }
        window.countdownRunnable = null
        window.countdownActive = false
        window.countdownView?.let { view ->
            try {
                (window.root as? FrameLayout)?.removeView(view)
            } catch (_: IllegalArgumentException) {
            }
        }
        window.countdownView = null
        if (startScrolling) {
            setAutoScroll(window, true)
        } else {
            window.playPauseLabel?.text = "▶"
            window.playPauseLabel?.contentDescription = "Play auto-scroll"
        }
    }

    /** v4: called on every scroll change — moves the progress bar and
     *  debounces the position save (500ms after the last scroll event). */
    private fun onReaderScrolled(window: FloatingWindow) {
        updateProgress(window)
        window.scrollSaveRunnable?.let { handler.removeCallbacks(it) }
        val save = Runnable { saveScrollFraction(window) }
        window.scrollSaveRunnable = save
        handler.postDelayed(save, 500)
    }

    /** v4: progress-bar fill from the current scroll fraction (0..1). */
    private fun updateProgress(window: FloatingWindow) {
        val scroll = window.readerScroll ?: return
        val text = window.readerText ?: return
        val fill = window.progressFill ?: return
        val max = (text.height - scroll.height).coerceAtLeast(1)
        val fraction = (scroll.scrollY.toFloat() / max).coerceIn(0f, 1f)
        val trackWidth = (fill.parent as? View)?.width ?: 0
        if (trackWidth > 0) {
            fill.layoutParams = FrameLayout.LayoutParams(
                (fraction * trackWidth).toInt(), ViewGroup.LayoutParams.MATCH_PARENT
            )
            fill.requestLayout()
        }
    }

    /** v4: persist the current scroll fraction for this note. */
    private fun saveScrollFraction(window: FloatingWindow) {
        val scroll = window.readerScroll ?: return
        val text = window.readerText ?: return
        val max = (text.height - scroll.height).coerceAtLeast(1)
        val fraction = (scroll.scrollY.toFloat() / max).coerceIn(0f, 1f)
        SaifPrefs.setScrollFraction(this, window.noteId, fraction)
    }

    private fun stripControl(text: String, description: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            this.text = text
            contentDescription = description
            textSize = 16f
            setTextColor(floatColors().text)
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
     *  Stops by itself at the bottom. Speeds are app-wide reader defaults.
     *  v4: while playing, the screen is kept on (FLAG_KEEP_SCREEN_ON) so it
     *  never sleeps mid-recording, and idle-dim is suspended.
     *  v5: while playing, the window also takes key focus (only if the
     *  "Volume keys scroll" toggle is on) so volume up/down scroll a page
     *  hands-free. Focus is given back the moment playback stops — the
     *  window is NOT focusable the rest of the time, so normal volume and
     *  back-button behaviour in other apps is untouched. */
    private fun setAutoScroll(window: FloatingWindow, play: Boolean) {
        window.autoScrolling = play
        window.playPauseLabel?.text = if (play) "⏸" else "▶"
        window.playPauseLabel?.contentDescription =
            if (play) "Pause auto-scroll" else "Play auto-scroll"
        window.scrollRunnable?.let { handler.removeCallbacks(it) }
        setWindowKeepScreenOn(window, play)
        if (play) {
            // Never fade while the user is watching it scroll.
            window.idleDimRunnable?.let { handler.removeCallbacks(it) }
            window.root.alpha = 1f
            if (window.volumeScrollEnabled) refocusForVolume(window)
        } else {
            cancelCountdown(window)
            if (window.volumeScrollEnabled) restoreNotFocusable(window)
            resetIdleTimer(window)
        }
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
        cancelCountdown(window)
        window.scrollRunnable?.let { handler.removeCallbacks(it) }
        window.hideStripRunnable?.let { handler.removeCallbacks(it) }
        window.idleDimRunnable?.let { handler.removeCallbacks(it) }
        window.scrollSaveRunnable?.let { handler.removeCallbacks(it) }
        setWindowKeepScreenOn(window, false)
        if (window.volumeScrollEnabled) restoreNotFocusable(window)
        saveScrollFraction(window)
    }

    /**
     * v5: volume-key scrolling — the window takes key focus so its
     * DimAwareFrameLayout receives volume keys (see onVolumeKey). Only
     * ever called while auto-scroll is playing; the focus is given back
     * as soon as playback stops, so the underlying app keeps normal
     * volume/back behaviour the rest of the time.
     */
    private fun refocusForVolume(window: FloatingWindow) {
        window.params.flags = window.params.flags and
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        window.root.isFocusableInTouchMode = true
        try {
            windowManager.updateViewLayout(window.root, window.params)
        } catch (_: IllegalArgumentException) {
            // Not attached (docked/closed) — nothing to focus.
            return
        }
        window.root.requestFocus()
    }

    /** Give key focus back: re-add FLAG_NOT_FOCUSABLE, tolerating a
     *  window that is already gone (dock/close paths). */
    private fun restoreNotFocusable(window: FloatingWindow) {
        if (window.params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0) return
        window.params.flags = window.params.flags or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        try {
            windowManager.updateViewLayout(window.root, window.params)
        } catch (_: IllegalArgumentException) {
            // Already removed — nothing to update.
        }
    }

    /** v4: FLAG_KEEP_SCREEN_ON on the window params, applied live. */
    private fun setWindowKeepScreenOn(window: FloatingWindow, keepOn: Boolean) {
        val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        val had = window.params.flags and flag != 0
        if (had == keepOn) return
        window.params.flags = if (keepOn) window.params.flags or flag
        else window.params.flags and flag.inv()
        try {
            windowManager.updateViewLayout(window.root, window.params)
        } catch (_: IllegalArgumentException) {
            // The window is gone (docked/closed) — nothing to update.
        }
    }

    // -- v4: idle auto-dim ---------------------------------------------------
    // After 6s with no touch the window fades to 55% opacity; any touch
    // restores it at once. Suspended while auto-scrolling, and off entirely
    // when the user disables it in the gear panel.

    private fun resetIdleTimer(window: FloatingWindow) {
        window.idleDimRunnable?.let { handler.removeCallbacks(it) }
        if (!window.idleDimEnabled || window.autoScrolling) return
        val dim = Runnable { window.root.alpha = 0.55f }
        window.idleDimRunnable = dim
        handler.postDelayed(dim, 6000)
    }

    private fun wakeWindow(window: FloatingWindow) {
        window.idleDimRunnable?.let { handler.removeCallbacks(it) }
        if (window.root.alpha != 1f) window.root.alpha = 1f
        resetIdleTimer(window)
    }

    // -- v4: in-window settings panel ---------------------------------------
    // The gear (⚙) in the header strip toggles it. Everything the reader
    // needs, in one place: note colour, transparency, text size, auto-scroll
    // speed, background dim, idle-dim toggle. A second tap collapses it;
    // it adds no persistent chrome — the strip stays ⚙ / — / × only.

    private fun toggleSettingsPanel(window: FloatingWindow) {
        if (window.panelOpen) closePanel(window) else openPanel(window)
    }

    /**
     * Panel fix (2026-12-06, BUG-020): the old toggle only flipped the
     * panel's visibility inside a fixed-height window, so the panel's
     * lower sections (text size, speed, font, spacing, dim, mirror,
     * focus, volume keys) were cut off below the fold with no scrollbar
     * and no way to reach them. Opening the panel now GROWS the window
     * (up to 80% of the screen height) so the panel fits and ~120dp of
     * the reader text stays visible below it — settings apply live
     * against the actual text. If the panel still does not fit, the
     * panel ScrollView scrolls internally (scrollbar ON) and the Done
     * row sits outside the scroll area, always reachable. Closing the
     * panel restores the window's previous height.
     */
    /** Fixed chrome above/below the panel + reader: accent strip (3dp)
     *  + progress bar (3dp) + header strip (32dp) + content padding. */
    private fun windowChromePx(): Int = dp(3) + dp(3) + dp(32) + dp(16)

    private fun openPanel(window: FloatingWindow, restoreHeight: Int = -1) {
        val panel = window.settingsPanel ?: return
        val metrics = resources.displayMetrics
        val maxH = (metrics.heightPixels * 0.8f).toInt()
        val chromePx = windowChromePx()
        val readerVisiblePx = dp(120)
        window.heightBeforePanel =
            if (restoreHeight > 0) restoreHeight else window.params.height
        // Full height of the panel content, measured off-layout: the
        // inner column (reliable) plus the Done row + divider.
        val inner = window.panelInner
        val innerH = if (inner == null) 0 else {
            inner.measure(
                View.MeasureSpec.makeMeasureSpec(
                    (window.params.width - dp(16)).coerceAtLeast(dp(200)),
                    View.MeasureSpec.AT_MOST
                ),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            inner.measuredHeight + dp(49)
        }
        panel.measure(
            View.MeasureSpec.makeMeasureSpec(window.params.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val panelFullH = maxOf(innerH, panel.measuredHeight)
        val neededH = chromePx + panelFullH + readerVisiblePx
        val newH = neededH.coerceIn(window.params.height, maxH)
        // The panel gets the space between the chrome and the visible
        // reader text; anything beyond that scrolls inside it.
        val panelH = (newH - chromePx - readerVisiblePx).coerceAtLeast(dp(120))
        panel.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, panelH
        )
        window.panelGrownHeight = newH
        window.panelOpen = true
        panel.visibility = View.VISIBLE
        if (newH != window.params.height) {
            window.params.height = newH
            val (cx, cy) = clampPosition(
                window.params.x, window.params.y, window.params.width, newH
            )
            window.params.x = cx
            window.params.y = cy
            windowManager.updateViewLayout(window.root, window.params)
        } else {
            panel.requestLayout()
        }
        // The preview must match the live prefs whenever the panel opens.
        refreshPreview(window)
        hideStrip(window)
        wakeWindow(window)
    }

    private fun closePanel(window: FloatingWindow) {
        val panel = window.settingsPanel ?: return
        window.panelOpen = false
        panel.visibility = View.GONE
        // Restore the pre-panel height — unless the user resized the
        // window while the panel was open (then keep the size they chose).
        val restoreH = window.heightBeforePanel
        if (restoreH > 0 && window.params.height == window.panelGrownHeight) {
            window.params.height = restoreH
            val (cx, cy) = clampPosition(
                window.params.x, window.params.y, window.params.width, restoreH
            )
            window.params.x = cx
            window.params.y = cy
            windowManager.updateViewLayout(window.root, window.params)
        }
        window.heightBeforePanel = -1
        window.panelGrownHeight = -1
        wakeWindow(window)
    }

    /** Re-fit the panel inside the current window height (used while the
     *  user drags the resize grip with the panel open). */
    private fun fitPanelToWindow(window: FloatingWindow) {
        val panel = window.settingsPanel ?: return
        val chromePx = windowChromePx()
        val readerVisiblePx = dp(120)
        val panelH = (window.params.height - chromePx - readerVisiblePx)
            .coerceAtLeast(dp(120))
        panel.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, panelH
        )
        panel.requestLayout()
    }

    private fun buildSettingsPanel(window: FloatingWindow, note: NoteEntity): View {
        val isText = note.type != "checklist"
        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        inner.addView(panelLabel("Reader settings"))

        // Panel fix (BUG-021): LIVE PREVIEW — proves size, font, line
        // spacing, mirror and theme work even on an empty note, where the
        // reader text itself shows nothing to act on. The box has a
        // border only (no fill), so the transparency fade shows through
        // it too. refreshPreview() re-applies the live style.
        val preview = TextView(this).apply {
            text = "Aa  •  The quick brown fox jumps over the lazy dog"
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val previewBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(AndroidColor.TRANSPARENT)
                cornerRadius = dp(8).toFloat()
                setStroke(dp(1), floatColors().border)
            }
            setPadding(dp(2), dp(2), dp(2), dp(2))
        }
        previewBox.addView(preview)
        window.previewText = preview
        inner.addView(previewBox)
        refreshPreview(window)

        // Colour swatches — v5: the note colour is the ACCENT now (progress
        // bar, dock pill, card strip); the window itself is the Dark/White
        // floating theme below.
        inner.addView(panelLabel("Accent colour"))
        val swatchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(2))
        }
        window.panelSwatches.clear()
        for (color in SaifTokens.NoteColors) {
            val swatch = colourSwatch(window, color)
            window.panelSwatches.add(swatch to color)
            swatchRow.addView(swatch)
        }
        inner.addView(swatchRow)

        // Transparency slider (0.10–1.00, never 0).
        inner.addView(panelLabel("Transparency"))
        val seek = SeekBar(this).apply {
            max = 90
            progress = ((window.noteTransparency - 0.10f) * 100).toInt().coerceIn(0, 90)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    window.noteTransparency = 0.10f + p / 100f
                    refreshBackground(window)
                }

                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    saveNoteTransparency(window)
                }
            })
        }
        inner.addView(seek)

        // v5: floating theme — ONLY Dark and White (the main app keeps its
        // own System/Dark/Light setting). Changing it rebuilds the window
        // in the new theme (position, size and scroll position are kept).
        inner.addView(panelLabel("Floating theme"))
        val themeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        window.panelThemeLabels.clear()
        for (theme in listOf(
            SaifPrefs.FLOATING_THEME_DARK to "Dark",
            SaifPrefs.FLOATING_THEME_WHITE to "White"
        )) {
            val label = TextView(this).apply {
                text = theme.second
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(6), dp(10), dp(6))
                minWidth = dp(56)
                minimumWidth = dp(56)
                contentDescription = "Floating theme ${theme.second}"
                setOnClickListener {
                    SaifPrefs.setFloatingTheme(this@FloatingService, theme.first)
                    refreshPanelThemes(window)
                    recreateWindow(window)
                }
            }
            window.panelThemeLabels.add(label to theme.first)
            themeRow.addView(label)
        }
        refreshPanelThemes(window)
        inner.addView(themeRow)

        if (isText) {
            // Text size row.
            val sizeRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            sizeRow.addView(panelLabel("Text size").apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            sizeRow.addView(panelTextButton("A−", "Smaller text") { adjustPanelFont(window, -2f) })
            val sizeLabel = TextView(this).apply {
                text = "${window.fontSp.toInt()}sp"
                textSize = 14f
                setTextColor(floatColors().text)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            window.panelSizeLabel = sizeLabel
            sizeRow.addView(sizeLabel)
            sizeRow.addView(panelTextButton("A+", "Larger text") { adjustPanelFont(window, 2f) })
            inner.addView(sizeRow)

            // Auto-scroll speed row.
            val speedRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            speedRow.addView(panelLabel("Speed").apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            window.panelSpeedLabels.clear()
            for (i in 0..2) {
                val label = TextView(this).apply {
                    text = SaifPrefs.READER_SPEED_LABELS[i]
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    minWidth = dp(44)
                    minimumWidth = dp(44)
                    contentDescription = "Auto-scroll speed ${SaifPrefs.READER_SPEED_LABELS[i]}"
                    setOnClickListener {
                        window.speed = i
                        SaifPrefs.setReaderSpeed(this@FloatingService, i)
                        window.speedLabel?.text = SaifPrefs.READER_SPEED_LABELS[i]
                        refreshPanelSpeeds(window)
                        wakeWindow(window)
                    }
                }
                window.panelSpeedLabels.add(label to i)
                speedRow.addView(label)
            }
            refreshPanelSpeeds(window)
            inner.addView(speedRow)

            // v5: reader font (Sans / Serif / Mono).
            val fontRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            fontRow.addView(panelLabel("Font").apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            window.panelFontLabels.clear()
            for (i in 0..2) {
                val label = TextView(this).apply {
                    text = SaifPrefs.READER_FONT_LABELS[i]
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    minWidth = dp(48)
                    minimumWidth = dp(48)
                    contentDescription = "Reader font ${SaifPrefs.READER_FONT_LABELS[i]}"
                    setOnClickListener {
                        SaifPrefs.setReaderFont(this@FloatingService, i)
                        applyReaderStyle(window)
                        refreshPanelFonts(window)
                        refreshPreview(window)
                        wakeWindow(window)
                    }
                }
                window.panelFontLabels.add(label to i)
                fontRow.addView(label)
            }
            refreshPanelFonts(window)
            inner.addView(fontRow)

            // v5: line spacing (compact / comfortable / roomy).
            val spacingRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            spacingRow.addView(panelLabel("Line spacing").apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            window.panelSpacingLabels.clear()
            for (i in 0..2) {
                val label = TextView(this).apply {
                    text = SaifPrefs.LINE_SPACING_LABELS[i]
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    minWidth = dp(48)
                    minimumWidth = dp(48)
                    contentDescription = "Line spacing ${SaifPrefs.LINE_SPACING_LABELS[i]}"
                    setOnClickListener {
                        SaifPrefs.setLineSpacing(this@FloatingService, i)
                        applyReaderStyle(window)
                        refreshPanelSpacing(window)
                        refreshPreview(window)
                        wakeWindow(window)
                    }
                }
                window.panelSpacingLabels.add(label to i)
                spacingRow.addView(label)
            }
            refreshPanelSpacing(window)
            inner.addView(spacingRow)
        }

        // Background dim + idle-dim toggles.
        inner.addView(panelSwitchRow("Dim background", window.readerDim) { enabled ->
            window.readerDim = enabled
            SaifPrefs.setReaderDimEnabled(this, enabled)
            window.scrim?.visibility = if (enabled) View.VISIBLE else View.GONE
            wakeWindow(window)
        })
        inner.addView(panelSwitchRow("Fade when idle", window.idleDimEnabled) { enabled ->
            window.idleDimEnabled = enabled
            SaifPrefs.setIdleDimEnabled(this, enabled)
            if (!enabled) {
                window.idleDimRunnable?.let { handler.removeCallbacks(it) }
                window.root.alpha = 1f
            } else {
                resetIdleTimer(window)
            }
        })

        if (isText) {
            // v5: mirror mode — flips the text for a beam-splitter
            // teleprompter rig.
            inner.addView(panelSwitchRow("Mirror text", window.mirrored) { enabled ->
                window.mirrored = enabled
                SaifPrefs.setMirrorEnabled(this, enabled)
                applyReaderStyle(window)
                refreshPreview(window)
                wakeWindow(window)
            })
            // v5: focus mode — dims everything except the current
            // reading band (the line the auto-scroll is passing through).
            inner.addView(panelSwitchRow("Focus mode", window.focusMode) { enabled ->
                window.focusMode = enabled
                SaifPrefs.setFocusModeEnabled(this, enabled)
                window.focusOverlay?.visibility =
                    if (enabled) View.VISIBLE else View.GONE
                wakeWindow(window)
            })
            // v5: volume keys scroll a page while auto-scroll is playing
            // (hands-free while recording). The window only takes key
            // focus during playback — normal volume/back behaviour
            // returns the moment it stops.
            inner.addView(
                panelSwitchRow("Volume keys scroll", window.volumeScrollEnabled) { enabled ->
                    window.volumeScrollEnabled = enabled
                    SaifPrefs.setVolumeScrollEnabled(this, enabled)
                    if (!enabled && window.autoScrolling) restoreNotFocusable(window)
                    wakeWindow(window)
                }
            )
        }

        window.panelInner = inner
        // Panel fix (2026-12-06, BUG-020): the panel is a wrapper — the
        // ScrollView (scrollbar ON, so scrolling is discoverable) takes
        // the space above a Done row that sits OUTSIDE the scroll area,
        // so Done is always visible and the panel can never trap the
        // user. openPanel() gives the wrapper a bounded height; anything
        // beyond it scrolls inside the ScrollView.
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            isVerticalScrollBarEnabled = true
            addView(inner)
        }
        val divider = View(this).apply {
            setBackgroundColor(floatColors().border)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
            )
        }
        val doneRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val done = TextView(this).apply {
            text = "✓  Done"
            textSize = 16f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(floatColors().accent)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(10), dp(16), dp(10))
            minHeight = dp(48)
            minimumHeight = dp(48)
            contentDescription = "Close settings"
            setOnClickListener { toggleSettingsPanel(window) }
        }
        doneRow.addView(done)
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            addView(scroll)
            addView(divider)
            addView(doneRow)
            visibility = View.GONE
        }
    }

    private fun panelLabel(text: String): TextView =
        TextView(this).apply {
            this.text = text
            textSize = 12f
            setTextColor(floatColors().muted)
            setPadding(dp(4), dp(4), dp(4), dp(1))
        }

    private fun panelTextButton(text: String, description: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            this.text = text
            contentDescription = description
            textSize = 16f
            setTextColor(floatColors().text)
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(6), dp(10), dp(6))
            minWidth = dp(44)
            minimumWidth = dp(44)
            minHeight = dp(36)
            minimumHeight = dp(36)
            setOnClickListener { onClick() }
        }

    private fun panelSwitchRow(
        label: String,
        checked: Boolean,
        onChange: (Boolean) -> Unit
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val text = TextView(this).apply {
            this.text = label
            textSize = 14f
            setTextColor(floatColors().text)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val toggle = Switch(this).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, isChecked -> onChange(isChecked) }
        }
        row.addView(text)
        row.addView(toggle)
        return row
    }

    /** One colour swatch (28dp circle) for the panel. */
    private fun colourSwatch(window: FloatingWindow, color: String): View =
        View(this).apply {
            val size = dp(28)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                marginEnd = dp(10)
            }
            background = swatchBackground(window.noteColor == color, color)
            contentDescription = "$color note colour"
            setOnClickListener {
                window.noteColor = color
                refreshBackground(window)
                refreshPanelSwatches(window)
                saveNoteColour(window)
                wakeWindow(window)
            }
        }

    private fun swatchBackground(selected: Boolean, color: String): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(SaifTokens.noteAccent(color).toArgb())
            val colors = floatColors()
            setStroke(
                dp(if (selected) 2 else 1),
                if (selected) colors.text else colors.border
            )
        }

    private fun refreshPanelSwatches(window: FloatingWindow) {
        window.panelSwatches.forEach { (view, color) ->
            view.background = swatchBackground(window.noteColor == color, color)
        }
    }

    private fun refreshPanelSpeeds(window: FloatingWindow) {
        val colors = floatColors()
        window.panelSpeedLabels.forEach { (label, i) ->
            val selected = window.speed == i
            label.setTextColor(if (selected) colors.accent else colors.muted)
            label.setTypeface(null, if (selected) android.graphics.Typeface.BOLD
            else android.graphics.Typeface.NORMAL)
        }
    }

    /** v5: selected-option styling for the font row. */
    private fun refreshPanelFonts(window: FloatingWindow) {
        val colors = floatColors()
        val current = SaifPrefs.getReaderFont(this)
        window.panelFontLabels.forEach { (label, i) ->
            val selected = current == i
            label.setTextColor(if (selected) colors.accent else colors.muted)
            label.setTypeface(null, if (selected) android.graphics.Typeface.BOLD
            else android.graphics.Typeface.NORMAL)
        }
    }

    /** v5: selected-option styling for the line-spacing row. */
    private fun refreshPanelSpacing(window: FloatingWindow) {
        val colors = floatColors()
        val current = SaifPrefs.getLineSpacing(this)
        window.panelSpacingLabels.forEach { (label, i) ->
            val selected = current == i
            label.setTextColor(if (selected) colors.accent else colors.muted)
            label.setTypeface(null, if (selected) android.graphics.Typeface.BOLD
            else android.graphics.Typeface.NORMAL)
        }
    }

    /** v5: selected-option styling for the floating-theme row. */
    private fun refreshPanelThemes(window: FloatingWindow) {
        val colors = floatColors()
        val current = SaifPrefs.getFloatingTheme(this)
        window.panelThemeLabels.forEach { (label, theme) ->
            val selected = current == theme
            label.setTextColor(if (selected) colors.accent else colors.muted)
            label.setTypeface(null, if (selected) android.graphics.Typeface.BOLD
            else android.graphics.Typeface.NORMAL)
        }
    }

    /**
     * v5: rebuild a floating window in place — used when the floating
     * theme changes, so every colour in the window follows the new theme.
     * Position, size and scroll position are kept (scroll fraction is
     * saved first, then restored by the new window's reader).
     */
    private fun recreateWindow(window: FloatingWindow) {
        val noteId = window.noteId
        saveScrollFraction(window)
        stopAutoScroll(window)
        val oldParams = window.params
        // Panel fix: a theme change is tapped INSIDE the panel — keep the
        // panel open on the rebuilt window instead of dropping the user
        // out of it, and keep the pre-panel height for the close-restore.
        val wasPanelOpen = window.panelOpen
        val restoreH = window.heightBeforePanel
        try {
            windowManager.removeView(window.root)
        } catch (_: IllegalArgumentException) {
        }
        windows.remove(noteId)
        scope.launch {
            val note = repo.getNote(noteId) ?: return@launch
            val fresh = createWindow(note)
            fresh.params.x = oldParams.x
            fresh.params.y = oldParams.y
            fresh.params.width = oldParams.width
            fresh.params.height = oldParams.height
            windows[noteId] = fresh
            windowManager.addView(fresh.root, fresh.params)
            if (wasPanelOpen) openPanel(fresh, restoreH)
        }
    }

    /** Panel fix (BUG-021): the live preview mirrors the reader's style
     *  (size, font, spacing, mirror, theme) so every panel control has
     *  a visible effect even on an empty note. */
    private fun refreshPreview(window: FloatingWindow) {
        val preview = window.previewText ?: return
        val colors = floatColors()
        preview.setTextColor(colors.text)
        preview.textSize = window.fontSp
        preview.typeface = when (SaifPrefs.getReaderFont(this)) {
            SaifPrefs.READER_FONT_SERIF -> Typeface.SERIF
            SaifPrefs.READER_FONT_MONO -> Typeface.MONOSPACE
            else -> Typeface.DEFAULT
        }
        preview.setLineSpacing(
            0f, SaifPrefs.LINE_SPACING_VALUES[SaifPrefs.getLineSpacing(this)]
        )
        preview.scaleX = if (window.mirrored) -1f else 1f
    }

    private fun adjustPanelFont(window: FloatingWindow, delta: Float) {
        window.fontSp = (window.fontSp + delta)
            .coerceIn(SaifPrefs.READER_FONT_MIN_SP, SaifPrefs.READER_FONT_MAX_SP)
        SaifPrefs.setReaderFontSp(this, window.fontSp)
        window.readerText?.textSize = window.fontSp
        window.panelSizeLabel?.text = "${window.fontSp.toInt()}sp"
        refreshPreview(window)
        wakeWindow(window)
    }

    /** BUG-002 pattern: fresh read from Room, change only the colour. */
    private fun saveNoteColour(window: FloatingWindow) {
        scope.launch {
            val current = repo.getNote(window.noteId) ?: return@launch
            repo.updateNote(current.copy(color = window.noteColor))
            refreshWidget()
        }
    }

    private fun saveNoteTransparency(window: FloatingWindow) {
        scope.launch {
            val current = repo.getNote(window.noteId) ?: return@launch
            repo.updateNote(current.copy(transparency = window.noteTransparency))
            refreshWidget()
        }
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
                    scope.launch {
                        repo.toggleItem(item)
                        refreshWidget()
                    }
                    container.postDelayed({ (container.tag as? () -> Unit)?.invoke() }, 150)
                }
            }
            val text = EditText(this).apply {
                setText(item.text)
                val colors = floatColors()
                setTextColor(
                    if (item.done) colors.muted else colors.text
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
                        scope.launch {
                            repo.updateItemText(item, text.toString())
                            refreshWidget()
                        }
                    }
                }
            }
            row.addView(check)
            row.addView(text)
            container.addView(row)
        }
        // No "+ Add" row here by design — adding checklist items is done in
        // the full editor (double-tap the header strip). Ticking and editing
        // existing items stay in the floating window.
    }

    // -- dock (S04) ----------------------------------------------------------

    private fun dockWindow(window: FloatingWindow) {
        // v4: docking stops auto-scroll (and saves the scroll position).
        stopAutoScroll(window)
        try {
            windowManager.removeView(window.root)
        } catch (_: IllegalArgumentException) {
        }
        val note = runBlockingNote(window.noteId) ?: return
        // Slim, calm edge pill in the note ACCENT colour (v5: the note
        // colour is the accent now) — no icon, no glyph, just a tab to
        // tap to restore (redesign 2026-12-04).
        val dock = View(this).apply {
            background = GradientDrawable().apply {
                val base = SaifTokens.noteAccent(note.color).toArgb()
                setColor(ColorUtils.setAlphaComponent(base, (note.transparency * 255).toInt()))
                cornerRadius = dp(8).toFloat()
                setStroke(dp(1), floatColors().border)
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
        scope.launch {
            repo.setState(window.noteId, "docked")
            refreshWidget()
        }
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
        // v4: the ScrollView kept its scrollY while docked; restart the
        // idle-dim clock for the restored window.
        resetIdleTimer(window)
        scope.launch {
            repo.bringToFront(window.noteId)
            refreshWidget()
        }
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
            setTextColor(floatColors().onAccent)
            background = GradientDrawable().apply {
                setColor(floatColors().accent)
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
                setColor(floatColors().surface)
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), floatColors().border)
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
                        setTextColor(floatColors().muted)
                        textSize = 14f
                    })
                }
                notes.forEach { note ->
                    menu.addView(TextView(this@FloatingService).apply {
                        text = noteHeadline(note).ifBlank { "Empty note" }
                        setTextColor(floatColors().text)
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
                        // BUG-006: new notes use the default transparency.
                        val id = repo.createNote(
                            transparency = SaifPrefs.getDefaultTransparency(this@FloatingService)
                        )
                        addOrBringToFront(id)
                    }
                })
                menu.addView(menuItem("Hide all notes") {
                    removeMenu()
                    // BUG-018: the persisted pref is the single source.
                    SaifPrefs.setHiddenAll(this@FloatingService, true)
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
            setTextColor(floatColors().muted)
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
            setTextColor(floatColors().text)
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
