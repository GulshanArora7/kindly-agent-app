# Kindly user guide

This guide takes you from installing Kindly to your first request, and then through the
settings worth knowing. It uses the names of buttons and settings as they appear in the app.

- [1. Install it](#1-install-it)
- [2. First setup](#2-first-setup)
- [3. Get a model key](#3-get-a-model-key)
- [4. Add your apps](#4-add-your-apps)
- [5. Your first request](#5-your-first-request)
- [6. Talking to Kindly](#6-talking-to-kindly)
- [7. Answering its questions](#7-answering-its-questions)
- [8. Speech and the voice check](#8-speech-and-the-voice-check)
- [9. Safety settings](#9-safety-settings)
- [10. Shortcuts, routines and your profile](#10-shortcuts-routines-and-your-profile)
- [11. When something goes wrong](#11-when-something-goes-wrong)

## 1. Install it

You need a phone with Android 9 or later.

**From the Releases page.** Download `kindly-<version>.apk` from the
[Releases page](https://github.com/GulshanArora7/kindly-app/releases) on your phone and open it.
Android asks whether to allow installing from this source. Allow it, then tap Install.

**Or build it yourself.** See [Quick start](../README.md#quick-start) in the README.

Kindly is not on Google Play, because Play does not accept apps that operate other apps for you.

## 2. First setup

Open Kindly. After the welcome pages, the Assistant tab shows a "Get ready" card with four
steps. Each has a button that takes you to the right place.

1. **Turn on the assistant.** Tap "Open settings", find "Kindly assistant" under Accessibility
   and switch it on. This is what lets Kindly read the screen and tap for you.

   If the switch is greyed out (Android 13 and later): open your phone's Settings → Apps →
   Kindly, tap the three dots in the top corner, and choose "Allow restricted settings". Then go
   back and switch it on.

2. **Allow the microphone**, so you can speak to it.

3. **Choose a model.** See the next section.

4. **Allow an app.** See [section 4](#4-add-your-apps).

When all four are done, the card disappears and the orb is ready.

## 3. Get a model key

Kindly does not come with an AI model. You connect it to one with your own key, and you pay
that provider for what you use. A typical request costs a fraction of a cent with a small model.

1. Create an account with a provider. Kindly supports Claude (Anthropic), OpenAI, Google Gemini,
   OpenRouter, and any OpenAI-compatible server.
   OpenRouter is a simple place to start: one key gives access to many models.
2. Create an API key on the provider's website and copy it.
3. In Kindly, open **Settings → Model**.
4. Choose your provider, paste the key, and type the model's name as that provider lists it.
5. Tap **Save changes**, then **Test connection**. It tells you whether the key and model work.

**Which model?** Pick a fast one that follows instructions closely. Kindly asks the model once
for every step, so a model that thinks for a long time makes every task slow.

Your key is stored encrypted on your phone and is sent only to the provider you chose.

## 4. Add your apps

Kindly can only see and touch apps you add. Everything else on your phone is invisible to it.

1. Open the **Apps** tab and tap **Add app**.
2. Pick an app from the list.
3. Tap the app's row to open its options.

**How much Kindly may do in this app**

| Level | What it can do |
|---|---|
| Look only | Read the screen to answer your questions. It touches nothing |
| Navigate | Also tap and scroll |
| Full help | Also type, such as searches and messages |

**Before it sends, pays or deletes**

- **Ask me**: Kindly stops and asks you first. This is the default.
- **Never allow**: Kindly refuses those steps in this app.

**Ask before every step** makes Kindly wait for your OK on every tap. Use it for an app you want
to watch closely.

Start with two or three everyday apps. Leave banking and payment apps out until you trust how
Kindly behaves. If you do add one, it starts on the strictest settings.

To remove an app, open its row and tap "Remove".

## 5. Your first request

New installs start in **dry run**: Kindly tells you what it would do, and touches nothing.

1. On the Assistant tab, tap the orb and say something simple, such as "Open Maps".
   You can also type in the bar at the bottom.
2. The **Session** screen opens and shows each step as Kindly works.
3. In dry run you will see the steps described but not carried out.

When you are comfortable, switch dry run off under **Settings → Safety**. Your phone will ask
for your fingerprint or PIN, because this gives Kindly more room.

## 6. Talking to Kindly

**In the app**

- Tap the orb on the Assistant tab and speak, or type in the bar.
- The round **K button** beside the tabs opens the Session: what you asked and what Kindly did.
  It opens by itself when you ask something.
- The **Activity** tab keeps the full history.

**From anywhere, hands-free**

Switch on **Settings → Voice and speech → Say "Kindly" to start**. Then, with the phone unlocked
and the screen on:

1. Say "Kindly".
2. Wait for the short tone.
3. Say what you want.

An orb rises at the bottom of the screen while it listens and works. The name is recognised on
your phone; nothing is sent anywhere until a request follows it.

**Stopping**

- Tap the orb. It shows a stop mark while Kindly is working.
- With hands-free on, say "stop".

Kindly also stops by itself when the phone locks or a call starts.

## 7. Answering its questions

Before a step that sends, pays, deletes or calls, Kindly shows a card that says what it is about
to do, with **Allow** and **Cancel**.

- **Tap** Allow or Cancel. This always works.
- **Or say** "yes" or "no", if **Answer prompts by voice** is on under Voice and speech.

If "Only respond to my voice" is on, say **"yes, go ahead"** and not only "yes". One word is too
short for Kindly to recognise your voice. If it does not accept your answer, tap Allow.

## 8. Speech and the voice check

Under **Settings → Voice and speech → Speech recognition** you choose what turns your voice
into words:

| Engine | Use it when |
|---|---|
| Phone's speech service | Recommended. It is what your phone uses for voice typing |
| On this phone only | You want your voice to stay on the phone. Not every phone has it |
| Whisper through a service | You want the highest accuracy. Needs a key for a transcription service, and your voice is sent to that service |

Start with the first. If it does not understand you well, try the others.

**Only respond to my voice**

This makes Kindly ignore other people, a television or a child.

1. Under Voice and speech, tap **Set up my voice**.
2. Say the four short phrases it shows, in your normal voice, somewhere quiet. Speak only when
   it says "Listening now".
3. The check switches on when it finishes.

With the phone's own speech engines this needs Android 13 or later. If Kindly turns you away too
often, choose **Relaxed**. If other voices get through, choose **Strict**.

## 9. Safety settings

Under **Settings → Safety**:

- **Dry run**: Kindly says what it would do and touches nothing.
- **Lock settings**: any change that gives Kindly more room asks for your fingerprint or PIN.
  Leave this on.
- **Daily request limit**: the most requests Kindly may send to the model in a day, so a task
  that goes wrong cannot run up a bill.

Under **Settings → Privacy**:

- You can see which protections are on.
- **Hide phone numbers and emails too** hides those from the model as well. Card numbers,
  one-time codes, bank numbers and passwords are always hidden.

A small "i" in the corner of a card shows a short note about the settings in it.

## 10. Shortcuts, routines and your profile

**Shortcuts.** For some apps Kindly can take a quicker route than tapping, for example adding a
calendar event or setting an alarm. Open the app's row in the Apps tab and choose
**Screen + shortcuts**. If the option is not there, that app has no shortcuts and works through
the screen.

**Routines.** Under **Settings → Routines** you can have Kindly start a request at a set time on
chosen days, such as reading your calendar each morning. A routine runs only when the phone is
unlocked.

**Profile.** Under **Settings → Profile** you can tell Kindly your name and who you mean by
words like "my wife" or "mum". Use each person's name exactly as it is saved in your contacts.
Entries marked **Private** are never sent to the model.

**Phone calls.** Ordinary calls are off until you switch on **Settings → Phone calls → Let
Kindly place phone calls**. Kindly asks before every call.

**Look and size.** On the Settings tab, the **Appearance** card lets you choose Plum, Ember or
Light, and Compact, Regular or Large.

## 11. When something goes wrong

**It does not hear me, or hears the wrong words**

- Try another engine under Speech recognition. The phone's speech service works best on most
  phones.
- When Kindly makes the recording itself (with Whisper through a service, or with the voice
  check on), a **Last recording** card appears under Voice and speech. It shows the words Kindly
  made of what you said, and lets you share the recording when reporting a problem.

**It says "That didn't sound like my owner"**

- The voice check turned you away. Say a full sentence, speak closer to the phone, or set the
  check to Relaxed. You can record your voice again with "Record again".

**It does not accept my "yes"**

- Tap Allow. With the voice check on, say "yes, go ahead".

**It opens an app and then does nothing**

- Check whether dry run is still on under Settings → Safety.
- Check the app's level in the Apps tab. "Look only" cannot tap or type.
- Open the Session or the Activity tab. Each step shows what happened and why it stopped.

**The Accessibility switch is greyed out**

- See step 1 of [First setup](#2-first-setup).

**"Test connection" fails**

- Check the key was pasted completely and the model name is spelled as your provider lists it.

**It is slow**

- Each step waits for the model. Choose a faster model, or switch on shortcuts for apps that
  have them.

**Something else**

- Open an issue at
  [github.com/GulshanArora7/kindly-app/issues](https://github.com/GulshanArora7/kindly-app/issues).
  Say what you asked, what happened, and which phone and Android version you use. Do not
  include passwords, keys or private messages.

To remove Kindly completely, uninstall it. Everything it stored is inside the app and goes
with it.
