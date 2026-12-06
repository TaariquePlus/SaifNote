package bd.info.saif.note.design

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Note
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bd.info.saif.note.R
import bd.info.saif.note.data.ChecklistItemEntity
import bd.info.saif.note.data.NoteEntity
import bd.info.saif.note.data.SaifPrefs
import bd.info.saif.note.ui.ThemeState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Icon for a stored icon name — the app's own Material Symbols set. */
@Composable
fun noteIcon(name: String): ImageVector = when (name) {
    "star" -> Icons.Filled.Star
    "cart" -> Icons.Filled.ShoppingCart
    "work" -> Icons.Filled.Work
    "alarm" -> Icons.Filled.Alarm
    "heart" -> Icons.Filled.Favorite
    "idea" -> Icons.Filled.Lightbulb
    "book" -> Icons.Filled.Book
    else -> Icons.Filled.Note
}

/** First line of a note, for card titles and dock-icon descriptions. */
fun NoteEntity.headline(): String {
    val first = (title.ifBlank { bodyText }).lineSequence().firstOrNull()?.trim().orEmpty()
    return if (first.length > 60) first.take(60) + "…" else first
}

fun formatTime(epochMs: Long): String =
    SimpleDateFormat("d MMM yyyy, h:mm a", Locale.getDefault()).format(Date(epochMs))

/** Estimated reading time in whole minutes (200 words/minute, minimum 1).
 *  Shown on library cards as "~3 min read" (v4). Checklist notes count
 *  their item texts. */
fun readingTimeMinutes(text: String): Int {
    val words = text.trim().split(Regex("\\s+")).count { it.isNotBlank() }
    return ((words + 199) / 200).coerceAtLeast(1)
}

/** One-line reading-time label for a note's full text (text notes only;
 *  checklist cards show tick-off progress instead). */
fun NoteEntity.readingTimeLabel(): String = "~${readingTimeMinutes(bodyText)} min read"

/**
 * Shared theme toggle (1.2.0) — ONE setting for the whole app (Dark /
 * Light / Device-follow). One small 24dp icon tap cycles it; the icon
 * shows the mode: moon / sun / device. Lives in AppTopBar, so it appears
 * on every main-app screen, and the floating panel has the same toggle
 * over the same SaifPrefs value. Changing it re-themes the app and any
 * open floating windows (ThemeState handles both).
 */
@Composable
fun ThemeToggleButton() {
    val theme by ThemeState.theme.collectAsState()
    val context = LocalContext.current
    val (icon, description) = when (theme) {
        SaifPrefs.THEME_LIGHT -> Icons.Filled.LightMode to
            "Theme: Light — tap for Device-follow"
        SaifPrefs.THEME_SYSTEM -> Icons.Filled.Devices to
            "Theme: Device-follow — tap for Dark"
        else -> Icons.Filled.DarkMode to "Theme: Dark — tap for Light"
    }
    SmallIconButton(
        icon = icon,
        description = description,
        onClick = { ThemeState.next(context) }
    )
}

/**
 * The one top bar, used on every screen — same order, same sizes, same
 * spacing: back (←) far left when present, title, actions (24dp icons)
 * far right. No screen invents its own header.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    // 1.2.0: the shared theme toggle rides in every top bar by default.
    // Selection mode passes false — it already has 4 action icons, and a
    // 5th would push Delete off the bar on a narrow phone. The toggle
    // still shows on the library screen itself (normal mode).
    showThemeToggle: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {}
) {
    TopAppBar(
        title = {
            Text(
                text = title,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = SaifTokens.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = SaifTokens.Text,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        },
        actions = {
            // Shared theme toggle (1.2.0) — on every screen, first in the
            // actions row, before the screen's own icons.
            if (showThemeToggle) ThemeToggleButton()
            actions()
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = SaifTokens.Bg)
    )
}

/** Small icon button — the only "button" in the UI. 24dp icon, 40dp target. */
@Composable
fun SmallIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    tint: androidx.compose.ui.graphics.Color = SaifTokens.Text,
    enabled: Boolean = true
) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = tint,
            modifier = Modifier.size(24.dp)
        )
    }
}

/** NoteCard — one quiet design in both themes: dark/light surface, a 4dp
 *  accent strip in the note colour, icon + headline + preview + date.
 *  No pastel fills, no big art. `selected` shows the accent ring + check
 *  used by multi-select; `onLongClick` enters selection mode.
 *  v4: the strip fills the card height (no fixed 88dp — tall cards used to
 *  outgrow it), text notes show "~N min read" from the word count, and a
 *  saved scroll position shows as "Reading • NN%" with a thin bar. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NoteCard(
    note: NoteEntity,
    doneCount: Int = 0,
    totalCount: Int = 0,
    readFraction: Float = 0f,
    selected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .then(
                if (selected) Modifier.border(2.dp, SaifTokens.Accent, RoundedCornerShape(12.dp))
                else Modifier
            ),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = SaifTokens.Surface)
    ) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(
                Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(SaifTokens.noteAccent(note.color))
            )
            Column(
                Modifier
                    .weight(1f)
                    .padding(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (selected) {
                        Box(
                            Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(SaifTokens.Accent),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                tint = SaifTokens.OnAccent,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                    } else {
                        Icon(
                            imageVector = noteIcon(note.icon),
                            contentDescription = null,
                            tint = SaifTokens.TextMuted,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        text = note.headline().ifBlank { "Empty text" },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SaifTokens.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (note.type == "checklist" && totalCount > 0) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { doneCount.toFloat() / totalCount },
                        modifier = Modifier.fillMaxWidth(),
                        color = SaifTokens.noteAccent(note.color),
                        trackColor = SaifTokens.Border
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "$doneCount of $totalCount done",
                        fontSize = 12.sp,
                        color = SaifTokens.TextMuted
                    )
                } else if (note.bodyText.lines().size > 1) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = note.bodyText.lines().drop(1).joinToString(" ").trim(),
                        fontSize = 13.sp,
                        color = SaifTokens.TextMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // v4: saved scroll position — "Reading • NN%" + thin bar.
                // Only for text notes, only mid-read (0 = not started,
                // ~1 = finished, neither needs a progress row).
                if (note.type != "checklist" && readFraction > 0.02f && readFraction < 0.99f) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { readFraction },
                        modifier = Modifier.fillMaxWidth(),
                        color = SaifTokens.Accent,
                        trackColor = SaifTokens.Border
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Reading • ${(readFraction * 100).toInt()}%",
                        fontSize = 12.sp,
                        color = SaifTokens.Accent
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = formatTime(note.updatedAt),
                        fontSize = 11.sp,
                        color = SaifTokens.TextMuted,
                        modifier = Modifier.weight(1f)
                    )
                    if (note.type != "checklist") {
                        Text(
                            text = note.readingTimeLabel(),
                            fontSize = 11.sp,
                            color = SaifTokens.TextMuted
                        )
                    }
                }
            }
        }
    }
}

/** ChecklistRow: 48dp row, 24dp checkbox, small trash icon (no text button). */
@Composable
fun ChecklistRow(
    item: ChecklistItemEntity,
    onToggle: () -> Unit,
    onTextChange: (String) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = item.done,
            onCheckedChange = { onToggle() },
            colors = CheckboxDefaults.colors(checkedColor = SaifTokens.Accent),
            modifier = Modifier.semantics { contentDescription = "Tick off: ${item.text}" }
        )
        androidx.compose.foundation.text.BasicTextField(
            value = item.text,
            onValueChange = onTextChange,
            singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(
                fontSize = 16.sp,
                color = if (item.done) SaifTokens.TextMuted else SaifTokens.Text,
                textDecoration = if (item.done) TextDecoration.LineThrough else null
            ),
            modifier = Modifier.weight(1f)
        )
        SmallIconButton(
            icon = Icons.Filled.Delete,
            description = "Delete item",
            onClick = onDelete,
            tint = SaifTokens.Danger
        )
    }
}

/** ColourPicker: 6 swatches, 32dp, selected ring + check (not colour-only). */
@Composable
fun ColourPicker(
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        for (color in SaifTokens.NoteColors) {
            val isSelected = color == selected
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(SaifTokens.noteAccent(color))
                    .then(
                        if (isSelected) Modifier.border(2.dp, SaifTokens.Text, CircleShape)
                        else Modifier.border(1.dp, SaifTokens.Border, CircleShape)
                    )
                    .clickable(
                        role = Role.RadioButton,
                        onClick = { onSelect(color) }
                    )
                    .semantics { contentDescription = "$color note colour" },
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = SaifTokens.Bg,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

/** IconPicker: grid of the app's own icons, selected ring. */
@Composable
fun IconPicker(
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SaifTokens.NoteIcons.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (icon in row) {
                    val isSelected = icon == selected
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(SaifTokens.SurfaceElevated)
                            .then(
                                if (isSelected) Modifier.border(2.dp, SaifTokens.Accent, RoundedCornerShape(10.dp))
                                else Modifier.border(1.dp, SaifTokens.Border, RoundedCornerShape(10.dp))
                            )
                            .clickable(
                                role = Role.RadioButton,
                                onClick = { onSelect(icon) }
                            )
                            .semantics { contentDescription = "$icon icon" },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = noteIcon(icon),
                            contentDescription = null,
                            tint = SaifTokens.Text,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }
    }
}

/** TransparencySlider: min 0.10 (never 0), value as percent. */
@Composable
fun TransparencySlider(
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = "Transparency: ${(value * 100).toInt()}%",
            fontSize = 14.sp,
            color = SaifTokens.Text
        )
        Slider(
            value = value,
            onValueChange = { onChange(it.coerceIn(0.10f, 1.0f)) },
            valueRange = 0.10f..1.0f,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = "Transparency ${(value * 100).toInt()} percent" }
        )
    }
}

/** EmptyState — minimal: small logo, one line, one hint. No big art. */
@Composable
fun EmptyState(
    title: String,
    body: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            painter = painterResource(R.drawable.logo_mark),
            contentDescription = "SaifNote logo",
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(56.dp).padding(6.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(text = title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = SaifTokens.Text)
        Spacer(Modifier.height(4.dp))
        Text(text = body, fontSize = 13.sp, color = SaifTokens.TextMuted)
    }
}
