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
 */
object SaifTokens {
    val Bg = Color(0xFFFFFFFF)
    val Surface = Color(0xFFF6F7F9)
    val SurfaceElevated = Color(0xFFFFFFFF)
    val Border = Color(0xFFE3E6EA)
    val BorderInput = Color(0xFF6B7280)
    val Text = Color(0xFF14171C)
    val TextMuted = Color(0xFF5B6470)
    val Accent = Color(0xFF0B3DCC)
    val BrandGradientStart = Color(0xFF0A2EB5)
    val BrandGradientEnd = Color(0xFF00C8FF)
    val OnAccent = Color(0xFFFFFFFF)
    val Danger = Color(0xFFC62F2F)
    val Success = Color(0xFF1F7A4D)
    val Warning = Color(0xFF92400E)
    val NoteYellow = Color(0xFFFFF9C4)
    val NotePink = Color(0xFFFFD6E0)
    val NoteGreen = Color(0xFFD9F2D0)
    val NoteBlue = Color(0xFFD6E8FF)
    val NotePurple = Color(0xFFE8DFFF)
    val NoteOrange = Color(0xFFFFE4C7)

    /** Colour names stored in Room: yellow, pink, green, blue, purple, orange. */
    val NoteColors = listOf("yellow", "pink", "green", "blue", "purple", "orange")

    fun noteColor(name: String): Color = when (name) {
        "pink" -> NotePink
        "green" -> NoteGreen
        "blue" -> NoteBlue
        "purple" -> NotePurple
        "orange" -> NoteOrange
        else -> NoteYellow
    }

    /** Icon names stored in Room — the app's own Material Symbols set. */
    val NoteIcons = listOf("note", "star", "cart", "work", "alarm", "heart", "idea", "book")
}

/** Note body text on every note colour is 13.6–16.8:1 — AAA (contrast report). */
private val LightScheme = lightColorScheme(
    primary = SaifTokens.Accent,
    onPrimary = SaifTokens.OnAccent,
    background = SaifTokens.Bg,
    surface = SaifTokens.Surface,
    onBackground = SaifTokens.Text,
    onSurface = SaifTokens.Text,
    error = SaifTokens.Danger,
    outline = SaifTokens.Border
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF8AA6F5),
    onPrimary = Color(0xFF0A1B4D),
    background = Color(0xFF14171C),
    surface = Color(0xFF1E2228),
    onBackground = Color(0xFFF2F3F5),
    onSurface = Color(0xFFF2F3F5),
    error = Color(0xFFFF8A80),
    outline = Color(0xFF3A4048)
)

@Composable
fun SaifNoteTheme(darkTheme: Boolean = false, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkScheme else LightScheme,
        content = content
    )
}
