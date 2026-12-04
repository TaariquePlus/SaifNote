# SaifNote release ProGuard/R8 rules (2026-12-05).
# Targeted keeps only — no blanket "-keep class **" anywhere, so R8 can
# still strip the unused code. The libraries' own consumer rules
# (Room, Compose, coroutines) already cover most of what they need;
# the rules below are the app-specific additions, verified against
# what the code actually uses (see data/Data.kt, SaifNoteApp.kt,
# overlay/FloatingService.kt, widget/Widget.kt, reminders/Reminders.kt).
# No reflection or dynamic resource loading exists in the app
# (no getIdentifier / Class.forName), so resource shrinking is safe.

# --- Room ---------------------------------------------------------------
# Entities + DAO + database. Room's own consumer rules keep the same
# things; these make the intent explicit and survive a Room upgrade.
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao class * { *; }
-keepclassmembers class * {
    @androidx.room.PrimaryKey <fields>;
    @androidx.room.ColumnInfo <fields>;
    @androidx.room.Embedded <fields>;
    @androidx.room.Relation <fields>;
}
# Belt-and-braces for our data layer: entities, DAO, repository, prefs,
# seed + no-op sync. All of it is small; keeping the package intact
# guarantees Room's generated code always finds the fields/constructors.
-keep class bd.info.saif.note.data.** { *; }

# --- Manifest components (AGP keeps these automatically; explicit here) --
-keep public class bd.info.saif.note.SaifNoteApp
-keep public class bd.info.saif.note.MainActivity
-keep public class bd.info.saif.note.overlay.FloatingService
-keep public class bd.info.saif.note.widget.SaifNoteWidget
-keep public class bd.info.saif.note.widget.WidgetListService
-keep public class bd.info.saif.note.reminders.ReminderReceiver
-keep public class bd.info.saif.note.reminders.BootReceiver

# --- Kotlin data classes used by Room / intents --------------------------
# NoteEntity and friends are in the data package (kept above); their
# copy()/componentN() methods are kept by R8 because the generated Room
# code and the repository call them directly.
