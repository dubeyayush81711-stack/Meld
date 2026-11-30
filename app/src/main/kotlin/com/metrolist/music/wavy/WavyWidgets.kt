// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0-or-later.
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
        S.init(context); Api.init(context)
        if (route == "recent") Recent.load()
        ids.forEach { id ->
            val view = RemoteViews(context.packageName, R.layout.wavy_shortcut_widget)
            view.setTextViewText(R.id.wavy_shortcut_title, title)
            view.setTextViewText(R.id.wavy_shortcut_subtitle, subtitle)
            val intent = Intent(context, WavyActivity::class.java).putExtra("wavy_widget_route", route)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            view.setOnClickPendingIntent(R.id.wavy_shortcut_root, PendingIntent.getActivity(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            val songViews = listOf(R.id.wavy_recent_one, R.id.wavy_recent_two, R.id.wavy_recent_three)
            songViews.forEachIndexed { index, viewId ->
                val song = if (route == "recent") Recent.list.getOrNull(index) else null
                view.setViewVisibility(viewId, if (song == null) android.view.View.GONE else android.view.View.VISIBLE)
                if (song != null) {
                    view.setTextViewText(viewId, song.title)
                    val play = Intent(context, WavyActivity::class.java).setAction("wavy.recent.$index")
                        .putExtra("wavy_widget_route", "recent:" + song.id)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    view.setOnClickPendingIntent(viewId, PendingIntent.getActivity(context, id * 10 + index + 1, play, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                }
            }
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
    override val subtitle = "Tap a song to play, or open history"
}
