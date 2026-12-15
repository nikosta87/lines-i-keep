package app.linesikeep.android

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews

internal const val ACTION_NEW_ENTRY = "${BuildConfig.APPLICATION_ID}.action.NEW_ENTRY"

// The launcher inflates the XML in its own locale. Supply both strings from the app explicitly.
internal fun widgetButton(context: Context, wide: Boolean): RemoteViews {
    val label = context.getString(R.string.text_new_entry)
    val layout = if (wide) R.layout.widget_new_entry_wide else R.layout.widget_new_entry
    return RemoteViews(context.packageName, layout).apply {
        setContentDescription(R.id.widget_write, label)
        if (wide) setTextViewText(R.id.widget_write_label, label)
    }
}

class NewEntryWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_LOCALE_CHANGED) refreshLanguage(context.withAppLanguage())
        else super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val localized = context.withAppLanguage()
        ids.forEach { id -> update(localized, manager, id) }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        update(context.withAppLanguage(), manager, id, options)
    }

    companion object {
        // The recreated activity already has the new AppCompat locale, even before it is persisted.
        private var lastLabel: String? = null

        internal fun refreshLanguage(context: Context) {
            val label = context.getString(R.string.text_new_entry)
            if (lastLabel == label) return
            val manager = context.getSystemService(AppWidgetManager::class.java) ?: return
            try {
                val ids = manager.getAppWidgetIds(ComponentName(context, NewEntryWidget::class.java))
                ids.forEach { id -> update(context, manager, id) }
                lastLabel = label
            } catch (_: RuntimeException) {
                // An unavailable widget service must not prevent the diary from opening.
                lastLabel = null
            }
        }

        private fun update(context: Context, manager: AppWidgetManager, id: Int, options: Bundle? = null) {
            val intent = Intent(context, MainActivity::class.java).setAction(ACTION_NEW_ENTRY)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val launch = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            fun button(wide: Boolean) = widgetButton(context, wide).apply {
                setOnClickPendingIntent(R.id.widget_write, launch)
            }
            val wideAt = 144
            val views = if (Build.VERSION.SDK_INT >= 31) {
                RemoteViews(mapOf(SizeF(48f, 48f) to button(wide = false),
                    SizeF(wideAt.toFloat(), 48f) to button(wide = true)))
            } else {
                val size = options ?: manager.getAppWidgetOptions(id)
                button(size.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) >= wideAt)
            }
            manager.updateAppWidget(id, views)
        }
    }
}
