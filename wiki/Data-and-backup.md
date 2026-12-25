# Data and backup

## Room

`HerDatabase` — file `her.db`, version 18 — in `app/src/main/java/com/her/data/db/Database.kt`. `MIGRATION_1_2` creates `user_understandings`; `MIGRATION_2_3` creates the `memory_embeddings` vector cache; 3→4 adds reminders, 4→5 feelings, 5→6 learning records, 6→7 companion records, 7→8 the separate `wondering` table, 8→9 adds `reminders.alarm`, `api_usage.cachedInputTokens` / `backgroundTokens`, and `tasks.googleTaskId`, and 9→10 removes what Drive sync and Google left behind: it drops `sync_ops` and `sync_cursors`, deletes `GOOGLE` calendar mirrors, and rebuilds `tasks` without `googleTaskId` (SQLite on minSdk 29 has no `DROP COLUMN`). 10→11 creates `persona_traits`; its rows are seeded from her name on first read ([Personality](Personality.md)). 11→12 adds `groceries.list`, 12→13 creates `expenses`, and 13→14 creates `places`: saved places for place reminders (name, latitude, longitude, radius). 14→15 adds `groceries.position` (an item's place on its list) and `groceries.userEditedAt` (when they last ticked it by hand). 15→16 adds `groceries.dueAt`, `groceries.doneAt` and `tasks.doneAt`; `saveGrocery` and `saveTask` keep `doneAt` in step with the status. 16→17 adds `tasks.position`, their own order on the Lists tab. 17→18 adds `starred` to tasks and groceries, and `tasks.repeat`.

Every version's schema is exported to `app/schemas/com.her.data.db.HerDatabase/<n>.json`. Versions 1 to 16 were rebuilt from the last commit before each bump; later ones are written by the build. `MigrationTest` creates each old version from its schema, runs `HerDatabase.ALL_MIGRATIONS` up to `DB_VERSION`, and has Room check every table, column and index against the current entities. To bump the version:

1. Raise `DB_VERSION` and write `MIGRATION_<n>_<n+1>`.
2. Add it to `ALL_MIGRATIONS`.
3. Commit the new `<n+1>.json` the build writes. The schemas are also served as debug-build assets, because that is where Robolectric's `MigrationTestHelper` looks.

Dozens of entity tables plus FTS4 on chat, short-term, and long-term memory. `HerRepository` is the only path the UI and tools should use.

Important record kinds:

| Record | Role |
|--------|------|
| `ChatMessage` | The one conversation |
| `ShortTermMemory` | Temporary context; can expire |
| `LongTermMemory` | Durable facts; inspectable via the Memory SQL navigator |
| `UserProfile` | Single row, id `user-profile` |
| `UserUnderstanding` | Living picture of this person; always in context; one ACTIVE row per facet |
| People, projects, goals, tasks, commitments, open loops | Structured life |
| Groceries, routines, important dates, responsibilities | Household / repeating. The `groceries` table holds every named list; its `list` column says which (`groceries` by default) |
| `AgentQueueItem`, `AgentStateEntry` | Private assistant todos and notes |
| `CalendarEvent` | Internal and system events |
| `PendingConfirmation` | Destructive-action gate |
| `AgentRun` | Telemetry |

## Secrets vs settings

| Store | Prefs name | What |
|-------|------------|------|
| `SecureSettingsStore` | `her_secure_settings` | LLM base URL, API key, model, and the key for a custom web search endpoint (EncryptedSharedPreferences + MasterKey) |
| `AppSettingsStore` | `her_app_settings` | Device id, quiet hours, developer mode, web search, calendar and contacts flags, tool-call limit, last-run dates, onboarding flags, first-run permission asks |

`redactSecrets` in `Core.kt` strips keys from debug logs.

The master key never leaves the phone's Keystore, so `her_secure_settings` can become unreadable: a phone-to-phone transfer copies the file without its key, and some phones lose or break the Keystore entry. `data_extraction_rules.xml` keeps the file out of transfers (`allowBackup="false"` alone doesn't, on some phones). When it still can't be opened, `SecureSettingsStore` starts with blank settings instead of throwing inside `Application.onCreate`, which used to crash every launch. What she knows is in Room, so nothing else is lost. The unreadable file is left alone, in case the failure was a passing one, until `write()` saves newly entered model settings: then the file and the Keystore entry are replaced. If even that fails, the new settings last until the app closes.

Until 0.3.6 the web search key was kept in `her_app_settings` in plain text. `AppSettingsStore.moveSearchKeyTo` moves it at startup and removes the plain copy once the encrypted one reads back.

**Never** put the API key in Room or in a backup file.

## Retrieval

`HybridRanker` combines FTS with lexical overlap, importance, confidence, and recency. With Settings → Embeddings on, it also blends in cosine similarity from the configured `/embeddings` model; see [Agent](Agent.md#retrieval). The `memory_embeddings` vector cache goes into a backup with everything else; it is only a cache and rebuilds as she searches.

## Backup

**Export as text** (`ReadableExport.markdown`) shares one Markdown file of the active records for reading: About you, memories, people, projects, goals, tasks, commitments, open loops, routines, dates, scheduled reminders, shared activities with their bookmark and note, and every list. It is not a backup and cannot be imported.

Settings → **Backup** and the first-run **Restore from a backup** use `Backup` (`app/src/main/java/com/her/data/backup/Backup.kt`). A backup is a zip with two entries:

- `her.db`: the Room file. Export runs `PRAGMA wal_checkpoint(TRUNCATE)`, then copies the file inside `runInTransaction`, so no writer or checkpoint changes it mid-copy.
- `settings.json`: the portable part of `AppSettings` (`toBackupJson` / `withBackup`). That is quiet hours, web search and embeddings toggles and models, tool-call limit, Memory tab, receipts, background model and cap, and `deviceId`. The device id comes along because reminders and schedules ring only on the device that owns them. API keys, calendar access (a per-phone permission), app lock (it needs this phone's screen lock), run bookkeeping, and onboarding flags stay out.

Saved places hold precise coordinates, and they travel in `her.db` like everything else, so treat a backup file as private. The coordinates are never sent to the model.

**Save backup** writes through the system file picker (`CreateDocument`), and **Share** writes `cache/backup/` and hands it out through a `FileProvider`.

**Automatic backup** is a switch in the same card. It opens the `CreateDocument` picker once, keeps a persistable permission to that one file, and saves there right away. After that `NightlyWorker` calls `Backup.auto`, before the model and battery checks, so it also runs on nights she doesn't. The settings are `autoBackupUri`, `autoBackupAt`, `autoBackupBytes` and `autoBackupProblem`; they belong to this phone and stay out of the backup.

- It saves only when a row in one of `LIVING_TABLES` (chat, tasks, lists, commitments, open loops, companion records) changed since the last save.
- The zip is written to the cache first. It replaces the older copy only if the live database passes `PRAGMA quick_check` and the zip is at least half the size of the last one. Room swaps a corrupt database for an empty one, and that must not overwrite the good copy. `pruneLogs` runs just before and takes what it clears from messages off that last size, so a big clean-up isn't mistaken for a wiped database.
- A failure leaves the older copy and shows under the switch until a later save works. Turning the switch off and on again starts over with a new file and no size to compare.

Import never touches the live database directly:

1. `Backup.stage` reads only the two known entry names into `restore.db` and `files/restore-settings.json`.
2. It opens `restore.db` raw and runs `PRAGMA quick_check`, then compares `user_version` with `DB_VERSION`. A newer backup is refused with "Update the app first." This runs before Room sees the file, because Room's default error handler would swap a corrupt file for an empty database.
3. It opens `restore.db` with `HerDatabase.build`, the same migrations and schema check the app uses, so an old backup is migrated now.
4. Any failure deletes the staged files and shows a message. On success the app restarts, and `AppGraph` calls `Backup.applyStaged` before building Room, which deletes `her.db` and its WAL and renames `restore.db` into place.

## Calendar

`CalendarDataSource` reads the Android system calendar through `CalendarContract.Instances` (so recurring meetings in the window show up) when Settings → Calendar access is on and `READ_CALENDAR` / `WRITE_CALENDAR` are granted. `create_calendar_event` and `update_calendar_event` write through to `CalendarContract`; `delete_calendar_event` does too after confirmation. Device events are mirrored into Room as `SYSTEM` rows with stable instance ids. `SystemCalendar.mirror` runs one sync at a time (a process-wide lock; two at once each inserted the same event) and deletes any second row for an event it just saw. All-day instances, which Android stores at UTC midnight, are moved to local midnight; `CalendarWindows.isAllDay` reads a midnight-to-midnight event as all-day, and the context and calendar tools show its date with no clock time.

Google Calendar events that sync to the phone's calendar show up here like any other device event.

`get_calendar_events` can read any slice: `from` / `to` as natural phrases, ISO, epoch millis, or Jalali, or `days` from the start of `from` (or today). A date without a clock is that whole day. Named slices include `this morning`, `this afternoon`, and `this evening` / `tonight`. The window is capped at 400 days.

## Weather

Off unless **Weather** is on in Settings. `WeatherClient` GETs Open-Meteo (free, no key) with the latitude and longitude rounded to 2 decimals (about 1 km), and nothing else. Coordinates never reach the model. Only the forecast does. The last rounded point is kept in app prefs (`weatherPoint`, not in backups). It is refreshed when the app opens, on Settings resume, and when chat calls `get_weather`, so the background briefing needs no background location.

## Web search

Off unless enabled in Settings. When on, `web_search` calls the configured OpenAI-compatible LLM with `web_search_options` (no function tools). Location from the user profile (`country`, `timezone`) is sent when present. A custom GET endpoint + bearer key can override that path. There is no DuckDuckGo fallback.

The same switch offers `fetch_url`, which GETs one `http`/`https` page the person shared or named, straight from the phone (`PageFetcher.kt`). It resolves the host first and refuses loopback, link-local and private addresses, on every redirect hop too; reads at most 1 MB; strips the HTML to text; and labels the result as data, not instructions.

See [Ongoing support](Ongoing-support.md) for provenance, bounded retrieval, forgetting cascades and preference generations.

See [Personal support](Personal-support.md) for the extensions to memory, planning, recurring responsibilities, decisions and situation briefings, including notification limitations.
