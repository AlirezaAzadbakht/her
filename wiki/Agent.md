# Agent

The model never talks to SQL. It sees a system prompt, a structured context bundle, recent messages, and a tool list. It proposes function calls. The app runs them.

## Loop

`AgentOrchestrator` in `app/src/main/java/com/her/agent/runner/Runners.kt`:

1. `ContextBuilder` assembles messages.
2. `LlmClient` POSTs to `{baseUrl}/chat/completions` with OpenAI-style `tools` and `tool_choice: auto`. Chat turns stream (`stream=true`); hourly / nightly / briefing stay blocking. User lines are stored as `PENDING` and `processOutbox()` joins the whole batch into one turn. `web_search` and `fetch_url` are omitted from the tool list unless Settings → Web search is on; `web_search` then makes a separate, tool-free completion with `web_search_options`.
3. Each tool call is validated and executed by `ToolRegistry`. A field the tool does not declare is an error naming the fields it takes, so nothing is dropped behind an ok. The context shows ids only for their latest messages (the whole pending batch, at least three), so a `sourceMessageId` that is not one of their real messages is read in chat as the newest message the turn is answering, and dropped in a background run. Identical calls in the same turn are not run twice; a call that failed twice is refused; a round is capped at 8 calls. The calls in a round run in order, except `web_search`, `fetch_url` and `get_weather`, which wait on the network and so run together; their results still go back in order. (A prompt rule asking for every independent call in one round was tried and dropped: it saved no calls and catch-up replies got worse.) Older tool payloads are stubbed once the in-turn prompt grows past ~80k characters.
4. Tool results go back into the thread.
5. Repeat until the model stops calling tools or the **call budget** is exhausted. A limit of 1 withholds tools so the turn still ends with a reply.
6. Only the final message, the one with no tool calls, reaches the person. Text beside a tool call is the model's working notes and is dropped. In chat the quiet saves (`remember`, `update_user_understanding`, `update_user_profile`) take an extra `reply` field: when they are a round's only calls and all succeed, it goes out as the reply and there is no second call. The orchestrator takes the field off before the tool runs. A reply that is blank, a stock refusal, or has no Persian in answer to a Persian message is not used, and the turn goes on as usual. (Asking for the reply as text beside the call was tried first: the model left it blank every time.) A chat or briefing turn that ends blank gets one more call with tools withheld; an hourly pass that ends blank stays silent. A message containing `NO_NOTIFICATION` counts as silence.

Chat, hourly, nightly, and briefing share one lock. A chat message waiting for it makes a background run stop before its next call (run status `CANCELLED`), so the message waits for at most one background call. A run that already has a nudge to deliver finishes first. A stopped hourly runs again next period; nightly and briefing retry shortly. A pending user batch that already wrote rows (then failed) is told what was already done on retry, and those writes are not repeated. The composer Stop control cancels the in-flight HTTP call.

The orchestrator logs prompt sizes, retrieved memory ids, per-call token usage (kind `usage`, including prompt tokens the provider served from cache), the shape of each response (kind `llm`: its size, how many characters of text and how many tool calls, never the text itself), and tool I/O to `debug_events`, and token usage per run type to `api_usage`. A round with both text and tool calls is the model writing notes beside a tool call.

## Context

`ContextBuilder` (`app/src/main/java/com/her/agent/prompt/ContextBuilder.kt`) builds:

1. The instructions. A chat turn gets `Identity.CORE_PROMPT` + `CHAT_PROMPT` (getting to know them, what to save where, calendar and reminder rules, checklists, support), the part of `CompanionInstructions` about explaining, correcting and forgetting what she knows, and `EMOTIONAL_INSTRUCTIONS`. The rules for [tool groups](#tool-groups) come only with an open group. A background pass has no message to answer, so it gets the core, `REVIEW_PROMPT`, and only the study-nudge and check-in bullets of the learning and companion blocks (`AUTONOMOUS`): about a third of the size, and nothing that tells it to save what they share from old history.
2. A bundle, ordered so the slow-changing part forms a stable prefix that providers can cache:
   - Stable: profile, **About them** (active `user_understandings`, always, cap 16), web-search flag, people, projects, goals, routines, dates, **Recent days** (the `digest` note)
   - Volatile: now, when their last message was sent, retrieved memories (cap 12), **tasks as `id \| title [status]`**, commitments, open loops, groceries and each other named list under its own heading, internal / system calendar (7-day window; live sources stay visible even when empty), agent state and queue
3. The run's task (hourly / nightly / briefing prompt, and on a retry what was already done), after the bundle and right before the conversation, so it is the last thing read before deciding.
4. Recent chat: up to 24 messages (8 for hourly / catch-up), newest first until 12,000 characters. The newest message always goes whole; the four newest are never clipped, older ones are cut to 1,200 characters. What falls out is covered by the digest note and `search_chat_history`. Two or more messages she sent on her own since their last message (nudges, the briefing, reminders, focus notices) go in as one system note at the end, with when each was sent, so a background pass doesn't end on a pile of her own turns. Assistant lines include a compact receipt such as `[saved tasks 7f3a "task: Call Sara"]` so a follow-up can name the row.

Task lines include ids so `update_task` can target a row. Titles alone used to fail when the model invented a status like `cancelled`.

The nightly review is three model turns (`Identity.NIGHTLY_PHASES`): the wondering review, the emotional review, then consolidation and the digest. Each has its own call budget, so a long review cannot use the calls the digest needs. `AppSettings.nightlyProgress` records the steps finished today; a pass that failed or yielded to chat partway starts again at the step that stopped. The nightly pass rewrites one `update_agent_state(kind="digest")` note about the last several days: decisions, what she did, threads to pick up. `update_agent_state` upserts by kind for `digest`, and the bundle always shows it, so a decision survives after it scrolls out of the 24-message window.

## Retrieval

`HybridRanker` runs FTS4 first. `ftsQuery` in `Core.kt` turns a sentence into `word* OR word* …` (up to 8 words, stopwords dropped, English and Persian), so any shared word can match. Tokens are Unicode-aware and normalized: Arabic ي/ك fold to Persian ی/ک, diacritics and tatweel are dropped, ZWNJ splits words, and Persian/Arabic digits become ASCII. The same `tokenize` feeds the lexical-overlap score. Expired short-term memories are excluded from FTS hits, and the nightly soft-deletes them once it finishes (`expireShortTermMemories`; expiry is not forgetting, so nothing derived from them is touched). `update_memory` can set `expiresAt`, including "now".

When Settings → **Embeddings** is on, `OpenAiEmbeddingProvider` calls `{baseUrl}/embeddings` with the configured embedding model, using the same key as chat. The model comes from `embeddingModelFor(baseUrl, chosen)` in `Stores.kt`: the default is `text-embedding-3-small`, except on Her Cloud (`*.her-project.ir`), where a blank or default choice means `her-embedding`. Her Cloud never served the old default, and codes and gift cards made before they named an embedding model rely on this. The ranker then scores a wider pool: FTS hits plus up to 200 active memories of each type. For those it blends cosine similarity into the semantic part of the score (35% lexical, 65% cosine). Vectors are cached in the device-local `memory_embeddings` table, keyed by memory id, model, and a content hash. Up to 64 missing ones are embedded per search, in the same request as the query. Any embeddings failure is logged and the search falls back to lexical ranking.

A background pass is cued by what they wrote over the last day, or their last three messages when they have been quiet, never by her own recent nudges. Chat retrieval is cued by the current message and, at 0.6 weight, by the two messages before it, so a short follow-up keeps the topic. The 0.10 association term spreads one hop from the top three hits and from people named in the message. It reaches memories saved from the same message, memories linked through `derivedFrom` in either direction, and the other end of any `relate_memories` row. Associated memories outside the FTS pool are pulled in. Visibility is checked again after any embedding request, so a forget that lands mid-search still wins.

A long-term memory gets stronger when the person brings it up: if at least half its words appear in a chat message that retrieved it, `lastConfirmedAt` is set, at most once a day. Recency uses the later of `updatedAt` and `lastConfirmedAt`. Her reading a memory, and background passes, never strengthen it. The confirmation is a device-local column update with no version bump.

## Write receipts

Each successful user-visible write in a turn becomes a `Receipt` (`app/src/main/java/com/her/agent/runner/Receipts.kt`), stored in the assistant message's `metadataJson`. Private bookkeeping (agent state, queue, `update_user_understanding`) is not announced. Records she just created are undoable through `ToolRegistry.undo(entityType, id)`. Updates and upserts of existing rows (`add_grocery` on an item already listed, `update_person`) are shown but not undoable.

Named lists (any list but `groceries`) are the exception. Their tools return an `undo` array (each item's state before, and the version her change left), which is kept on the receipt and dropped from what the model reads. All of a reply's edits to one list merge into one `lists` receipt. `ToolRegistry.undoList` restores an item only if its version still matches, so a later tap or reply wins. Any named list a reply touched (or any list, groceries too, that `show_list` or `get_groceries` read) is named in the message metadata's `lists`, and the UI shows it under that reply.

Until a message is answered, the results of its tool calls are kept in that message's `metadataJson` (`TurnWrites`), so a retry doesn't repeat them. They are dropped once she has answered, or they would outlive a memory or bookmark deleted later. Each night `pruneLogs` drops them from every other message that can't be retried: one they stopped, one answered by 0.3.6 or earlier, or one that came back with an old backup.

## Call budgets

| Run | Max LLM calls | Extra rules |
|-----|---------------|-------------|
| Chat | `chatToolCallLimit` (default 12, min 1) | User-driven |
| Hourly / catch-up | 10 | Skip if last **successful** hourly was &lt; 20 minutes ago; catch-up if the gap is &gt; 3 hours. Quiet hours skip the LLM pass unless the Settings toggle is on. A scheduled pass skips when nothing new came due ([Background work](Background-work.md#nothing-new-no-model-call)). |
| Nightly | 50 | Once per calendar day; a scheduled pass skips when they have not written since the last one. Runs as three steps with their own budgets (wondering 12, emotional 14, consolidation and digest 24); a pass that stops partway resumes at the next step |
| Briefing | 8 | Once per calendar day; a scheduled pass skips after 7 quiet days, or 3 when today is empty |

## Tools

`ToolRegistry` (`app/src/main/java/com/her/agent/tools/ToolRegistry.kt`) validates and runs calls and owns undo. Each group registers itself from its own file in that package: `MemoryTools.kt`, `EntityTools.kt`, `AgentTools.kt`, `CalendarTools.kt`, `MessagingTools.kt`. Schema helpers (`objSchema`, `enumField`, `oneOf`) live in `ToolSchema.kt`. Groups:

- Time and memory: `get_current_time`, `search_memory`, `remember`, `update_memory`, `forget_memory`, `search_chat_history`, `relate_memories`
- `query_records`: one read-only `SELECT`/`WITH` over the record tables in `SqlBrowser.RECORD_TABLES` (tasks, goals, groceries, expenses…) for counting and grouping; called without `sql` it lists their columns. Memories, chat, feelings and internals are refused, so forgetting still holds.
- People and projects: `get_person`, `search_people`, `update_person`, `get_project`, `search_projects`, `update_project`
- Goals / tasks / commitments / open loops: get / create / update (plus `close_open_loop`)
- Routines, important dates, recurring responsibilities
- Groceries and named lists: `get_groceries`, `add_grocery`, `update_grocery`, `remove_grocery`, `tick_all`. Each takes an optional `list` (trimmed and lowercased; omitted means `groceries`), so a packing list or books to read live in the same table under their own name. `update_grocery` with `list` moves an item; `name` renames it, `notes` notes it ("leave alone"), and `position` (1 = first; 0 or empty is ignored) reorders it without bumping the other items' versions. `remove_list` drops a whole named list, `clear_done` drops its ticked items (or, with `list="tasks"`, the finished tasks), `rename_list` renames it, and `tick_all untick=true` resets one; all of them skip items tapped this turn, and on a named list return `undo`. Groceries themselves are never dropped as a list, since **Buy again?** learns from them. Named lists are checklists: `add_list_items(list, items[], replace?)` creates one or adds several steps in order (names already on it are skipped, so a retry adds nothing), and with `replace` it puts the steps in that item's place (a repeat returns `alreadyReplaced`). `show_list` shows one under the reply; for groceries it returns and shows only items still to buy. The context lists a named list in order as `id | [x] text` or `id | [ ] text`, ticks made by hand included; when it doesn't fit, open items are kept over ticked ones. A list fully ticked over a day ago is only named, under `Finished lists`. Every list write goes through `writeListItem` (EntityTools): an item ticked by hand after the turn started (`userEditedAt >= ToolRegistry.turnStartedAt`) refuses her change (`tick_all` skips it and lists it in `skipped`), a dropped item is deleted, and the undo entry records name, status, notes, list and quantity. `add_grocery` with a name already on the list, ticked or not, reopens that item instead of copying it
- Agent internals: `get_agent_state`, `update_agent_state`, queue add / update / complete
- `update_user_profile`, `update_user_understanding`
- Calendar get / create / update / delete (`get_calendar_events` takes `from` / `to` / `days` for any slice and returns internal and system events)
- `web_search`, `fetch_url` (reads one public `http`/`https` page as text; refuses private and local addresses; both are offered only when Settings → Web search is on), `send_user_message`
- Reminders and alarms (`ReminderTools.kt`): `set_reminder`, `get_reminders`, `update_reminder`, `cancel_reminder`, `complete_reminder`, `set_alarm`
- Focus (`FocusTools.kt`): `start_focus`, `stop_focus`
- Contacts (`ContactTools.kt`): `search_contacts`, read-only, offered only when Settings → What she can use → **Contacts access** is on and `READ_CONTACTS` is granted. It returns at most 8 matches with phones, emails and birthday; keeping a birthday is still `update_person`. `compose_message(to, text)` opens the messaging app (`ACTION_SENDTO smsto:`) with the text filled in; they press send. `to` is a number (works with contacts off) or a name: an exact name match wins, and when several contacts or numbers fit it returns `ok:false` with `candidates` so she asks. It needs Her on screen, like `set_alarm` through the clock app. `share_text(text, subject?)` opens the share sheet (`ACTION_SEND` text/plain in a chooser) for WhatsApp, Telegram, email or any app; they pick the app and person and press send. It also needs Her on screen and works without contacts access. Three more open the phone's own app filled in, and they press the button there: `call_contact(to)` opens the dialer (`ACTION_DIAL tel:`, no call permission); `compose_email(to, subject?, text)` opens the email app (`ACTION_SENDTO mailto:` with the address, subject and text); `save_contact(name, phone?, email?, company?, title?)` opens the new-contact screen (`ContactsContract.Intents.Insert`, no write permission), for a business card they shared. `call_contact` and `compose_email` resolve a name like `compose_message` does (`reachOne`): an address or number written out works with contacts off, an exact name wins, and several that fit come back as `candidates`. All of them need Her on screen.
- Games (`GameTools.kt`): `hangman(word | guess)` holds the word and works out the board itself; chat only. Other games keep their secret in `update_agent_state(kind="game")`, which upserts one note by kind, like `digest`. See [Games](Games.md).
- App guide (`AppGuide.kt`): `get_app_guide`, chat only. Returns what Her knows about her own app: how to send her things, screens, settings with their on/off state, backup, privacy and what to ask for. Labels come from the string resources, so they match the phone's language. Update it with every feature or settings change.
- Money (`MoneyTools.kt`): `log_expense`, `get_expenses`. Rows live in the `expenses` table; totals are per currency and never mixed. `log_expense` is undoable from its receipt.

### Tool groups

Most messages never need the money, support, learning, games, together or focus tools, so a chat turn starts without them. `ToolGroup` (`ToolGroups.kt`) names each group's tools and the rules that go with them. The system prompt only says what each closed group covers. `open_tools(group)` offers the group's tools from the next round and adds its rules as a system message beside her other instructions, which costs one extra model call. (The rules are not in the tool result: those are cut at 8,000 characters and dropped from long turns.)

A group is open from the start of a turn when:

- something in it is going on: an `ACTIVE` learning path, a game note, a running focus timer, an active shared activity or quiet company
- she opened it within the last 30 minutes, so "and 50 for coffee" needs no second opening
- the turn is a retry of a message that had already opened it

Background passes keep all the tools they had. A call to a tool in a closed group still runs, since older turns in the conversation may have taught her its name.

To put a tool in a group, add its name to the group's `tools` and its rules to `rules`, and take both out of `CHAT_PROMPT`. `ToolGroupsTest` fails when the always-on rules name a tool that isn't there.

## Reminders and alarms

`set_reminder` takes exactly one trigger:

| Trigger | Argument | How it fires |
|---------|----------|--------------|
| `TIME` | `when` (must include a time of day, must be in the future) | `AndroidReminderAlarms` arms an exact `AlarmManager` alarm (a 10-minute window when exact alarms are not allowed). `ReminderReceiver` calls `ReminderDelivery.fireDue()`, which saves the message as her latest assistant message and then posts a high-importance notification that ignores quiet hours. No LLM call. |
| `PERSON` | `personName` (found or created in `people`) | Waits in the context bundle's **Reminders** section. When that person is in a calendar event in the next 24 hours, the line says so, so an hourly pass can nudge. When they mention being with the person, she brings it up and calls `complete_reminder`. |
| `PLACE` | `place` | Fires on arrival once the place is saved with `save_place`. `rearmAll` looks the name up in `places` (case-insensitive) and `AndroidReminderAlarms.armPlace` registers `LocationManager.addProximityAlert` (150 m, no Play Services). Entering sends `ReminderReceiver.ACTION_PLACE`, and `ReminderDelivery.firePlace` delivers it once, like a clock reminder. Until the place is saved, or while place reminders can't run, it waits in context and she can still bring it up and call `complete_reminder`. |

- `save_place(name)`: chat only. Saves the phone's current position under a name ("this is home") and arms every scheduled place reminder for it. It returns `ok:false` with `reason` `disabled`, `location_permission`, `location_off` or `no_fix` instead of pretending. Only place names reach the model (a **Saved places** context section), never coordinates.
- `get_weather()`, offered only when Settings → **Weather** is on (when it is off, a chat turn's context says so, and she uses `web_search` or says where to turn it on): today's and tomorrow's forecast from Open-Meteo (`data/remote/Weather.kt`): conditions, high and low, rain chance, wind and gusts, and the hours rain is likely. Allowed in every pass because it only reads. In chat it takes a fresh coarse fix first (`CurrentLocation.weatherPoint(fresh = true)`). Otherwise it uses the last saved point. It returns `ok:false` with `reason` `disabled`, `location_permission`, `no_fix` or `offline`. The morning briefing gets the same forecast in its prompt (`Identity.BRIEFING_WEATHER_PROMPT`) without a tool call.
- **Phone** context section (`data/device/Phone.kt`): the next alarm when it is within 24 h, and the battery at or below 30% while not charging. It is left out otherwise, so the bundle stays the same most of the day.
- Place alerts are armed only while `placesWatched()`: the **Place reminders** setting is on (the default), and fine and background location are granted. Otherwise `rearmAll` removes them. While location is switched off, Android keeps them inactive and stops polling on its own.
- `onlyIfOpen`: a task or commitment. A due reminder is marked `SKIPPED` without ringing when that record is no longer open.
- `repeat`: `DAILY` / `WEEKLY` / `MONTHLY`, for clock reminders only. A repeating reminder moves to its next time after it rings.
- Only the device that set a reminder arms its alarm; a restored backup carries the device id, so the new phone takes them over. Alarms are re-armed on app start (including after importing a backup), boot, app update, time or timezone change, and exact-alarm permission change. `HourlyWorker` also calls `fireDue()` as a safety net.
- `set_alarm`, when exact alarms are allowed, stores a TIME reminder with `alarm = true`, any day ahead; `days` becomes one WEEKLY alarm per weekday. `AndroidReminderAlarms` arms it with `setAlarmClock`, so it shows in the status bar and gets through Doze on the minute. When it fires, `Notifier.showAlarm` rings on the **Alarms** channel at alarm volume with an insistent sound until **Stop** or **Snooze 10 min**. On a locked phone the notification's full-screen intent opens `AlarmActivity`, which shows the words with **Stop** and **Snooze** and sends the same broadcast as the notification buttons. On Android 14 and later that needs the full-screen-intent permission; without it the heads-up notification rings as before. It is undoable from its receipt like a reminder.
- Without exact alarms, `set_alarm` falls back to `AlarmClock.ACTION_SET_ALARM` in the phone's clock app: a one-off alarm must ring within 24 hours, and only while Her is on screen, because Android silently drops activity starts from the background. From a notification reply or a background pass it fails and says to set a reminder, or to allow exact reminders in Settings.
- `create_calendar_event` on the device calendar adds a 10-minute alert, so the calendar app notifies (and a Google-account calendar syncs the alert to their other devices).
- `set_reminder` is undoable from its receipt, which cancels and disarms it.

## Focus (pomodoro)

`start_focus` runs work and break phases (default 25 / 5 × 4) from `app/src/main/java/com/her/focus/Focus.kt`, with no model calls between phases.

- The session lives in `AppSettings.focus` on this device only. `FocusTimer` arms one alarm per phase (exact when allowed, otherwise `setAndAllowWhileIdle`, and the tool returns `timing: approximate`). `FocusReceiver` handles the alarm and the **Skip** / **Stop** buttons. `BootReceiver` re-arms.
- The **Focus** notification is ongoing, with a countdown chronometer Android ticks itself. It is silent when the session starts and sounds at each phase change with the message she wrote in their language (`breakMessage`, `backMessage`, `doneMessage`), which is also saved as her latest message.
- While a work phase runs, `NotificationPolicy` holds non-urgent nudges ("focusing"). Reminders and alarms still ring.
- When the session ends, or is stopped after at least one finished round, a short-term memory records it ("Focused 3 × 25 min on “Write the report” (Tuesday, September 23).") so she can answer "how much did I focus this week?".
- The context bundle shows the running phase: "Focus: round 2 of 4 on … until 3:40 PM".

An autonomous pass that notifies with plain text (not `send_user_message`) saves that text as an assistant message first. Opening the app from the notification then shows the same words.

`requireTask` and `requireCommitment` resolve by **id or title**. `update_task` and `update_commitment` take `dueAt` to move a deadline without dropping and recreating the row. A date or time that does not parse is an error on every tool that takes one, create and update alike, and nothing is saved. Due dates and goal targets (`parseDeadline`) also accept a whole month: `March 2027` means March 31. Calendar events and reminders need an actual day. Status, scope, source, and facet fields list their allowed values as JSON-Schema `enum`. Status strings still go through `parseEnum` with aliases (`cancelled` → `DROPPED`, `bought` → `PURCHASED`, and so on).

Destructive actions that need confirmation: `forget_memory(everything=true)` (deletes short- and long-term memories and archives the About them rows), `delete_calendar_event` on an external event. A `confirmId` is only valid after a later user message — the model cannot confirm in the same turn. `confirmed: true` is ignored.

Hourly, nightly, catch-up, and briefing do not receive `forget_memory`, `delete_calendar_event`, `update_user_profile`, `ask_wondering`, `compose_message`, `share_text`, `call_contact`, `compose_email`, or `save_contact`. Those tools also refuse if called anyway.

HTTP: the client has a 180s call timeout, cancels when the coroutine is cancelled, retries malformed or empty 200s and truncated streams, and treats a stream without `[DONE]` / `finish_reason` as a failure.

## LLM settings

`LlmSettings.isConfigured` requires a non-blank base URL, API key, and model. `ping()` is the setup health check.

After changing what is sent to the provider, run the briefing and hourly scenarios live as well as chat. Background runs use a different prompt and can behave differently on the same model.
