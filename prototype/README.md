# droid-agent prototype

A desktop CLI that drives an Android device over ADB using the accessibility tree and two OpenRouter models: one picks the next action, the other writes text when a field needs filling. The [main README](../README.md) explains how the loop works and lists the settings.

```bash
cp .env.example .env      # add OPENROUTER_API_KEY
uv sync
uv run pytest
uv run droid-agent --check-adb
uv run droid-agent --dump-ui
uv run droid-agent "Open Browser and search for OpenRouter"
```

## Layout

| File | What's in it |
|---|---|
| `src/droid_agent/a11y.py` | Parses `uiautomator dump` XML into numbered elements and formats them for the model |
| `src/droid_agent/adb.py` | Device control: connect (with Waydroid auto-discovery), list and open apps, tap, type, scroll, keys |
| `src/droid_agent/llm.py` | OpenRouter client for the Decisions API and chat completions, plus the prompts |
| `src/droid_agent/pipeline.py` | The observe, decide, act loop and the keyboard handoff |
| `src/droid_agent/config.py` | Reads `.env` |
| `src/droid_agent/cli.py` | The `droid-agent` command |
| `tests/` | Parser, client and pipeline tests. They use fakes, so no device or API key is needed |

More detail in [docs/WALKTHROUGH.md](docs/WALKTHROUGH.md) and [docs/ROADMAP.md](docs/ROADMAP.md).
