# Games

She plays text games in the one conversation, in English or Persian. Rules live in the `Games:` block of `CHAT_PROMPT` in `app/src/main/java/com/her/agent/prompt/Identity.kt`. Hangman has one tool (`GameTools.kt`); every other game runs on the prompt and a private note. There are no game tables.

## What she plays

| Kind | Games |
|---|---|
| Guessing | 20 Questions (either side guesses), hangman, number guessing |
| Word | Word chain, Esm-Famil (اسم فامیل), riddles |
| Conversation | Would you rather, two truths and a lie |
| Trivia | 3 to 5 questions on well-known facts, no politics or religion |

Not offered: board games (tic-tac-toe, chess), which models play badly and the app cannot check, and anything with stakes (bets, money, dares). A story written together is a [shared activity](Shared-activities.md), so she keeps its place between chats.

## Keeping her honest

**Hangman** runs through the `hangman` tool. She passes `word` to start and each `guess` after it. The app works out the board, the misses (6 allowed), and whether the word was solved or lost, and keeps the state in the `kind="game"` agent-state note (`Hangman. Secret: … Guessed: … Board: …`). Models misread the letters in a word: with only a note, she answered "no A" for both PLANET and LANTERN. Letters are folded with `normalizeForSearch`, so ك matches ک and آ matches ا. The tool is chat-only (`AUTONOMOUS_BLOCKED_TOOLS`).

**Other games** where she holds an answer (20 Questions where they guess, number guessing, riddles, trivia) start with `update_agent_state(kind="game")`, written before the user's first guess, with the game, secret and score. `kind="game"` upserts like `digest`, so there is only one game note, and the context bundle shows it under **Agent state**. When a game ends or they stop, the note becomes `No game.`. The nightly consolidation clears a game note last changed before today.

Only her latest message is on screen, so each game message restates the board, the question count or the score.

## What is never saved

Guesses, story lines, pretend answers and all of two truths and a lie are play: no `remember`, `update_user_understanding`, `set_feeling` or `save_wondering` from them. The nightly wondering and emotional steps treat game turns as not evidence. A real fact said in passing is still saved.

## When she plays

- On request, or offered by her in an easy chat, more often with higher playfulness, at most once a day and not soon after a no. The hourly `silence:` opening may now and then be a game invitation.
- Never when they are upset, rushed or opening their heart. "Stop", "بسه" or anything serious ends the game at once.
- Background passes never continue a game.

## Scenarios

`scenarios/game-*.json`: hangman runs through the tool, 20 Questions and two truths and a lie save nothing, bad news ends a game, Esm-Famil in Persian, and an unfinished game keeps the hourly pass silent.
