package bd.info.saif.note.ui

import android.content.Context
import bd.info.saif.note.data.SaifPrefs
import bd.info.saif.note.overlay.FloatingService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * ThemeState — the ONE shared theme setting (1.2.0, 2026-12-06).
 *
 * Values: Dark / Light / Device-follow (SaifPrefs THEME_DARK /
 * THEME_LIGHT / THEME_SYSTEM). DEFAULT is Dark. The main app (Compose,
 * via MainActivity) and the floating window (FloatingService) read the
 * same value — there is no separate floating theme anymore.
 *
 * MainActivity collects [theme] and re-applies SaifTokens + SaifNoteTheme
 * whenever it changes. Settings → Appearance writes through [set] (its
 * System option IS Device-follow). The AppTopBar toggle and the floating
 * panel toggle both cycle with [next]. Changing the theme also re-themes
 * any open floating windows (via FloatingService), unless the caller
 * handles that itself (the panel toggle rebuilds its own window).
 */
object ThemeState {
    private val _theme = MutableStateFlow(SaifPrefs.THEME_DARK)
    val theme: StateFlow<String> = _theme.asStateFlow()

    /** Call once from MainActivity.onCreate, before setContent. */
    fun init(context: Context) {
        _theme.value = SaifPrefs.getTheme(context)
    }

    fun set(context: Context, value: String, rethemeFloating: Boolean = true) {
        val v = when (value) {
            SaifPrefs.THEME_LIGHT -> SaifPrefs.THEME_LIGHT
            SaifPrefs.THEME_SYSTEM -> SaifPrefs.THEME_SYSTEM
            else -> SaifPrefs.THEME_DARK
        }
        SaifPrefs.setTheme(context, v)
        _theme.value = v
        if (rethemeFloating) FloatingService.rethemeWindows(context)
    }

    /** Cycle Dark → Light → Device-follow → Dark… Returns the new value. */
    fun next(context: Context, rethemeFloating: Boolean = true): String {
        val n = when (_theme.value) {
            SaifPrefs.THEME_DARK -> SaifPrefs.THEME_LIGHT
            SaifPrefs.THEME_LIGHT -> SaifPrefs.THEME_SYSTEM
            else -> SaifPrefs.THEME_DARK
        }
        set(context, n, rethemeFloating)
        return n
    }
}
