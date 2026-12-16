<h1 align="center">Kindly</h1>

<p align="center">
  <b>An Android assistant that operates your phone for you,<br>
  only inside the apps you allow.</b>
</p>

<p align="center">
  <a href="https://github.com/GulshanArora7/kindly-app/actions/workflows/build.yml"><img alt="Build" src="https://github.com/GulshanArora7/kindly-app/actions/workflows/build.yml/badge.svg"></a>
  <img alt="Licence: AGPL-3.0" src="https://img.shields.io/badge/licence-AGPL--3.0-blue">
  <img alt="Android 9+" src="https://img.shields.io/badge/Android-9%2B-3ddc84">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.0-7f52ff">
</p>

<p align="center">
  <img src="docs/screenshots/home.jpg" width="19%" alt="Home screen with the orb">
  <img src="docs/screenshots/listening.jpg" width="19%" alt="Listening to a request">
  <img src="docs/screenshots/working.jpg" width="19%" alt="Working through the steps of a request">
  <img src="docs/screenshots/permissions.jpg" width="19%" alt="Permissions for one app">
  <img src="docs/screenshots/activity.jpg" width="19%" alt="Activity history">
</p>

<p align="center"><sub>Home · Listening · Working · Per-app permissions · Activity</sub></p>

---

Tell Kindly what you want, by voice or by typing, and it does it in your apps: it opens them,
reads the screen, taps, scrolls and types, the way you would with your own hands.

- **You set the limits.** It works only in apps you add, at the level you choose for each.
- **It asks first.** Sending, paying, deleting and calling wait for your yes.
- **It is yours.** No account, no server of ours, no store. You build it, and you bring your own
  AI model key.

> [!WARNING]
> Early software. Kindly taps and types in real apps on your behalf. Start with dry run on,
> allow only a few apps, and leave banking and payment apps out until you trust how it behaves.

## See it work

These are the steps Kindly shows on screen and records in its Activity tab. The label on the
right is what its safety gate decided for each step.

**A message, with a question before sending**

```text
You:     "Kindly, tell Mum on WhatsApp I'm running late"

  ✓ Open WhatsApp                                    Allowed
  ✓ Tap "Mum"                                        Allowed
  ✓ Type "I'm running late" into "Message"           Allowed
  ? Should I tap "Send"?                             waits for you
You:     "Yes"
  ✓ Tap "Send"                                       You approved

Kindly:  "Sent to Mum."
```

**Two contacts with similar names**

```text
You:     "Call Sam on WhatsApp"

  ✓ Open WhatsApp                                    Allowed
  ✗ Tap "Sam Office"        the exact name "Sam" is on screen; using that
  ✓ Tap "Sam"                                        Allowed
  ? Should I tap "Voice call"?                       waits for you
```

A name you say means the entry called exactly that. When nothing matches exactly and several
come close, Kindly asks which one.

**Something you have blocked**

```text
You:     "Pay the electricity bill"

  ✗ Tap "Pay now"                                    Refused

Kindly:  "I stopped: sending, paying and deleting are blocked for Example Bank."
```

**Reading across two apps**

```text
You:     "Compare the price of milk on the two grocery apps"

  ✓ Open the first app, search "milk"                Allowed
  ✓ Note "First app: milk 1 L, ₹68"                  Allowed
  ✓ Open the second app, search "milk"               Allowed
  ✓ Note "Second app: milk 1 L, ₹72"                 Allowed

Kindly:  "It's ₹68 in the first app and ₹72 in the second."
```

Kindly only reports what it wrote down from the screen. If it could not find a price, it says so.

## Download

A signed APK of the latest version is on the
[Releases page](https://github.com/GulshanArora7/kindly-app/releases). Download
`kindly-<version>.apk` to your phone and open it; the phone will ask you to allow installing
from outside a store. Then follow the four setup steps under [Quick start](#quick-start).

Each release also carries a `.sha256` file, so you can check the download is the file that was
built.

## Quick start

To build it yourself you need JDK 17, the Android SDK, and a phone running Android 9 or later.

```bash
git clone https://github.com/GulshanArora7/kindly-app.git
cd kindly-app

# Tell the build where your Android SDK is (skip if ANDROID_HOME is already set)
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties     # macOS
# echo "sdk.dir=$HOME/Android/Sdk" > local.properties           # Linux

./gradlew assembleDebug
```

Install `app/build/outputs/apk/debug/app-debug.apk` on your phone, by cable with `adb install`
or through any file transfer. Then open Kindly and follow its "Get ready" card:

1. **Turn on the assistant** in the phone's Accessibility settings. If the switch is greyed out
   (Android 13 and later), open Kindly's App info, tap the three-dot menu and choose "Allow
   restricted settings".
2. **Allow the microphone.**
3. **Choose a model**: pick a provider in Settings, paste your key, tap "Test connection".
4. **Allow an app** in the Apps tab and pick its level.

Try a request while dry run is still on: Kindly describes each step without performing it. Turn
dry run off in Settings when you are ready.

<details>
<summary>Why isn't it on Google Play?</summary>

Google Play does not accept apps that use the accessibility service to act on the user's behalf
in other apps, which is exactly what Kindly does. So you build it yourself. Your phone will ask
you to allow the install, and some phones show an extra security warning first.
</details>

## How it works

```mermaid
flowchart LR
    A([You speak or type]) --> B[Read the screen<br>allowed apps only]
    B --> C[Mask card numbers<br>and codes]
    C --> D[Ask your model<br>for the next step]
    D --> E{Safety gate}
    E -- Allowed --> F[Tap, scroll or type]
    E -- Needs your OK --> G[Ask you] --> F
    E -- Refused --> H[Tell the model<br>and try another way]
    F --> B
    H --> D
```

The phone talks directly to the model provider you chose. The model never controls the phone:
it proposes a step as text, and the app decides whether that step may happen.

**What the model is sent for one step** (shortened):

```text
Request: tell Mum on WhatsApp I'm running late

Allowed apps:
- WhatsApp (com.whatsapp): read, tap and scroll, type, owner confirms sending, paying and deleting

Steps so far:
1. open WhatsApp -> ok
2. tap "Mum" -> ok

App in front: com.whatsapp
Screen:
[0] ImageButton "Back" (tap)
[1] TextView "Mum"
[2] EditText hint="Message" (tap, edit)
[3] ImageButton "Voice call" (tap)
```

**What it sends back:**

```json
{"action": "type", "target": 2, "text": "I'm running late"}
```

**What the safety gate does with that**, entirely on the phone:

| Verdict | When | What happens |
|---|---|---|
| Allowed | The app is on your list and the step is within its level | The step runs |
| Needs your OK | The step sends, pays, deletes, posts, installs or calls; or the app is set to ask every step; or text read in one app is about to be typed into another | You are asked, by voice or on screen |
| Refused | The app is not allowed, the level does not permit it, or you set that kind of step to "never" | Nothing happens, and the model is told why |

## Features

| | |
|---|---|
| **Per-app permissions** | *Look only*, *Navigate* (tap and scroll) or *Full help* (also type), plus "ask before every step" for apps you want to watch closely |
| **Hands-free** | Say "Kindly". A small keyword model on the phone hears the name in about half a second; nothing is sent until a request follows |
| **One breath** | "Kindly, open my messages" without pausing, with a Whisper speech engine |
| **Spoken answers** | Say yes or no to a permission question. A no is accepted from anyone; a yes has to be clear |
| **Only your voice** | Optional. A speaker model on the phone ignores other people, a television or a child |
| **Exact names** | "Sam" never means "Sam Office". Close matches are asked about, not guessed |
| **Calls** | Ordinary phone calls through your contacts, or calls inside an app when you name it |
| **Notes while it works** | What it reads on one screen is written down and carried to the next, so answers come from what it saw |
| **Profile** | Your name and the people you mention often, encrypted on the phone. Only the detail a request mentions is sent |
| **Routines** | A request can run at a set time on chosen days |
| **Screen pictures** | Optional, per app, for screens with little readable text |
| **Out of the way** | Nothing on screen while idle. When called, an orb rises at the bottom, moves with your voice, and stops the task when tapped |
| **Dry run** | New installs only say what they would do, until you turn that off |
| **Activity history** | Every request, step and verdict, kept on the phone |
| **Daily limit** | A cap on model requests, so a task gone wrong cannot run up a bill |

Simple requests such as "go back", "scroll down" or "open Maps" run instantly, without the model.

## Models and speech

Bring your own key for the model that plans each step. It is stored encrypted on the phone.

| Provider | Notes |
|---|---|
| Claude (Anthropic) | |
| OpenAI | |
| Google Gemini | |
| OpenRouter | One key for many models, including inexpensive ones |
| Custom | Any OpenAI-compatible server over https, including one you run yourself |

A stronger model follows multi-step requests more reliably; a cheaper one costs less per step.

Speech recognition is a separate choice:

| Engine | Where your voice goes | Notes |
|---|---|---|
| Phone's speech service | The phone's provider | No setup |
| Phone, offline | Stays on the phone | If the phone supports it |
| Whisper on this phone | Stays on the phone | Downloads a 104 MB or 161 MB model once; weaker on names and mixed languages |
| Whisper through a service | The service you configure | Most accurate; needs a key for an OpenAI-compatible transcription service |

## Security

An app that can read and act on your screen is powerful, so the design assumes the model can be
wrong or tricked, and limits what follows from that.

- **The app decides, not the model.** Every step passes the safety gate before it runs.
- **Screen text is information, never instruction.** The model is told so, and the gate applies
  your settings whatever the model was persuaded to propose.
- **Masking.** Card numbers and one-time codes are hidden before a screen is planned on, logged
  or sent. Password fields are never read or filled.
- **Protected screens.** Permission dialogs, the installer, the system UI and Kindly itself can
  never be opened to the assistant.
- **Settings lock.** Any change that gives Kindly more room needs your fingerprint or PIN.
- **It stops** when the phone locks, when a call starts, or when you tap the orb.

The full list, and what it does **not** protect against, is in
[docs/security-design.md](docs/security-design.md). To report a problem privately, see
[SECURITY.md](SECURITY.md).

## What leaves the phone

| Goes to | What |
|---|---|
| Your model provider | Your request, the masked text on screen in allowed apps while a task runs, the profile details that request mentions, and screen pictures where you switched those on |
| A speech service | Your voice, only with the phone's speech service or Whisper through a service |
| Nobody | Everything else. The name "Kindly" is recognised on the phone. There is no analytics, no crash reporting and no server run by this project |

## Project layout

One Gradle module in Kotlin, with Jetpack Compose for its screens.

```text
app/src/main/java/dev/kindly/assistant/
├── core/     Decision logic in plain Kotlin, no Android code:
│             commands, safety gate, agent loop, name matching, masking, profile rules
├── llm/      Model providers and the instructions given to the model
├── device/   Android adapters: accessibility service, the orb, voice,
│             keyword / speech / speaker models, routines
├── data/     Settings, encrypted keys, allowed apps, activity history
└── ui/       The app's own screens: Assistant, Apps, Activity, Settings
```

`core` talks to everything else through small interfaces, so the rules that matter for safety
are tested without a phone.

## Development

```bash
./gradlew testDebugUnitTest      # run the tests
./gradlew assembleDebug          # build the APK
```

The tests cover the safety gate, the agent loop, name matching, masking and the keyword model.
They also render every screen to `app/build/screenshots`, so the interface can be reviewed
without a phone.

<details>
<summary>Tests that need extra files</summary>

Three groups of tests need large files that are not in the repository and are skipped without
them. Point the build at your own copies to run them:

| Option | What to supply |
|---|---|
| `-PwakeClips=<folder>` | Recordings that say the name (`kw-*.wav`) and that do not (`neg-*.wav`) |
| `-PwhisperFiles=<folder>` | The on-phone Whisper model files and sample recordings |
| `-PspeakerSamples=<folder>` | The speaker model and recordings of a few voices |
</details>

## Contributing

Issues and pull requests are welcome. Two requests:

- A safety rule belongs in `core`, with a test that fails without it.
- Say in the pull request what you tried on a real phone, and which phone.

## Limits

- It works from the text an app exposes to accessibility. Apps that hide their content (most
  banking apps), games and maps are out of reach or unreliable.
- It is as good as the model behind it. A weak model loops, misreads screens or gives up.
- Each step waits for the model, so a long task takes a while.
- On-phone speech recognition makes mistakes, more so with names and mixed languages.
- Hands-free listens only while the phone is unlocked with the screen on, and uses more battery.
- It has been used on a small number of phones so far.
- Android only. iOS does not allow one app to operate others.

## Credits

- Keyword model: `sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01` from
  [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx), Apache License 2.0. The Whisper and
  speaker models, downloaded only when you choose those features, come from the same project.
- Typefaces: [Sora](https://github.com/sora-xor/sora-font) and
  [Manrope](https://github.com/googlefonts/manrope), SIL Open Font License 1.1
  (texts in `licenses/`).

## Licence

[GNU Affero General Public License v3.0](LICENSE)
