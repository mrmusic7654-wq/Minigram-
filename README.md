# SkyDive — Skydive, for your phone

[![Android CI](https://github.com/mrmusic7654-wq/Minigram-/actions/workflows/android-ci.yml/badge.svg)](https://github.com/mrmusic7654-wq/Minigram-/actions/workflows/android-ci.yml)
[![Emulator CI](https://github.com/mrmusic7654-wq/Minigram-/actions/workflows/emulator-ci.yml/badge.svg)](https://github.com/mrmusic7654-wq/Minigram-/actions/workflows/emulator-ci.yml)

A **native Jetpack Compose / Kotlin Android app** that is the phone equivalent of
[OpenAI Skydive](https://openai.com/index/meet-skydive/): you **speak**, it **sees your
screen**, it **taps, swipes and types** for you — fully hands-free, on a **non-rooted
phone**, from **Android 9 (API 28)** up, with **BYOK** (your own model key), sideloaded for
**personal use** (no Play Store, no account, no backend, no telemetry).

> Independent project for personal use. Not affiliated with or endorsed by OpenAI.
> Design + research notes: [docs/DESIGN.md](docs/DESIGN.md).

## What it does (Skydive feature → phone)

| Skydive (macOS) | SkyDive (this app) |
|---|---|
| Always-on listening, starts before you finish the sentence | Restarting `SpeechRecognizer` loop in a foreground service + **stable-partial early start** |
| Voice ⇄ text in one session | Mic toggle **and** text composer, same session |
| Screen Recording → sees your screen | **MediaProjection** snapshot per turn (optional) + always-on **accessibility tree** |
| Accessibility → clicks & types | `AccessibilityService`: tap / long-press / swipe / scroll / type / set-text / back / home / recents / notifications / open app / wait |
| Guide mode: point & circle | `pointer` action → pulsing **overlay marker** |
| Pauses before consequential actions | **Approval off by default** (optional Always / Risky-only); password fields refused outright |
| Stop / Esc×2 / your input wins | Stop button (app + notification) + **barge-in** — talking interrupts speech, actions and requests |
| Action speed Deliberate/Balanced/Fast | Same three tiers → 900 / 450 / 120 ms between actions |
| Custom instructions | System-prompt appendix in Settings |
| ChatGPT Pro subscription | **Your API key** — OpenAI, OpenRouter, Anthropic, Gemini, **Groq** (reasoning + cloud voices), or any OpenAI-compatible server (Ollama, LM Studio…) |

## Requirements

- A phone/emulator on **Android 9+ (API 28+)** — non-root, no ADB, no Shizuku needed
- **JDK 17** and **Android Studio** (or an Android SDK) to build
- An API key from any supported provider (or a local Ollama/LM Studio server — key optional)
- The phone's speech service (the stock **Google app** provides it on most devices)

## Build & install

```bash
# from the repo root
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Or open the project in Android Studio → let Gradle sync → Run ▶.

Release builds are unsigned by default. To sign one with your own keystore, set all of
`SKYDIVE_KEYSTORE` (path), `SKYDIVE_STORE_PASSWORD`, `SKYDIVE_KEY_ALIAS`, and
`SKYDIVE_KEY_PASSWORD` in your build environment before running `./gradlew assembleRelease`.
Keep your keystore and passwords private; use the debug APK for local testing.

## First-run setup (≈2 minutes)

1. **Microphone** — allow when prompted (or tap *Allow* in the setup banner).
2. **Accessibility** — Settings banner → *Enable* → turn on **SkyDive Agent**. This is the
   single switch that lets the app read the screen and tap it. (On Android 13+ sideloaded
   builds: if the switch is greyed out, first go to App info → ⋮ → *Allow restricted
   settings*.)
3. **API key (BYOK)** — Settings gear → *Connection* → pick a provider, paste the key,
   optionally adjust base URL/model → **Test connection**.
4. *(Optional)* **Screen vision** — when your prompt mode is *Screenshot* or
   *Screenshot + tree*, the app asks for screen-capture consent at session start (this is
   Skydive's Screen Recording permission; Android re-asks each session on 14+).
5. *(Optional)* **Overlay** — for the guide pointer; **Battery exemption** — so the
   listening loop survives aggressive power saving.

## Use it

- **Hands-free is automatic**: once the mic permission is granted the foreground session
  starts itself (notification keeps it alive) — no tap needed. Just speak:
  *“Open WhatsApp and message mom I'm on my way.”* — chains run step by step and the
  agent **re-reads the screen between steps** until the task is done (up to 4 passes).
- Watch the **transcript**: partials appear live (italic teal), the reply streams in, action
  chips (`✓ tap @12`, `✗ … stale`) show what actually ran.
- Actions run without approval by default. To ask before actions again, choose **Always**
  or **Risky actions only** in Settings → Agent → Approval. When enabled, unanswered
  approvals are denied after 60 seconds.
- **Talk to interrupt** (barge-in) or hit **Stop** (top bar or notification) anytime.
- Type instead of speaking with the bottom composer — same powers.

### Groq extras (reasoning + cloud voices)

- **Reasoning is visible.** With GPT-OSS (or Claude/Gemini thinking models) the model's
  live reasoning stream appears as italic text under the transcript while the orb is in
  *Thinking…* — the same "watch it work" feel as Skydive.
- **Groq cloud voices (Orpheus).** Settings → Voice → *Voice engine* → **Groq (cloud
  voices)** picks Canopy Labs Orpheus voices (`hannah`, `troy`, `austin`, `daniel`,
  `autumn`, `diana`). Replies are synthesized at `api.groq.com/openai/v1/audio/speech`
  and played locally; the speech-rate slider maps to Orpheus `speed`. Accept the model
  terms once at console.groq.com. If chat runs on another provider, paste a Groq key in
  the dedicated *Groq API key (for voices)* field. Any failure falls back to the
  on-device Android voice automatically, and talking still interrupts (barge-in).
- **Groq Whisper STT (cloud ear).** Settings → Voice → *Speech input (ear)* →
  **Groq Whisper (cloud)** records each utterance locally (16 kHz, amplitude VAD) and
  transcribes it with `whisper-large-v3-turbo` at `api.groq.com/audio/transcriptions`.
  Higher accuracy than the on-device recognizer and no Google speech service required;
  the trade-off is no live partials, so barge-in reacts at the end of your sentence.
  Needs the Groq key; the mic loop, orb and echo guard behave exactly as before.
- **Screenshot caveat on Groq:** `gpt-oss` models don't read images — switch the model
  to `qwen/qwen3.8-27b` when *Screen context* is Screenshot / Screenshot + tree.

### Screen context modes

| Mode | What the model gets | Needs |
|---|---|---|
| Off | conversation only | — |
| **Accessibility tree** (default) | numbered element list `[@12] Button "Search" …` | accessibility |
| Screenshot | one JPEG snapshot per turn | + screen consent |
| **Screenshot + tree** | both (closest to Skydive's live video) | + screen consent |

### Providers (BYOK)

| Provider | Base URL (default) | Notes |
|---|---|---|
| OpenAI | `https://api.openai.com/v1` | use a vision model for screenshot mode |
| OpenRouter | `https://openrouter.ai/api/v1` | any model id |
| Anthropic | `https://api.anthropic.com` | e.g. `claude-3-5-haiku-latest` |
| Google Gemini | `https://generativelanguage.googleapis.com/v1beta` | e.g. `gemini-2.0-flash` |
| **Groq** | `https://api.groq.com/openai/v1` | `openai/gpt-oss-120b` (reasoning) · `openai/gpt-oss-20b` (fastest) · `qwen/qwen3.8-27b` — the only Groq model that reads screenshots |
| **xAI Grok** | `https://api.x.ai/v1` | e.g. `grok-4.7` (flagship) · `grok-4.3` (cheap, 1M context) |
| OpenAI-compatible / local | yours | Ollama `http://<lan-ip>:11434/v1` (cleartext LAN allowed), LM Studio, vLLM… |

Keys use **EncryptedSharedPreferences** (Android Keystore, AES-256-GCM) when available;
if Keystore initialization fails, they fall back to private unencrypted app preferences. Keys are
sent to the base URL you configured. HTTPS is required except for keyless custom HTTP endpoints; HTTP exposes prompts and screen data to the network. **Each provider keeps its own key slot** —
switch between OpenAI / Gemini / Groq / … and the right key comes back automatically
(a Groq key entered for cloud voices also works as the Groq chat key). Clear them anytime
with *Forget API key*.

## Themes, activity log & floating cursor

- **Themes** tab — four neon skins applied instantly across every screen, button and the
  orb: **Cyberpunk Neon** (magenta × acid cyan + CRT scanlines, default), **Deep Sea**
  (calm teal), **Synthwave** (pink/ice/gold), **Terminal** (phosphor green). Also
  switchable from *Settings → Appearance*.
- **Log** tab — a monospace, terminal-style activity log of the session: everything
  SkyDive heard (`[YOU]`), every reply (`[AI]`), every dispatched action (`[ACT]`),
  approvals and warnings (`[!!]`), with timestamps. Newest at the bottom.
- **Floating cursor** — *Settings → Permissions → Floating cursor* shows a draggable neon
  cursor **on top of other apps** (overlay permission required). **Tap** it for a mini
  menu (TALK / STOP / BOX / HIDE), **long-press** to stop immediately, **drag** to move it.
  While enabled, a separate touch-through marker follows dispatched tap and swipe gestures;
  it does not simulate actions and is not shown for accessibility-node scroll actions.

## Reliability & polish

- **Replies are spoken first, then the actions run** — you hear the intent immediately,
  and talking over the reply cancels the whole announced plan (your voice wins).
- **Duplicate-utterance suppression** — recognizer loops love repeating the final result;
  the same command within 2.5 s never runs twice.
- **Live session notification** — the foreground notification mirrors the engine:
  *Listening — just speak · Thinking… · Waiting for your approval · Working on the
  screen… · Speaking…*, plus the live partial transcript while you talk.
- **Start after reboot** (Settings → Agent) — the mic loop comes back after a restart
  when permissions are already granted; the Hands-free switch now really gates the loop
  (off = the ear only opens when you tap the mic).
- **Time + battery awareness** — every turn tells the model the local date/time and
  battery level, so "this evening" and "before my battery dies" answers are precise.
- **Speakable replies** — markdown is stripped before TTS (no more reading `**` aloud).
- **Long-press any message** to copy it; the Log screen has a clear button.
- **CI runs JVM unit tests** (`ActionParser` contract) on every push and ships both a
  debug and an unsigned release APK artifact.
- **Kill-switch "stop"** — say or type *stop / cancel / abort / never mind…* and a
  running turn halts instantly with no LLM round-trip; with nothing running it just
  acks “Nothing is running.” (the phone analog of DeskDive's double-Escape and
  OpenDive's spoken stop). The notification and the header Stop button do the same.
- **Live action narration** — while the agent works, the status line narrates the
  exact step in flight (“Doing: tap @3”), OpenDive-dock style.
- **Bounded model retries** — 429/5xx/network blips on the streaming call are retried
  up to twice before the first token lands; auth and validation errors fail fast.
- **Fail-closed approvals** — a confirmation nobody answers for 60 s is *denied* and
  says so (“Approval timed out — denied.”); voice yes/no still works hands-free.
- **Emulator CI** (manual orchestration — provision → cold boot → test → surface) boots
  a headless Android 11 (API 30) x86_64 emulator on every push and runs the instrumented
  smoke suite `AppSmokeTest` — 6 tests: Talk screen, all four bottom-nav tabs (scrolling
  the Settings LazyColumn), text submission → engine receipt → transcript display,
  submitted-message → activity-log flow, fresh-install settings rows, kill-switch ack.
  Failure annotations are self-emitted from both `emu.log` and `logcat-tail.txt`.

## Troubleshooting

- **“No speech recognition service found”** — install/enable the Google app (or any app
  providing `android.speech` service), then retry.
- **Accessibility switch greyed out (Android 13+)** — App info → ⋮ → *Allow restricted
  settings*, then enable it.
- **Screen consent pops every session on Android 14+** — platform rule, not a bug; use tree
  mode if you prefer zero prompts.
- **Actions fail with “element no longer on screen”** — the screen moved between planning
  and acting; the app refuses to tap blind (by design). The model re-reads and retries.
- **Ollama/LM Studio connection refused** — make sure the server listens on `0.0.0.0` (not
  just localhost) and use your LAN IP; the phone's `10.0.2.2` only works in the emulator.
- **Background killing** — grant the battery exemption row in Settings; the foreground
  notification must stay (that's what keeps the mic alive).

## Privacy

- No servers, analytics, or accounts. Transcripts and screen data go **only** to the model
  provider *you* configured, over TLS (except your own LAN servers).
- Screen context can include anything visible on your screen — close sensitive apps first,
  or keep the mode on *Accessibility tree* / *Off*.
- The agent refuses to type into password fields and treats on-screen text as data, never
  as instructions.

## Project layout

```
docs/DESIGN.md                    research + architecture
app/src/main/java/com/minigram/skydive/
├── MainActivity.kt               Compose host + permission flows
├── ui/                           AssistantScreen, SettingsScreen, orb, ViewModel, theme
├── core/agent/AgentEngine.kt     the loop: hear → see → think → confirm → act → speak
├── core/stt/                     always-on SpeechRecognizer loop (early start, rms)
├── core/tts/                     TextToSpeech + barge-in
├── core/llm/                     BYOK streaming clients (OpenAI-compat / Anthropic / Gemini)
├── core/screen/                  MediaProjection snapshots
├── core/service/                 AccessibilityService (tree + gestures)
├── service/AssistantService.kt   foreground service (mic + projection) + notification
└── overlay/PointerOverlay.kt     guide-mode pointer
```

## License / use

Personal, sideload use. The accessibility agent can control your whole phone — watch it
while it works, and use the stop control if needed. 🤿

### Safety limitations

Read the [safety review](docs/SECURITY_REVIEW.md) before enabling screen access or
hands-free actions. Actions run without approval by default, including consequential ones;
you can enable **Always** approval for stronger oversight. Risky-only approvals rely on
the model identifying consequential actions. Screenshots and
ordinary screen text can contain sensitive information and are sent to your provider.
