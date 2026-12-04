package bd.info.saif.note.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import bd.info.saif.note.R
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Note
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bd.info.saif.note.data.ChecklistItemEntity
import bd.info.saif.note.data.NoteEntity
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

/** S01/S09 — NoteCard: colour, icon, checklist progress. */
@Composable
fun NoteCard(
    note: NoteEntity,
    doneCount: Int = 0,
    totalCount: Int = 0,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SaifTokens.noteColor(note.color))
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = noteIcon(note.icon),
                    contentDescription = null,
                    tint = SaifTokens.Text,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = note.headline().ifBlank { "Empty note" },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SaifTokens.Text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            if (note.type == "checklist" && totalCount > 0) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { doneCount.toFloat() / totalCount },
                    modifier = Modifier.fillMaxWidth(),
                    color = SaifTokens.Accent,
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
                    fontSize = 14.sp,
                    color = SaifTokens.Text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = formatTime(note.updatedAt),
                fontSize = 12.sp,
                color = SaifTokens.TextMuted
            )
        }
    }
}

/** S02/S03 — ChecklistRow: 48dp row, 24dp checkbox. */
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
        TextButton(onClick = onDelete) {
            Text("Delete", color = SaifTokens.Danger, fontSize = 12.sp)
        }
    }
}

/** S08 — ColourPicker: 6 swatches, 40dp, selected ring + check (not colour-only). */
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
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(SaifTokens.noteColor(color))
                    .then(
                        if (isSelected) Modifier.border(2.dp, SaifTokens.Accent, CircleShape)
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
                        tint = SaifTokens.Text,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

/** S08 — IconPicker: grid of the app's own icons, selected ring. */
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
                            .size(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(SaifTokens.Surface)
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

/** S10/S03 — TransparencySlider: min 0.10 (never 0), value as percent. */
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

/** Buttons — primary / secondary / ghost / danger, md 40dp, sm/600. */
@Composable
fun SaifButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(40.dp),
        shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = SaifTokens.Accent,
            contentColor = SaifTokens.OnAccent
        )
    ) { Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
fun SaifSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(40.dp),
        shape = RoundedCornerShape(10.dp)
    ) { Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = SaifTokens.Text) }
}

@Composable
fun SaifDangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(40.dp),
        shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = SaifTokens.Danger,
            contentColor = SaifTokens.OnAccent
        )
    ) { Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
}

/** SwooshGraphic — the SaifNote S motif, drawn fresh in code (not traced
 *  from the icon file): a flowing S ribbon in the brand gradient
 *  #0A2EB5 -> #00C8FF. Gradient is a highlight only, never body text. */
@Composable
fun SwooshGraphic(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.12f, h * 0.88f)
            cubicTo(w * 0.55f, h * 0.98f, w * 0.78f, h * 0.68f, w * 0.50f, h * 0.50f)
            cubicTo(w * 0.22f, h * 0.32f, w * 0.45f, h * 0.02f, w * 0.88f, h * 0.12f)
        }
        drawPath(
            path = path,
            brush = Brush.linearGradient(
                colors = listOf(SaifTokens.BrandGradientStart, SaifTokens.BrandGradientEnd),
                start = Offset(0f, h),
                end = Offset(w, 0f)
            ),
            style = Stroke(width = h * 0.24f, cap = StrokeCap.Round)
        )
    }
}

/** EmptyState — centred icon + title + body, announced once. */
@Composable
fun EmptyState(
    title: String,
    body: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // The SaifNote mark (background removed) on white. The mark itself
        // is ~90% edge-to-edge, so it gets padding + Fit — never clipped.
        Image(
            painter = painterResource(R.drawable.logo_mark),
            contentDescription = "SaifNote logo",
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(88.dp).padding(8.dp)
        )
        Spacer(Modifier.height(16.dp))
        Text(text = title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = SaifTokens.Text)
        Spacer(Modifier.height(8.dp))
        Text(text = body, fontSize = 14.sp, color = SaifTokens.TextMuted)
    }
}
