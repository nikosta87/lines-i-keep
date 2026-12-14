package app.linesikeep.android

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews

internal const val ACTION_NEW_ENTRY = "${BuildConfig.APPLICATION_ID}.action.NEW_ENTRY"

class NewEntryWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id -> update(context, manager, id, manager.getAppWidgetOptions(id)) }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        update(context, manager, id, options)
    }

    private fun update(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        val intent = Intent(context, MainActivity::class.java).setAction(ACTION_NEW_ENTRY)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val launch = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun button(layout: Int) = RemoteViews(context.packageName, layout).apply {
            setOnClickPendingIntent(R.id.widget_write, launch)
        }
        val wideAt = 144
        val views = if (Build.VERSION.SDK_INT >= 31) {
            RemoteViews(mapOf(SizeF(48f, 48f) to button(R.layout.widget_new_entry),
                SizeF(wideAt.toFloat(), 48f) to button(R.layout.widget_new_entry_wide)))
        } else {
            val wide = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) >= wideAt
            button(if (wide) R.layout.widget_new_entry_wide else R.layout.widget_new_entry)
        }
        manager.updateAppWidget(id, views)
    }
}
