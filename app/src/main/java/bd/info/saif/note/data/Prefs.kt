package bd.info.saif.note.data

import android.content.Context

/**
 * SaifPrefs — the app's small settings, one SharedPreferences file.
 * Theme: "system" (DEFAULT since v4 — the app always follows the device) /
 * "dark" / "light". Reader defaults (app-wide, per the reader-first
 * rebuild — no per-note fields, so no Room migration): reader font size in
 * sp and auto-scroll speed 0 slow / 1 medium / 2 fast. The floating menu
 * bubble pref lives here too (key "menu_bubble"). v4 adds: library sort
 * order, per-note scroll position (fraction 0..1, key "scroll_<noteId>"),
 * background dim for the floating reader, and the idle auto-dim toggle.
 */
object SaifPrefs {
    const val PREFS_NAME = "saifnote_prefs"
    private const val KEY_THEME = "theme"
    private const val KEY_READER_FONT_SP = "reader_font_sp"
    private const val KEY_READER_SPEED = "reader_speed"
    private const val KEY_DEFAULT_TRANSPARENCY = "default_transparency"
    private const val KEY_SORT = "sort"
    private const val KEY_READER_DIM = "reader_dim"
    private const val KEY_IDLE_DIM = "idle_dim"
    private const val KEY_SCROLL_PREFIX = "scroll_"
    private const val KEY_HIDDEN_ALL = "hidden_all"
    private const val KEY_NOTIFICATION_ASKED = "notification_asked"
    const val KEY_MENU_BUBBLE = "menu_bubble"

    const val THEME_DARK = "dark"
    const val THEME_LIGHT = "light"
    const val THEME_SYSTEM = "system"

    const val SORT_NEWEST = "newest"
    const val SORT_OLDEST = "oldest"
    const val SORT_TITLE = "title"

    const val READER_FONT_MIN_SP = 12f
    const val READER_FONT_MAX_SP = 28f
    const val READER_FONT_DEFAULT_SP = 18f

    /** Speeds in px scrolled per 50ms tick: 0.5x / 1x / 2x. */
    val READER_SPEED_PX = intArrayOf(1, 2, 4)
    val READER_SPEED_LABELS = arrayOf("0.5×", "1×", "2×")

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** v4: the default is SYSTEM — the theme always follows the device. */
    fun getTheme(context: Context): String =
        prefs(context).getString(KEY_THEME, THEME_SYSTEM) ?: THEME_SYSTEM

    fun setTheme(context: Context, theme: String) {
        prefs(context).edit().putString(KEY_THEME, theme).apply()
    }

    /** Resolves the stored theme against the system night mode. */
    fun isDark(context: Context): Boolean = when (getTheme(context)) {
        THEME_LIGHT -> false
        THEME_SYSTEM -> {
            val night = context.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK
            night == android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
        else -> true
    }

    fun getReaderFontSp(context: Context): Float =
        prefs(context).getFloat(KEY_READER_FONT_SP, READER_FONT_DEFAULT_SP)
            .coerceIn(READER_FONT_MIN_SP, READER_FONT_MAX_SP)

    fun setReaderFontSp(context: Context, sp: Float) {
        prefs(context).edit()
            .putFloat(KEY_READER_FONT_SP, sp.coerceIn(READER_FONT_MIN_SP, READER_FONT_MAX_SP))
            .apply()
    }

    fun getReaderSpeed(context: Context): Int =
        prefs(context).getInt(KEY_READER_SPEED, 1).coerceIn(0, 2)

    fun setReaderSpeed(context: Context, speed: Int) {
        prefs(context).edit().putInt(KEY_READER_SPEED, speed.coerceIn(0, 2)).apply()
    }

    fun getDefaultTransparency(context: Context): Float =
        prefs(context).getFloat(KEY_DEFAULT_TRANSPARENCY, 1.0f).coerceIn(0.10f, 1.0f)

    fun setDefaultTransparency(context: Context, value: Float) {
        prefs(context).edit()
            .putFloat(KEY_DEFAULT_TRANSPARENCY, value.coerceIn(0.10f, 1.0f)).apply()
    }

    fun isMenuBubbleEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MENU_BUBBLE, false)

    fun setMenuBubbleEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_MENU_BUBBLE, enabled).apply()
    }

    /** Library sort order, persisted (v4: chosen inside one "Sort" option). */
    fun getSort(context: Context): String =
        prefs(context).getString(KEY_SORT, SORT_NEWEST) ?: SORT_NEWEST

    fun setSort(context: Context, sort: String) {
        prefs(context).edit().putString(KEY_SORT, sort).apply()
    }

    /** Background dim for the floating reader: a dark scrim behind the text
     *  so it stays readable over bright apps. Off by default. */
    fun isReaderDimEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_READER_DIM, false)

    fun setReaderDimEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_READER_DIM, enabled).apply()
    }

    /** Idle auto-dim: after a few seconds with no touch the floating window
     *  fades to lower opacity; any touch restores it. On by default. */
    fun isIdleDimEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_IDLE_DIM, true)

    fun setIdleDimEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_IDLE_DIM, enabled).apply()
    }

    /**
     * BUG-018: hide-all has ONE source of truth — this persisted pref.
     * The old code kept two in-memory flags (ViewModel + service) that
     * disagreed and both reset on process death. The ViewModel and the
     * service both read/write this pref now.
     */
    fun isHiddenAll(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HIDDEN_ALL, false)

    fun setHiddenAll(context: Context, hidden: Boolean) {
        prefs(context).edit().putBoolean(KEY_HIDDEN_ALL, hidden).apply()
    }

    /** BUG-008: the notification permission is asked once, on first
     *  launch — never nagged again after a denial. */
    fun isNotificationPermissionAsked(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NOTIFICATION_ASKED, false)

    fun setNotificationPermissionAsked(context: Context) {
        prefs(context).edit().putBoolean(KEY_NOTIFICATION_ASKED, true).apply()
    }

    /** Per-note scroll position as a fraction 0..1 of the readable text
     *  (v4: the reader remembers where you stopped and restores it; the
     *  library card shows "Reading • NN%" from the same number). */
    fun getScrollFraction(context: Context, noteId: String): Float =
        prefs(context).getFloat(KEY_SCROLL_PREFIX + noteId, 0f).coerceIn(0f, 1f)

    fun setScrollFraction(context: Context, noteId: String, fraction: Float) {
        prefs(context).edit()
            .putFloat(KEY_SCROLL_PREFIX + noteId, fraction.coerceIn(0f, 1f))
            .apply()
    }
}
