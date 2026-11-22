# Technical Walkthrough — What We Built So Far

This document walks through the complete working v0.1 prototype of **`droid-agent`**: an accessibility-tree-driven Android automation pipeline using OpenRouter's **Decisions API** for navigation/action selection and a separate **Chat Completions LLM** for contextual keyboard input.

---

## 1. Core Pipeline Loop

```text
User Goal (e.g. "Book an Uber ride to SFO Airport")
       │
       ▼
┌──────────────────────────────────────────────────────────┐
│ 1. Observe Android Screen (ADB + Accessibility Tree)     │
│    • Foreground activity (`dumpsys activity activities`) │
│    • Soft keyboard state (`dumpsys input_method`)        │
│    • UI tree (`uiautomator dump` -> parsed UIElements)   │
└──────────────────────────┬───────────────────────────────┘
                           ▼
┌──────────────────────────────────────────────────────────┐
│ 2. Decisions Model (OpenRouter /api/alpha/decisions)     │
│    Receives: goal, history, current app, keyboard state, │
│    parsed screen elements, and typed `choice` criteria:  │
│      • tap:<index>                                       │
│      • keyboard_input:<index> / keyboard_input:focused   │
│      • open_app:<package>                                │
│      • scroll_down / scroll_up / back / home / enter     │
│      • wait / done / fail                                │
└──────────┬─────────────────────────────────┬─────────────┘
           │ tap / open_app / scroll / etc.  │ keyboard_input
           ▼                                 ▼
┌──────────────────────┐    ┌──────────────────────────────┐
│ 3a. Execute via ADB  │    │ 3b. Hand Off to Text LLM     │
│     tap / am start / │    │     (/api/v1/chat/completions)│
│     swipe / keyevent │    │     Pre-prompted for keyboard│
└──────────┬───────────┘    │     input -> returns exact   │
           │                │     text + press_enter flag  │
           │                │     -> typed via ADB input   │
           │                └────────────────┬─────────────┘
           └────────────────┬────────────────┘
                            ▼
          Append action to history & repeat until `done` / `fail`
```

---

## 2. Module-by-Module Breakdown

### `src/droid_agent/a11y.py` — Accessibility Tree Parser
Raw Android `uiautomator dump` XML is noisy (deep nested `FrameLayout`/`LinearLayout` wrappers, invisible nodes, zero-area bounds, unlabeled containers). `parse_ui_tree()` transforms it into a compact, numbered list of `UIElement` records:
- **Filtering**: Drops `visible-to-user="false"` and zero-area bounds (`x2 <= x1` or `y2 <= y1`).
- **Child label aggregation**: When a clickable container (e.g., an Uber `"Where to?"` `ViewGroup`) has no `text` or `content-desc` of its own, descendant labels are collected and joined (`"Where to?"`), preventing duplicate child entries while preserving readable button names.
- **Broad editable-field detection**: `_is_editable()` detects standard widgets (`EditText`, `AutoCompleteTextView`, `SearchAutoComplete`, `UrlBar`, `TextInputEditText`), `editable="true"`, `password="true"`, and focusable fields with common input resource IDs (`url_bar`, `search_src_text`, `search_box`, `search_input`, etc.).
- **Exact tap targeting**: Computes center coordinates `(cx, cy)` from `[x1,y1][x2,y2]`.

Example formatted output sent to the models:
```text
[0] (ScrollView, scrollable) "Search | Google search | Google app | AI Mode" id=workspace @(1075, 672)
[2] (ImageView, clickable) "Google search" id=googleapp_search_widget_background @(1075, 156)
[14] (TextView, clickable) "Browser" @(1353, 1240)
```

---

### `src/droid_agent/adb.py` — Waydroid & Android Controller
Wraps `adb` with Waydroid-specific ergonomics and reliability fixes discovered during live testing:
- **Auto-discovery (`ensure_connected`)**: Detects authorized ADB devices, or reads `waydroid status` to auto-connect to Waydroid's IP (`192.168.240.112:5555`). Catches `TimeoutExpired` and surfaces clear instructions if a device is `unauthorized`.
- **Foreground app detection (`get_current_app`)**: Checks `dumpsys activity activities` (`topResumedActivity` / `mResumedActivity`) first, with `dumpsys window windows` fallback.
- **Installed app discovery (`list_installed_apps`)**: Combines `waydroid app list` (human-friendly app names) with `adb shell cmd package query-activities -a android.intent.action.MAIN -c android.intent.category.LAUNCHER` so both system and third-party launcher apps are discoverable.
- **Reliable app launching (`open_app`)**: Fuzzy-matches app names/packages, resolves the main launcher activity with `cmd package resolve-activity --brief <pkg>`, and launches via `am start -n <component>` (avoiding `monkey`'s `SYS_KEYS` exit code `251` on Waydroid).
- **Reliable UI dumps (`dump_ui_xml`)**: Checks stdout for `UI hierchary dumped to:` (never reading stale cached XML files) and retries with `--compressed` if `uiautomator` hits transient `ERROR: null root node` states.
- **Soft keyboard awareness (`is_keyboard_visible`)**: Reads `dumpsys input_method` for `mInputShown=true` so the Decisions model knows immediately when an IME keyboard is open.
- **Safe text typing (`type_text`)**: Escapes shell metacharacters and spaces (`%s`) for `adb shell input text` and optionally sends `KEYCODE_ENTER` (`66`).

---

### `src/droid_agent/llm.py` — OpenRouter Dual-API Client
Supports **both** OpenRouter's specialized **Decisions API** and standard **Chat Completions**:

1. **Decisions API (`POST https://openrouter.ai/api/alpha/decisions`)**:
   - Decision models like `perplexity/pplx-decider-flash-v1.3:free` do **not** generate chat text and reject `/api/v1/chat/completions`.
   - Instead, we send structured `state` (`goal`, `current_foreground_app`, `soft_keyboard_open`, `recent_action_history`, `screen_accessibility_elements`) and a typed `questions.next_action` object of `type: "choice"` whose `criteria` dictionary enumerates every valid screen/system action:
     - `keyboard_input:focused` (prioritized when `soft_keyboard_open=true` or an element is focused, and always present as a fallback for custom/WebView/Compose inputs)
     - `keyboard_input:<index>` for detected editable fields
     - `tap:<index>` for clickable/checkable elements
     - `open_app:<package>` for installed launcher apps
     - `scroll_down`, `scroll_up`, `back`, `home`, `enter`, `wait`, `done`, `fail`
   - The Decisions API returns a deterministic `choice` + calibrated `confidence` score (e.g. `open_app:com.android.settings` at `0.97`, `tap:14` at `0.99`, `keyboard_input:focused` at `0.91`).
   - If the user configures a standard chat model as `DECISIONS_MODEL`, the client seamlessly uses `/api/v1/chat/completions` with JSON mode (and auto-falls back to `/api/alpha/decisions` if OpenRouter indicates it is a decisions model).

2. **Keyboard / Text Input LLM (`POST https://openrouter.ai/api/v1/chat/completions`)**:
   - Pre-system-prompted strictly as the **Keyboard Input controller**.
   - Receives the goal, recent history, foreground app, target input field metadata, and surrounding screen elements.
   - Returns `{"text": "<exact string>", "press_enter": <bool>, "reason": "..."}`.
   - Gracefully retries without `response_format: {"type": "json_object"}` if a model doesn't support strict JSON mode.

---

### `src/droid_agent/pipeline.py` & `cli.py` — Orchestrator & CLI
- **`DroidPipeline.run(goal)`** coordinates the full loop, logging each step (`app`, `elements`, `keyboard=open/closed`), Decisions API choice + confidence, and explicit handoff logs (`[pipeline] Handing off to Keyboard LLM...` → `[text-llm] typing=...`) with `flush=True`.
- When `keyboard_input` has an element index, the pipeline taps to focus it, refreshes the accessibility tree so the Keyboard LLM sees any newly opened search screen/focused `EditText`, invokes `TEXT_MODEL`, types the result via ADB, and returns control to the Decisions model on the next step.
- CLI flags: `--check-adb`, `--dump-ui`, `--serial`, `--max-steps`.

---

## 3. Debugging & Verification Summary

### Issues Found & Fixed During Live Waydroid Testing
1. **Decisions API endpoint mismatch**: OpenRouter's `perplexity/pplx-decider-flash-v1.3:free` required `POST /api/alpha/decisions` with typed `questions` + `state` instead of `/api/v1/chat/completions`. Implemented native Decisions API support with automatic model routing.
2. **`monkey` exit code `251` on Waydroid**: Replaced `monkey` as primary launcher with `cmd package resolve-activity --brief` + `am start -n`.
3. **Stale XML dumps & `null root node`**: Updated `dump_ui_xml()` to validate `uiautomator` output and retry with `--compressed`. Note: on Waydroid, keeping `waydroid show-full-ui` visible/focused prevents `mCurrentFocus=null`.
4. **Why `[text-llm]` wasn't triggering**:
   - `build_decision_criteria` previously only offered `keyboard_input` for strict `EditText` classes and omitted `keyboard_input:focused`, starving the Decisions model of a handoff option on WebViews/Compose/custom search bars.
   - Fixed by adding `dumpsys input_method` soft-keyboard detection (`soft_keyboard_open`), always exposing `keyboard_input:focused` (prioritized when keyboard is open), expanding `_is_editable()`, and adding flushed handoff logs.
   - Verified live against OpenRouter (`perplexity/pplx-decider-flash-v1.3:free` selected `keyboard_input:focused` at `0.91` confidence and handed off cleanly to `recursive/flint-v1.0:free`, which returned `KeyboardInput(text='OpenRouter', press_enter=False)`).
   - **Latency note**: Reasoning models like `recursive/flint-v1.0:free` spend ~15–25s emitting reasoning tokens before returning JSON; swapping `TEXT_MODEL` to a fast non-reasoning model makes typing feel near-instant.

### Automated Tests (`uv run pytest -v`)
All **6 unit & mocked E2E tests** pass:
- `tests/test_a11y.py`: Child-label aggregation, invisible/zero-bounds filtering, LLM formatting.
- `tests/test_llm.py`: Markdown-fenced JSON parsing, `/api/alpha/decisions` schema & handoff to `/api/v1/chat/completions`, and `keyboard_input:focused` exposure when `keyboard_visible=True`.
- `tests/test_pipeline.py`: End-to-end mocked Uber ride-booking flow (`open_app("uber")` → `keyboard_input` `"Where to?"` → Keyboard LLM enters `"SFO Airport"` → tap autocomplete suggestion → tap `"Confirm UberX"` → `done`).
