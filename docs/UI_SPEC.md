# Droid — UI spec

The single source of truth for how the assistant looks, moves and behaves.
Every iteration should ship as a finished product: nothing half-styled, no placeholder states.

**Core intent:** an assistant that is present when you want it and never in your way.
The screen always belongs to the user.

---

## 1. Presence modes

The assistant has exactly four ways of being on screen. Every transition between them is
animated; nothing pops.

| Mode | When | What it looks like | Touches |
|---|---|---|---|
| **Hidden** | Not invoked | Nothing | — |
| **Sheet** | Just invoked; talking with full attention | Borderless ink directly on the screen over a full-bleed fog tinted to the app behind; a single left-aligned caption column above the woven strand line and status | Tap above the fog or swipe down on the line → **Orb**. Tap the line → end |
| **Orb** (co-pilot) | You touched the app behind, or the assistant is acting on screen | Just the condensed strand mark at a screen edge plus a map-label halo caption beside it — zero container or border | Everything outside the orb goes to the app. Tap orb → **Sheet**. Drag orb → reposition (snaps to the nearest edge, remembered). Swipe orb off screen → end |
| **Acting** *(future)* | The agent is tapping or typing for you | Orb mode, plus a soft ripple where it taps and a "Doing: …" caption | Any touch by the user = take over (pauses the agent) |

Rules:
- **Sheet → Orb is a morph:** the fog drains down, the line shortens and curls into the orb mark at its docked edge, and the map-label halo fades in behind the strands.
- **The agent never acts in Sheet mode.** Starting an action auto-collapses to Orb, so you see the whole screen changing.
- **Ending, from any mode, sinks back into the bottom edge.**
- **Idle timeout ends the session the same way** (30 s of silence, protecting the free quota).

## 2. Captions

- **Borderless, never inside a card, pill, or box.**
- **Sheet layout:**
  - Single left-aligned column centered on screen, `min(width − 56dp, 560dp)` wide (spanning the same width as the visualizer), so captions read cleanly on phones and wide/landscape screens alike.
  - Clear speaker separation via small uppercase eyebrow labels (`11sp` medium): **"YOU"** (muted) above your words (`16sp`, muted), then an `18dp` gap, then **"DROID"** (accent color, or ink in Monochrome) above the reply (`20sp`, ink, `1.3×` leading).
  - New words stream in at the bottom; older lines fade out smoothly at the top. No text shadow or box — the fog backs them.
- **Orb layout:**
  - Up to two lines beside the orb (`max 260dp`), using `HaloText` — a crisp solid outline (`2.5dp`) in the backdrop color behind the glyphs like a map label, with zero blur or container.
- **Setting:** "Captions in co-pilot mode": on by default. Sheet captions are always on, because they're how you know what was heard.

## 3. The visualizer

- **Multiplicity without glow:** 5 crisp woven hairline strands (hero `1.5–2.5dp`, secondary strands `1dp`), never glowing, blurred, filled, or barred.
- **Driven by live vocal spectrum:** standing and travelling harmonics across the 5 strands react to distinct frequency bands from `Pcm.spectrum` via critically damped real-`dt` springs. Ends taper smoothly to the axis and dissolve over the last 10% (`LinearGradient`).
- **States:**
  - **Idle:** only the single calm hero hairline shows.
  - **Connecting:** slow breath across thickness and opacity.
  - **Listening:** agile multi-strand reaction to your voice.
  - **Speaking:** slightly thicker hero strand following the assistant's voice.
- **Reduced motion (system setting):** hero hairline only, pulsing in opacity and thickness.

## 4. Adaptive fog & backdrop

- **No containers, borders, rims, or shadows in any mode.**
- **Full-bleed eased fog (Sheet mode):**
  - Rises from the bottom edge, solid (`97%`) behind the content and feathering smoothly out over `96dp` above the topmost visible element (captions if present, otherwise the visualizer).
  - **Tinted to the app behind:** sampled from the bottom of the assist screenshot (`Backdrop.dominantColor`), falling back to theme `surface`.
  - **Adaptive ink (`Scheme`):** light backdrops automatically flip ink, muted text, and attention colors dark; dark backdrops flip them light.
- **Orb mode:** no background shape at all — crisp map-label halo strokes behind the strands and caption keep both readable over anything.

## 5. Appearance (user-customizable)

A few intent-level inputs; everything else is derived from them.

- **Color**
  - **Monochrome** (default): white light on black, ink on paper in light mode.
  - **Wallpaper:** the system palette derived from your wallpaper (Android 12+). If the wallpaper is black, this silently falls back to Monochrome.
  - **Custom:** pick a hue (a short row of swatches plus a hue slider).
  - **Spectrum:** a slow hue drift. Opt-in only.
  - **Derived from the chosen color:** line color, edge wash, caption accent and frost tint.
- **Shape:** Match my phone (the display's real corner radius) / Rounded / Square. Applies to the orb, the frost corners and settings cards.
- **Theme:** follows system light/dark. No separate toggle.
- **Live preview:** the top of the Appearance page shows the line and orb rendering the current choices.

## 6. Settings structure

```
Settings
├── Voice          → dropdown (name · character), current one ticked
├── Appearance     → Color · Shape · Captions in co-pilot  (live preview on top)
├── Permissions    → Default assistant · Microphone · Gemini key   (summary: "All set" / "2 needed")
└── About          → version, model in use
```
Same visual language as the assistant: black, same type scale, one card per group.

## 7. The app's own screen

- **First run:** a three-step setup: Microphone → Default assistant → Key check. Each step is one sentence plus one button, and done steps tick off. No settings maze for a new user.
- **After setup:** opening the app opens the same Sheet experience over a calm background, with Settings in the corner. The app is not a second, different UI.

## 8. Feedback

- Haptics: a light tick on invoke, on Sheet ↔ Orb and on end.
- While it speaks, other audio ducks and comes back after.
- Every error appears in the caption area in the attention color, with the fix as a tap target ("Allow microphone").

## 9. Edges and environments

| Situation | Behaviour |
|---|---|
| Keyboard open in the app behind | Orb moves above the keyboard |
| Landscape | Sheet takes ~45% of the height; orb docks to the side edge |
| No network / dropped | Status "Reconnecting…", line goes muted; ends after 10 s |
| Free quota exhausted | "Daily free limit reached" and the session ends |
| Phone call active | Invoke shows "On a call", no session |
| Gesture vs 3-button nav | Sheet and orb sit above the nav area in both |
| Light mode | Frost becomes paper-tinted, ink line |
| TalkBack | Every state announced; orb and line labelled |

## 10. Decisions
1. No system blur: the fog is drawn, so Sheet ↔ Orb can morph smoothly.
2. The orb docks bottom-right by default.
3. No glow, no containers: the assistant is ink on the screen.
