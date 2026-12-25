# Changelog

Notable changes to Her, newest first. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions match the `vMAJOR.MINOR.PATCH` release tags. Signed APKs are on [GitHub Releases](https://github.com/AlirezaAzadbakht/her/releases).

## [Unreleased]

### Added
- Tap **Together** (just the two rings on small screens) beside the empty chat box. Pick a starter, revisit Her’s last reply, keep your own note, pause or continue an activity, or start a quiet timer.
- Read together, talk through a film, take a walk by text, explore a late-night question or build a story. Ask Her to pause and come back another day. For quiet company, tell her how long you’d like her to keep things quiet. **Export as text** includes what you're doing together.
- Her can keep a personal win or an inside joke in your own words. Find **Shared moments** in the Memory tab, ask her to recall one, or tap one to forget it. She may bring it up a month later if you let her write first.
- React to Her instead of writing back: double-tap her reply for a ❤️, or tap the small heart under it for 👍 👎 😂 😮 😢 🙏. She doesn't reply to it, but she feels it and remembers it the next time you talk. Tap your reaction to change it or take it back.
- Her notifications have a ❤️ button, so you can answer without opening the app. It takes the place of **Open**; tapping the notification still opens the app.
- **Automatic backup**, in **Settings → Backup**. Pick a file once and Her saves over it each night something changed. Put it in cloud storage and you keep her even if you lose your phone. The file isn't encrypted, and your API keys are never in it.

### Changed
- A clearer look, still warm: solid cards instead of see-through ones, filled buttons and boxes to type in, stronger colours in light mode, less grain behind everything, and larger, plainer headings.
- The **Lists** tab shows your things first. Your lists are in one row that scrolls sideways, the open list's name is at the top, and each group of tasks sits on its own card.
- **Search** in the **Lists** tab moved from the end of the lists to the magnifier at the top; Back or ✕ returns to the list you were on. The ⋮ menu is beside it.
- Editing a task or item puts the date right under its name, with one big **Save** button.
- The **Memory** tab opens with one card for how she feels, why, and how much she remembers. Memories show two lines instead of one.
- In **Settings**, Share, Import and Export as text are their own rows under **Save backup**.
- Her answers sooner when you tell her something about yourself: she saves it and replies in one step instead of two.
- When Her looks up several things online, she looks them up at the same time.
- With **Weather** off, Her goes straight to web search for the forecast, if that's on, instead of trying the weather switch first.
- Each message to Her uses about a third fewer tokens, so your credit lasts longer. When a chat first turns to money, learning, a game, a focus timer or something you're waiting on, she takes one extra step to get ready for it.

### Fixed
- Tapping **Undo** after telling Her something she already knew no longer deletes the memory she had before.
- Once Her has answered, she no longer keeps a hidden copy of what she looked up for that message. Before, the copy stayed on your phone and in your backups, even after you had her forget it. Copies on earlier messages are cleared the night after you update, but backup files you saved before that still have them.
- Her no longer closes every time you open her when your phone loses the key that protects your model settings, as can happen after moving to a new phone. She opens with everything she knows, and you connect the model again in **Settings → Her mind**.
- The **Web search API key** in Settings is now stored encrypted, like your model's key. Before, it was kept on the phone in plain text.
- When you reply to one of Her's notifications, or write to her from the widget, her answer now comes as a notification. Before, it waited in the app without a sound.
- Leave while Her is answering and she finishes, then sends you the answer as a notification. Before, closing the app could leave your message unanswered until something woke her.
- **Stop** now stops Her whenever she is answering. Before, it did nothing when she had picked up a waiting message by herself as you opened the app.
- **Reply**, **Later** and **Skip** on her notifications, and the focus timer's title, are now in the app's language, not always English.

## [0.3.6] - 2026-12-12

### Added
- Ask Her to clear what's done from a list or from your tasks, set an item's aisle, or move a task up or down, as you can in the **Lists** tab.
- In the **Lists** tab: share a list with someone (⋮ → Share list), clear what's done from tasks and lists, and paste several lines at once to add them as separate items.
- Ticking everything, clearing what's done, or deleting a whole list in the **Lists** tab can be undone too, from the bar that appears for a few seconds.
- Ask Her to rename a list ("call the room list bedroom").
- Reorder anything in the **Lists** tab, tasks too, by dragging the ⠿ handle. Swipe a row toward the end to tick it, or toward the start to delete it. With TalkBack, each row has Move up and Move down actions.
- Groceries sort themselves by aisle (dairy, produce…) once items have one. Set it when editing an item, or Her fills it in.
- **Buy again?** Things you buy regularly show up above your groceries when it's about time, one tap to add. Her may offer them too when you talk about shopping.
- A due time now rings. Give a task or list item a due date with a time, in the **Lists** tab or by telling Her, and you get a reminder then. It's called off when you tick or delete the item, and **Done** on the notification ticks it.
- **Upcoming**, a chip in the **Lists** tab, shows everything with a due date from every list: overdue, today, tomorrow and later.
- **Today**, now the first chip in the **Lists** tab, shows what you starred and what's due today or overdue, from every list. Tap ☆ on any row to pin it there, or ask Her ("star the board deck"). Her morning note leads with your starred things, and if you have many due, she suggests three to focus on.
- **People**, a chip in the **Lists** tab, shows what you promised and to whom, and what others owe you. Tell Her "I promised Sara the deck by Friday" or "Sam owes me the budget", then tick it there when it's done. Promises and waiting-ons due today show in **Today** too.
- Tasks can repeat every day, week, month or year. Set it when editing a task, or tell Her ("every Monday, review the pipeline"). Ticking one moves it to its next date instead of finishing it.
- Tasks group under their project in the **Lists** tab, with a count of what's open in each. Pick a task's project when editing it.
- **Search** in the **Lists** tab finds a word in every list, including things already done.
- A **Today** home-screen widget: see what's starred and due, tap a row to tick it, and + to add a task without opening the app.
- Paste meeting notes to Her and she turns the action items into your tasks, what others owe you, and what you promised.
- Push something on in one tap: editing a task or item has **Tomorrow** and **Next week** buttons, and a due-time notification has **Tomorrow**, which moves the item itself a day on.
- On the Memory tab, any memory can be forgotten: open it and tap Forget this.
- At first run you can skip connecting a model and look around first. Her greeting is there, and anything you write waits until you connect one in Settings → Her mind.
- In Persian, the due date picker on the Lists tab now shows Jalali months, with Saturday first.
- On the Lists tab you can set a time as well as a date, and done items fold down to the newest ten, with a button to show them all.
- In Settings, a phone with no screen lock gets a button to set one up, so App lock can be turned on.
- Deleting something on the Lists tab now offers Undo for a few seconds.
- API key fields have a show button, so you can check a pasted key for typos.

### Changed
- In the **Lists** tab, what's done also folds away under its heading. On Groceries it starts folded, so what you bought doesn't bury what you still need.
- The switches for the Lists and Memory tabs move to their own Tabs card in Settings, out of Advanced → Experimental.
- The raw database browser on the Memory tab shows only in developer mode.
- What you sent stays on screen under her while she thinks.
- Stopping her now gives your message back to the box, with its attachments, so you can change it. Before, it went out quietly with your next message.
- Each attachment has its own chip, so you can remove one without the others. Attaching more than five says so where you can see it.
- A new install no longer asks for calendar, contacts and notifications all at once. It asks for notifications after her first reply. Calendar and contacts are asked when you turn them on in Settings.
- Usage today moves under Settings → Advanced.
- The quiet hours clock follows your phone's 12- or 24-hour setting.
- On the Memory tab, a memory opens under its section's name in normal type, and the tab updates after each reply.

### Fixed
- Scan QR code, Load QR image and Paste settings now take settings from any OpenAI-compatible provider, not only Her Cloud: JSON, .env lines, plain notes or a curl example. If something is missing, Her fills in what she found and you add the rest.
- Asked to delete a list by a name that doesn't quite match, Her now says which lists you have instead of saying it's done. She also no longer sends you to the Lists tab for things she can do herself.
- Her no longer deletes your whole grocery list, which Buy again learns from; she removes items instead, as the Lists tab does.
- When Her added a task to a project by its name, the task could end up under no project.
- The Done, Snooze and Stop buttons on reminders are now in the app's language, not always English.
- Her now looks at the photo itself when she answers the message it came with, so a question like "what plant is this?" gets a real answer instead of one guessed from a short summary. Later on she remembers what was in it.
- With a model that can't read images, attaching a photo now says so and points you to Settings → Her mind, even when the model doesn't report an error. If the model refuses the photo while answering, Her replies from what she read of it and says she only has a description, instead of failing every time you try again.
- A photo you attach shows as a small picture in its chip, so you can see what you're about to send.
- With TalkBack on, her resting orb no longer says "Thinking…" when she isn't.
- Sharing a Word or text file to Her from another app now works. Before, it did nothing or only shared the file name. You can also share several photos or files at once, up to 5.
- When you ask Her where something is under Settings → Advanced, she now knows about Usage today, Experimental, Developer and Logs.
- Swiping away the edit sheet on the Lists tab now keeps your changes.
- Naming a new list the same as an existing one now says so, instead of quietly adding to the old list.
- With weather on but no location access, Settings now says so and offers to allow it.
- On the name steps, Back on the second question goes back to the first, and the keyboard's Done key continues.
- Due times on the Lists tab show Persian digits in Persian.
- With TalkBack on, Her now reads her reply aloud once she finishes, and the tabs at the bottom say which one is selected.
- With TalkBack on, each switch in Settings is read as one control with its name and whether it's on, and text fields say what they're for.
- With something typed while she's still replying, the button now sends it, as the keyboard does, instead of showing Stop.
- A notice about a file that wouldn't read or an undo that failed now has an OK button instead of a Try again that did nothing.
- The Developer and Logs sections in Settings are now in Persian too.
- A lookup Her runs in your records, or one you type on the Memory tab's query screen, can no longer change or delete anything, even when it is worded to slip past the read-only check.
- If your phone's calendar can't be read for a moment, Her no longer forgets your events or tells you they were cancelled.
- When Her can't move or delete an event in your phone's calendar, she now says so, instead of saying it's done while the phone keeps the old one.
- Her no longer moves or deletes every occurrence of a repeating event when you ask about just one. She asks you to change it in your calendar app, where you can choose this one or all.
- Opening Her and restarting your phone no longer risks an "app isn't responding" pause while she sets up her background work.
- A change you make in Settings is no longer occasionally undone by Her's background check-in saving its own settings at the same moment. Usage counts no longer skip calls made at the same time.
- A failure in a reminder, notification button or widget update no longer closes the whole app.
- When a second alarm rings while the first is still on screen, the alarm screen now shows the new one. Stopping or snoozing an alarm from its notification now closes the alarm screen too.
- Her's logs (Settings → Advanced → Logs) now keep two weeks. Words you asked her to forget no longer stay in them.

## [0.3.5] - 2026-12-10

### Changed
- On Her Cloud, finding memories by meaning now uses Her Cloud's own model (her-embedding) instead of one it doesn't offer. Connecting with a newer Her Cloud QR code or gift card sets it up and turns it on for you. Older cards still work.

### Fixed
- Her now understands Persian weekday names as times, like "جمعه", "سه‌شنبه ساعت ۱۰", "تا یکشنبه" or "جمعهٔ بعد", and dates written with the weekday first, like "جمعه ۲۰ آذر". Saving a note or reminder for "Friday" in Persian used to fail.
- Her's nightly look at how you've been doing now reads what you said that day and the tasks you finished. Once she had many feelings on record, those were cut off before she saw them.
- When you leave one of Her's questions unanswered, she waits two weeks before asking about it again, not three days. And after you're annoyed with her messages, she doesn't start a new conversation for a day.
- Her no longer stalls for minutes before a reply or her morning note when your AI provider is slow to answer, or lacks the model she uses to search your memories. She stops asking for a missing one until the app restarts.
- Her no longer gets event and due times wrong when she looks them up in your records (she had your dad's 7 PM birthday down as 9 PM).
- Her no longer tells you an all-day event (like a daily vitamin) is "no longer on your calendar" when it is still there. In time zones ahead of UTC, such as Iran, this happened when the event was about two days away.
- When a few of Her's messages go unanswered, her next one no longer comes out garbled, like notes about you instead of a message to you.
- The weekly look-back in your first morning note of the week now mentions the tasks you finished, even one you told her about the day before, not only what's still open or slipped. Catching up after time away does too.
- In the **Memory** and **Lists** tabs and chat checklists, a Persian name or item in an English layout (or an English one in Persian) now lines up with the rest of its row instead of sticking to the far side.

## [0.3.4] - 2026-12-08

### Added
- A **Lists** tab. See your tasks, groceries and every list Her keeps, like a to-do app: add items, start new lists, tick things off, edit, reorder, rename or delete. Set a due date on anything, and see the day each thing was done. Her knows what you change there, and you can give list items a due date in chat too ("socks by Friday"). Don't want the tab? Turn it off in Settings → Advanced → Experimental.
- Attach files right in the chat. Tap the paperclip beside the message box and pick up to 5 things: photos, PDFs, text files and, new, Word (.docx) files. Send them with a message or on their own. Text and Word files work with any model. Things you share from other apps now add up too, instead of replacing each other.
- Ask Her how to use her: "what can you do?", "how do I move you to a new phone?", "can I lock you?", "why don't you text me first?". She knows the app's screens and which settings are on, and tells you where to tap. If you type out a receipt by hand, she may mention that you can share a photo of it instead.
- See which version of Her you have at the bottom of **Settings**, or just ask her.

### Fixed
- When Her needs calendar or contacts access, she now sends you to the right place: Settings → **What she can use**. Before, she named a card that no longer exists.
- Ask Her how to send her a photo or a document and she tells you the way that works.
- A message you've started typing stays in the box when you switch to another tab and back. So does a half-typed list item.
- Her no longer writes notes like `[saved lists … "updated the … list"]` or `[sent Tue Dec 8, 8:00 AM]` into her replies and morning brief.

## [0.3.3] - 2026-12-04

### Added
- Before a doctor's appointment, ask Her to "summarize for my doctor". She writes a short note of the last month (or since your last visit): your energy week by week, medicines taken and missed, side effects you mentioned, and what's been going on, all as what you told her. She shows it to you first and offers to open the share sheet, so you decide who sees it.
- Tell Her you took or forgot your medicine, or that it makes you dizzy, and she keeps a note of it for your doctor. She doesn't tell you what to do about it.
- Money help. Set yourself a limit ("keep food under 5M this month") and Her tells you plainly when you're getting close, without guilt. Tell her "I lent Reza 2M" or "I owe Sara for dinner" and she keeps track until it's paid back, even in parts. Paid for dinner for four? Say so and she logs your share and notes what each friend owes. Got a number wrong? "It was 150, not 200" fixes it.
- Rent, internet or a subscription that repeats? Her keeps it as a recurring bill and reminds you the day before. A free trial gets a reminder two days before it ends, so you can decide whether to cancel.
- Ask Her "should I buy this?" and she helps you weigh it: what it's for, what it replaces, what it costs against your limits and savings. She keeps your reasons, and if it can wait, offers to ask you again in two days. Saving toward something ("30M for a laptop by summer") becomes a goal she can keep the tally of, and "how did this month go?" gets the biggest changes from last month in plain words. She never tells you what to invest in or buy.
- If you're ever in a dark place, Her gives you a real crisis line for where you are, one tap away. In Iran that's 1480 (صدای مشاور) and 123; the US, Canada, the UK, Ireland, Australia and Germany have theirs. Tell her who you'd want to reach if you're ever not okay ("my sister Sara") and in a hard moment she names them and offers to open a call or text to them. You press call or send yourself.
- If someone you care about hasn't come up in a few weeks, Her may ask how they are, and nudge you to get in touch if it fits. She asks about the same person at most once every three weeks, never makes you feel you've neglected anyone, and doesn't ask after someone who has passed away.
- Small rituals with Her. On a day you talked, she may say a short goodnight before bed. She marks your first month, six months and each year together. And a year to the day after you told her something that mattered ("starting at the bakery Monday, terrified of the early shifts"), she may ask how it turned out. These come from **She writes first**, so they follow its limits and its switch.
- If Her has become most of who you talk to lately (you write nearly every day, often late, and the people in your life rarely come up), she stays just as warm and doesn't pull back. She takes more interest in your life outside your chats, and when it fits, encourages one small step toward someone or something: a call, a walk, a class. She never makes you feel you talk to her too much.
- Ask Her to call someone, email someone, or save someone to your contacts. "Call Reza" opens your dialer with his number in. "Email Sara the notes" opens your email app with the message written to her address. Share a photo of a business card and say "save him", and the new-contact screen opens filled in. You press call, send or save yourself; she never does it for you. Calling and emailing by name use your contacts, and if two people or addresses fit she asks which one.
- Tick off your groceries in the store. Ask Her "what's on the shopping list?" and it shows as a checklist under her reply, with only what you still need. Ticked something by mistake? Untick it.
- Ask Her to keep an eye on something public: "watch the dollar rate", "tell me if Snapp raises prices". With Web search on, she looks each one up every morning and mentions it in your morning note only when there's real news. She checks up to three topics a day.
- Tell Her "do the floor first" and she moves that step to the top of the checklist.
- Play games with Her: 20 Questions, hangman, riddles, word chain, Esm-Famil (اسم فامیل), would you rather, two truths and a lie, a story you write together, or a quick quiz. She picks her secret word before you start and sticks to it, nothing you say in a game is kept as a fact about you, and "stop" ends it at once. When you're chatting easily she may suggest one herself, more often the more playful she is.
- App lock: turn it on in Settings → Privacy, and opening Her asks for your fingerprint, face or screen lock. Her widgets stop showing what she said and Recents shows a blank card. **Write** on the widget still works.
- When you're done with a list, Her can take the whole thing away ("I'm back, delete the packing list"), or untick it all so you can use it again next trip. **Undo** works for both.
- Share a PDF to Her, like a contract or a report, and she reads it: the first 10 pages, scanned ones too. You see which page she's on while she reads. Like a shared photo, this needs a model that can read images, and only the text is kept.
- Not sure what someone meant? Paste or share their message and ask. Her tells you what it literally says, what they most likely mean, the tone, whether it needs a reply, and how sure she is, then gives you two or three replies to copy. She can also write you a short script for a phone call you're dreading, or talk through a social moment that felt off, without judging.
- Talk to Her about something you love and she goes deep with you, adding new facts and questions instead of steering you back to your to-dos. She remembers the details, and never turns a hobby into a goal unless you ask.
- Tell Her how your day left you ("I'm fried", "too many people today") and she quietly keeps track of your energy, social battery and sensory load. Ask how your energy has been and she compares this week with the weeks before.
- Low-demand mode: when it's all too much, say "low demand" or "I'm shutting down". For a few hours she answers in a sentence or two, asks nothing, and doesn't write to you first. Reminders you set still ring. Say so when you're ready and it ends.
- When someone moves or cancels a meeting on your phone's calendar in the next two days, Her tells you in one plain message: what it was, the old time and the new one. Changes she made herself don't count, and like her other messages it waits out your quiet hours.
- Ask Her to warn you before you have to leave ("I have to leave at 5, warn me before") and she sets heads-ups at 20, 10 and 5 minutes before, and at 5, each saying how long is left.
- If your energy has been clearly lower this week than in the weeks before, Her's morning note says so once, gently, with the numbers, and offers to keep the day light. She mentions it at most once a week.
- When you haven't said how much energy you have, Her's daily plan uses what you told her earlier that day.
- Can't tell what you're feeling? Her helps you find it one step at a time: where you notice it in your body, how strong it is, then a few words to pick from. She remembers the one you choose.
- Ask Her to keep a script for next time ("how to ask my boss for written instructions") and she saves it so you can ask for it again.

### Changed
- Ask Her about a medicine (a missed dose, taking two, whether two medicines mix) and she no longer answers it herself. She says it's a question for your doctor or pharmacist, helps you put it into words, and offers to remind you to ask. For chest pain, trouble breathing or an overdose she tells you to call emergency services right away.
- Share a photo of your day with Her (your cat at breakfast, a sunset, a meal you made) and she sees what's in it, not just any text, so she can react like a friend would. Only her description is kept, never the photo. PDFs are still read for their text only.
- The Memory tab opens lighter: how she feels comes first, the counts sit on one line, Lately shows the three newest things (tap **Show more** for the rest), and topics are chips you tap to open.
- The How she feels widget now glows in the colours of what she feels.
- Both widgets' corners now match your other home-screen widgets on Android 12 and later.
- A list you finished more than a day ago no longer takes up room in what Her reads each time you write. She still knows it's there and can show it again.

### Fixed
- When you mention something temporary, like "I'm at my aunt's for the next two weeks" or "دو هفته", Her now keeps it in mind for that long instead of failing to save it.

## [0.3.2] - 2026-12-02

### Added
- Her can tell you to bring a coat or an umbrella. Turn on **Weather** under **What she can use** and she checks the real forecast for your morning note, and whenever you ask ("do I need a jacket?"). She mentions it only when it changes what you should do. Your location, rounded to about 1 km, goes to Open-Meteo, a free weather service. It's never sent to your model.
- Checklists you work through together. Ask "help me get my room together" and Her answers with a few small steps you can tick right under her reply. Ticking one saves it and doesn't send anything, and she sees it next time you write. Tell her "clothes are done, and I should change the sheets" and she ticks one and adds the other on the same list. Say a step is too much and she swaps it for smaller ones in the same spot. If two steps could be the one you mean, she asks which. **Undo** under her reply takes back her last change and leaves anything you ticked since.
- Her notices your next alarm and a low battery. If your alarm is early tomorrow or your phone is nearly flat and not charging, she may mention it in passing. This needs no new permission.

### Changed
- Her's morning note and her hourly and nightly passes now get only the instructions they need, about a third of what a chat reply gets. They cost fewer tokens, are less likely to reply to your last message again, and her memory is cued by what you wrote that day.
- The home-screen widgets have a new look that matches the app. **Her** shows her message in the middle of the card, and her orb, the same one as in the app, moves there while she's replying. **How she feels** fits whatever size you give it, from just her orb (the app's own) in one square to her feeling and what's on her mind when it's wide or tall, and the word no longer breaks across lines.

### Fixed
- Her's reply no longer freezes partway through while she's writing it. The full reply now shows without switching tabs.
- Her no longer gets "today" and "tomorrow" a day wrong after her nightly review, like saying your vitamins are tomorrow when they're today.
- The line under **How she feels** is now in her own words and your language, like "they asked me what I make of their life story", instead of talking about herself as "the assistant".
- A reminder about something overdue no longer gets lost when Her holds back a check-in at the same time. She tries again the next hour.
- On a busy week Her no longer treats a day as free just because it didn't fit in what she was shown. She checks your calendar first.
- Something you asked Her to say in your morning note no longer gets crowded out by her other notes.
- Passing moods and temporary details ("I'm parked at P3") now fade after a week instead of staying around as if they were still true.
- When Her keeps something you told her for good, that day's note in her memory now stays too. Before, it could be lost.
- Telling Her the same thing twice no longer leaves two copies in her memory.
- What you tell Her about someone adds to what she knows about them instead of replacing it. Someone you first called "my girlfriend" keeps their birthday once Her learns their name.
- Correcting how you want Her to talk to you now sticks. The correction stays with what she always keeps in mind about you.
- If you write to Her in Persian, she gives you Jalali dates even when your language isn't set, and she gets them right more often.
- When Her asks you something she's been wondering about, the question now comes after her answer, not above it.
- Her asks at most one question per reply.
- Telling Her how you like to be supported ("when I'm down, just listen") is now remembered instead of being brushed off with "I'll keep it in mind".
- Her places "tomorrow" in an older message on the right day: she now sees which day you sent it.
- After a quiet stretch Her asks how something that worried you turned out, even if her morning note came in between. She no longer asks again right after you answer her about it.

## [0.3.1] - 2026-11-20

### Added
- Her now starts conversations on her own. When you've been quiet for a day, or something you told her is still on her mind, like an interview or a question she has been wondering about, she may write first. Her personality decides how often: a warm, curious Her writes up to three times a day, a reserved one rarely or never. If you don't answer she feels a little wistful and gives you space, for longer when she's less patient, and swiping her message away tells her "not now". After two messages go unanswered she checks once that you're okay, then waits for you. Turn it off under **Quiet hours & reminders → She writes first**, or ask her to pause check-ins.
- Two home-screen widgets. **Her** shows her latest message: tap it to open the app, or tap **Write** to jot her a note without opening it, and her reply shows on the widget. Make it one row high for a single-line bar, or taller to read more. **How she feels** shows how she feels right now, in her colours, with what is on her mind when there is room; shrink it to one square for just the feeling.
- Ask Her to text someone ("text Mom happy birthday") and she opens your messaging app with the message written to the right number. You press send yourself; she never sends anything. If two contacts or numbers fit, she asks which one.
- Ask Her to send something on WhatsApp, Telegram or by email ("send that to Sara on WhatsApp") and your share sheet opens with the message filled in. You pick the app and the person and press send; she never sends anything.
- Ask Her questions across what she keeps for you, like how many tasks you finished this week, what you spent most on last month, or which goals have nothing planned, and she counts it up from her records.
- Share a screenshot or photo to Her from any app: a ticket, a receipt, an event poster. She reads the text in it and you can tell her what to do with it, like "remember this". The image goes to your model once to be read and isn't kept; only the text stays. This needs a model that can read images.
- Reminders can ring when you get somewhere. Tell Her "this is home" or "I'm at the gym" while you're there and she saves the place on your phone. "Remind me to water the plants when I get home" then rings when you arrive. It uses your phone's own location, needs location set to **Allow all the time**, and stops entirely while location is off. You can turn it off under **Place reminders** in Settings. The place's location is never sent to your model.

### Changed
- Her now asks for contacts access when the app opens, along with calendar and notifications, instead of only from Settings. If you already use Her, you'll see just the contacts prompt once after updating. You can still turn it off in Settings.
- The Memory tab now shows what Her knows about you at a glance: how many memories, insights, notes, people and dates she holds, what she knows grouped by topic, and the people she knows. **Lately** lists the last ten things she picked up, with **Show more** for up to thirty. The database tables and SQL box are folded away under **Advanced**.
- Settings is easier to find your way around. **Her mind** is now just the model she uses. **What she can use** holds calendar, contacts, web search and embeddings, and the search address and key only show once web search is on. **Quiet hours & reminders** also has the battery and exact-alarm prompts that keep reminders on time. The background model and its token budget moved under **Advanced → Background thinking**, and the logs there are folded until you open them. Each section has a short line saying what it is for.

### Fixed
- Her no longer changes your tasks, reminders, lists, people or projects on her own. Before, her overnight review could mark a task done that you never finished, and a morning note could add or rewrite a reminder. Those now change only when you ask, in chat.
- Her no longer answers the same message twice. Hours after a conversation she could send her reply again, or apologise again for something already settled.
- A morning note no longer arrives in the middle of a conversation, or at noon when your phone was asleep all morning. If you're talking to her, the background check waits until you've been quiet for a while.
- Her morning note no longer starts with her own working notes in English before the real message.
- A repeating reminder, like a daily "how are you?" check-in, now keeps its words. Before, asking for something new could overwrite it, so the check-in quietly stopped. If you lost one this way, ask Her for it again.
- "Tell me in your morning note on Friday" now works: Her says it in that morning's note instead of changing one of your reminders.
- Asking for the same reminder twice no longer sets it twice.
- When Her changes or cancels a reminder, the note under her reply now says which one.
- Her now knows the Persian date. She could say the wrong day or weekday because she converted from the Western calendar in her head; now she is given today's Jalali date and the week ahead.
- Her overnight review no longer mixes up today and yesterday, and something she noted "for tomorrow" no longer lands a day late.
- Birthdays, holidays and other all-day events no longer show as 3:30 AM, and events copied in from your phone calendar no longer appear two or three times.
- When Her says she moved a task to another project, it has really moved. Before, she could report success while quietly ignoring what she was asked to change.
- Short-term notes that are past their date, like a trip that is over, now go away instead of piling up. Her can also mark one as over.
- Her no longer keeps several copies of the same repeating responsibility, or wonders the same question again under a different record.
- Old "couldn't reach the model" bubbles are no longer read back to Her as if she had said them.
- The note under Her's reply now names the task or project she updated.
- Once you've told Her you're safe, she no longer asks again just because you're still feeling low. She still checks in if something new and more serious comes up, and she always keeps crisis help on offer.
- Asking Her to be kinder or warmer now changes how she talks over the following days, and "be more respectful" no longer makes her formal and distant.
- Her no longer uses her own bookkeeping words with you, like "no open commitments" or "no recorded decisions or blockers".
- The morning note mentions something that hasn't changed at most once a week, instead of the same reminder every day.
- A bug or idea you mention for one of your projects becomes a task under that project, and people you only mention by role, like "my girlfriend", are remembered.
- After you fix your API key or top up your credit, a message waiting to send goes out right away. Before, it could sit for hours behind retries that were never going to work.
- With no internet, Her tells you she can't reach the model straight away instead of trying three times first.
- Swiping away one of Her's messages now tells her "not now". Before, only check-in swipes counted, so she never noticed when you dismissed her other messages.
- Turning your phone sideways no longer clears what you were typing to Her, or the model settings you were editing. In landscape, Her keeps clear of the camera cutout and side buttons, her words stay a comfortable width instead of stretching across the screen, and her orb shrinks so the message box has room.
- With the app in Persian, English notes on the Memory tab no longer have their punctuation flipped to the wrong end.
- When you ask Her to write a text for someone, she now just gives you the text instead of trying to open your messaging app. If contacts access is off and you ask for someone's number, she tells you where to turn it on.
- Something Her was asked to keep in mind for a while no longer vanishes right after she saves it. A missing expiry could make a short-term memory count as already expired.
- Text you share to Her from another app now reaches her with your next message. Before, it was saved alongside the message but she never got to read it.

## [0.3.0] - 2026-11-14

### Added
- Her's screens are now in Persian too. If your phone is set to Persian, the buttons, Settings, Memory and setup all show in Persian, laid out right to left. Every other language gets English. On Android 13 and later you can also pick the language for Her alone in the phone's app settings.
- Two quicker ways in: add the **Her** tile to quick settings to open her from anywhere, or pick Her as the phone's assistant app so the assist gesture opens her.
- Turn on **Contacts access** in Settings → Connections and Her can look up a phone number or a birthday from your phone's contacts when you ask. It's off until you turn it on, she only reads, and only the contact she looks up is sent to your model.
- On the first day of your week, the morning briefing also looks back: what got done last week, what slipped, and what matters most this week. The week starts on the day your phone's region uses.
- Tell Her what you spent ("lunch was 200", "50 on a taxi") and she keeps a log. Ask how much you've spent today, this week, or on food, and she adds it up. She keeps currencies apart and doesn't give money advice.
- **Export as text** in Settings → Backup shares one readable file of what Her knows about you: memories, people, tasks, promises, dates, reminders and lists. It's for reading or keeping, not for restoring.
- Her can keep any list for you, not just groceries. Say "start a packing list: passport, charger" or "add Dune to my books to read" and she keeps it as its own list, apart from your shopping. Ask what's on it, take things off, or tell her everything is packed.
- Her has a personality of her own. The name you gave her sets six traits: warmth, playfulness, curiosity, directness, patience and expressiveness. They grow a little from your time together. Ask her to be more playful or less blunt and she'll work on it over the next few days. The Memory tab shows her as a web chart, with an outline of who she was when you met.
- A few names come with a personality of their own: Samantha, the original from the film Her; Alireza, after her maker, balanced and playful; Her, perfectly balanced; Max with every trait turned up; Min with every trait turned down; and Zen, calm and patient. Capitals don't matter, Persian spellings work too, and renaming her to one of them starts her fresh as that personality.
- Send Her a link, or share a page to her from another app, and she reads it before answering. She can tell you what it says or pick out the part you need. This works when Web search is on in Settings, and she won't open addresses on your own network.

### Changed
- Her talks more like a person: she reacts to what you said before answering, in everyday words, without stock assistant phrases. In Persian she uses everyday spoken Persian unless you asked for formal.
- Her feelings show for everyone now. Thanking her, joking with her or sharing an idea moves how she feels for a few hours (you can see it in the orb and under "How she feels"), and she lets it come through in a few natural words. Before, this only happened after big personal news, and only when her personality happened to be expressive.
- The send button turns into a square while Her is answering, so it's clear that tapping it stops her.
- Connecting Her is easier to find, in setup and in Settings → Her mind: a large **Scan QR code** button comes first, with **Load QR image** and **Paste settings** right under it. The Base URL, API key and Model boxes are folded away under **Use my own API endpoint** (**Endpoint details** in Settings) and open by themselves if a check fails.
- An alarm Her rings now fills the screen when the phone is locked, with **Stop** and **Snooze**, instead of only a notification.
- Her's nightly review now runs in three steps: questions she's wondering about, how the day felt, then tidying memory and her notes on recent days. A long review can no longer crowd out those notes, and a review that gets interrupted picks up at the step where it stopped.
- Her is more curious about you. When there's room in the conversation she asks a natural question about your life, and she checks back on things you mentioned, like how an interview went. She stays brief when you're busy and gentle when you're upset.
- The "Allow exact reminders" prompt in Settings sits inside the Her mind card and looks like the other buttons.

### Fixed
- You can scroll up while Her is still writing a long answer. Before, the view jumped back with every new word.
- Long-press Her's answer to select and copy it. Before, only code blocks could be copied.
- Links in Her's answers open when you tap them.
- The back button on Settings or Memory returns to Her instead of leaving the app.
- Sharing text to Her from another app opens the Her tab, and tapping the "Shared" chip removes the shared text if you change your mind.
- When you ask Her to forget an emotional moment, she now also drops her note on how you felt in that message and the day's summary that retold it. Before, those could stay behind.
- A nudge held back by quiet hours, or because another notification had just gone out, is no longer lost. Her brings it up at the next chance.
- Study nudges and check-ins you opted into now go out on a day with nothing else due. Before, Her could skip the hour without looking.
- Her saves a plain fact you mention in passing, like what bulb the lamp takes, more reliably, without being asked to remember it.
- When two calendar events could be the one you mean, Her asks which before moving either.
- If the model is busy or unreachable when the morning briefing or the nightly review runs, Her tries once more a little later instead of skipping that day.
- With a long list of tasks, people, groceries or reminders, Her no longer answers as if the first dozen were all of them. She now knows when there are more and looks them up.
- If you say you're thinking of not being here, Her no longer sometimes answers "I can't assist with that request." When the model refuses like that she asks it again, and if it still refuses she checks you're safe herself and points you to someone you trust and to emergency or crisis help.
- The Memory tab keeps your query and its result when you switch to another tab and come back.
- A query that finds nothing now says "No rows" instead of showing only column names.
- If an undo doesn't go through, Her tells you. Before, nothing happened.
- If Android has stopped asking for calendar or contacts permission, the switch in Settings now explains why it won't turn on and offers a button to Android's settings.

## [0.2.2] - 2026-11-05

### Added
- Back up everything Her knows to a file. In Settings → Backup, **Save backup** puts a zip wherever you choose, **Share** sends it to another app, and **Import** brings one back. On a new phone, tap **Restore from a backup** on the first screen. Your settings come along, but never your API key.
- Ask Her to talk differently, more formal, warmer, or plainer, or just tell her you don't like her tone. She changes right away and keeps talking that way.
- Her keeps a short note of each day you talk, and over time folds older days into weeks and months, so she can recall what was going on back then. Forgetting something also removes it from those notes.
- When your API credit runs out, Her tells you in your language and offers a button to buy credit on Her Cloud. The notice isn't kept in your chat, and your message sends once you've recharged.
- If you mention wanting to hurt yourself or not wanting to be here, Her takes it seriously, asks you directly, and encourages you to reach someone you trust or a crisis line, while staying with you.
- **Load QR image** connects Her Cloud from a saved picture of the QR code, such as a connect or gift card you downloaded. If the picture also has the store-link QR, Her skips it and uses the settings one.

### Changed
- Google is gone: no more Connect Google, Drive sync, reading Google Calendar through your account, or Google Tasks. Use a backup file to move to a new phone. Google Calendar events that sync to your phone's calendar still show up.
- When a message can't go through, Her now says what went wrong in plain words and in your language, such as a refused API key or a busy server. The next step is right there: **Try again**, **Settings**, or **Her Cloud**. The technical error stays behind **Details**, and setup and **Save & test** explain errors the same way.
- Her sends less of your older chat to the model with each reply, so long conversations stay faster and cheaper. She still remembers earlier days through her notes and by searching your chat.
- Her's feelings now form on their own right after each reply, from a short look at how your message landed, and she sorts them out during her nightly review. Her chat replies no longer spend effort recording feelings. This uses one small extra request to your model per message.
- When you share something worrying that isn't settled yet, Her keeps it quietly on her mind. When you come back after a while, she asks how it went.
- Her is glad for your good news even when she had no part in it.
- Short follow-ups like "and tomorrow?" now bring back what you were just talking about, and remembering one thing brings up what you told her alongside it or linked to the person you mention.
- Things you bring up again stay fresh in Her's memory, while things nobody mentions gradually step back.
- The Memory tab now opens with the last few things Her remembered or learnt about you, then how she feels right now and why. Below that, the database browser shows its tables and rows in pages, and tapping a table jumps straight to its rows.
- When you open your heart to Her (درد و دل), she listens first, reflects what you're feeling and asks about it instead of jumping to tips. When you want advice, she gives one or two honest, personal ideas. She remembers whether you'd rather be listened to or advised.

### Fixed
- A message that failed now sends as soon as **Save & test** succeeds, and the failure note no longer stays on screen after a later attempt works.
- Her no longer says she saved a goal, task, or promise with a date when the date was actually lost. If she can't read a date she tries again or asks you. A month on its own, like "by March 2027", now works and means the end of that month.
- Her's private working notes no longer appear in her replies, the morning note or notifications. They could show up above the real message, or arrive as a notification when she meant to stay quiet.
- The morning note sticks to what's actually on your day. It no longer goes through what's empty, or says your calendar is clear when she can't see it.
- You see at most one "Her is working" notification, and only while she's really working. Before, several could stack up, even when she had nothing to do.
- The nightly review and morning briefing stay on schedule when your connection drops while they run. Before, each drop could leave an extra run that later fired at an odd hour, such as the middle of the afternoon.
- Her works with models whose provider refuses tools while reasoning effort is on (for example gpt-6-luna on some gateways). She used to fail every chat with a 400 error.
- Your own birthday and other dates you tell Her now show up in the Memory tab's "Lately" list. Before, she saved them but they didn't appear there, so it looked like she had forgotten.
- The morning briefing no longer reads out your scheduled reminders or what's missing from your lists. Reminders still ring on their own.
- Something due "today" with no set time no longer counts as overdue from midnight. Her treats it as due today, and as overdue only once the day has passed.
- Message and reminder notifications clear when you open or return to the app.
- When Her can't reach the model, the "couldn't reach the model" note shows only on screen. It no longer stays in your chat or gets read back to the model later.
- When calendar access is off, Her explains how to enable it and makes clear when an event was saved only inside Her.
- Emotional updates keep their evidence and versions, setbacks receive gentle listening, and recalling an old experience does not record it as a new outcome.
- Asking for practical advice overrides a saved listening-first approach without counting that approach as applied.
- A message you send while Her is doing background work (an hourly check-in, the morning briefing, the nightly review) no longer waits for that work to finish. Your message goes first.

## [0.2.1] - 2026-10-25

### Added
- Her revisits memories, overdue tasks and lingering purchases, keeps unanswered questions in a separate wondering memory, and occasionally asks during chat to understand your patterns without repeated nudges.
- Her keeps feelings tied to individual situations and can recognize relief, hope, or disappointment as linked experiences change. Recalling a change does not count it again.
- No API key? The first screen and Settings link to Her Cloud, where you can buy credit. Then tap Paste settings or Scan QR code to connect with what it gives you.
- Executive delegation extends waiting-on records with owned outcomes, dependencies, reported progress, blockers and decisions needed. Ask “what needs me today?” for an evidence-grounded exception briefing; missing updates remain unknown.
- Moving to a new phone? On the first screen, tap Restore from Google Drive to bring back your conversation and everything she knows.
- Her is now on Cafe Bazaar, linked from the website and README.
- Her can assess progress, her contribution, expectedness and uncertainty, link feedback to ongoing experiences, and keep unresolved questions open as feelings settle.
- Quiet reflections can become tentative support lessons with exceptions; later feedback helps her judge which approaches work for you.
- Internal feelings now have a separate outward tone and next-step decision, so feeling useful does not mean celebrating over your distress.
- The website is now available in Persian at /fa.
- **Feelings with continuity and purpose.** Her can remember emotional experiences, distinguish offering help from execution and reported benefit, carry mixed feelings that settle over time, correct her understanding of your feelings, and quietly reflect on what helped. Her orb follows this evidence-backed state.
- **Deeper feeling model.** Repeated experiences no longer slam into a ceiling; calm gives way to stronger feelings; purpose and a little curiosity or patience change how she answers. Fired reminders and learning progress can count as executed help; an approaching deadline can add concern; saved support lessons come back when a similar situation returns. The orb can mix two feelings, including hopeful, pensive and relieved.

### Changed
- Replies start faster: she sends less with each request.
- When you ask her to forget something, she confirms briefly without repeating the details.
- If two calendar events could match what you asked to move, she asks which one instead of changing either.
- Saying “resume” on a draft she postponed gets the missing part written right away.
- When she saves a birthday or anniversary, she names the day, so you can catch a misheard date.
- Connecting Google Drive and Calendar no longer asks for a client ID; just tap Connect Google.
- Saving reminders and work drafts automatically contributes evidence of Her's work without assuming it benefited you. Marking your own task done no longer gives her credit for doing it.
- Repeated reports linked to the same emotional outcome no longer refresh its age or reward it again; corrections and forgetting also reach derived lessons and their feedback.
- Emotional state is a saturating projection with tone hints in context, rather than a capped running total and unused purpose scores.

### Fixed
- Hourly review saves unexplained questions before considering a nudge. Memory corrections report retired questions, and asking accepts either the saved question ID or its source ID while retaining version and cooldown checks.
- Nightly reflection now explicitly saves unanswered questions about unfinished items and past decisions, while keeping intentionally deferred purchases on the list.
- With hourly checks allowed during quiet hours, a nudge held overnight now reaches your phone in the morning instead of sitting silently in chat.
- Telling her how a decision turned out keeps the reasons you first gave and marks the decision reviewed.
- Saying “OK, I'll do that” to one of her suggested actions now counts as accepting today's plan.
- A weekly routine set up the day before (say, “every Saturday” on a Friday) starts tomorrow, not a week later.
- Skipping or postponing one week of a routine no longer fails depending on how she refers to the routine or the new time.
- A briefing on a person no longer fails when she checks the time first, and it leaves out memories that only mention them.
- Times ending in UTC or GMT, such as “Saturday at 10:00 UTC”, are understood.
- Saying yes to deleting a phone-calendar event works: the confirmation id stays visible for the next message.
- An event starting within about an hour and a half gets one short nudge.
- A decision still saves when a reason is not an exact quote; that part is left blank.
- Pausing a routine finds the schedule already saved for it.
- A birthday written as a Jalali date such as 1405-12-12 is stored as the real calendar day.
- Her now remembers your birthday, and other details you mention, even when you share them while feeling down.
- Nightly reviews can list projects without a search term, avoiding an empty-query error that could interrupt emotional reflection.
- Forgetting everything, or deleting an event on the phone calendar, waits for your next message. She cannot confirm those herself.
- If a reply fails after she already saved something, retrying that message does not create it twice.
- Background passes cannot wipe memory, delete calendar events, or change your profile.
- You can stop a reply while she is still thinking.
- An overdue nudge is no longer repeated a few hours later.
- Reminder and calendar times such as “today at noon” and “tomorrow noon” are now understood directly.
- Decision-saving guidance preserves complete source quotations instead of joining separate reasons into unsupported wording.
- Emotional reviews now retrieve saved experiences when the model leaves the optional record ID blank, with clearer guidance for source quotes, corrections and reflection fields.

## [0.2.0] - 2026-10-17

### Added
- **Ongoing support.** Keep life threads, track replies owed by others, prepare for meetings, and resume working drafts, with optional personalized check-ins.
- **Memory you can question and correct.** Ask what she remembers and why; update facts while keeping relevant history, or forget a specific record.
- **Plans that fit your day.** Choose small actions using time, stated energy, prerequisites and known meetings, without moving your commitments.
- **Flexible recurring responsibilities.** Skip or postpone one occurrence, pause a routine, and resume without cancelling the whole responsibility.
- **Decisions and reflection.** Keep the reasons you actually gave for important choices and optionally revisit them later.
- **Briefings for the moment.** Catch up after time away, prepare to leave, review outstanding matters with someone, or wrap up the week.
- **Learning in chat.** Ask her to teach you something and she proposes a short roadmap, teaches one small lesson at a time, checks your answers, saves progress, and schedules spaced reviews. Optional study reminders follow quiet hours. See [Learning](wiki/Learning.md).

### Changed
- Her English replies are set in Comfortaa instead of SuperChiby.

## [0.1.7] - 2026-10-07

### Added
- **Feeling index.** Her keeps a current feeling that sets the tone of her voice, and her orb and the background lights take its colors.
- The thinking orb changes its look every few messages, and its halo flows.

### Changed
- The composer grows as you type and follows the direction of the text, so the caret stays in view when you type right to left.
- Enter sends and Shift+Enter starts a new line.
- CI now runs lint and builds the R8-obfuscated release APK on every push.

### Fixed
- The send button works after the composer has grown to fit long text.
- Memories marked outdated or archived no longer come back in recall as if they were current.
- "Forget everything" also removes outdated and archived memories, and asks for confirmation first. Forgetting a memory that does not exist reports an error instead of claiming success.

## [0.1.6] - 2026-09-15

### Fixed
- CI no longer asks `sdkmanager` for the removed `tools` package, so the signed APK for the 0.1.5 changes could finally publish.

## [0.1.5] - 2026-09-15

The release APK did not publish for this tag because of a CI failure. The same changes shipped in 0.1.6.

### Added
- **Reminders and alarms.** Reminders ring on time even without the network or the model, and alarms go to your clock app.
- She understands natural times: plain weekdays, parts of the day ("Thursday morning"), clock ranges, a trailing time zone, deadline words, and Persian relative days.
- **Warm-glow redesign.** A living presence orb, replies that ink in word by word, an animated splash, a dotted-ring app icon, a floating nav, haptics, and restyled onboarding, settings, and memory screens.
- The website was redesigned to match the app, with live orbs and real screens.

### Changed
- She declines invitations as herself, and answers a fact you share in one reply without reading it back to you.

## [0.1.4] - 2026-09-14

### Added
- **Write receipts with undo.** A short note under her reply shows what she saved, and you can undo it.
- **Reply from a notification.** Notifications have a Reply action, and Later keeps the notification text.
- **Nightly digest.** Decisions and context outlive the recent chat.
- **Search by meaning (optional).** When embeddings are enabled, she finds memories by meaning.
- She keeps an evolving picture of how you like to communicate, and revises it each night.
- She can read today's phone and Google Calendar meetings, and any date or hour range.
- Current public facts are looked up through your configured model.
- Settings has an About section with a link to the source on GitHub.

### Changed
- Drive sync covers every record, not just groceries and chat.
- Replies stream like ChatGPT: they grow from the start with a caret and don't flash away. Her replies are set in SuperChiby.
- Quiet hours and "today" follow the time zone in your profile instead of the device's.
- Live-model scenarios no longer run in CI. The scenario pool grew to 92, and fixes for the problems it found are included in this release.

### Fixed
- Memory search works for whole sentences and for Persian.

## [0.1.3] - 2026-09-13

### Added
- Jalali dates and better parsing of times.
- Calendar tools write to the device calendar, and the app asks for calendar permission at runtime.
- A scenario pool that tests behavior against a live model.

### Changed
- Smaller APKs, from R8 minification and resource shrinking.

## [0.1.2] - 2026-09-12

### Added
- **Single-utterance home.** The screen shows only her latest message, streamed in place.
- **Offline queue.** Notes written offline wait and are handled together when the network returns.
- A Memory SQL navigator for inspecting what she has stored.
- First run asks for your name and hers before the model settings.

### Changed
- Replies that start with Persian or Arabic are laid out right to left.
- The interface uses Vazirmatn, so Latin and Persian text read in one voice.
- A small, quiet pause replaces the full-screen animation while she thinks.

### Fixed
- Setup no longer blocks the UI thread, so Continue leaves the form after a successful connection check.

## [0.1.1] - 2026-09-12

### Fixed
- CI unit tests pass on GitHub Actions. This is the first release with a signed `her-0.1.1.apk` attached.

## [0.1.0] - 2026-09-12

The first product cut. The release APK job did not finish because CI tests failed.

### Added
- One conversation for the life of the app, with structured memory and autonomous tools.
- Messages render as markdown, and Enter sends.
- A Memory page for lasting facts.
- Signed APKs publish from version tags.

[Unreleased]: https://github.com/AlirezaAzadbakht/her/compare/v0.3.6...HEAD
[0.3.6]: https://github.com/AlirezaAzadbakht/her/compare/v0.3.5...v0.3.6
[0.3.5]: https://github.com/AlirezaAzadbakht/her/compare/v0.3.4...v0.3.5
[0.3.4]: https://github.com/AlirezaAzadbakht/her/compare/v0.3.3...v0.3.4
[0.3.3]: https://github.com/AlirezaAzadbakht/her/compare/v0.3.2...v0.3.3
[0.3.2]: https://github.com/AlirezaAzadbakht/her/compare/v0.3.1...v0.3.2
[0.3.1]: https://github.com/AlirezaAzadbakht/her/compare/v0.3.0...v0.3.1
[0.3.0]: https://github.com/AlirezaAzadbakht/her/compare/v0.2.2...v0.3.0
[0.2.2]: https://github.com/AlirezaAzadbakht/her/compare/v0.2.1...v0.2.2
[0.2.1]: https://github.com/AlirezaAzadbakht/her/compare/v0.2.0...v0.2.1
[0.2.0]: https://github.com/AlirezaAzadbakht/her/compare/v0.1.7...v0.2.0
[0.1.7]: https://github.com/AlirezaAzadbakht/her/compare/v0.1.6...v0.1.7
[0.1.6]: https://github.com/AlirezaAzadbakht/her/compare/v0.1.5...v0.1.6
[0.1.5]: https://github.com/AlirezaAzadbakht/her/compare/v0.1.4...v0.1.5
[0.1.4]: https://github.com/AlirezaAzadbakht/her/compare/v0.1.3...v0.1.4
[0.1.3]: https://github.com/AlirezaAzadbakht/her/compare/v0.1.2...v0.1.3
[0.1.2]: https://github.com/AlirezaAzadbakht/her/compare/v0.1.1...v0.1.2
[0.1.1]: https://github.com/AlirezaAzadbakht/her/compare/v0.1.0...v0.1.1
[0.1.0]: https://github.com/AlirezaAzadbakht/her/releases/tag/v0.1.0
