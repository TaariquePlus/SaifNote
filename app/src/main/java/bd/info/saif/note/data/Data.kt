package bd.info.saif.note.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import java.util.UUID
import kotlinx.coroutines.flow.Flow

/**
 * SaifNote data layer — clean-room Room model adapted from replica/schema.sql.
 * Postgres uuid/timestamptz become String ids and Long epoch-ms here.
 * Local-first: Room is the source of truth in v1. user_id is kept as a
 * nullable local-owner column so the Phase 3 Supabase mirror maps 1:1.
 * No account in v1, so user_id is always null locally.
 */

@Entity(
    tableName = "notes",
    indices = [Index("updatedAt"), Index("state")]
)
data class NoteEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val userId: String? = null,
    val title: String = "",
    val bodyText: String = "",
    /** "text" or "checklist" */
    val type: String = "text",
    /** colour name: yellow, pink, green, blue, purple, orange */
    val color: String = "yellow",
    /** icon name from the app's own Material Symbols set */
    val icon: String = "note",
    /** 0.10 .. 1.00 — never 0, a note at 0 is unreadable (recon F06 edge) */
    val transparency: Float = 1.0f,
    val posX: Float = 0f,
    val posY: Float = 0f,
    val widthDp: Int = 320,
    val heightDp: Int = 240,
    /** "floating" | "docked" | "hidden" | "in_app" */
    val state: String = "in_app",
    val zOrder: Int = 0,
    val deletedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "checklist_items",
    foreignKeys = [ForeignKey(
        entity = NoteEntity::class,
        parentColumns = ["id"],
        childColumns = ["noteId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index("noteId", "sortOrder", unique = true), Index("noteId")]
)
data class ChecklistItemEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val noteId: String,
    val userId: String? = null,
    val text: String = "",
    val done: Boolean = false,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "reminders",
    foreignKeys = [ForeignKey(
        entity = NoteEntity::class,
        parentColumns = ["id"],
        childColumns = ["noteId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index("noteId"), Index("scheduledAt")]
)
data class ReminderEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val noteId: String,
    val userId: String? = null,
    /** epoch-ms UTC; display converts to the device zone */
    val scheduledAt: Long,
    /** "pending" | "fired" | "cancelled" */
    val status: String = "pending",
    val firedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)

/** Phase 3 sync enrolment — table exists so the mirror maps 1:1; unused in v1. */
@Entity(tableName = "devices")
data class DeviceEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val userId: String? = null,
    val deviceName: String = "",
    val lastSeenAt: Long = System.currentTimeMillis()
)

data class NoteWithItems(
    val note: NoteEntity,
    val items: List<ChecklistItemEntity>,
    val reminder: ReminderEntity?
)

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes WHERE deletedAt IS NULL ORDER BY updatedAt DESC")
    fun observeNotes(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE deletedAt IS NULL AND (title LIKE '%' || :q || '%' OR bodyText LIKE '%' || :q || '%') ORDER BY updatedAt DESC")
    fun searchNotes(q: String): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE id = :id AND deletedAt IS NULL LIMIT 1")
    suspend fun getNote(id: String): NoteEntity?

    @Query("SELECT * FROM notes WHERE deletedAt IS NULL AND state IN ('floating','docked') ORDER BY zOrder DESC")
    suspend fun getVisibleNotes(): List<NoteEntity>

    @Query("SELECT * FROM checklist_items WHERE noteId = :noteId ORDER BY sortOrder ASC")
    fun observeItems(noteId: String): Flow<List<ChecklistItemEntity>>

    /** v4: one-shot item list for duplicating a note. */
    @Query("SELECT * FROM checklist_items WHERE noteId = :noteId ORDER BY sortOrder ASC")
    suspend fun getItems(noteId: String): List<ChecklistItemEntity>

    @Query("SELECT * FROM reminders WHERE noteId = :noteId AND status = 'pending' ORDER BY scheduledAt ASC LIMIT 1")
    suspend fun getPendingReminder(noteId: String): ReminderEntity?

    @Query("SELECT COUNT(*) FROM checklist_items WHERE noteId = :noteId")
    suspend fun getItemCount(noteId: String): Int

    @Query("SELECT * FROM reminders WHERE status = 'pending' AND scheduledAt <= :now")
    suspend fun getDueReminders(now: Long): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE status = 'pending' ORDER BY scheduledAt ASC")
    suspend fun getAllPendingReminders(): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE id = :id LIMIT 1")
    suspend fun getReminder(id: String): ReminderEntity?

    @Query("SELECT MAX(zOrder) FROM notes WHERE deletedAt IS NULL")
    suspend fun maxZOrder(): Int?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNote(note: NoteEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItem(item: ChecklistItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReminder(reminder: ReminderEntity)

    @Update
    suspend fun updateNote(note: NoteEntity)

    @Update
    suspend fun updateItem(item: ChecklistItemEntity)

    @Update
    suspend fun updateReminder(reminder: ReminderEntity)

    @Delete
    suspend fun deleteItem(item: ChecklistItemEntity)

    @Query("UPDATE notes SET deletedAt = :now WHERE id = :id")
    suspend fun softDeleteNote(id: String, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM notes WHERE deletedAt IS NOT NULL AND deletedAt < :before")
    suspend fun purgeDeleted(before: Long)

    @Query("DELETE FROM checklist_items WHERE noteId = :noteId")
    suspend fun deleteItemsForNote(noteId: String)

    @Transaction
    suspend fun replaceItems(noteId: String, items: List<ChecklistItemEntity>) {
        deleteItemsForNote(noteId)
        items.forEach { insertItem(it) }
    }
}

@Database(
    entities = [NoteEntity::class, ChecklistItemEntity::class, ReminderEntity::class, DeviceEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "saifnote.db"
                ).build().also { INSTANCE = it }
            }
    }
}
