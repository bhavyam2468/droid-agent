# droid-agent

I want an assistant that can actually use my phone for me, not one that opens a web search. This repo has two halves of that idea that haven't met yet:

- `prototype/` is a Python CLI that drives an Android device over ADB. It reads the screen's accessibility tree, asks a model on OpenRouter what to tap next, and hands off to a second model whenever something needs typing.
- `app/` and `core/` are "Droid", a native Android app you set as your default assistant (hold the home button). It talks to you through Gemini Live voice and has a custom animated UI. It can't operate the phone yet. Its system prompt tells it to say so if you ask.

The plan is to move the prototype's loop into the app as an AccessibilityService, so the voice assistant can do things on screen.

## The prototype

Each step it:

1. grabs the foreground app, checks whether the soft keyboard is up, and runs `uiautomator dump`
2. turns the XML into a short numbered list like `[3] (EditText, editable, focused) "Where to?" @(540, 520)`
3. sends that plus the goal and recent history to the decisions model
4. does what it picked: tap, open an app, scroll, back, home, enter, wait, or hand off to the keyboard model, which returns the exact text to type and whether to press Enter

It stops when the model says `done` or `fail`, or after `MAX_STEPS`. If the model picks an element that doesn't exist or an app that won't open, the error goes into the history and the loop keeps going.

The decisions model can be one of OpenRouter's decision models (anything with `decider`, `decision`, `/jev`, `/clef` or `mercury-decide` in the name goes to `/api/alpha/decisions` with a list of allowed choices) or a normal chat model, which gets a JSON prompt over `/chat/completions`.

I built and tested it against Waydroid. A real phone with USB debugging should work too, since it only uses `adb`.

### Running it

You need Python 3.12+, [uv](https://docs.astral.sh/uv/), `adb` on your PATH, and an OpenRouter key.

```bash
cd prototype
cp .env.example .env      # put your OPENROUTER_API_KEY in here
uv sync
uv run pytest

uv run droid-agent --check-adb    # connects, prints foreground app and installed apps
uv run droid-agent --dump-ui      # prints the parsed tree the model would see
uv run droid-agent "Open Browser and search for OpenRouter"
```

With no device attached it finds the Waydroid IP from `waydroid status` and runs `adb connect` for you. Keep the Waydroid window open and focused (`waydroid show-full-ui`), otherwise foreground app detection and UI dumps get flaky.

Settings go in `prototype/.env`:

| Variable | Default | What it does |
|---|---|---|
| `OPENROUTER_API_KEY` | none | Required for running goals |
| `DECISIONS_MODEL` | `google/gemini-2.5-flash` | Picks the next action |
| `TEXT_MODEL` | `google/gemini-2.5-flash` | Writes text for input fields. Use a fast non-reasoning model, reasoning ones take 15 to 25 seconds per field |
| `ADB_SERIAL` | auto | Device to use, same as `--serial` |
| `MAX_STEPS` | 25 | Step limit, same as `--max-steps` |
| `STEP_DELAY` | 1.5 | Seconds to wait after each action |

Typing goes through `adb shell input text`, so it only handles plain ASCII, and a literal `%s` in the text comes out as a space.

## The Android app

Android 12 (API 31) or newer. It has no dependencies besides OkHttp, and the UI is plain Views drawn by hand.

Put a Google AI Studio key in a `.env` at the repo root (see `.env.example`), then build from Android Studio or:

```bash
./gradlew :app:installDebug
```

The key is baked into the build, so changing it means rebuilding. On first launch the app asks for three things: microphone access, being the default assistant, and the Gemini key. After that, hold home (or use the assist gesture) over any app. It opens as a sheet at the bottom with live captions. Tap above it or swipe down on the line and it shrinks to a small orb you can drag around while you use the app underneath. Sessions end after 30 seconds of silence so they don't burn through the free tier.

Settings has voice choice (all the Gemini prebuilt voices), color (monochrome, wallpaper, custom hue, slow spectrum), corner shape, and whether captions show next to the orb.

## Docs

- [docs/UI_SPEC.md](docs/UI_SPEC.md): how the app looks and moves, and why
- [prototype/docs/WALKTHROUGH.md](prototype/docs/WALKTHROUGH.md): the prototype module by module, plus what broke on Waydroid and how it got fixed
- [prototype/docs/ROADMAP.md](prototype/docs/ROADMAP.md): Gemini Live research, UI concepts, and the plan for the native agent
