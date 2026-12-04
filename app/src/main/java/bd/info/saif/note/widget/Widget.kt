package bd.info.saif.note.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import bd.info.saif.note.MainActivity
import bd.info.saif.note.R
import bd.info.saif.note.data.AppDatabase
import kotlinx.coroutines.runBlocking

/**
 * Home-screen widget (S09, F07) — RemoteViews list + quick-create.
 * Refreshes instantly after any note change: MainActivity refreshes it on
 * resume, and the repository calls [SaifNoteWidget.refreshAll] after writes
 * go through the editor's back navigation. RemoteViews cannot run Compose,
 * so this is a separate small layout (res/layout/widget_layout.xml).
 */
class SaifNoteWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.widget_layout)

            val listIntent = Intent(context, WidgetListService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }
            views.setRemoteAdapter(R.id.widget_list, listIntent)
            views.setEmptyView(R.id.widget_list, R.id.widget_empty)

            val newIntent = Intent(context, MainActivity::class.java).apply {
                action = "bd.info.saif.note.NEW_NOTE"
            }
            views.setOnClickPendingIntent(
                R.id.widget_add,
                PendingIntent.getActivity(
                    context, 0, newIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            val openTemplate = Intent(context, MainActivity::class.java).apply {
                action = "bd.info.saif.note.OPEN_NOTE"
            }
            views.setPendingIntentTemplate(
                R.id.widget_list,
                PendingIntent.getActivity(
                    context, 1, openTemplate,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    companion object {
        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, SaifNoteWidget::class.java))
            if (ids.isNotEmpty()) {
                manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
                context.sendBroadcast(
                    Intent(context, SaifNoteWidget::class.java).apply {
                        action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                    }
                )
            }
        }
    }
}

class WidgetListService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        WidgetViewsFactory(applicationContext)
}

private class WidgetViewsFactory(
    private val context: Context
) : RemoteViewsService.RemoteViewsFactory {

    private var notes: List<bd.info.saif.note.data.NoteEntity> = emptyList()

    override fun onCreate() = Unit
    override fun onDestroy() = Unit
    override fun getCount(): Int = notes.size
    override fun getViewTypeCount(): Int = 1
    override fun getLoadingView(): RemoteViews? = null
    override fun getItemId(position: Int): Long = notes[position].id.hashCode().toLong()
    override fun hasStableIds(): Boolean = true

    override fun onDataSetChanged() {
        notes = runBlocking {
            kotlinx.coroutines.flow.first(
                bd.info.saif.note.data.AppDatabase.get(context).noteDao().observeNotes()
            )
        }
    }

    override fun getViewAt(position: Int): RemoteViews {
        val note = notes[position]
        val views = RemoteViews(context.packageName, R.layout.widget_item)
        val headline = (note.title.ifBlank { note.bodyText })
            .lineSequence().firstOrNull()?.trim().orEmpty()
        views.setTextViewText(R.id.widget_item_text, headline.ifBlank { "Empty note" })
        val fillIn = Intent().apply { putExtra("note_id", note.id) }
        views.setOnClickFillInIntent(R.id.widget_item_root, fillIn)
        return views
    }
}
