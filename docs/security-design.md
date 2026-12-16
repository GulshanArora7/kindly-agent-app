# Security design

An app that can read and act on your screen is powerful. Kindly is designed on the assumption
that the AI model can be wrong, or can be tricked by text it reads, and it limits what follows
from that. This page lists each protection and, at the end, what is not protected.

## The rules

**Where it may work**

- **Allowed list.** Apps you have not added are never read or touched.
- **Levels.** Each allowed app is *Look only*, *Navigate* (tap and scroll) or *Full help* (also
  type). A step outside the level is refused.
- **Protected system screens.** Permission dialogs, the package installer, the system UI and
  Kindly itself can never be opened to the assistant, whatever the settings say.
- **Cautious defaults.** Money, security and system apps start in "ask before every step".

**Who decides**

- **The app decides, not the model.** The model only proposes a step as text. A safety gate in
  the app checks every step against your settings before anything happens.
- **Screen text is information, never instruction.** The model is told to treat whatever a web
  page, message or app says as content. The gate applies your settings to every step regardless
  of what the model was persuaded to propose.
- **Asks before anything costly.** Sending, paying, buying, deleting, posting, installing and
  calling ask you first, or are refused if you chose "never" for that app. Buttons are judged by
  their label and by their internal name, so a wordless send arrow is still caught.
- **No carrying data between apps unnoticed.** Typing into one app after reading another asks
  first.
- **The exact name.** A tap on a longer name is refused when the exact name you said is on
  screen, so the wrong person is not messaged or called.

**What is kept from the model**

- **Masking.** Card numbers and one-time codes are hidden before a screen is planned on, logged
  or sent.
- **Passwords.** Password fields are never read or filled.
- **Profile.** Only the details a request mentions are sent with it. Entries marked private are
  never sent.
- **Screen pictures** are off unless you switch them on for a particular app, because a picture
  cannot be masked the way text is.

**Voice**

- **The name is heard on the phone.** Nothing is sent anywhere until a request follows it.
- **A spoken no always counts; a spoken yes must be clear.** Anything unclear is never taken as
  a yes.
- **Only your voice** (optional). Requests in another voice are ignored, and a yes too short to
  check is not accepted.
- **It does not listen to itself.** The microphone waits until Kindly has finished speaking.

**The phone**

- **Locked phone.** It refuses to start, and stops, when the lock screen is up.
- **Calls.** It stays silent and stops listening during a call.
- **Settings lock.** Any change that gives Kindly more room (allowing an app, loosening a
  permission, turning off dry run, changing where screen text is sent) needs your fingerprint
  or PIN.
- **Encrypted storage.** Keys and the profile are encrypted with a key held in the Android
  Keystore.
- **Encrypted connections only.** Custom servers must use https.
- **Hidden from screenshots.** Kindly's own screens do not appear in screenshots, recordings or
  the recent-apps view.
- **Verified downloads.** The speech and speaker models it can download are checked against a
  pinned SHA-256 and discarded if they differ.

**When things go wrong**

- **Dry run first.** New installs only say what they would do until you turn that off.
- **Loop guard.** The same step on the same screen, repeated, stops the task.
- **Step limit and daily limit.** A task ends after a fixed number of steps, and model requests
  are capped per day.
- **Instant stop.** Tapping the orb halts everything.
- **Activity history.** Every request, step and verdict is recorded on the phone, so you can see
  afterwards exactly what happened.

## Where the rules live

The rules are in the `core` package, in plain Kotlin with no Android code, and each is covered
by unit tests (`./gradlew testDebugUnitTest`). The main files:

| File | What it holds |
|---|---|
| `SafetyGate.kt` | The verdict for every step |
| `AgentLoop.kt` | The loop, its limits, and the checks around calls and names |
| `Redactor.kt` | Masking of card numbers and codes |
| `Names.kt` | Exact-name matching |
| `Profile.kt` | Which profile details a request may take with it |

## What this does not protect against

- **A model provider you do not trust.** It sees the screen text of your allowed apps.
- **Your own yes.** In an app you allowed with full help, you are the last check, so read the
  prompt before agreeing.
- **Other languages.** The automatic check for sensitive buttons knows English and Hindi words;
  in other languages it relies on the model flagging the step.
- **Voice imitation.** "Only my voice" is a filter, not a lock: a recording or a cloned voice
  can pass it.
- **A compromised phone.** Malware already on the phone, or someone who knows your screen lock.
