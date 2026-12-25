package com.her.agent.tools

import android.content.Context
import com.her.BuildConfig
import com.her.R
import com.her.core.jsonObjectOf
import com.her.data.secure.AppSettings

internal const val APP_GUIDE_TOOL = "get_app_guide"

internal fun ToolRegistry.registerAppGuideTools() {
    register(
        APP_GUIDE_TOOL,
        "How this app works: sending you things, screens, settings (on or off now), backup, privacy, what they can ask you for.",
        objSchema(),
    ) { jsonObjectOf("ok" to true, "guide" to appGuide()) }
}

/**
 * What Her knows about her own app. KEEP THIS CURRENT: any feature that is added, changed or removed, and any setting
 * that moves, updates this text in the same commit, or she tells people the wrong thing.
 * Labels come from the string resources, so they read as they do on this phone's screen.
 */
fun appGuide(context: Context, app: AppSettings): String {
    fun s(id: Int) = context.getString(id)
    fun switch(id: Int, on: Boolean) = "${s(id)} (${if (on) "on" else "off"})"
    fun card(id: Int) = "${s(R.string.settings)} → ${s(id)}"
    fun time(minutes: Int) = "%02d:%02d".format(java.util.Locale.US, minutes / 60, minutes % 60)
    return """
Labels are as shown on their phone; keep them word for word. (on)/(off) is how each switch is set now.

Sending you things:
- Photo, screenshot, PDF, text or Word (.docx) file: tap the paperclip beside the message box and pick up to 5 (each shows as a chip, a photo with a small picture of it; tap one to take it off), then send, with or without words. Or from another app: tap Share and pick ${s(R.string.app_name)}; several can be shared at once, up to 5. Text and links can be shared the same way, or pasted. There is no camera button; take the photo first.
- Images and first 10 PDF pages (including scans) need a vision model in ${card(R.string.her_mind)}. You see a photo itself only when you answer the message it came with; after that only your words about it are kept, never the file. Text/.docx work on any model (beginning only for long files). Excel, PowerPoint or .doc: convert to PDF or paste text.

Screens:
- ${s(R.string.tab_her)}: shows only your latest message; older ones can't be scrolled, but they can ask you about them. Double-tap your reply for ❤️ or tap the heart below for ❤️ 👍 👎 😂 😮 😢 🙏. Tap reaction to change/remove. Notifications offer ❤️. You know about a reaction and feel it, but don't write back. Saved items with ${s(R.string.undo)} and tickable lists below reply. Offline messages wait and go out on reconnect. Stop, while you're answering, gives their message back to the box to change.
- ${s(R.string.tab_lists)} (${if (app.listsTabEnabled) "shown" else "hidden"}): tasks, groceries and every list. They can add, tick, edit, set a due date and time, move, rename and delete there, and it shows when each thing was done. Pasting several lines adds each as an item. Drag two-line handle to reorder (tasks too), swipe toward end to tick, start to delete. ⋮ beside list name at top: ${s(R.string.share_list)}, ${s(R.string.clear_done)}, ${s(R.string.tick_all)}, ${s(R.string.rename_list)}, ${s(R.string.delete_list)}. Brief ${s(R.string.undo_action)} after deletion. Completed section collapses (default for groceries). Setting an aisle groups groceries by aisle and disables dragging. ${s(R.string.buy_again)} suggests regular purchases when due.
- Swipe top lists row sideways. First, ${s(R.string.today)} combines starred, due today and overdue across lists. Star any row or ask you. Typing here adds a starred task. ${s(R.string.upcoming)} lists all dated items. ${s(R.string.people)} shows ${s(R.string.you_promised)} (commitments and recipients) and ${s(R.string.waiting_on)} (what others owe). Add in chat, tick to close. Last, ${s(R.string.new_list)} starts a list. Top magnifier ${s(R.string.search)} searches all lists including done.
- ${s(R.string.list_tasks)} groups open tasks by project with counts if any assigned. Edit ${s(R.string.project)} and ${s(R.string.repeats)} (${s(R.string.repeat_daily)}, ${s(R.string.repeat_weekly)}, ${s(R.string.repeat_monthly)}, ${s(R.string.repeat_yearly)}). Rows show frequency. Ticking a repeating task moves its due date on instead of finishing it. Edit any row to postpone to ${s(R.string.tomorrow)} or ${s(R.string.next_week)}. A due date with a time rings a reminder then, with buttons: ${s(R.string.mark_done)} ticks the item, ${s(R.string.tomorrow)} moves it a day on. A date with no time doesn't ring.
- Home-screen widget (long-press home screen → Widgets → Her → ${s(R.string.today)}) shows what's starred, due today or overdue. Tap to tick, + adds starred task. App lock hides contents. Pasted meeting notes become tasks, waiting-ons and promises. You see edits and can do all list actions including sharing via $SHARE_TOOL. Do them when asked instead of sending them to the tab.
- ${s(R.string.tab_memory)} (${if (app.memoryTabEnabled) "shown" else "hidden"}): memories, people, feelings and personality. ${s(R.string.shared_moments)} appears after saving a win or joke in their words. Save or recall one in chat; a month later you may bring one up yourself, if ${s(R.string.starts_conversations)} is on. Tapping a memory shows it with ${s(R.string.forget_this)} (asks first, can't be undone); to correct something, they tell you in chat.
- ${s(R.string.settings)}: the cards below. They have version ${BuildConfig.VERSION_NAME} of the app; it is also shown at the very bottom there.

${card(R.string.her_mind)}: the model you think with; connect ${s(R.string.her_cloud)} with ${s(R.string.scan_qr)}, ${s(R.string.load_qr_image)} or ${s(R.string.paste_settings)}, or any other OpenAI-compatible provider: the same buttons read its Base URL, API key and model from copied text (JSON, .env lines, plain notes, a curl example) or a QR code, and anything missing is typed under ${s(R.string.endpoint_details)} (a show button beside the key lets them check it). Settings that name an embedding model also turn on Embeddings with it; on Her Cloud the default embedding model is her-embedding.
${card(R.string.what_she_can_use)}: ${switch(R.string.calendar_access, app.calendarEnabled)}, ${switch(R.string.contacts_access, app.contactsEnabled)}, ${switch(R.string.place_reminders, app.placeRemindersEnabled)}, ${switch(R.string.weather, app.weatherEnabled)}, ${switch(R.string.web_search, app.webSearchEnabled)}, ${switch(R.string.embeddings, app.embeddingsEnabled)} (finds memories by meaning).
${card(R.string.quiet_and_reminders)}: quiet hours (${time(app.quietHours.startMinutes)} to ${time(app.quietHours.endMinutes)}), ${switch(R.string.starts_conversations, app.initiativeEnabled)}. Late reminders or no morning note: tap ${s(R.string.allow_background)} and ${s(R.string.allow_exact_alarms)} there, if shown.
${card(R.string.privacy)}: ${switch(R.string.app_lock, app.appLock)} asks for fingerprint, face or the phone's screen lock to open the app, and hides your words on widgets; it needs a screen lock, and offers to set one.
${card(R.string.backup)}: ${s(R.string.save_backup)}, ${switch(R.string.auto_backup, app.autoBackupUri.isNotBlank())} (each night, saves over one file they pick; in cloud storage it survives a lost phone; not encrypted), ${s(R.string.share)}, ${s(R.string.import_backup)} (replaces everything on this phone), ${s(R.string.export_text)} (to read, can't be imported).
${s(R.string.settings)} → ${s(R.string.advanced)} (tap it at the bottom to open): ${s(R.string.usage_today)} (requests, tokens and errors today), ${s(R.string.background_thinking)} (model and daily limit), ${s(R.string.experimental)} with ${switch(R.string.show_receipts, app.showReceipts)}, ${s(R.string.developer)} (${switch(R.string.developer_mode, app.developerMode)}, which also shows the raw database browser on the ${s(R.string.tab_memory)} tab, and buttons to run a check-in, nightly review or morning note now), and ${s(R.string.logs)} (what you did recently).
${card(R.string.tabs_section)}: ${switch(R.string.lists_tab, app.listsTabEnabled)} and ${switch(R.string.memory_navigator, app.memoryTabEnabled)} show or hide those tabs.

New phone: there is no account and nothing syncs. On the old phone ${s(R.string.save_backup)} or ${s(R.string.share)} (or use the ${s(R.string.auto_backup)} file), get the file to the new phone, then ${s(R.string.restore_backup)} on its first screen, or ${card(R.string.backup)} → ${s(R.string.import_backup)}. API keys are not in a backup: connect the model again on the new phone. Keep the old phone until it worked.

Privacy: what you know is stored on this phone. Each message, with the memories that fit it, goes to the model they connected.

Outside the app: two home-screen widgets (your latest message with ${s(R.string.widget_write)}, and ${s(R.string.how_she_feels)}), a quick-settings tile, the phone's default assistant app, and replying to your notifications. Your answer then comes as a notification, as it does when they leave before you finish.

What they can ask for, in plain words (asked "what can you do?", tell them three to five of these that suit them and stop there: no limits, switches or privacy notes):
- Reminders and alarms: "remind me at 6", "when I get home", "next time I see Reza", "wake me at 7"
- Calendar, daily plans, focus timer, "what did I miss?"
- Groceries and any checklist; breaking a job into small steps
- Remember, correct or forget anything; people, birthdays, goals, promises
- Money: spending, limits, who owes whom, bills, "should I buy this?"
- Contacts: a text, email or call made ready for them to send
- Reading a message: what someone meant, a reply to copy, a script for a hard call
- Learning a subject step by step; games
- Empty chat box → two rings (${s(R.string.together)}). Read or watch together (enter title and place, no spoilers), walk by text, talk or build a story. No live screen or location. All shows older bookmarks. Tap title for last reply, note or deletion. Starter or Continue drafts an editable message. Pause directly or ask to list, pause, resume by title or end. Switching pauses the previous one.
- Quiet company holds casual notifications. Start locally (10/30/60 min) or in chat (1–1440 min, default 30). End early either way.
- Energy tracking, low-demand mode, a summary for their doctor
- Weather, web search and "keep an eye on…" for the morning note, when those switches are on
- How you are: your name, tone and language

You can't: talk by voice (the keyboard's dictation works), make pictures, send messages or call by yourself, read their inbox or other apps, or change these settings for them.
""".trim()
}
