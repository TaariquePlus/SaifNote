package bd.info.saif.note.data

import android.content.Context

/**
 * SaifPrefs — the app's small settings, one SharedPreferences file.
 * Theme: "dark" (default) / "light" / "system". Reader defaults (app-wide,
 * per the reader-first rebuild — no per-note fields, so no Room migration):
 * reader font size in sp and auto-scroll speed 0 slow / 1 medium / 2 fast.
 * The floating menu bubble pref lives here too (key "menu_bubble").
 */
object SaifPrefs {
    const val PREFS_NAME = "saifnote_prefs"
    private const val KEY_THEME = "theme"
    private const val KEY_READER_FONT_SP = "reader_font_sp"
    private const val KEY_READER_SPEED = "reader_speed"
    private const val KEY_DEFAULT_TRANSPARENCY = "default_transparency"
    const val KEY_MENU_BUBBLE = "menu_bubble"

    const val THEME_DARK = "dark"
    const val THEME_LIGHT = "light"
    const val THEME_SYSTEM = "system"

    const val READER_FONT_MIN_SP = 12f
    const val READER_FONT_MAX_SP = 28f
    const val READER_FONT_DEFAULT_SP = 18f

    /** Speeds in px scrolled per 50ms tick: 0.5x / 1x / 2x. */
    val READER_SPEED_PX = intArrayOf(1, 2, 4)
    val READER_SPEED_LABELS = arrayOf("0.5×", "1×", "2×")

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getTheme(context: Context): String =
        prefs(context).getString(KEY_THEME, THEME_DARK) ?: THEME_DARK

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
}
