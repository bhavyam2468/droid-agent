# Research, UI Ideation & Future Roadmap

This document captures our research into **Gemini Live API**, modern **voice-assistant shader UIs**, our **3 original screen-agent UI concepts**, and the full roadmap to convert `droid-agent` from a desktop Waydroid prototype into a **native Android voice-first assistant app**.

---

## 1. Speed & Voice Research: Gemini Live API (`gemini-3.8-live`)

To turn `droid-agent` into a real conversational assistant that **talks smoothly to the user while UI actions run in the background**, we researched the **Gemini Live API**:

### Key Capabilities & Pricing
- **Model**: `gemini-3.8-live` (low-latency real-time dialogue) and `gemini-3.8-live-extended-thinking` (background reasoning with spoken conversational fillers).
- **Free Tier**: Available **free of charge ($0)** on the Gemini Developer API free tier (audio, text, image/video inputs & outputs, plus Google Search grounding). *(Note: free tier data may be used by Google to improve products; paid tier is ~$0.005/min audio in and ~$0.018/min audio out.)*
- **Bidirectional Audio over WebSockets**:
  - Input: Raw 16-bit PCM mono, 16kHz (`audio/pcm;rate=16000`).
  - Output: Raw 16-bit PCM mono, 24kHz.
  - Built-in Voice Activity Detection (VAD), barge-in interruption (`interrupted: true`), and live `input_transcription` / `output_transcription`.
- **Non-Blocking Async Function Calling (`behavior: "NON_BLOCKING"`)**:
  - The exact primitive needed for **concurrent conversation + background phone automation**.
  - Example flow:
    1. User speaks: *"Yo book me an Uber to the airport."*
    2. `gemini-3.8-live` immediately speaks aloud (*"On it — opening Uber now. Which terminal?"*) while firing an async tool `run_phone_task(goal="Book an Uber to the airport")`.
    3. Meanwhile, OpenRouter's ultra-fast **Decisions API (`pplx-decider-flash`)** executes taps/scrolls via Android's `AccessibilityService` in the background.
    4. Milestones and confirmation prompts stream back into the Live WebSocket session (`send_client_content` / tool responses) so Gemini naturally says: *"UberX is $28, 4 minutes away — want me to confirm?"*

### Hybrid Model Architecture (Target Stack)
| Role | Engine / API | Why |
|---|---|---|
| **Voice Conversation & Intent** | Gemini Live API (`gemini-3.8-live` WebSocket) | Real-time audio-to-audio, barge-in, free tier, non-blocking async tools |
| **Screen Action & Safety Decisions** | OpenRouter Decisions API (`/api/alpha/decisions`) | Deterministic typed choices + calibrated probabilities + multi-question guardrails in one sub-second call |
| **Contextual Keyboard Input** | Fast non-reasoning LLM (or Gemini Flash / Live context) | ~200ms text generation instead of 15–25s reasoning delay |

---

## 2. Assistant UI Research: How the Top 4 Work Under the Hood

We analyzed how leading conversational AI UIs create an alive, premium feel — and where all four fall short for a **screen-controlling agent**:

| Assistant | Core Tech / Shaders | Visual Metaphor | Limitation for a Screen-Acting Agent |
|---|---|---|---|
| **ChatGPT Voice** | WebGL fragment shader using **Fractal Brownian Motion (fBm)** noise | Blooming "white ink in liquid" sphere | Fullscreen modal — covers the app being automated |
| **ElevenLabs Orb** | Three.js / R3F **vertex-displaced 3D sphere** + explicit state machine (`listening`, `thinking`, `talking`) | Breathing audio-reactive sphere | Isolated circle with zero spatial awareness of on-screen actions |
| **Gemini Live** | **Domain-warped mesh gradients** with dynamic viscosity shifts | Multicolored fluid field / pill | Generic RGB gradient; doesn't choreograph background tool calls |
| **Apple Intelligence / Siri** | **Angular-gradient edge glow** + **superellipse liquid-glass** morph (`|x|^2.4 + |y|^2.4 = 1`) with spring physics (`stiffness=450, damping=28`) | Ambient screen perimeter glow + Dynamic Island morph | Keeps underlying apps visible, but doesn't visualize *spatial intent* (where the AI taps/types) |

### Key Design Insight
None of the big four visualize **Voice Presence + Spatial Screen Intent + Live Background Tool Calls** together. Our UI should make all three feel like **one cohesive physical medium**.

Also critical from shader architecture best practices:
- **Decouple state machine from audio volume**: `idle`, `listening`, `thinking`, `speaking`, `acting`, and `awaiting_approval` must have distinct motion signatures so ambient mic noise never looks like the assistant speaking.
- **Shader portability**: Prototyping in **WebGL/GLSL** translates almost 1:1 into **Android Jetpack Compose AGSL (`RuntimeShader`, API 33+)** with a clean Canvas/blur fallback for older Android versions.

---

## 3. Three Original UI Concepts (Fundamentally Hotter)

### Concept A — **Liquid Ferrofluid / Dark Chrome** *(Tactile Sci-Fi, Zero Generic Rainbow)*
- **Form**: A dark, iridescent **liquid-mercury meniscus** hugging the bottom bezel (or floating magnetic droplet) rendered via metaball SDFs + chromatic fresnel rim refraction.
- **States**:
  - *Listening*: Surface tension softens; mic FFT pulls organic magnetic ripples across the fluid edge toward the user's voice.
  - *Thinking*: Fluid contracts into high-tension **orbiting metaball droplets** (fusion/fission + specular caustic pulse — no generic spinner).
  - *Speaking*: Smooth harmonic waves travel across the bottom edge synced to 24kHz output PCM amplitude.
- **Background Tool Calls (Spatial Signature)**: When the Decisions API taps an element, a **luminous kinetic filament arcs from the fluid dock straight to the target `(x, y)` bounding box**, briefly lighting a glass-refraction reticle on the button while a smoked-glass micro-pill expands out of the meniscus (`UBER · Tapping "Where to?"` → `KEYBOARD · Typing "SFO Airport"`).

### Concept B — **Acoustic Caustics / Optical Prism** *(Apple Liquid Glass × Teenage Engineering)*
- **Form**: A frosted **superellipse optical lens** at the bottom + whisper-thin **water-caustic light refractions** along the phone perimeter (sunlight refracting over live apps instead of heavy neon borders).
- **States**:
  - *Listening*: **Cymatic interference rings** ripple inside the glass lens in response to voice pitch & volume.
  - *Thinking*: A razor-thin **spectral scanline** sweeps across the screen glass (mirroring the accessibility tree read).
  - *Speaking*: Focused volumetric light breathes from the prism lens with crisp ephemeral captions above it.
- **Background Tool Calls**: Spring-animated **stacked Dynamic-Island-style glass chips** (`Voice: Live` + `Action: Step 3 · Uber`), morphing into a high-contrast **Approve / Cancel guardrail bar** whenever the Decisions API flags a payment/booking confirmation.

### Concept C — **Bioluminescent Silk Horizon** *(Obsidian Minimalist + Oscilloscope Energy)*
- **Form**: No box, no sphere — a **3D perspective multi-strand silk shader ribbon** floating over a soft bottom vignette.
- **States**:
  - *Listening*: Splits into 3 translucent strands weaving reactively around voice frequencies.
  - *Thinking*: Strands braid into a fast-traveling **optical phase wave** with subtle telemetry ticks.
  - *Speaking*: Strands fuse into a luminous acoustic horizon with organic fBm turbulence.
- **Background Tool Calls**: Minimal **HUD telemetry rail** below the ribbon displaying live tool pills (`open_app`, `tap`, `keyboard_input`), Decisions API confidence (`0.97`), and on-screen touch ripples.

---

## 4. Native Android App Architecture Plan (No Root, No ADB, No PC)

Moving from desktop ADB/Waydroid to a native **Kotlin + Jetpack Compose** app replaces slow `uiautomator dump` calls with instant, event-driven in-memory APIs:

| Desktop Prototype (`droid-agent`) | Native Android App |
|---|---|
| `adb shell uiautomator dump` (1–3s XML) | **`AccessibilityService`** (`rootInActiveWindow` + `windows` in memory, <20ms) |
| `dumpsys input_method` | **`AccessibilityWindowInfo.TYPE_INPUT_METHOD`** |
| `adb shell input tap x y` | **`node.performAction(ACTION_CLICK)`** + **`dispatchGesture()`** fallback |
| `adb shell input text` (shell escaping) | **`ACTION_SET_TEXT`** on `AccessibilityNodeInfo` + **`ACTION_IME_ENTER`** (API 30+) |
| `cmd package query-activities` + `am start` | **`PackageManager.queryIntentActivities`** + `getLaunchIntentForPackage()` |
| `adb shell input swipe` / `keyevent` | **`ACTION_SCROLL_FORWARD/BACKWARD`**, `dispatchGesture()`, `performGlobalAction(BACK/HOME)` |
| Fixed `STEP_DELAY` polling | Event-driven **`TYPE_WINDOW_STATE_CHANGED` / `TYPE_WINDOW_CONTENT_CHANGED`** debounce (~350ms) |
| Python CLI loop | **Kotlin Coroutines** inside a **`ForegroundService`** + OkHttp/Ktor |
| Terminal logs | **`TYPE_ACCESSIBILITY_OVERLAY`** GPU shader HUD (`AGSL RuntimeShader` in Jetpack Compose) |

### Standout Native Features
1. **Single-Call Multi-Question Safety Guardrails**:
   Send **two questions** in every `/api/alpha/decisions` call:
   - `next_action` (`type: "choice"`) — which UI element/command to execute.
   - `needs_user_confirmation` (`type: "noul"`) — *"Would taking this action spend money, confirm a ride/order, send a message, or delete data?"*
   - If `probability > 0.7`, pause automatically and display an interactive **Approve / Cancel** overlay pill (and let Gemini Live ask aloud for confirmation).
2. **Zero Extra Overlay Permission**:
   Attaching the floating assistant UI directly to the `AccessibilityService` with `WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY` avoids the separate `SYSTEM_ALERT_WINDOW` permission flow.
3. **Privacy & Security**:
   - Never forward `node.isPassword` text values.
   - User-configurable package blocklist (banking apps, password managers, authenticator apps).
   - Store API keys in Android Keystore / `EncryptedSharedPreferences`.
4. **Distribution Note**:
   Because Google Play restricts general-purpose `AccessibilityService` automation apps, target sideloaded APKs (personal Android phone + Waydroid testing). On Android 13+, sideloaded APKs require the one-time *App Info → ⋮ → Allow restricted settings* toggle before enabling Accessibility.

---

## 5. Phased Execution Roadmap

- [x] **Phase 1 — Core Dual-LLM Pipeline Prototype (Complete)**
  - Accessibility tree parser, Waydroid/ADB controller, OpenRouter Decisions API (`/api/alpha/decisions`), Keyboard LLM handoff (`/api/v1/chat/completions`), soft-keyboard detection, unit & E2E tests.
- [ ] **Phase 2 — Interactive WebGL/GLSL UI Playground (Next)**
  - Build a 60fps browser-based Android phone frame with mock app underneath + real custom GLSL shader overlay on top.
  - Real microphone FFT reactivity (`Listening`), simulated speech audio (`Speaking`), `Thinking`, `Background Tool Call` spatial reticles + HUD pills, and `Approval Guardrail` state.
  - Iterate rapidly on aesthetics, physics, and color palette before porting shader code to AGSL.
- [ ] **Phase 3 — Gemini Live API Voice Integration**
  - Connect `gemini-3.8-live` bidirectional audio WebSockets with `behavior: "NON_BLOCKING"` async tool calls driving the Decisions API pipeline in parallel.
  - Add fast non-reasoning `TEXT_MODEL` support for low-latency keyboard input.
- [ ] **Phase 4 — Native Android App (Kotlin + Jetpack Compose + AGSL)**
  - Port GLSL shaders to Jetpack Compose `RuntimeShader` (AGSL).
  - Implement `AgentAccessibilityService`, `ForegroundService`, `TYPE_ACCESSIBILITY_OVERLAY` HUD, multi-question Decisions API confirmation guardrails, and on-device settings.
  - Build APK and test end-to-end on Waydroid and physical Android hardware.
