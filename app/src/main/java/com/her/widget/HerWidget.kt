package com.her.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import com.her.HerApplication
import com.her.MainActivity
import com.her.agent.runner.TurnState
import com.her.R
import com.her.domain.Feeling
import com.her.domain.GroceryItem
import com.her.domain.GroceryStatus
import com.her.domain.TaskItem
import com.her.domain.TaskStatus
import com.her.reminders.syncDueReminders
import com.her.domain.HerFeeling
import com.her.ui.markdown.markdownToPlain
import com.her.ui.memory.word
import com.her.ui.theme.feelingPalette
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/** Her latest line centred, or her orb while she replies, with a Write button that opens [QuickNoteActivity]. A one-line bar when short. */
class HerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.refreshAsync(this, context)

    companion object {
        fun lineFor(latest: String?): String? = latest?.let(::markdownToPlain)?.trim()?.takeIf { it.isNotEmpty() }
    }
}

/** How she feels: an orb in the feeling's colours, then its word, the second feeling and her note as room allows. */
class HerFeelingWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.refreshAsync(this, context)
}

/** Today from the Lists tab: a tap on a row ticks it, + adds a starred task. */
class HerListsWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.refreshAsync(this, context)

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_TICK) return super.onReceive(context, intent)
        val graph = (context.applicationContext as? HerApplication)?.graph ?: return
        val (kind, id) = intent.data?.let { it.host to it.lastPathSegment } ?: return
        if (id == null) return
        val pending = goAsync()
        graph.io.execute {
            try {
                runBlocking {
                    // Already ticked or gone (from the app, a moment ago): nothing to do but redraw.
                    runCatching {
                        if (kind == "tasks") graph.repo.editTask(id) { it.copy(status = TaskStatus.DONE) } else graph.repo.setListItemDone(id, true)
                    }
                    graph.reminderAlarms.syncDueReminders(graph.repo)
                    Widgets.refreshLists(context)
                }
            } finally { pending.finish() }
        }
    }

    companion object {
        const val ACTION_TICK = "com.her.WIDGET_TICK"
        const val ROWS = 6
        private val ROW_IDS = intArrayOf(R.id.widget_item_0, R.id.widget_item_1, R.id.widget_item_2, R.id.widget_item_3, R.id.widget_item_4, R.id.widget_item_5)

        /** One open thing on Today, as the Lists tab picks them; [kind] is "tasks" or "groceries". */
        data class Row(val kind: String, val id: String, val name: String)

        /** What Today shows: starred first, then what's due today or overdue, soonest first. */
        fun today(tasks: List<TaskItem>, items: List<GroceryItem>, endOfToday: Long): List<Row> {
            fun wanted(starred: Boolean, dueAt: Long?) = starred || (dueAt != null && dueAt < endOfToday)
            val rows = tasks.filter { it.status == TaskStatus.OPEN && wanted(it.starred, it.dueAt) }.map { Triple(Row("tasks", it.id, it.title), it.starred, it.dueAt) } +
                items.filter { it.status == GroceryStatus.ACTIVE && wanted(it.starred, it.dueAt) }.map { Triple(Row("groceries", it.id, it.name), it.starred, it.dueAt) }
            return rows.sortedWith(compareBy({ !it.second }, { it.third ?: Long.MAX_VALUE })).map { it.first }
        }

        fun view(context: Context, rows: List<Row>?): RemoteViews = RemoteViews(context.packageName, R.layout.widget_lists).apply {
            val today = context.getString(R.string.today)
            setTextViewText(R.id.widget_title, if (rows != null && rows.size > ROWS) "$today · ${rows.size}" else today)
            setOnClickPendingIntent(R.id.widget_title, PendingIntent.getActivity(
                context, 2, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ))
            setOnClickPendingIntent(R.id.widget_add, PendingIntent.getActivity(
                context, 3, Intent(context, QuickNoteActivity::class.java).putExtra(QuickNoteActivity.EXTRA_TASK, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ))
            // With App lock on, the home screen shows none of it: open her to see.
            setViewVisibility(R.id.widget_empty, if (rows.isNullOrEmpty()) View.VISIBLE else View.GONE)
            setTextViewText(R.id.widget_empty, context.getString(if (rows == null) R.string.widget_locked_lists else R.string.today_empty))
            ROW_IDS.forEachIndexed { i, viewId ->
                val row = rows?.getOrNull(i)
                setViewVisibility(viewId, if (row == null) View.GONE else View.VISIBLE)
                if (row == null) return@forEachIndexed
                setTextViewText(viewId, "○  ${row.name}")
                setContentDescription(viewId, context.getString(R.string.widget_tick, row.name))
                setOnClickPendingIntent(viewId, PendingIntent.getBroadcast(
                    context, 0,
                    // The data URI keeps each row's PendingIntent its own.
                    Intent(context, HerListsWidget::class.java).setAction(ACTION_TICK).setData(android.net.Uri.parse("her-todo://${row.kind}/${row.id}")),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ))
            }
        }
    }
}

/** What the feeling widget shows, picked the same way as the Memory tab's "How she feels". */
data class WidgetFeeling(val main: Feeling, val second: Feeling?, val note: String?) {
    companion object {
        fun of(feeling: HerFeeling?, blend: List<Pair<Feeling, Double>>): WidgetFeeling {
            val main = feeling?.feeling ?: Feeling.CALM
            return WidgetFeeling(
                main = main,
                second = blend.map { it.first }.firstOrNull { it != main && it != Feeling.CALM },
                note = feeling?.note?.takeIf { it.isNotBlank() },
            )
        }
    }
}

object Widgets {
    fun refreshAsync(receiver: AppWidgetProvider, context: Context) {
        val graph = (context.applicationContext as? HerApplication)?.graph ?: return
        val pending = receiver.goAsync()
        graph.io.execute {
            try { runBlocking { refreshAll(context) } } finally { pending.finish() }
        }
    }

    /** Redraws every placed Her widget; reads nothing when none are on the home screen. */
    suspend fun refreshAll(context: Context) {
        val graph = (context.applicationContext as? HerApplication)?.graph ?: return
        val manager = AppWidgetManager.getInstance(context)
        val messageIds = manager.getAppWidgetIds(ComponentName(context, HerWidget::class.java))
        val feelingIds = manager.getAppWidgetIds(ComponentName(context, HerFeelingWidget::class.java))
        refreshLists(context)
        if (messageIds.isEmpty() && feelingIds.isEmpty()) return
        val feeling = WidgetFeeling.of(graph.repo.observeFeeling().first(), graph.repo.observeEmotionalBlend().first())
        val dark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val palette = feelingPalette(feeling.main, dark)
        val orb = WidgetOrb.still(palette, dark, px = 320)
        // With App lock on, the home screen shows nothing she said: open her to read it.
        val locked = graph.settings.read().appLock
        if (messageIds.isNotEmpty()) {
            val line = if (locked) context.getString(R.string.widget_locked) else HerWidget.lineFor(graph.repo.observeLatestAssistant().first()?.content)
                ?: context.getString(R.string.widget_empty)
            val replying = graph.orchestrator.turnState.value != TurnState.Idle
            // Drawn only while she replies; every size below shares these bitmaps.
            val frames = if (replying) WidgetOrb.frames(palette, dark, px = 240) else emptyList()
            manager.updateAppWidget(
                messageIds,
                responsive(
                    SizeF(110f, 40f) to messageRow(context, line, orb, frames),
                    SizeF(180f, 130f) to messageCard(context, line, frames, maxLines = 5),
                    SizeF(180f, 250f) to messageCard(context, line, frames, maxLines = 12),
                ),
            )
        }
        if (feelingIds.isNotEmpty()) {
            // The Memory tab's "How she feels" ring, in the feeling's colours.
            val feelingOrb = WidgetOrb.feeling(palette, dark, px = 320)
            // The middle entry (square) is what launchers before Android 12 get.
            manager.updateAppWidget(
                feelingIds,
                responsive(
                    SizeF(50f, 50f) to feelingView(context, R.layout.widget_feeling_small, feeling, feelingOrb),
                    SizeF(150f, 50f) to feelingView(context, R.layout.widget_feeling, feeling, feelingOrb, withNote = false),
                    SizeF(100f, 100f) to feelingView(context, R.layout.widget_feeling_square, feeling, feelingOrb),
                    SizeF(180f, 130f) to feelingView(context, R.layout.widget_feeling, feeling, feelingOrb, withNote = !locked),
                    SizeF(130f, 200f) to feelingView(context, R.layout.widget_feeling_tall, feeling, feelingOrb, withNote = !locked),
                ),
            )
        }
    }

    /** Redraws the lists widgets only: a tick or an added task need no orb drawn. */
    suspend fun refreshLists(context: Context) {
        val graph = (context.applicationContext as? HerApplication)?.graph ?: return
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, HerListsWidget::class.java))
        if (ids.isEmpty()) return
        val rows = if (graph.settings.read().appLock) null else {
            val zone = graph.repo.profileZone()
            val end = java.time.LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            HerListsWidget.today(graph.repo.tasks(), graph.repo.groceries(), end)
        }
        manager.updateAppWidget(ids, HerListsWidget.view(context, rows))
    }

    /** Android 12+ picks the largest layout that fits; older launchers get the middle one. */
    private fun responsive(vararg sizes: Pair<SizeF, RemoteViews>): RemoteViews =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) RemoteViews(mapOf(*sizes)) else sizes[sizes.size / 2].second

    /** The row always shows her orb; it moves while she replies. */
    private fun messageRow(context: Context, line: String, orb: Bitmap, frames: List<Bitmap>) =
        RemoteViews(context.packageName, R.layout.widget_her_row).apply {
            setImageViewBitmap(R.id.widget_orb, orb)
            playOrb(context, frames)
            setTextViewText(R.id.widget_line, line.lineSequence().first())
            setOnClickPendingIntent(R.id.widget_line, openApp(context))
            setOnClickPendingIntent(R.id.widget_write, openWrite(context))
        }

    /** Like the chat stage: her moving orb while she has no words yet, then her line in the middle. */
    private fun messageCard(context: Context, line: String, frames: List<Bitmap>, maxLines: Int) =
        RemoteViews(context.packageName, R.layout.widget_her).apply {
            val replying = frames.isNotEmpty()
            setViewVisibility(R.id.widget_thinking, if (replying) View.VISIBLE else View.GONE)
            setViewVisibility(R.id.widget_line, if (replying) View.GONE else View.VISIBLE)
            playOrb(context, frames)
            setTextViewText(R.id.widget_line, line)
            setInt(R.id.widget_line, "setMaxLines", maxLines)
            setOnClickPendingIntent(R.id.widget_line, openApp(context))
            setOnClickPendingIntent(R.id.widget_thinking, openApp(context))
            setOnClickPendingIntent(R.id.widget_write, openWrite(context))
        }

    /** Fills the flipper with [frames] and shows it over the still orb; no frames leaves the still one. */
    private fun RemoteViews.playOrb(context: Context, frames: List<Bitmap>) {
        val playing = frames.isNotEmpty()
        setViewVisibility(R.id.widget_orb, if (playing) View.GONE else View.VISIBLE)
        setViewVisibility(R.id.widget_frames, if (playing) View.VISIBLE else View.GONE)
        if (!playing) return
        for (frame in frames) {
            addView(R.id.widget_frames, RemoteViews(context.packageName, R.layout.widget_orb_frame).apply {
                setImageViewBitmap(R.id.widget_frame, frame)
            })
        }
    }

    /** Fills whichever feeling layout fits; each has the orb, and only some the word, second feeling and note. */
    private fun feelingView(context: Context, layout: Int, feeling: WidgetFeeling, orb: Bitmap, withNote: Boolean = true) =
        RemoteViews(context.packageName, layout).apply {
            val word = context.getString(feeling.main.word())
            setImageViewBitmap(R.id.widget_orb, orb)
            setContentDescription(android.R.id.background, word)
            setOnClickPendingIntent(android.R.id.background, openApp(context))
            if (layout == R.layout.widget_feeling_small) return@apply
            setTextViewText(R.id.widget_feeling_word, word)
            if (feeling.second != null) {
                setViewVisibility(R.id.widget_feeling_second, View.VISIBLE)
                setTextViewText(
                    R.id.widget_feeling_second,
                    context.getString(R.string.feeling_second, context.getString(feeling.second.word()).lowercase()),
                )
            }
            // A strip too short for her note drops it rather than cutting a line in half.
            if (layout != R.layout.widget_feeling_square) {
                setViewVisibility(R.id.widget_feeling_note, if (withNote) View.VISIBLE else View.GONE)
                setTextViewText(R.id.widget_feeling_note, feeling.note ?: context.getString(R.string.feeling_none))
            }
        }

    private fun openApp(context: Context) = activity(context, 0, Intent(context, MainActivity::class.java))
    private fun openWrite(context: Context) = activity(context, 1, Intent(context, QuickNoteActivity::class.java))

    private fun activity(context: Context, code: Int, intent: Intent) = PendingIntent.getActivity(
        context, code, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
