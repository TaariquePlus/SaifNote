package bd.info.saif.note.design

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * SaifTokens — Compose mapping of replica/design/tokens.json.
 * Tokens only: components use these roles, never raw hex.
 * Brand: SaifNote blue from the user-supplied app icon — deep-blue to cyan
 * gradient #0A2EB5 -> #00C8FF (S swoosh), accent deep blue #0B3DCC.
 * Cyan is a gradient highlight only, never body text.
 * Font: Android system sans (Roboto). Icons: Material Symbols (Apache 2.0).
 *
 * Dark-first rebuild (2026-12-04); 1.2.0 (2026-12-06): the DEFAULT theme
 * is DARK — one shared setting (Dark / Light / Device-follow) for the
 * whole app, held by ThemeState. The token fields are vars switched by
 * [SaifTokens.applyTheme] — MainActivity calls it whenever the theme
 * changes, so Compose reads the palette. The floating window does NOT
 * use SaifTokens — it has its own Dark/Light palettes in
 * FloatingService.floatColors(), resolved from the same shared setting.
 * Both palettes are fully professional (contrast re-verified in both —
 * see replica/design/contrast-report.txt); the user can still pick Dark,
 * Light or System in Settings → Appearance.
 */
object SaifTokens {
    /** Deep neutral dark — never pure black; easy on the eyes while reading. */
    var Bg = Color(0xFF101216)
    var Surface = Color(0xFF181B21)
    var SurfaceElevated = Color(0xFF21252D)
    var Border = Color(0xFF2E333D)
    var BorderInput = Color(0xFF6B7280)
    var Text = Color(0xFFF2F3F5)
    var TextMuted = Color(0xFF9AA3B0)
    var Accent = Color(0xFF6E96FF)
    var BrandGradientStart = Color(0xFF0A2EB5)
    var BrandGradientEnd = Color(0xFF00C8FF)
    var OnAccent = Color(0xFF0A1230)
    var Danger = Color(0xFFFF8A80)
    var Success = Color(0xFF4ADE80)
    var Warning = Color(0xFFF5B544)
    var NoteYellow = Color(0xFF3A3416)
    var NotePink = Color(0xFF3B2230)
    var NoteGreen = Color(0xFF1C3325)
    var NoteBlue = Color(0xFF1D2A45)
    var NotePurple = Color(0xFF2B2440)
    var NoteOrange = Color(0xFF3B2A18)

    /** Saturated per-note accent — the 4dp strip on cards, header ticks. */
    var NoteAccentYellow = Color(0xFFE3C04B)
    var NoteAccentPink = Color(0xFFE58AA8)
    var NoteAccentGreen = Color(0xFF5FBF7A)
    var NoteAccentBlue = Color(0xFF6EA8FE)
    var NoteAccentPurple = Color(0xFFA394F7)
    var NoteAccentOrange = Color(0xFFF09A4D)

    /** Colour names stored in Room: yellow, pink, green, blue, purple, orange. */
    val NoteColors = listOf("yellow", "pink", "green", "blue", "purple", "orange")

    /** Muted per-note background (dark) / pastel fill (light). */
    fun noteColor(name: String): Color = when (name) {
        "pink" -> NotePink
        "green" -> NoteGreen
        "blue" -> NoteBlue
        "purple" -> NotePurple
        "orange" -> NoteOrange
        else -> NoteYellow
    }

    /** Saturated per-note accent, same in both themes. */
    fun noteAccent(name: String): Color = when (name) {
        "pink" -> NoteAccentPink
        "green" -> NoteAccentGreen
        "blue" -> NoteAccentBlue
        "purple" -> NoteAccentPurple
        "orange" -> NoteAccentOrange
        else -> NoteAccentYellow
    }

    /** Icon names stored in Room — the app's own Material Symbols set. */
    val NoteIcons = listOf("note", "star", "cart", "work", "alarm", "heart", "idea", "book")

    /** Switch the whole palette. Called by MainActivity on theme change
     *  (it observes ThemeState). The floating window does NOT call this —
     *  it uses its own palettes in FloatingService.floatColors(). */
    fun applyTheme(dark: Boolean) {
        if (dark) {
            Bg = Color(0xFF101216)
            Surface = Color(0xFF181B21)
            SurfaceElevated = Color(0xFF21252D)
            Border = Color(0xFF2E333D)
            BorderInput = Color(0xFF6B7280)
            Text = Color(0xFFF2F3F5)
            TextMuted = Color(0xFF9AA3B0)
            Accent = Color(0xFF6E96FF)
            OnAccent = Color(0xFF0A1230)
            Danger = Color(0xFFFF8A80)
            Success = Color(0xFF4ADE80)
            Warning = Color(0xFFF5B544)
            NoteYellow = Color(0xFF3A3416)
            NotePink = Color(0xFF3B2230)
            NoteGreen = Color(0xFF1C3325)
            NoteBlue = Color(0xFF1D2A45)
            NotePurple = Color(0xFF2B2440)
            NoteOrange = Color(0xFF3B2A18)
        } else {
            Bg = Color(0xFFFFFFFF)
            Surface = Color(0xFFF6F7F9)
            SurfaceElevated = Color(0xFFFFFFFF)
            Border = Color(0xFFE3E6EA)
            BorderInput = Color(0xFF6B7280)
            Text = Color(0xFF14171C)
            TextMuted = Color(0xFF5B6470)
            Accent = Color(0xFF0B3DCC)
            OnAccent = Color(0xFFFFFFFF)
            Danger = Color(0xFFC62F2F)
            Success = Color(0xFF1F7A4D)
            Warning = Color(0xFF92400E)
            NoteYellow = Color(0xFFFFF9C4)
            NotePink = Color(0xFFFFD6E0)
            NoteGreen = Color(0xFFD9F2D0)
            NoteBlue = Color(0xFFD6E8FF)
            NotePurple = Color(0xFFE8DFFF)
            NoteOrange = Color(0xFFFFE4C7)
        }
        // Accent strips are theme-independent.
        NoteAccentYellow = Color(0xFFE3C04B)
        NoteAccentPink = Color(0xFFE58AA8)
        NoteAccentGreen = Color(0xFF5FBF7A)
        NoteAccentBlue = Color(0xFF6EA8FE)
        NoteAccentPurple = Color(0xFFA394F7)
        NoteAccentOrange = Color(0xFFF09A4D)
    }
}

/** Dark scheme matches the dark token palette (see contrast report). */
private val DarkScheme = darkColorScheme(
    primary = SaifTokens.Accent,
    onPrimary = SaifTokens.OnAccent,
    background = Color(0xFF101216),
    surface = Color(0xFF181B21),
    surfaceVariant = Color(0xFF21252D),
    onBackground = Color(0xFFF2F3F5),
    onSurface = Color(0xFFF2F3F5),
    onSurfaceVariant = Color(0xFF9AA3B0),
    error = Color(0xFFFF8A80),
    outline = Color(0xFF2E333D)
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF0B3DCC),
    onPrimary = Color(0xFFFFFFFF),
    background = Color(0xFFFFFFFF),
    surface = Color(0xFFF6F7F9),
    onBackground = Color(0xFF14171C),
    onSurface = Color(0xFF14171C),
    error = Color(0xFFC62F2F),
    outline = Color(0xFFE3E6EA)
)

@Composable
fun SaifNoteTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkScheme else LightScheme,
        content = content
    )
}
