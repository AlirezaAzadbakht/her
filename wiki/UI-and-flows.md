# UI and flows

`HerApp` moves between four stages with a fade-through: **Loading**, **Names**, **Setup**, and **Main**. On API 31+ the leaving stage also softly blurs. Her presence orb is a shared element (`Modifier.sharedPresence()`), so it glides from one stage's slot to the next instead of cutting.

In Main, a floating glass nav picks the destination (not Navigation Compose routes): `Her`, optionally `Lists` and `Memory`, and `Settings`.
- A glow indicator slides between the labels.
- Each tab change gives a light haptic tick.
- Tabs slide in from the side they sit on.
- The nav tucks away while the keyboard is up.

The Lists tab (`ui/lists/ListsScreen.kt`) is a to-do app over the `tasks` and `groceries` tables: tasks, groceries and each named list.
- A change is saved at once and sends no message; her next turn reads it from context. `userEditedAt` keeps a reply already being written from overwriting a list item.
- A list exists while it has items, so a new one asks for its first item.
- Dates read in Jalali when the app is in Persian, and the date picker shows a Jalali month grid, Saturday first. A due time can be set too.
- The open list's name is the title, with search (`SEARCH`, closed by ✕ or Back to the list before it) and the ⋮ menu beside it. The lists are one `LazyRow` under it that scrolls to the open one, **New list** last.
- Each section is one card drawn row by row: `rowShape(first, last)` rounds only its ends, so the list stays lazy. `key(list)` gives each list its own state, so switching doesn't animate one list's rows over another's.
- It defaults on (`listsTabEnabled`), and can be hidden under Settings → Tabs.

The Memory tab shows what she knows (counts, topics, people), what she has recently learnt and how she feels; a memory can be forgotten from it. In developer mode it also has a read-only SQL navigator under Advanced. It defaults on (`memoryTabEnabled`), and can be hidden under Settings → Tabs.

## Look and motion

The look is warm glow. A deep warm night palette applies in dark mode and a dawn palette in light mode, following the system. Tokens live in `ui/theme/Theme.kt`, including `HerColors` for glow, card fill (`glassFill`, solid), grain, and orb ink.
- **Background:** `AmbientBackground` paints the ground, two slow drifting warm lights, and faint film grain. The grain is an AGSL shader on API 33+ and a tiled noise bitmap below that.
- **Text and corners:** screens take sizes from `MaterialTheme.typography` (headlineMedium for a screen's title, titleSmall for a section's heading, bodyLarge for content, bodySmall under it) and corners from `CardShape` and `ControlShape`. In Lists and Memory wrap them in `ownScriptStyle`, or a passed style loses the per-script direction. No letter spacing: it breaks Persian joins.
- **Icons:** line drawables named `ic_*`, never typed symbols, in `HerIconButton` when they can be tapped.
- **Motion tokens:** every animation uses `ui/theme/Motion.kt`: durations, emphasized easings, and gentle/snappy springs.
- **Reduced motion:** when the system animator scale is 0, `LocalReducedMotion` freezes ambient drift, halos, and orbs on a still frame.
- **Haptics:** `ui/theme/Haptics.kt` names each moment: send (confirm), her first words (soft), tab change and buttons (tick), toggles, and errors (reject).
- **Components:** reusable pieces live in `ui/components/`: `GlassPill`, `HerButton` (label → loading orb → drawn check), `HerTextField` (a filled box whose label and edge warm on focus), `HerSwitch`, `NoteWithDetails`, `SectionCard`, `SectionTitle`, `card()`, `RowDivider`, `ShimmerText`, `SkeletonRows`, and `StaggeredText`.

### Loaders

Loading states are [thinking-orbs](https://github.com/Jakubantalik/Libraries.dev/tree/main/packages/thinking-orbs) by Jakub Antalik (MIT). The engine is transcribed to Kotlin in `ui/orbs/` from its SwiftUI port, and `OrbGoldenTest` checks it against the upstream golden vectors. Details are in `third_party/thinking-orbs/README.md`.

How the orbs work:
- `ThinkingOrb` draws a frame on a `Canvas` in Her's warm ink.
- All orbs share one clock (`ProvideOrbClock`), which only ticks while the app is resumed and some orb is animating.
- `HerPresence` adds a breathing halo, an AGSL shader on API 33+ with a gradient below that.

An orb only shows while real work is in flight. Fast reads get a 150ms grace period, so they never flash a loader.

| Moment | Orb |
|---|---|
| She is thinking, no words yet | `breathing`, large, centre stage |
| Her reply is streaming | `composing`, small, above the reply |
| Idle with a reply shown | `breathing`, small, still |
| You are typing | `listening`, small |
| Loading, before the profile row arrives | `breathing` |
| Name steps and setup | `shaping` |
| Setup "Checking…", Save & test | `connecting`, inside the button |
| Memory tables loading or a query running | skeleton rows / `searching` |
| Offline with messages waiting | `weaving`, in the status chip |

### Splash and icons

- **Splash:** `Theme.Her.Starting` (core-splashscreen) shows an animated dotted ring on API 31+ and a static one below. It holds until the profile row is known, then the icon swells away as the splash fades into the Loading orb.
- **Launcher icon:** an adaptive icon (`mipmap-anydpi/ic_launcher.xml`) with a monochrome layer for themed icons.
- **Notifications:** they use the monochrome `ic_notification` tinted with `her_accent`.

## First run

1. `HerApp` asks **What should I call you?**, then **And what should I be called?** Names go on `UserProfile`. Back on the second question returns to the first; Done on the keyboard continues; names are cut at 40 characters. Each greeting inks in word by word beside the `shaping` orb, and the field eases up once the question has been said.
2. On the first name screen they can instead tap **Restore from a backup** and pick a backup zip (see [Data and backup](Data-and-backup.md#backup)). If the file is checked and staged, the app restarts on the restored data; both names come back, so HerApp skips the rest of this step and opens the API form. A file that isn't a backup, is damaged, or comes from a newer version shows a message on that screen and changes nothing.
3. Then `SetupScreen` until `apiConfiguredOnce` is true, or **Skip for now** sets `setupSkipped`. Skipped, the main UI opens with her greeting; a message waits with a notice pointing to Settings → Her mind, and a successful **Save & test** sends it.
4. Connect a model. `HerCloudConnect` (also in Settings → Her mind) comes first: a large **Scan QR code** card, then **Load QR image** and **Paste settings**, then a **Get credit on Her Cloud** link. Under it, the `Disclosure` row **Use my own API endpoint** folds away the OpenAI-compatible **Base URL**, **API key**, **Model** and **Continue**; it opens when tapped, or by itself when a check fails.
   - The link opens [Her Cloud](https://cloud.her-project.ir/) to buy credit. **Scan QR code** opens the ZXing scanner (it asks for the camera) and **Paste settings** reads the clipboard. **Load QR image** opens the photo picker (no permission needed), reads every QR in the picture with ZXing's `QRCodeMultiReader` (`qrTexts`), and keeps the first that parses, so the Cafe Bazaar link on Her Cloud's cards is skipped. All three go through `LlmSettings.fromText`, which takes Her Cloud's `{base_url, model_name, api_key}` JSON and any other provider's settings: other JSON, `.env` lines, "Base URL: …" notes, or a curl example. Complete settings fill the fields and run `saveAndTest()` at once. With something missing, the fields found are filled, the endpoint row opens, and nothing is saved yet. A newer code may also carry `embedding_model_name`. `saveAndTest()` then sets that as the embedding model and turns Embeddings on. Older codes lack it; on Her Cloud their embedding model falls back to `her-embedding` (see [Agent](Agent.md)). Text with neither a Base URL nor a key shows "I couldn't find model settings there." A check clears either note.
5. `saveAndTest()` writes the credentials, then runs `LlmClient.ping()` (a short chat request with a ~35s timeout) on a background thread. The button becomes a `connecting` orb with a shimmering **Checking…**. On failure, the fields shake, a reject haptic plays, and a plain sentence from `AgentOrchestrator.failureOf` slides in, with the redacted raw error behind **Details**.
6. On success, the button draws a check, the halo flares, `apiConfiguredOnce = true`, and `seedOnboardingIfNeeded()` runs:
   - Assistant: *“Hi, {user}. I'm {her}.”*
   - Agent queue item: learn timezone and what matters — slowly, not as an interview.
   - If chat messages already came back from a backup, this seed is skipped.
7. Her and Settings become available. Memory appears when the experimental flag is on.
8. Nothing is asked up front. Once her first reply to them has landed, `RequestNotificationsAfterFirstReply` asks for notifications (API 33+) once, stored as `runtimePermissionsAsked`.
   - Calendar and contacts are asked when they are switched on under Settings → What she can use. Until then she keeps the internal calendar, and when a request needs contacts she says the switch is off and where it is.

Credentials stay in `SecureSettingsStore` (`her_secure_settings`, EncryptedSharedPreferences). They never go into Room or a backup file.

Optional later, in Settings: Calendar access and Contacts access (each requests permission if needed), web search.

## Her (single utterance)

`HerScreen` is not a chat thread. The user never sees history and cannot scroll through past turns.

- The stage shows **only her latest message**, or the text currently streaming in.
- Replies sit in the middle of the stage (centered lines, vertically centered while they fit).
  - Incoming tokens are revealed one grapheme at a time at a breathing caret, so they land in place instead of arriving as a chunk.
  - The newest dozen graphemes ink in gradually (`RevealTail`), then settle once the reply is whole.
  - Once the reply is taller than the stage, it scrolls and follows the bottom unless the user scrolls up.
- While she thinks (no text yet), a large `breathing` orb fills the centre of the stage. When her first words land, it shrinks into a small orb above the reply and a soft haptic plays.
- When a new turn starts, the previous reply drifts up and fades out.
- Partial text stays on screen during tool rounds. Streamed text is held until Room’s latest assistant row catches up, so the reply does not flash back to the previous message.
- Reactions (`ui/her/Reactions.kt`): double-tapping her finished reply sends ❤️ with a heart that springs up where they tapped, and her orb pulses. It never takes one back.
  - The faint heart under the reply opens a bar of seven emojis; the one they pick stays there as a chip. Tapping the chip opens the bar again, and tapping the marked emoji removes it.
  - Long-press still selects text, and taps on links and checkboxes don't count toward a double-tap. TalkBack uses the button. With animations off, there is no springing heart.
  - What a reaction does is in [Emotional understanding](Emotional-understanding.md#reactions).
- Under her reply, a quiet line (`ReceiptLine`) lists what she saved that turn, such as `added rice to groceries · undo`.
  - Lines rise in one after another.
  - Undo reverses records she just created, strikes the line through, and marks the receipt `undone`.
  - The line hides while she is thinking or streaming.
  - Settings → Advanced → Experimental → **Show what she saved** turns it off.
- When her reply made, changed or showed a named list, the list sits under it as a checklist (`ui/her/Checklist.kt`), inside the reply's scroll, once the reply is whole. Groceries show only when she reads them (`show_list` or `get_groceries`), and only items still to buy or ticked since that reply.
  - Each row is a real checkbox (`toggleable`, role Checkbox, 48dp tall, a ring when focused) whose text is plain, never markdown.
  - Ticked items dim and strike through. The tick draws in and snaps under reduced motion.
  - A tap saves through `HerRepository.setListItemDone` and sends nothing. The rows follow Room, so it updates in place.
  - A failed save leaves the box as it was and shows the notice card; **Try again** saves it again.
  - Her changes to a list undo from the receipt line.
- The composer is a glass pill that warms when focused.
  - The paperclip opens the system file picker (`OpenMultipleDocuments`, `ATTACH_TYPES`); see the share flow below.
  - The send button springs in once there is text or an attachment, and waits while files are being read.
  - In its place while the box is empty and she isn't answering is **Together** (`TogetherButton`): two rings, with a label when there is room, or the minutes left during quiet company. It opens `TogetherSheet` with the current activity, **All** for the rest, starters that put a draft in the box, and the quiet timer. A reply arriving doesn't close the sheet, and what is typed in it survives rotation. See [Shared activities](Shared-activities.md).
  - On send, the text floats up and fades, and a confirm haptic plays.
  - The composer always enqueues; send is never blocked by an in-flight turn.
- **Offline:** messages are stored as `PENDING`, and a status chip reads `offline · N waiting` beside a `weaving` orb. When the network returns, `processOutbox()` sends the whole batch as **one** turn.
- **Send errors:** a glass card above the composer shakes once with a reject haptic while the orb dims. It is never saved to chat or sent to the model.
  - `AgentOrchestrator.failureOf` sorts the failure into a `TurnFailure`, and `failureNotice` words it in English or Persian, following their last message.
  - **Her Cloud** answers no credit, **Settings** answers a refused key or wrong settings, and **Try again** runs `processOutbox()` again. **Details** shows the redacted raw error.
  - The card clears on the next send or when a later attempt works. A successful **Save & test** sends the waiting message.
- History still lives in Room and still feeds `ContextBuilder`. It is simply not displayed.

Assistant replies are markdown (`**bold**`, lists, headings). Parsing and Compose rendering are local:

- `app/src/main/java/com/her/ui/markdown/MarkdownModel.kt`
- `app/src/main/java/com/her/ui/markdown/ConversationMarkdown.kt`

Shared words and links (`ACTION_SEND` with `EXTRA_TEXT`) land in the same conversation via `HerViewModel.consumeShare()`. Files, from the composer's paperclip or the share sheet, go through `HerViewModel.attach()`, one at a time, and collect in `pendingShare` up to `MAX_SHARED` (5). Text and `.docx` files are read on the phone (`DocumentText.kt`, cut at 30,000 characters). For an image, `ImageReader` sends it once to the chat model to write out its text and describe what it shows, since a photo is often a moment to react to rather than a document, and that text becomes the share. PDF pages pass `photo = false` and are read for text only. The image itself is never stored. For a PDF, `PdfPages` renders its pages one at a time with the framework `PdfRenderer` onto white, and `readPages` sends each to `ImageReader` in turn, so scans read too. It reads the first `READ_PDF_PAGES` (10), one model call per page, joins them as `Page k:` blocks and notes any pages left out. The status chip says which page she is on (`HerViewModel.reading`). A PDF that won't open, has a password, or has no pages shows `pdf_unreadable`. Tapping the chip while she reads stops it; afterwards it removes everything attached. The text (`sharedText()`, with a heading per item when there are several) rides in the next user message's `metadataJson.shared`, and `ChatMessage.promptText()` adds it to what the model reads.

## Memory

`SqlNavigatorScreen` reads top to bottom:

- **How she feels:** her projected feeling (`HerViewModel.feeling`) as a big word beside a still orb in the feeling's colour, on the opening card. The second feeling in the blend shows as "and a little …". The cause line is the projection's `note` from `feelingCause()`, which picks the recent emotional event that weighs most toward that feeling (its interpretation, else its quoted evidence) or, for concern, the nearest deadline.
- **At a glance:** at the foot of that card, one wrapping line of counts ("128 memories · 14 insights · …") for active, unforgotten long-term memories, understandings, short-term notes, people and important dates (`SqlBrowser.memoryCounts()`); zero counts are left out.
- **Shared moments:** shown once there is one. The newest three, in their own words and dated by the message they came from (`HerRepository.sharedMoments()`); **Show more** adds thirty at a time. They are left out of Lately and What she knows. Tap one for the full text, with **Forget this**.
- **Lately:** the three newest rows across `long_term_memories`, `short_term_memories`, `user_understandings`, and `important_dates` (`SqlBrowser.recentMemories()`, skipping forgotten and non-active ones); **Show more** extends it to thirty. Each reads Remembered, Noted, Learnt, or Updated, with a relative time, under up to two lines of its text. Tap one for the full text in a bottom sheet, titled by its section; **Forget this** (after a confirmation, no undo) runs `HerRepository.forgetKnowledge`, the same as asking her to forget it. Important dates can't be forgotten here. The tab reads again after each of her replies.
- **Who she is:** her six traits (`HerViewModel.persona`) as a web drawn on a `Canvas`. The dashed outline is the seed from her name, the fill is who she is now, and a caption names any trait she is working on because they asked. See [Personality](Personality.md).
- **What she knows:** long-term memories by `category` and understandings by `facet` (`SqlBrowser.knownTopics()`), as wrapping chips, biggest topic first, each with its count. Tap a chip to open its items below the chips, most important first; tap an item for the full text, with **Forget this**.
- **People she knows:** `people` by last mentioned (`SqlBrowser.people()`), with relationship. Tap one for their notes, preferences and birthday.
- **Advanced** (developer mode only): collapsed each time the tab opens. Opening it reveals a read-only browser over `her.db`:
  - The table list (counted only once Advanced first opens), from `sqlite_master` with row-count badges, shows six tables per page. Skeleton rows appear if loading is slow.
  - Tap a table → `SELECT * FROM "<table>" ORDER BY rowid DESC`, and the list scrolls down to its rows.
  - Free-form query card (must start with `SELECT`, `WITH`, `PRAGMA`, or `EXPLAIN`; stacked statements are rejected). The Run button shows a `searching` orb while a query runs.
  - Results come 50 rows per page with previous and next controls. `SqlBrowser.query(offset = …)` skips rows on the cursor, so any read-only statement pages without rewriting its SQL.
  - Result grid with alternating rows; the first rows rise in. Tap a cell to open the full value in a bottom sheet.
  - Errors show in a card that shakes once.

Writes (`DELETE`, `UPDATE`, `INSERT`, `DROP`, …) are rejected by `SqlGuard`.

## Settings

Settings is grouped into cards that rise in on first open. Each `SectionCard` has a one-line `description` under its title.

- **Her mind:** connection only: the model in use, then the same `HerCloudConnect` buttons as setup. LLM endpoint, key, and model sit under the folded **Endpoint details** row, which opens by itself when a check fails. **Save & test** shows the connecting orb, then a drawn check.
- **What she can use:** calendar, contacts, web search, and embeddings. The custom search endpoint and key appear under web search only while it is on; the embedding model appears under embeddings only while that is on, and shows the model actually used (`her-embedding` on Her Cloud unless they chose another).
- **Quiet hours & reminders:** two time chips that open a time picker (12- or 24-hour, as the phone is set) and save on confirm.
  - **Hourly during quiet hours** (default off).
  - **Allow background work** while the OS is still battery-optimizing the app.
  - **Allow exact alarms** on Android 12+ while exact alarms are not granted.
- **Tabs:** **Lists tab** and **Memory tab** show or hide those tabs (both default on).
- **Privacy:** **App lock** (default off, kept out of backups) turns on only when the phone has a screen lock (`KeyguardManager.isDeviceSecure`); without one, **Set a screen lock** opens the phone's security settings.
  - `MainActivity` then covers the app, keeping the open tab and an unsent draft underneath, and asks with the framework `BiometricPrompt`: fingerprint, face, or the phone's PIN or pattern. It locks again on every `onStop`, except while the prompt itself has the screen. A cancelled prompt leaves an **Unlock** button.
  - Recents shows a blank card (`setRecentsScreenshotEnabled`; before Android 13 `FLAG_SECURE`, which also blocks screenshots).
  - Widgets say "Open Her to read what she said." and drop her feeling note; **Write** still works. Notifications follow Android's own setting for sensitive content on the lock screen.
  - If the phone's screen lock is removed later, Her opens without asking rather than lock them out of their own data.
- **Backup:** **Save backup** (system file picker, `her-backup-YYYY-MM-DD.zip`), the **Automatic backup** switch (the same picker once, `her-backup.zip`, saved over each night; the line under it says when it last saved or what went wrong, see [Data and backup](Data-and-backup.md#backup)), then a row each for **Share** (share sheet), **Import**, which asks "Import this backup?" before it replaces everything and restarts the app, and **Export as text**. The result or error shows under the buttons.
- **Advanced:** expands with a turning chevron.
  - **Usage today:** API usage numbers that count up.
  - **Background thinking:** background model and daily background token cap.
  - **Experimental:** **Show what she saved** (default on).
  - **Developer:** developer mode, and manual run hourly / nightly / briefing (a manual briefing runs even if today's was already written).
  - **Logs:** activity, agent runs, and debug, each folded under its own row.

The footer links to GitHub and credits thinking-orbs.

API credentials are set on each phone; a backup never carries them.

## Other ways in

- **Quick-settings tile** (`entry/HerTileService`): opens `MainActivity` and collapses the shade.
- **Assistant app**: `MainActivity` answers `ACTION_ASSIST`, so Her can be chosen under the phone's default assistant setting. It opens the app; there is no voice interaction service.
- **Share sheet**: `ACTION_SEND` and `ACTION_SEND_MULTIPLE` for the paperclip's types (`text/*`, `image/*`, PDF, JSON, `.docx`). Any `EXTRA_STREAM` goes to `attach()`; text without one goes to `consumeShare()`.
- **Home-screen widgets** (`widget/HerWidget.kt`), plain RemoteViews drawn by `Widgets.refreshAll`. `HerApplication` watches the latest assistant message, the projected feeling (compared by what they show, not by time) and whether `orchestrator.turnState` is idle, and redraws on change, and again on a light/dark switch; no polling. On Android 12+ each widget hands the launcher several layouts by size; older launchers get the middle one. They share the app's look: `widget_bg` (ground, ambient glow, glass edge), the `widget_pill` glass button and Vazirmatn. Corners use `@dimen/widget_radius`: the launcher's `system_app_widget_background_radius` on Android 12+, 28dp before; card layouts inset by `widget_padding` (16dp, the platform default).
  - **Her** (`HerWidget`): her latest message, markdown flattened by `markdownToPlain`. One row high is a single-line bar (`widget_her_row`) with her orb at the start; taller is a card (`widget_her`) with the line centred. While a turn runs (in the app or from the outbox) the card swaps the line for her orb, and the row's orb moves. The orb is the app's own: `WidgetOrb` draws `ThinkingOrb`'s Breathing marks inside `HerPresence`'s halo into bitmaps, a still frame at rest and a 24-frame loop that a `ViewFlipper` (`widget_thinking_orb`) plays while she replies, since RemoteViews can't run the live drawing. Tapping the text opens `MainActivity`; **Write** opens `QuickNoteActivity`, a dialog with one field that queues the note through `AppGraph.queueFromOutside` (the same path as a notification reply) and closes. Before setup it opens the app instead.
  - **How she feels** (`HerFeelingWidget`): the same feeling the Memory tab shows (`WidgetFeeling.of`), as the Memory tab's orb in the feeling's colours (`WidgetOrb.feeling`: the small Breathing ring, paused, over a quiet halo, both in `feelingPalette`, so the mood reads by colour), its word, a second feeling, and her note. Layouts by size: one cell is just the orb (`widget_feeling_small`), a square adds the word and second feeling (`widget_feeling_square`), wide puts the orb beside word, second and note (`widget_feeling`), tall stacks them (`widget_feeling_tall`). The word is one line and auto-sizes instead of wrapping. Tapping opens the app.
