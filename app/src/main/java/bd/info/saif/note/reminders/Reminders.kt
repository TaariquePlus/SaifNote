package bd.info.saif.note.reminders

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import bd.info.saif.note.MainActivity
import bd.info.saif.note.R
import bd.info.saif.note.data.AppDatabase
import bd.info.saif.note.overlay.FloatingService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Reminders (S07, F05) — AlarmManager exact alarms so a note appears on time
 * even in battery saving mode (recon v3.56). Times are stored UTC epoch-ms;
 * display converts to the device zone. Firing is idempotent: the receiver
 * only acts when the reminder row is still "pending", in one transaction.
 */
class ReminderScheduler(private val context: Context) {

    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun canScheduleExactAlarms(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) alarmManager.canScheduleExactAlarms()
        else true

    fun schedule(noteId: String, atEpochMs: Long) {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra(ReminderReceiver.EXTRA_NOTE_ID, noteId)
        }
        val pending = PendingIntent.getBroadcast(
            context, noteId.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (canScheduleExactAlarms()) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atEpochMs, pending)
        } else {
            // Exact alarms denied: fall back to an inexact alarm rather than nothing.
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atEpochMs, pending)
        }
    }

    fun cancel(noteId: String) {
        val intent = Intent(context, ReminderReceiver::class.java)
        val pending = PendingIntent.getBroadcast(
            context, noteId.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pending)
    }

    companion object {
        const val CHANNEL_ID = "saifnote_reminders"

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Note reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "Shows a note when its reminder time arrives." }
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_NOTE_ID = "note_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val noteId = intent.getStringExtra(EXTRA_NOTE_ID) ?: return
        // BUG-003: goAsync() keeps the process alive until the work below
        // finishes. A bare CoroutineScope used to return immediately, and
        // Android could kill the process before the reminder was marked
        // fired / notified / floated — the alarm does not retry.
        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                val dao = AppDatabase.get(context).noteDao()
                val reminder = dao.getPendingReminder(noteId) ?: return@launch
                if (reminder.status != "pending") return@launch
                // Idempotent fire: only the first delivery marks it fired.
                dao.updateReminder(reminder.copy(status = "fired", firedAt = System.currentTimeMillis()))
                val note = dao.getNote(noteId) ?: return@launch
                ReminderScheduler.ensureChannel(context)
                val openIntent = Intent(context, MainActivity::class.java).apply {
                    action = "bd.info.saif.note.OPEN_NOTE"
                    putExtra("note_id", noteId)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val pending = PendingIntent.getActivity(
                    context, noteId.hashCode(), openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val notification = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_ID)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("Your note is here.")
                    .setContentText(note.bodyText.lineSequence().firstOrNull().orEmpty())
                    .setContentIntent(pending)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .build()
                try {
                    NotificationManagerCompat.from(context).notify(noteId.hashCode(), notification)
                } catch (e: SecurityException) {
                    // POST_NOTIFICATIONS not granted — the floating note below still shows.
                }
                // Show the note floating as well, if the overlay is allowed.
                if (FloatingService.canDrawOverlays(context)) {
                    FloatingService.showNote(context, noteId)
                }
            } finally {
                // Always released, even on the early returns above.
                pendingResult.finish()
            }
        }
    }
}

/** After a reboot, exact alarms are gone — re-schedule every pending reminder. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        // BUG-003: same goAsync() fix as ReminderReceiver — without it the
        // process could die before the re-scheduling finished.
        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                val dao = AppDatabase.get(context).noteDao()
                val scheduler = ReminderScheduler(context)
                dao.getAllPendingReminders().forEach { reminder ->
                    if (reminder.scheduledAt > System.currentTimeMillis()) {
                        scheduler.schedule(reminder.noteId, reminder.scheduledAt)
                    }
                }
                // BUG-001: floating notes died with the reboot too — put
                // them back. restoreFloatingNotes() checks the overlay
                // permission and the service-side hide-all flag itself.
                if (FloatingService.canDrawOverlays(context)) {
                    FloatingService.restoreFloatingNotes(context)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
