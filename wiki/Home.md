# Her wiki

Her is a text-only Android assistant with **one conversation for the life of the app**. You talk naturally. She decides what becomes information, a grocery, a task, a commitment, or something to follow up on later.

This folder is the working map of the repo: what the product is, how the code is layered, and the local / CI / release workflows.

## Pages

| Page | What it covers |
|------|----------------|
| [Product](Product.md) | Personality, classification rules, what the user never has to say |
| [Architecture](Architecture.md) | Packages, data flow, entry points |
| [UI and flows](UI-and-flows.md) | Screens, first run, single-utterance Her, Memory tab, share |
| [Agent](Agent.md) | LLM loop, tools, context, call budgets |
| [Data and backup](Data-and-backup.md) | Room, secrets, backup files, calendar, search |
| [Background work](Background-work.md) | Hourly / nightly / briefing, quiet hours |
| [Local development](Local-development.md) | Toolchain, Make, emulator, tests |
| [Scenario engine](Scenario-engine.md) | Live-LLM capability pool, JSON format, how to run |
| [CI and release](CI-and-release.md) | GitHub Actions, tags, signing, published APKs |

Want to help? Start with [Contributing](../CONTRIBUTING.md).

## One-line architecture

```
UI → AgentOrchestrator → ToolRegistry → HerRepository → Room
                      ↘ LlmClient (OpenAI-compatible /chat/completions)
Background: hourly (≤10 calls), nightly (≤50), morning briefing (≤8)
Backup: a zip of the Room file plus portable settings, swapped in on restart
```

The model proposes tool calls. The app validates schemas, enforces budgets, permissions, timestamps, and confirmation for destructive actions.

## Hard product rules

- Text only. One continuous conversation.
- API keys live in Android Keystore-backed prefs. They are never written to Room or to a backup file.
- She must not claim to be human or invent a body, a room, or weather. Weather comes only from the forecast (`get_weather` or the briefing's forecast).
- Natural language in; structured records underneath. The person should never need tool vocabulary.

## Current shipping shape

- Package: `com.her` (debug: `com.her.debug`)
- `minSdk` 29, `compileSdk` / `targetSdk` 36, JDK 17
- Version tags: `vMAJOR.MINOR.PATCH` (CI sets `VERSION_NAME` / `VERSION_CODE` from the tag)
- Releases and what each one shipped: [CHANGELOG.md](../CHANGELOG.md), APKs on [GitHub Releases](https://github.com/AlirezaAzadbakht/her/releases)

- [For clinicians](For-clinicians.md): what she is and isn't, crisis behaviour, the visit summary, and where data goes.

- [Personal support](Personal-support.md): correctable memory, capacity planning, recurrence, decisions and focused briefings.

- [Ongoing support](Ongoing-support.md): life threads, check-ins and meeting prep, all inside the one conversation.

- [Learning](Learning.md): roadmaps, lessons, practice and reviews, taught in the conversation.

- [Emotional understanding](Emotional-understanding.md): evidence-backed feelings, purpose, recalled support lessons, continuity and quiet reflection.

- [Personality](Personality.md): six traits seeded from her name, grown nightly, changed gradually when asked.

- [Wondering](Wondering.md): quiet memory review, unanswered questions, and learning from conversations.

- [Initiative](Initiative.md): when she starts a conversation, how her traits set how often, and how an unanswered message feels.

- [Money](Money.md): spending log, limits, who owes whom, bills, savings and help weighing a purchase.

- [Shared activities](Shared-activities.md) covers spending time together, saving a place and asking for quiet company.
- [Games](Games.md): text games in chat, the private game note that keeps her honest, and what is never saved.
