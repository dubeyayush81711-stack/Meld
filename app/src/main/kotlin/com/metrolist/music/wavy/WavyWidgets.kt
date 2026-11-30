package com.metrolist.music.wavy

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.metrolist.music.R

abstract class WavyShortcutWidget : AppWidgetProvider() {
    abstract val route: String
    abstract val title: String
    abstract val subtitle: String
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            val view = RemoteViews(context.packageName, R.layout.wavy_shortcut_widget)
            view.setTextViewText(R.id.wavy_shortcut_title, title)
            view.setTextViewText(R.id.wavy_shortcut_subtitle, subtitle)
            val intent = Intent(context, WavyActivity::class.java).putExtra("wavy_widget_route", route)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            view.setOnClickPendingIntent(R.id.wavy_shortcut_root, PendingIntent.getActivity(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            manager.updateAppWidget(id, view)
        }
    }
}
class WavySearchWidget : WavyShortcutWidget() {
    override val route = "search"
    override val title = "Find your next song"
    override val subtitle = "Search songs and artists"
}
class WavyPartyWidget : WavyShortcutWidget() {
    override val route = "party"
    override val title = "Listen together"
    override val subtitle = "Create or rejoin a Party"
}
class WavyRecentWidget : WavyShortcutWidget() {
    override val route = "recent"
    override val title = "Recent songs"
    override val subtitle = "Open your listening history"
}
