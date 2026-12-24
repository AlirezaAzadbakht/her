# Background work

`app/src/main/java/com/her/work/Workers.kt`. `HerApplication` calls `scheduler.enqueueAll()` at process start. `BootReceiver` re-enqueues after `BOOT_COMPLETED`. Settings changes also call `enqueueAll()` so a quiet-hours edit can move the briefing.

`BackgroundRunPolicy` decides whether a wakeup should run, skip, or defer. Manual developer buttons (`runHourlyNow()`, `runNightlyNow()`) bypass quiet-hours and low-battery gates.

## Schedule

| Worker | Unique name | When | Constraints |
|--------|-------------|------|-------------|
| `HourlyWorker` | `her-hourly` | Periodic, every 1 hour | Network + battery not low |
| `NightlyWorker` | `her-nightly` | One-shot at **03:00** local; reschedules the next night when it finishes | Network |
| `BriefingWorker` | `her-briefing` | One-shot at **quiet-hours end** (default 08:00); reschedules the next morning | Network |
| `OutboxWorker` | `her-outbox` | One-shot when `PENDING` user rows exist | Network |

Nightly and briefing are **not** 24-hour periodic work. A one-shot delayed to the wall clock keeps the 50-call nightly pass at night. After success, skip, or LLM failure the worker appends the next occurrence. A worker WorkManager stopped (network lost, time limit) appends nothing, because the same request runs again; an appended run's delay only starts when it is unblocked, so an extra one would fire at the wrong hour. `enqueueAll()` / boot restore a missing next run without resetting an already-pending one.

A schedule fingerprint (`hourly:1h|nightly:03:00|briefing:{quietEnd}|v3`) is stored in app settings. Periodic work uses `UPDATE` only when that fingerprint changes; otherwise `KEEP`, so opening the app does not push the next hourly out by another hour. Bumping the version also rebuilds the nightly and briefing chains once.

## Policy

| Pass | Skip | Defer (`Result.retry`) | Run |
|------|------|------------------------|-----|
| Hourly | LLM not configured; last **success** &lt; 20 minutes; battery ≤15% and not charging; quiet hours (default); **nothing new** (see below) | — | Otherwise. Orchestrator uses CATCH_UP if the last success was &gt; 3 hours ago (including after a quiet night). |
| Nightly | Already completed today; LLM not configured; no user message since the last nightly run | Battery ≤15% and not charging | Otherwise. Nightly does **not** require charging. |
| Briefing | Already generated today; LLM not configured; battery ≤15% and not charging; no user message for 7 days, or for 3 days when nothing is on today | — | Otherwise |

A nightly or briefing pass that fails because the model is busy, down, or unreachable returns `Result.retry()` once (`BackgroundRunPolicy.retryAfterFailure`), so WorkManager runs it again after its backoff. Any other failure, a second failure, and every hourly failure return `Result.success()` and wait for the next scheduled slot. Nightly also retries on critically low battery. `OutboxWorker` retries a failed send unless the failure is one only they can fix (`BackgroundRunPolicy.NEEDS_THEM`: out of credit, refused key, bad settings); then the message stays pending until a settings change (`enqueueAll()`) or their next message sends it. In a turn, `callWithRetry` does not retry an `UnknownHostException`.

Hourly stamps `lastHourlyRunAt` only after a successful pass.

### Nothing new, no model call

The content checks live in `AgentOrchestrator` behind `gated = true`, which the scheduled workers and the scenario harness pass. Manual runs and the developer buttons always reach the model.

Before an hourly model call, `ContextBuilder.triggers()` lists what a pass could speak about, without the model: open tasks and commitments due today or overdue, events starting within 2 hours, important dates today or tomorrow, a "next time with" reminder whose person is on the calendar in the next day, agent-queue items that came due, and their latest message. Each key carries its time (`due:<id>:<dueAt>:overdue`, `msg:<id>`, …). The model runs only when a key is not in `lastHourlyTriggers`, the set the last successful pass saw. So an ignored overdue task gets one nudge, not one an hour, and a moved deadline counts as new. A deadline at local midnight has no clock time (`BackgroundRunPolicy.isDateOnly`), so it is due today all day and turns overdue the next day. The agent queue's `dueAt` is her way to wake herself later.

When she may start a conversation, the hourly pass also adds one `reach:<opening>:<date>` key per opening, so a quiet hour wakes the model once per opening per day. See [Initiative](Initiative.md).

The briefing reuses `triggers()` up to midnight, without queue items and messages, to decide whether today has anything on it. An open agent queue item that starts `Identity.MORNING_NOTE` ("Tell them in the morning:") and is due by midnight also counts: chat files "tell me in your morning note on Friday" there, and the briefing says it and completes it. A user who comes back is back on their next message; nothing else is stored.

Settings → Her mind → **Background model** runs hourly, nightly and briefing on a different model (for example a smaller one). Blank uses the chat model.

Settings → Her mind → **Daily background token limit** stops gated passes for the rest of the day once `api_usage.backgroundTokens` (input plus output of hourly, nightly and briefing calls) reaches it. It is checked before a pass, so one pass can go over by its own size. The Today card shows background tokens and the share of input tokens the provider served from cache.

Notifications swiped away without a reply are counted in `swipedNudges`. From two, the bundle says "Their last N notifications were swiped away without a reply.", and the hourly prompt tells her to speak only for something due within the hour. Any message from them resets the count. A swipe on a message she started also makes her wistful, so she waits before writing again ([Initiative](Initiative.md)).

## Quiet hours

Default **23:30–08:00** (`QuietHours` in `Core.kt`). Overnight window: a time is “inside” if it is after start **or** before end.

Hourly LLM passes skip quiet hours unless Settings → **Hourly during quiet hours** is on. Nightly still consolidates at 03:00. The first daytime hourly (and the morning briefing) cover the overnight gap.

`NotificationPolicy`:

- Non-urgent notifications are suppressed during quiet hours
- Duplicate key cooldown: 45 minutes
- Gap between non-urgent notifications: 20 minutes
- Hourly and catch-up also drop a near-duplicate of anything she said in the last 12 hours, a chat reply included (`lexicalOverlap` ≥ 0.5). `send_user_message` checks this before it writes the row, so an echo never reaches the chat. Chat and the morning briefing are not held to that guard.

## What background passes may change

Hourly, catch-up, briefing and nightly passes never write the person's own records: tasks, commitments, reminders and alarms, lists, people, projects, goals, routines, important dates, recurring responsibilities, calendar events, expenses, focus sessions and daily plans (`USER_RECORD_WRITES` in `ToolRegistry.kt`). Those tools are not offered to them and are refused if called. They keep their own working records: memory, understanding, episodes, wonderings, feelings, open loops, the agent queue, and proactive messages. A question about one of the person's records becomes a wondering, asked in conversation.

A gated hourly or catch-up pass skips while the person wrote in the last 15 minutes (`BackgroundRunPolicy.inConversation`), so a rundown never lands between two replies. A gated briefing that would start more than 3 hours after quiet hours end is skipped (`briefingTooLate`). A background message in Persian that opens with paragraphs holding no Persian has those dropped as working notes (`AgentOrchestrator.dropLeadingReasoning`).

On the first day of the week (`WeekFields` for the device locale: Saturday in Iran, Monday in most of Europe, Sunday in the US) the briefing prompt gains `Identity.WEEKLY_REVIEW_PROMPT`, so the same note also looks back at last week through `get_situation_briefing`. There is no separate worker or notification. Scenarios leave it off unless `settings.weeklyReviewDay` names a day.

With **Web search** on, the briefing prompt also gains `Identity.BRIEFING_WATCH_PROMPT` and the first three active items on the `watch` list (`Identity.WATCH_LIST`). She runs `web_search` once for each and adds a sentence only for a topic with news since yesterday. Chat files "keep an eye on the dollar rate" there with `add_grocery`, which notes in its result when Web search is off. Three topics keep the briefing inside its 8 calls.

The morning briefing is scheduled at the **end** of quiet hours, not at a fixed 8:00 if the user changed the window.

## Foreground and battery exemption

Hourly, nightly, and briefing call `setForeground()` on a low-importance **Background work** channel so a long LLM pass is not killed at WorkManager’s ~10 minute limit. They do it through `onPassStart`, once a pass holds the run lock and will call the model, so a skipped or waiting pass shows nothing. All three share one notification id, so overlapping passes are one row. A pass waiting its turn can be stopped at that limit; WorkManager runs it again. Manifest: `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_DATA_SYNC`.

Settings, under quiet hours: if the app is still battery-optimized, **Allow background work** opens `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`. This is user-initiated so OEM savers do not silently defer hourly/nightly. There is no first-launch prompt.

## Budgets

See [Agent](Agent.md). Hourly ≤ 10 LLM calls, nightly ≤ 50, briefing ≤ 8. Chat uses the settings limit (default 12).

## Notifications

`app/src/main/java/com/her/notify/Notifications.kt`. Hourly’s default is silence. A user-facing message from an autonomous pass is the exception, not the loop.

Actions on a notification:

- **Reply**: inline text. The reply is enqueued as a user message and the outbox worker runs it as a normal chat turn.
- **Later**: queues an agent follow-up for tomorrow that quotes the notification text.
- **❤️**: reacts to that message without opening the app or starting a reply. See [Reactions](Emotional-understanding.md#reactions).
- Tapping the notification itself opens the app.

Her answer to a message comes as a notification too when they can't see her screen (`herOnScreen()`): after **Reply**, after a note from the widget, or when they leave while she is answering. `Notifier.showAnswer` posts it with **Reply** and ❤️ only. Swiping it away is not counted in `swipedNudges`. It ignores quiet hours, since they wrote first.

When they leave mid-answer, `MainActivity.onStop` queues `OutboxWorker`. It waits on the run lock, so it finds nothing to do when the app finishes the answer itself, and answers instead if Android closes the app first. **Stop** calls `AgentOrchestrator.stopAnswering()`, which ends the answer whoever asked for it: the screen, that job, or the app catching up on waiting messages as it opens.

The morning briefing posts on its own **Morning briefing** channel, so hourly nudges can be muted in system settings without losing it. Alarms she rings use **Alarms**, and a running pomodoro uses **Focus**; see [Agent](Agent.md#focus-pomodoro).

`NotificationActions.decide` holds that logic so it is unit-tested without Android. The hourly quiet-hours check uses the profile timezone, like the rest of the agent.

Any autonomous text that reaches the phone is also saved as her latest assistant message, so the screen shows what the notification said.

## Reminders

Clock reminders do not wait for WorkManager. `app/src/main/java/com/her/reminders/Reminders.kt`:

- `AndroidReminderAlarms` arms one `AlarmManager` alarm per reminder: `setExactAndAllowWhileIdle`, or `setWindow` with 10 minutes of slack when Android 12+ has not granted exact alarms. Settings shows **Allow exact reminders** until it is granted.
- `ReminderReceiver` runs `ReminderDelivery.fireDue()` and re-arms. Reminder notifications use their own high-importance **Reminders** channel. Each reminder gets its own notification id, and they ring during quiet hours because the user picked the time. **Done** closes the task or commitment an "only if still open" reminder waited on; **Snooze 10 min** rings the same words again as a one-off. Neither calls the model.
- Place reminders use `LocationManager.addProximityAlert` per reminder (PendingIntent data `her-place://<id>`). Android watches the area itself, and `ReminderReceiver` fires the reminder only on the entering event.
- While location is switched off, Android's geofence manager stops requesting positions and marks the alerts inactive, then picks them back up when location is on, so there's nothing for Her to do and no battery use. `PROVIDERS_CHANGED` can't be used for this anyway: Android doesn't deliver it to manifest receivers. Settings re-arms when the **Place reminders** toggle or a location permission changes, and every app start and Settings resume re-arms too.
- `BootReceiver` re-arms on `BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`, `TIME_SET`, `TIMEZONE_CHANGED`, and `SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED`. `HerApplication` re-arms at process start, which includes the restart after importing a backup.
- `HourlyWorker` fires anything overdue before its own policy check, so a reminder the system delayed still rings on the next hourly wakeup.

## Personalized support

Companion check-ins use the same hourly/background runners with additional application gates for opt-in, timing, quiet hours, recent interaction, sensitivity, dismissals and frequency. They reserve stable notice IDs and recheck before delivery. Ordinary reminders are unchanged. See [Ongoing support](Ongoing-support.md).
