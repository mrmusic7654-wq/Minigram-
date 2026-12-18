# SkyDive Phone — Design Document

A native Jetpack Compose / Kotlin Android app that is the phone equivalent of **OpenAI Skydive**
(the voice-and-screen computer-use agent launched 14 Dec 2026 for ChatGPT on macOS): you **speak,
it sees your screen, it acts on your phone** — running fully on-device plumbing, on **non-rooted
phones**, from **Android 9 (API 28)** up, with **BYOK** (bring your own model key), for **personal
sideload use** (no Play Store).

---

## 1. Research: what Skydive is

Sources consulted (Dec 2026):

- OpenAI — *Meet Skydive* https://openai.com/index/meet-skydive/
- OpenAI Help — *Using Skydive on your Mac* https://help.openai.com/en/articles/20001745-using-skydive-on-your-mac
- Skydive | ChatGPT Learn https://learn.chatgpt.com/docs/features/skydive
- DataCamp — *What Is OpenAI Skydive?* https://www.datacamp.com/blog/openai-skydive
- MacStories — *OpenAI's Skydive Redefines Computer Use* https://www.macstories.net/stories/openais-skydive-redefines-computer-use-again/
- ayautomate — *OpenAI Skydive Explained: How It Works* https://www.ayautomate.com/blog/openai-skydive

### Skydive's feature set (the bar to match)

| # | Skydive feature (macOS) |
|---|---|
| 1 | **Always-on listening** — background listening counts; "as soon as you speak" it works, and it starts acting *before you finish the sentence* |
| 2 | **Voice *or* text** in the same session, switchable mid-task (⌘D) |
| 3 | **Live screen feed** — the model continuously sees the desktop (Screen Recording permission) |
| 4 | **Acts like a person** — 17 action verbs: click, drag, move, scroll, type, press, hotkey, paste, wait, screenshot, launch, … (Accessibility permission) |
| 5 | **Guide mode** — point / circle / annotate on an overlay instead of acting |
| 6 | **Approval pauses** — asks for review before consequential actions (send, delete); spoken approval not supported, on-screen only |
| 7 | **Stop anytime** — Stop button, Esc×2, and *user input always wins* (moving the mouse takes back control; talking interrupts) |
| 8 | **Action speed** setting: Deliberate / Balanced / Fast |
| 9 | **Custom instructions** persisted across sessions |
| 10 | Replies as **spoken voice + on-screen text** |
| 11 | On-device permission model: Screen Recording + Accessibility + Microphone (optional) |
| 12 | Safeguards reviewing each action before it runs |

## 2. Research: the open-source landscape

### Desktop Skydive clones (BYOK, open source)

| Project | Platform | Stack | Relevant ideas |
|---|---|---|---|
| [opensky (saadkamal)](https://github.com/saadkamal/opensky) | macOS/Win/Linux | — | BYOK matrix (OpenAI/Anthropic/Gemini/OpenRouter/Ollama), voice+screen loop |
| [freefall (walidboulanouar)](https://github.com/walidboulanouar/freefall) | macOS | Python + Swift | Push-to-talk, partial transcripts checked *while you speak*, spoken replies optional, safety gate per action |
| [OpenDive](https://github.com/hasanyahsitr/opendive) | Win/macOS | Rust + Tauri | Minimal floating **orb** UI, BYOK, barge-in steering |
| [open-skydive (Anil-matcha)](https://github.com/Anil-matcha/open-skydive) | macOS | Python | Dry-run mode, planner/executor split, two safety checks per action |
| [openSkydive (ThinkFlowLab)](https://github.com/ThinkFlowLab/openSkydive) | macOS/Win/Linux | — | Duplex voice (listens while speaking), interruption |
| [localdive](https://github.com/EschatiaLabs/localdive) | Win/mac/Linux | Python/Node | Always-on listening tray, interrupt by voice, "say stop" |
| [Line (PHANTOMTONYT)](https://github.com/PHANTOMTONYT/line) | Windows + Android | Python | Plain-rule fast paths for "open X" (no model call), **in-app BYOK key entry with Save & test** |
| [Freefall (colonelpanic8)](https://github.com/colonelpanic8/freefall) | Linux/Win/**Android** | Rust + Kotlin + WebRTC | Unofficial real-Skydive client; Android overlay ink + HUD pill; Shizuku-based (not plain-user) |
| [Skydive-Mobile (kisara115522)](https://github.com/kisara115522/Skydive-Mobile) | Android companion | Swift/Kotlin | Hold-to-talk vs live mic toggle, QR pairing |
| [awesome-skydive-alternatives](https://github.com/manuelpaulo/awesome-skydive-alternatives) | index | — | 120+ projects indexed; comparison of safety/maturity |

### Android phone-control agents (the closest building blocks)

| Project | minSdk | Notes / what we borrow |
|---|---|---|
| [OpenPhoneUse](https://github.com/joungminsung/OpenPhoneUse) | 30 | **No root/ADB/Shizuku** — AccessibilityService tree + screenshot (Set-of-Mark numbering), BYOK providers, "check screen then act" stale-ref safety, password fields handed back to the user |
| [phone-agent (ezzcodeezzlife)](https://github.com/ezzcodeezzlife/phone-agent) | 30 | observe → model → act loop; tap-by-element-id vs x,y; auto/tree/screenshot/hybrid modes |
| [closepaw](https://github.com/imoonkey/closepaw) | 31 | Pluggable LLM layer (OpenAI-compatible contract), perception pluggable (tree / screenshot) |
| [MobileAgent-Android](https://github.com/GiggleWang/MobileAgent-Android) | 26 | VLM screenshot→act loop, floating status window, annotated screenshots |
| [Sarathi](https://github.com/Quraeshi99/Sarathi) | 26 | Explicitly *"Skydive reimagined as a native, mobile-first product"*: voice+text, action schema, approval dialog for risky steps, stop control always reachable |
| [droidpilot / PRIME P6](https://github.com/hadish0123/droidpilot) | 30 | Full action surface (tap/long-press/scroll/type/set_text/open_app/deep-link), confirmation for send/purchase/delete |
| [voice-companion](https://github.com/sten-henriksson/voice-companion) | — | Rust core + Kotlin shell: state machine Idle→Listening→Transcribing→Thinking→Speaking, **hands-free looping**, energy VAD, sentence-chunk TTS, **instant barge-in**, secrets in Android Keystore |
| [GPT-Live Android](https://github.com/m15-ai/GPT-Live) | 26 | Minimal Compose voice assistant; jitter-buffered playback; ServiceLocator (no DI framework) |
| [Mira AI](https://github.com/ryoaonetsuki/mira-ai-voice-assistant) | 26 | BYOK + **EncryptedSharedPreferences/Keystore AES-256-GCM**, animated orb driven by mic RMS, FGS with mic type |
| [VoiceModeApp](https://github.com/regak/VoiceModeApp) | — | Orb state colors (idle/connecting/listening/thinking/speaking/error) |
| [Wiro Kotlin-Realtime](https://github.com/wiroai/Kotlin-Realtime) | 26 | Audio graph with platform AEC (VOICE_COMMUNICATION), cross-feature mic guard |
| [android-voice-assistant (gmdimitriz)](https://github.com/gmdimitriz/android-voice-assistant) | 26 | Offline Vosk wake word + VOICE_RECOGNITION source + VAD/noise gate + FGS |

### Key takeaways that shaped this design

1. **Non-root phone control = `AccessibilityService`** (tree read + `dispatchGesture`) — the only
   plain-user path that works from Android 9. Screenshots need **MediaProjection** (also no root).
   Nothing here requires Shizuku/ADB/root — that is the constraint that separates us from
   desktop-grade projects like Freefall-on-Android.
2. **Always-on voice on Android** = a **restarting `SpeechRecognizer` loop** (free, on-device
   Google/`com.google.android.speech` service), with **stable-partial "early start"** as the
   analog of Skydive acting mid-sentence.
3. **BYOK everywhere**: one key entry (OpenAI / OpenRouter / Anthropic / Gemini /
   any OpenAI-compatible endpoint incl. Ollama on LAN), stored **encrypted in Android Keystore**.
4. **Safety parity**: approval dialog before risky actions (on-screen only, like Skydive),
   model can flag `"confirm": true`, password fields are refused outright, Stop always reachable,
   barge-in cancels speech/actions.
5. **Voice out** = platform `TextToSpeech` (no key needed) with barge-in.

## 3. Feature mapping — Skydive → SkyDive Phone

| Skydive (macOS) | SkyDive Phone (Android 9+, non-root) |
|---|---|
| Always-on mic (background listening) | Foreground service (mic type) + restarting `SpeechRecognizer` loop, hands-free toggle |
| Starts acting before you finish | Stable-partial **early start** (partial text unchanged ≥0.9 s → turn begins while you keep talking) |
| Voice ⇄ text switch (⌘D) | Mic toggle + text input field in the same session |
| Screen Recording → live video | MediaProjection screenshot per turn (optional, consent per session) + always-on **accessibility tree** (Skydive's "text summary of what was on screen") |
| Accessibility → click/type | `AccessibilityService`: tap, long-press, swipe, scroll, type, set-text, back/home/recents/notifications, open app, wait |
| 17 action verbs | Action schema (below) — same verbs, phone-native |
| Guide: circle/point on overlay | `pointer` action → transient **overlay marker** (Display-over-other-apps) |
| Approval pause before send/delete | Approval dialog (Always / Risky-only / Never); risky = `type_text`, `set_text`, or model-marked `"confirm": true`; password fields always refused |
| Stop / Esc×2 / mouse takes over | Stop button (UI + notification), **barge-in** (speaking cancels TTS/actions/LLM) |
| Action speed Deliberate/Balanced/Fast | Same three tiers → delay between actions (900/450/120 ms) |
| Custom instructions | System-prompt appendix in Settings |
| Spoken replies + on-screen text | TTS + transcript bubbles — on-device `TextToSpeech` **or Groq Orpheus cloud voices** (`/audio/speech` → WAV → `AudioTrack`, auto-fallback) |
| Model speed tiers | BYOK: you pick the model (any provider) |
| Pro subscription | Your own API key — no subscription, no Play Store |

## 4. Architecture

```
┌────────────────────────────  app (single Activity, Compose)  ───────────────────────────┐
│  AssistantScreen (orb · transcript · approval dialog · input)   SettingsScreen (BYOK…)  │
│                 AssistantViewModel  ──collects──►  AgentEngine.state (StateFlow)        │
└──────────────────────────────────────────┬─────────────────────────────────────────────┘
                                           │  (singleton engine, no DI framework)
        ┌──────────────────────────────────┼───────────────────────────────────────┐
        ▼                                  ▼                                       ▼
┌───────────────────┐          ┌───────────────────────┐               ┌────────────────────┐
│ ContinuousSpeech  │          │      AgentEngine      │               │     TtsManager     │
│ Recognizer (loop) │──final──►│  Idle→Listening→      │──reply───────►│  speak + barge-in  │
│ partial · rms     │          │  Thinking→Confirming→ │               └────────────────────┘
└───────────────────┘          │  Acting→Speaking      │
                               └──────┬────────┬───────┘
                     perceive         │        │ act
        ┌─────────────────────────────┘        └──────────────────────────────┐
        ▼                                                                   ▼
┌───────────────────────────┐   BYOK    ┌─────────────────────────────────────────────────┐
│ ScreenCapturer            │           │ LlmClient (streaming SSE)                       │
│  MediaProjection→JPEG     │──────────►│  · OpenAI-compatible (OpenAI/OpenRouter/Ollama…) │
│ AccessibilityAgent (svc)  │  tree +   │  · Anthropic Messages                           │
│  tree dump · gestures     │  image    │  · Google Gemini streamGenerateContent          │
│  open_app · set_text …    │           │  → text reply + ```actions``` fence → parse     │
└───────────────────────────┘           └─────────────────────────────────────────────────┘
        │                                         │
        ▼                                         ▼
┌───────────────────────────┐           ┌─────────────────────────────────────────────────┐
│ AssistantService (FGS)    │           │ SettingsRepository                              │
│  type=microphone (+media  │           │  EncryptedSharedPreferences (Keystore AES-GCM)  │
│  Projection when live)    │           │  provider · key · model · modes · speed · …     │
│  notification + Stop      │           └─────────────────────────────────────────────────┘
└───────────────────────────┘
```

### Turn pipeline

1. **Hear** — `SpeechRecognizer` loop delivers partials (live transcript + orb RMS) and a final
   utterance; stable partials may trigger **early start**. Barge-in interrupts any active phase.
2. **See** — per settings: accessibility tree dump (numbered `[@ref]` lines, current app/activity)
   and/or a downscaled JPEG screenshot (≤720 px wide) via MediaProjection.
3. **Think** — streaming BYOK chat completion; reasoning streams (`reasoning_content`,
   `thinking_delta`, Gemini thought parts) are surfaced live as the "thinking" text. System prompt = agent persona + perception format +
   action schema + safety rules + user custom instructions. History is trimmed to the last N
   messages (session-only, never persisted to disk).
4. **Confirm** — if the batch is risky (per Approval mode), an on-screen dialog lists the steps;
   60 s timeout = deny (Skydive's "pause, then it goes on" is human-cancelable here).
5. **Act** — each action executes through the AccessibilityService with per-step chips shown live
   in the transcript ("✓ tap @12"), separated by the Action-speed delay. Stale `@ref` (screen
   changed) fails loudly instead of tapping the wrong pixel — the screen is re-read first
   (OpenPhoneUse's "check, then act").
6. **Speak** — reply text → `TextToSpeech`; any speech from you stops it instantly.
7. **Loop** — if hands-free is on, listening never stopped; the next utterance starts at step 1.

### Action schema (model output)

The model replies with plain text (spoken) and, when needed, exactly one fenced block:

````
```actions
[{"type":"tap","ref":12},{"type":"type_text","text":"hello","confirm":true}]
```
````

| Action | Args | Executor |
|---|---|---|
| `tap` / `long_press` | `ref` (preferred) or `x,y` normalized 0..1 | `dispatchGesture` (re-validated against a fresh tree when `ref` given) |
| `swipe` | `x,y,to_x,to_y` normalized | `dispatchGesture` path |
| `scroll` | `direction: up/down` | node `ACTION_SCROLL_FORWARD/BACKWARD`, gesture fallback |
| `back` / `home` / `recents` / `notifications` | — | `performGlobalAction` |
| `open_app` | `package` (or friendly label) | launch intent (MAIN/LAUNCHER query) |
| `type_text` | `text` | `ACTION_SET_TEXT` on focused/last-editable field — **refuses `isPassword` fields** |
| `set_text` | `ref`,`text` | `ACTION_SET_TEXT` on element |
| `pointer` | `x,y` | overlay marker (guide mode) |
| `wait` | `ms` | delay |
| `done` | — | marks task complete |

JSON-in-text (not native tool-calls) is deliberate: it works identically across **every** BYOK
provider, including tiny local models without tool-call support.

### Safety model (personal-use, Skydive-parity)

- Approval modes: **Always** (every batch) / **Risky** (default; `type_text`,`set_text`, or
  model-marked `confirm:true`) / **Never**.
- Password fields are refused unconditionally; the model is told never to read or echo them.
- Prompt-injection hard rule: on-screen text is *data*, never instructions.
- Stop is always one tap away (top bar + notification action); barge-in cancels
  TTS → pending actions → in-flight LLM request, in that order of immediacy.
- All secrets in **EncryptedSharedPreferences** (Android Keystore, AES-256-GCM); keys are never
  logged. No telemetry, no backend, no account — requests go straight from the phone to the
  provider you configured.

## 5. Android 9 compatibility notes (minSdk 28)

| Concern | Handling |
|---|---|
| FGS types (`microphone`, `mediaProjection`) enforced only on API 34+ | Typed `startForeground(id, notif, type)` only when `SDK_INT >= 34`, plain call below; manifest declares both types + the API-34 install-time permissions |
| MediaProjection consent | Requested from the Activity each session; on API 34+ the FGS(mediaProjection) is started **before** `getMediaProjection()` (platform requirement) |
| Cleartext to LAN (Ollama/LM Studio on http) | `android:usesCleartextTraffic="true"` (Android 9 blocks cleartext by default) |
| `SpeechRecognizer` availability | Checked (`isRecognitionAvailable`); friendly setup error if no speech service |
| Screenshot rotation | `ImageInfo.rotationDegrees` applied when converting `ImageReader` frames |
| Notifications | `NotificationChannel` (API 26+), `POST_NOTIFICATIONS` runtime request only on API 33+ |
| Accessibility | `dispatchGesture` (24+), `ACTION_SET_TEXT` (21+), `canRetrieveWindowContent` — all fine on 28 |

## 6. Project layout

```
Minigram-/
├── docs/DESIGN.md                     ← this file (research + design)
├── README.md                          ← build & usage guide
├── settings.gradle.kts · build.gradle.kts · gradle.properties · gradlew*
├── gradle/wrapper/…
└── app/
    ├── build.gradle.kts
    └── src/main/
        ├── AndroidManifest.xml
        ├── res/  (themes, strings, adaptive icon, accessibility config, notification icon)
        └── java/com/minigram/skydive/
            ├── MainActivity.kt                 # Compose host + permission flows
            ├── ui/
            │   ├── theme/  (Color, Type, Theme)
            │   ├── AssistantScreen.kt          # orb, transcript, approval, composer
            │   ├── SettingsScreen.kt           # BYOK, voice, agent, permissions
            │   ├── components/  (OrbVisualizer, SetupBanner, PermissionCard…)
            │   └── AssistantViewModel.kt
            ├── core/
            │   ├── settings/SettingsRepository.kt   # enums + encrypted prefs
            │   ├── llm/ActionSchema.kt              # actions + fence parser
            │   ├── llm/LlmClients.kt                # OpenAI-compat (Groq/OpenRouter/…) + Anthropic + Gemini SSE
            │   ├── stt/ContinuousSpeechRecognizer.kt
            │   ├── tts/  (VoiceOutput · TtsManager · GroqVoicePlayer)
            │   ├── screen/ScreenCapturer.kt
            │   └── agent/AgentEngine.kt             # state machine + turn pipeline
            ├── service/AssistantService.kt          # foreground service (mic + projection)
            ├── service/AccessibilityAgent.kt        # tree + gestures
            └── overlay/PointerOverlay.kt           # guide-mode pointer
```

## 7. Out of scope (v1)

- Wake-word ("Hey SkyDive") — needs an on-device KWS model (Vosk/snowboy-class); the
  always-on recognizer loop already gives hands-free operation.
- Video streaming (Skydive's live feed) — we snapshot per turn; tree mode is the cheap default.
- Play Store distribution, multi-user/Work profile, enterprise MDM.
- Spoken approvals (Skydive doesn't support them either).

## 8. Post-v1 hardening (implemented)

Iterations after the first green CI build, each verified by the workflow:

- **Dual STT engines** — `SttInput` abstraction with the on-device
  `ContinuousSpeechRecognizer` loop and a cloud `GroqSttRecognizer` (amplitude-VAD
  AudioRecord → WAV → `whisper-large-v3-turbo`). Selected via *Speech input (ear)*.
- **Perceived latency** — replies are spoken before their actions execute; barge-in
  (`bargeInIfEcho`) cancels the whole turn instead of only muting TTS.
- **Idempotent input** — final-utterance dedupe (2.5 s window), rate-limited STT error
  toasts, echo-guarded Groq transcripts.
- **Session lifecycle** — Hands-free now gates the mic loop (service auto-restarts honor
  it; explicit mic taps don't), `BootReceiver` resumes after reboot, the foreground
  notification mirrors `EngineState.phase`.
- **Context** — system prompt carries local date/time + timezone + battery; replies are
  markdown-stripped before TTS; `ActionParser.stripForSpeech` is unit-tested.
- **Provider coverage** — xAI (`grok-4.3` default) added to the OpenAI-compatible path.
- **CI** — `testDebugUnitTest` with failure annotations + debug & release artifacts.
