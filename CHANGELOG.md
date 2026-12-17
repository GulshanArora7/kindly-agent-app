# Changelog

What changed in each version of Kindly, newest first.

## 0.1.0

The first public version.

**What it does**

- Carries out spoken or typed requests in the apps you allow, by reading the screen and tapping,
  scrolling and typing.
- Hands-free: say "Kindly" and it listens. The name is recognised on the phone.
- Shortcuts for ten kinds of app (calendar, clock, maps, music, contacts, browser, email, text
  messages, WhatsApp, and in-app search), switched on per app.
- Phone calls through your contacts, and calls inside apps.
- A profile, kept on the phone, so it can call you by name and know who "my wife" is.
- Routines that run a request at a set time.
- A session view of what you asked and what it did, with every step, opened from the round
  button beside the dock.
- Three looks (Plum, Ember, Light) and three sizes.

**How it keeps you in charge**

- Works only in apps you add, at the level you choose for each.
- Asks before sending, paying, deleting and calling. A call is refused unless you asked for one.
- Starts in dry run.
- Masks card numbers, codes, bank and ID numbers, passwords and keys before anything is sent to
  the model. An optional stricter mode also hides phone numbers and email addresses.
- Stops when the phone locks, when you tap the orb, or, with hands-free on, when you say "stop".
- Giving it more room in any way needs your fingerprint or PIN.
- Optional voice check, so only your voice can give requests. With the phone's own recogniser it
  needs Android 13 or later.

**Speech**

- Uses the phone's own speech recogniser, offline where the phone supports it, or Whisper
  through a service you configure. Whisper no longer runs on the phone itself: the models small
  enough to ship misheard too much.

**Known limits**

- Apps that hide their content from accessibility, such as most banking apps, are out of reach.
- Tested on a small number of phones so far.
