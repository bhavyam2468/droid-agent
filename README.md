# droid-agent

An autonomous Android UI assistant built around a **dual-model architecture**:
- A specialized **Decisions API model** (via OpenRouter's `POST /api/alpha/decisions`) that evaluates the live Android accessibility tree and chooses discrete UI actions with calibrated probabilities.
- A dedicated **Keyboard / Text Input LLM** (via `POST /api/v1/chat/completions`) that takes over whenever text must be entered, understands the full goal + history + target field, types the exact text, and hands control right back to the Decisions model.

Built and verified on **Waydroid** via ADB, with a roadmap to evolve into a voice-first **native Android app** powered by **Gemini Live API (`gemini-3.8-live`)** + **Jetpack Compose AGSL `RuntimeShader`** overlays.

---

## Documentation
- **[Technical Walkthrough (`docs/WALKTHROUGH.md`)](docs/WALKTHROUGH.md)** — Complete deep-dive into everything built so far, how OpenRouter's Decisions API schema works, how the Decisions ↔ Keyboard handoff operates, and Waydroid debugging lessons.
- **[Research, UI Ideation & Roadmap (`docs/ROADMAP.md`)](docs/ROADMAP.md)** — Full research on Gemini Live API (`gemini-3.8-live`), shader analysis of ChatGPT / ElevenLabs / Gemini / Siri, 3 original agentic overlay UI concepts, and the native Android (`AccessibilityService` + AGSL) architecture plan.

---

## Quick Start (Desktop + Waydroid Prototype)

### 1. Configure `.env`
Copy `.env.example` to `.env` and fill in your OpenRouter key and model names:

```bash
cp .env.example .env
```

```env
OPENROUTER_API_KEY=sk-or-...
DECISIONS_MODEL=perplexity/pplx-decider-flash-v1.3:free
TEXT_MODEL=google/gemini-2.5-flash
```

### 2. Install & Run Tests
```bash
uv sync
uv run pytest -v
```

### 3. Connect to Waydroid / Android
Ensure Waydroid UI is open and focused (`waydroid show-full-ui`) and USB debugging is authorized:

```bash
# Verify ADB connection, foreground activity, and installed apps
uv run droid-agent --check-adb

# Dump & inspect the parsed accessibility tree of the current screen
uv run droid-agent --dump-ui
```

### 4. Run a Goal
```bash
uv run droid-agent "Open Browser and search for OpenRouter"
```

---

## Project Structure

```text
droid-agent/
├── docs/
│   ├── WALKTHROUGH.md        # Detailed walkthrough of everything built so far
│   └── ROADMAP.md            # Gemini Live API research, UI shader concepts & Android app plan
├── src/droid_agent/
│   ├── a11y.py               # Android UIAutomator XML accessibility tree parser & formatter
│   ├── adb.py                # ADB / Waydroid device controller (apps, IME, tap, type, scroll)
│   ├── cli.py                # CLI entrypoint (`droid-agent`)
│   ├── config.py             # `.env` / environment configuration loader
│   ├── llm.py                # OpenRouter Decisions API + Chat Completions client
│   └── pipeline.py           # Core Decisions <-> Keyboard LLM orchestration loop
├── tests/
│   ├── test_a11y.py          # Accessibility tree parsing & label aggregation tests
│   ├── test_llm.py           # Decisions API choice schema & keyboard handoff tests
│   └── test_pipeline.py      # End-to-end mocked Uber ride-booking flow test
├── .env.example
└── pyproject.toml
```
