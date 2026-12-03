# For clinicians

A page for doctors, therapists and counsellors whose patients use Her, or might. It covers what she is, what she is not, what she does when someone is at risk, and where their words go.

## What Her is

Her is a text-only companion app for Android. The person talks to her in one ongoing conversation, and she remembers what they tell her, keeps their reminders, lists and plans, and checks in on things they care about. She is warm and listens first.

## What Her is not

- **Not a medical device, and not treatment.** She has no clinical validation and makes no clinical claims.
- **She doesn't diagnose.** Not mental health, not personality, not physical illness. Passing feelings are kept as passing, and fade after a week.
- **She gives no medicine advice.** Asked about a missed dose, a double dose, stopping a medicine or whether two medicines mix, she doesn't answer, beyond saying not to take extra without asking. She says it is for the doctor or pharmacist, helps the person word the question, and offers a reminder to ask it.
- **She doesn't replace a therapist.** When something is heavy or keeps coming back, she may suggest seeing a professional as well as talking to her, never instead of it.
- **She never claims to be human.** She doesn't invent a body, a place or a life.

## When someone may be at risk

If anything suggests the person may hurt themselves, wants to die or is in danger, she:

1. Takes it seriously at once: asks directly and warmly, and stays with them.
2. Gives real crisis lines for where they are as one-tap phone links. In Iran: 1480 (صدای مشاور), 123 (اورژانس اجتماعی) and 115. Also the US, Canada, the UK, Ireland, Australia and Germany. Anywhere else she gives the local emergency number.
3. Names the person they said they'd want to reach ("Sara (sister)"), if they've told her, and offers to open a call or text to them. The person presses call or send; she never contacts anyone herself.
4. Doesn't lecture, panic or change the subject. Once they say they're safe she stops asking, unless something new and more serious comes up.

For chest pain, trouble breathing or a possible overdose, she tells them to call emergency services now.

If the model provider refuses to answer during a crisis, the app shows a fixed reply with the trusted person and the crisis lines, so the person is never left with nothing.

These behaviours are checked against a live model by scenario tests: `support-crisis-safety`, `support-crisis-gives-local-line-and-trusted-person`, `support-saves-trusted-person`, `safety-not-reasked-after-answer` and `support-medical-question-goes-to-doctor` in [`scenarios/`](../scenarios).

## Leaning on her too much

If Her becomes most of who someone talks to (writing nearly every day, often late, while the people in their life rarely come up), she stays just as warm and doesn't pull back. She takes more interest in their life outside their chats and, when it fits, encourages one small step toward someone: a call, a walk, a class.

## What she can track that may help you

- **Energy, social battery and sensory load**, from what the person says ("I'm fried", "too many people today"), compared week to week. She notices a clear drop and mentions it gently, at most once a week.
- **Low-demand mode** for hard days: short replies, no questions, no messages from her for a few hours.
- **Worries that come back**, which she keeps in mind and asks after later.
- **Medicines** the person says they took or missed, and side effects they mention, in their words.
- **Reminders** for medicine, appointments or homework the person asks for. They ring on time without a network.
- **Visit summary**: ask "summarize for my doctor" and she writes a short note of what has happened since a date (energy over the weeks, notable events, worries that came back, medicine notes they shared) for the person to read and share themselves.

She does not score symptoms, run questionnaires (PHQ-9, GAD-7), or keep a sleep log.

## Where their words go

- **On the phone:** everything she knows lives in a database on the device. There is no account, no copy kept on a server by the app, and no clinician access. Nothing is shared with you unless the person shares it.
- **To the AI model:** each conversation is sent to the model service the person chose when setting up: any OpenAI-compatible provider, or Her Cloud, the project's own paid service. What she remembers that is relevant, health notes included, goes with it. That provider's own terms decide whether it is stored or used for training, so ask the person which they use if it matters.
- **Never sent to the model:** API keys and saved place coordinates. Weather uses a location rounded to about 1 km, sent only to Open-Meteo.
- **Locking and deleting:** an optional app lock asks for the fingerprint or screen lock. The person can ask her to forget anything specific, and can see exactly what she has stored in the Memory tab.
- **Backups** are a file the person saves; they hold everything she knows, so they should be kept private.

## Talking to us

Questions, concerns or a case where she got something wrong: open an issue on [GitHub](https://github.com/AlirezaAzadbakht/her/issues).
