<div align="center">

# Her

**A persistent, text-only personal AI assistant for Android.**
One conversation for the life of the app. You talk; she remembers, organizes, and follows up.

[![Android CI](https://github.com/AlirezaAzadbakht/her/actions/workflows/android.yml/badge.svg)](https://github.com/AlirezaAzadbakht/her/actions/workflows/android.yml)
[![Latest release](https://img.shields.io/github/v/release/AlirezaAzadbakht/her?label=release&color=blueviolet)](https://github.com/AlirezaAzadbakht/her/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-green.svg)](LICENSE)
<br/>
![Android](https://img.shields.io/badge/Android-10%2B%20(API%2029)-3DDC84?logo=android&logoColor=white)
![Target SDK](https://img.shields.io/badge/targetSdk-36-3DDC84)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![JDK](https://img.shields.io/badge/JDK-17-orange?logo=openjdk&logoColor=white)
![LLM](https://img.shields.io/badge/LLM-OpenAI--compatible-412991?logo=openai&logoColor=white)

<sub>Download from stores</sub><br/>
<a href="https://cafebazaar.ir/app/com.her"><img src="docs/images/bazaar-en.png" alt="Get it on Cafe Bazaar" height="36"/></a>

[**Site**](https://her-project.ir/) ·
[**Download**](https://github.com/AlirezaAzadbakht/her/releases/latest) ·
[**Changelog**](CHANGELOG.md) ·
[**Wiki**](wiki/Home.md) ·
[**Architecture**](wiki/Architecture.md) ·
[**Scenarios**](wiki/Scenario-engine.md) ·
[**Contribute**](CONTRIBUTING.md)

<br/>

<img src="docs/images/her-reveal.gif" alt="Her thinking as a breathing orb, then her reply inking in" width="240"/>&nbsp;
<img src="docs/images/onboarding.jpg" alt="First run: she asks what to call you" width="240"/>&nbsp;
<img src="docs/images/settings.jpg" alt="Settings grouped into warm cards" width="240"/>

</div>

---

## What is Her?

Her is not a chat app. There is **one continuous conversation** for the life of the app, but the screen shows only **her latest message** — no scrolling thread, no history to manage.

You talk naturally. Her decides what becomes a **memory**, a **goal**, a **grocery item**, a **date**, or something she should **follow up on later**. Natural language goes in; structured records live underneath. You never need to learn tool vocabulary.

Core principles:

- **Text only.** One conversation, forever.
- **Honest.** She never claims to be human or invents a body, a room, or the weather; she speaks about the weather only from a real forecast.
- **Yours.** You bring your own OpenAI-compatible model; credentials never leave the device's Keystore.
- **Resilient.** Notes written offline queue locally and are handled together when the network returns.

## Features

| Feature | What she does |
|---|---|
| **Persian interface** | Shows every screen in Persian, right to left, when the phone's language is Persian; English otherwise |
| Wondering | Revisits memories and unfinished items, saves tentative questions, and learns from occasional conversations. [How it works](wiki/Wondering.md) |
| 📚 **Learning in chat** | Builds personal roadmaps, teaches short lessons, checks answers, saves progress, and schedules reviews — all in the conversation |
| 🧠 **Memory** | Learns facts about you and recalls them by meaning when embeddings are enabled |
| **Correctable memory** | Explains sources, preserves history when facts change, and supports scoped forgetting |
| **Daily planning** | Suggests work that fits available time, stated energy, prerequisites and known calendar events |
| **Recurring responsibilities** | Skips, postpones, pauses and completes individual occurrences conversationally |
| **Executive delegation** | Tracks owned outcomes, dependencies, reported blockers and decisions needed; gives an on-demand briefing of exceptions with evidence and coverage limits |
| **Decision memory** | Preserves actual reasons for choices and supports optional later reflection |
| **Situation briefings** | Gives focused catch-up, leaving, person-specific and weekly summaries with coverage limits |
| 🧵 **Ongoing support** | Keeps evolving life situations, tracks replies owed by others, resumes working drafts, and prepares meeting context; personalized check-ins are opt-in |
| **Time together** | Read, discuss a film, take a walk by text, explore a late-night question or build a story. Tap the rings beside the empty chat box to see bookmarks, keep notes, resume or start quiet company. [How it works](wiki/Shared-activities.md) |
| 🎲 **Games** | Plays 20 Questions, hangman, riddles, word chain, Esm-Famil, would you rather, two truths and a lie, stories and quick quizzes, in English or Persian; keeps her secret fixed and never saves game answers as facts. [How it works](wiki/Games.md) |
| 💬 **She writes first** | Starts a conversation when you've been quiet or something you told her is on her mind; her personality sets how often, and an unanswered message makes her wistful, so she gives you space. [How it works](wiki/Initiative.md) |
| ❤️ **Reactions** | Double-tap her reply for a heart, or pick 👍 👎 😂 😮 😢 🙏 under it or ❤️ on a notification. She doesn't write back, but it moves how she feels and she knows about it when you next talk. [How it works](wiki/Emotional-understanding.md#reactions) |
| 🧩 **Reading people** | Explains what someone's message most likely means, the tone, whether it needs a reply, and how sure she is; offers replies to copy, scripts for calls you dread, and a calm debrief when something social felt off |
| 🔋 **Energy and low-demand mode** | Keeps track of your energy, social battery and sensory load from what you tell her, and compares this week with the weeks before; on a hard day, low-demand mode keeps her replies minimal, asks nothing, and holds back her messages for a few hours |
| **Shared moments** | Keeps happy memories and inside jokes in your own words. Revisit or forget them in Memory. She may reminisce a month later. [How it works](wiki/Initiative.md) |
| 🌙 **Little rituals** | Says a short goodnight on days you talked, marks your first month, six months and each year together, and a year to the day after you told her something that mattered, asks how it turned out |
| 🎯 **Goals & commitments** | Tracks tasks, goals, and promises — and checks in on them |
| 💸 **Money help** | Notes what you spent and adds it up; keeps limits you set, who owes whom, bills and subscriptions, savings goals and split bills; helps you weigh a purchase and compares this month with last. Never gives investment advice. [How it works](wiki/Money.md) |
| ✅ **Checklists** | "Help me get my room together" gets a few small steps you tick under her reply. She ticks things off when you say they're done, adds and renames steps, breaks a step that feels too big into smaller ones, moves one to the front, and clears or resets a list you are done with. Her changes can be undone |
| 🛒 **Groceries & lists** | Maintains a shopping list from casual mentions, and any other list you name: packing, books to read, gift ideas. Ask what to buy and you can tick it off in the store |
| 📝 **Lists tab** | Your tasks, groceries and every list in one place, like a to-do app: add, tick, edit, drag to reorder, swipe, share, undo, search, set due dates and times that ring, and see when things were done. Upcoming shows what is due from every list; tasks group by project and can repeat; groceries sort by aisle and suggest what you buy regularly. Can be hidden in Settings |
| ⭐ **Today and follow-ups** | Star what matters and Today shows it with everything due, in the app and on a home-screen widget you can tick from. People shows what you promised and what others owe you. Paste meeting notes and she sorts out the action items; push anything to tomorrow from its notification |
| 📇 **Contacts** | Looks up a phone number, email or birthday from the phone's contacts. Opens a text or an email to someone, the dialer to call them, the new-contact screen filled in from a business card, or the share sheet for WhatsApp or Telegram. You press send, call or save |
| 📅 **Calendar** | Creates and reads events in the phone calendar |
| 📍 **Place reminders** | "Remind me when I get home": say "this is home" once while you're there, and the reminder rings on arrival. Uses the phone's own location (no Google Play Services), and nothing runs while location is off |
| 🌦️ **Weather** | "Bring a coat, it's windy today": with weather on, the morning note and chat use the real forecast from Open-Meteo (free, no key). Only a location rounded to about 1 km is sent, never to your model |
| ⏰ **Reminders & alarms** | "Remind me at 6", "next time I see Reza", "only if I haven't sent it", or "wake me up at 7". Reminders ring on time without the network; alarms go to your clock app |
| 🔔 **Follow-ups & briefings** | Hourly and nightly background passes plus a morning briefing, respecting quiet hours on your clock. Ask her to keep an eye on something public ("watch the dollar rate") and, with web search on, the morning note tells you when there's news |
| 🕸️ **Personality** | Six traits seeded from the name you give her (a few [special names](#special-names) have their own), growing slowly from your time together; ask her to be more playful or less blunt and she works on it over a few days; shown as a web chart in the Memory tab. [How it works](wiki/Personality.md) |
| 🛟 **Safety net** | In a dark moment, gives you a real crisis line for where you are as a one-tap link (1480 and 123 in Iran), and names the person you told her you'd want to reach, offering to open a call or text to them |
| 🩺 **Ready for your doctor** | Notes the medicines you say you took or missed and the side effects you mention; ask her to summarize for your doctor and get a short note of your energy by week, medicines and what's been going on, to share yourself. She never gives medicine advice. [For clinicians](wiki/For-clinicians.md) |
| 💗 **Emotional understanding** | Feels how each message landed right after replying and sorts it out in a nightly review; keeps an unresolved worry in mind and asks after it later; is glad for your good news; assesses her contribution and uncertainty, remembers ongoing experiences, learns scoped support lessons from feedback, and keeps her internal feelings separate from the tone you need; keeps feelings scoped to individual situations and recognizes emotional transitions; her orb can mix two feelings |
| 🌐 **Persian & RTL** | Persian replies read right to left; understands Persian times and Jalali dates |
| 📴 **Offline queue** | Messages sent without a connection are processed in one batch later |
| 🏠 **Home-screen widgets** | Her latest message with a **Write** button to send her a note without opening the app, and a separate widget for how she feels; both resize from one row or one square up |
| 💾 **Backup** | Save or share one zip of everything she knows and your settings, or have her save it every night to a file you pick, in cloud storage if you like; then import it on a new phone. API keys stay out |
| 🖼️ **Attach photos and files** | Tap the paperclip and pick up to 5 photos, PDFs, text or Word files, or share one from another app. She reads the text in them (a ticket, receipt, poster or contract), up to the first 10 pages of a PDF. Share a photo of your day and she sees what's in it too, so she can react to it. Only the words are kept, never the file. Images and PDFs need a model that can read images |
| 🧭 **Knows her own app** | Ask "what can you do?", "how do I move you to a new phone?" or "why don't you text me first?" and she answers with the real steps, the labels on your screen and which settings are on |
| 🔎 **Web search** | Optional, when she needs current information, or to read a link you send her |
| 🗄️ **Memory tab** | See what she has stored, and forget any of it |
| 🔑 **Her Cloud** | No API key? Buy credit on [Her Cloud](https://cloud.her-project.ir/), then paste or scan the settings it gives you, on the first screen or in Settings |
| 🔐 **Private by design** | API keys in Android Keystore-backed storage; never written to the database or a backup. Optional app lock asks for your fingerprint or screen lock, and widgets then hide what she said |

### Special names

Most names give her a personality of their own from a hash. These have a story instead. Capitals and spaces don't matter, and the Persian spelling works too. Renaming her to one of them starts her fresh as that personality.

| Name | She is | Why |
|------|--------|-----|
| **Samantha** (سامانتا) | Affectionate, playful, endlessly curious and expressive, patient, gently honest | The original, from the film *Her* |
| **Alireza** (علیرضا) | Balanced and playful: curious, warm, says what he thinks | Her maker |
| **Her** (هِر) | Perfectly balanced, her plain default voice; also what you get with no name | The app's own name |
| **Max** (مکس) | Every trait at the top | Turned all the way up |
| **Min** | Every trait at the bottom: reserved, earnest, focused, brief | Turned all the way down |
| **Zen** | Calm and very patient, warm, quiet in feeling, rarely jokes | Peace and quiet |

The exact values are in [Personality](wiki/Personality.md#special-names).

## Getting started

### Install

Get Her on [Cafe Bazaar](https://cafebazaar.ir/app/com.her), or grab the signed APK from the [latest release](https://github.com/AlirezaAzadbakht/her/releases/latest), and install it on an Android 10+ device.

### First run

1. Open the app. Give your name, then hers, or tap **Restore from a backup** to bring back a backup file.
2. Enter an OpenAI-compatible **Base URL**, **API key**, and **Model**. **Paste settings** can also read them from copied JSON, `.env` lines, or a curl example. No key? Tap **Get credit on Her Cloud**, then **Paste settings**, **Scan QR code**, or **Load QR image** (a saved card) with what [Her Cloud](https://cloud.her-project.ir/) gives you.
3. Continue. She greets you by those names once the connection works.
4. *Optional:* grant calendar permission, enable web search.
5. *Optional:* Settings → Tabs to hide the Lists or Memory tab (both shown by default).

## Build from source

### Requirements

- Android Studio (or this repo's workspace toolchain)
- JDK 17
- Android SDK 36
- An OpenAI-compatible API (base URL, key, model)

### Build

A local toolchain under `.toolchain/` (gitignored) can be used:

```bash
source scripts/env.sh
./gradlew assembleDebug
```

`local.properties` should contain:

```properties
sdk.dir=/absolute/path/to/android-sdk
```

> [!TIP]
> If `dl.google.com` is unreachable, the Gradle files already prefer Aliyun / JetBrains mirrors for Google Maven artifacts.

See [Local development](wiki/Local-development.md) for emulator and Make targets.

## Testing

**Unit tests and lint** (run in CI):

```bash
make test
```

**Scenarios** exercise real behavior against a live LLM, and are only ever run by hand. CI never calls a model: every pull request into `main` replays the `ci-core` scenarios offline from scripted cassettes. Running them live reads `LLM_API_BASE_URL`, `LLM_MODEL_IDENTIFIER`, and `LLM_API_SECRET_KEY` from the repo-root `.env`:

```bash
make scenarios
make scenario ID=system-calendar-create-event
```

See [Scenario engine](wiki/Scenario-engine.md).

## Architecture

```
UI → Agent runners → Tool registry → Repositories → Room
                 ↘ OpenAI-compatible LLM (streaming chat, blocking background)
Background: hourly (≤10 calls), nightly (≤50), morning briefing
Backup: a zip of the Room file plus portable settings, swapped in on restart
```

The model only **proposes** tool calls. The app validates schemas and enforces call budgets, permissions, timestamps, and confirmation for destructive actions.

## CI & release

GitHub Actions runs unit tests and uploads a debug APK on every push and pull request. Pushing a version tag (`vMAJOR.MINOR.PATCH`) publishes a signed APK to a GitHub Release:

```bash
git tag v0.1.0
git push origin v0.1.0
```

<details>
<summary><b>Setting up release signing</b></summary>

Create a keystore (keep the `.jks` file private; you need the same one for every update):

```bash
keytool -genkeypair -v \
  -keystore her-release.jks \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -alias her
```

Then add these repository secrets (`Settings → Secrets and variables → Actions`):

| Secret | Value |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | `base64 -w 0 her-release.jks` |
| `RELEASE_STORE_PASSWORD` | keystore password |
| `RELEASE_KEY_ALIAS` | key alias (`her` if you used the command above) |
| `RELEASE_KEY_PASSWORD` | key password |

</details>

## Documentation

| Page | What it covers |
|------|----------------|
| [Product](wiki/Product.md) | Personality, classification rules, what the user never has to say |
| [Architecture](wiki/Architecture.md) | Packages, data flow, entry points |
| [UI and flows](wiki/UI-and-flows.md) | Screens, first run, single-utterance Her, Memory tab, share |
| [Emotional understanding](wiki/Emotional-understanding.md) | Experiences, purpose, mixed feelings, corrections and reflection |
| [Personality](wiki/Personality.md) | Her traits: seeded from her name, nightly growth, gradual change on request |
| [Wondering](wiki/Wondering.md) | Memory review, unanswered questions and learning from answers |
| [For clinicians](wiki/For-clinicians.md) | What Her is and isn't, what she does when someone is at risk, and where their words go |
| [Personal support](wiki/Personal-support.md) | Correctable memory, capacity planning, recurrence, decisions and focused briefings |
| [Ongoing support](wiki/Ongoing-support.md) | Life threads, waiting-on tracking, check-ins, meeting preparation and working sessions |
| [Initiative](wiki/Initiative.md) | When she writes first, how often, and how being ignored feels |
| [Shared activities](wiki/Shared-activities.md) | Bookmarks, returning to a story and quiet company |
| [Games](wiki/Games.md) | Which games she plays, how she keeps the secret, and what never gets saved |
| [Money](wiki/Money.md) | Spending, limits, who owes whom, bills, savings and purchase decisions |
| [Learning](wiki/Learning.md) | Conversational roadmaps, lessons, practice, review and study nudges |
| [Agent](wiki/Agent.md) | LLM loop, tools, context, call budgets |
| [Data and backup](wiki/Data-and-backup.md) | Room, secrets, backup files, calendar, search |
| [Background work](wiki/Background-work.md) | Hourly / nightly / briefing, quiet hours |
| [Local development](wiki/Local-development.md) | Toolchain, Make, emulator, tests |
| [Scenario engine](wiki/Scenario-engine.md) | Live-LLM capability pool, JSON format, how to run |
| [CI and release](wiki/CI-and-release.md) | GitHub Actions, tags, signing, published APKs |
| [Store listing](docs/store/listing.md) | Store icon, feature graphic, screenshots and [descriptions](docs/store/description.txt) in Persian and English |

## Credits

The loading orbs are [thinking-orbs](https://github.com/Jakubantalik/Libraries.dev/tree/main/packages/thinking-orbs) by Jakub Antalik (MIT), ported to Kotlin and checked against its golden vectors. See [`third_party/thinking-orbs`](third_party/thinking-orbs/README.md).

The fonts are [Comfortaa](https://github.com/googlefonts/comfortaa) by Johan Aakerlund and [Vazirmatn](https://github.com/rastikerdar/vazirmatn) by Saber Rastikerdar, both under the SIL Open Font License 1.1. See [`third_party/comfortaa`](third_party/comfortaa/OFL.txt) and [`third_party/vazirmatn`](third_party/vazirmatn/OFL.txt).

## Contributing

Pull requests are welcome anytime, no issue needed first. See [CONTRIBUTING.md](CONTRIBUTING.md) for why and when to help, the product rules every change keeps, and how to test it.

## License

Released under the [MIT License](LICENSE). © 2026 Alireza Azadbakht
