"""OpenRouter dual-LLM client (Decisions API model + Keyboard Text Input model)."""

from __future__ import annotations

import json
import re
from dataclasses import dataclass
from typing import Any

import httpx

from droid_agent.a11y import UIElement
from droid_agent.adb import InstalledApp
from droid_agent.config import Config

_JSON_FENCE_RE = re.compile(r"```(?:json)?\s*(\{.*?\})\s*```", re.DOTALL)

DECISIONS_SYSTEM_PROMPT = """You are the Decisions controller for an Android UI automation agent.
Your job is to inspect the current Android accessibility tree, the user's goal, and the history of actions already taken, then choose the SINGLE best next action.

You MUST respond with a single valid JSON object (no extra prose) matching one of these schemas:
1. Tap a UI element:
   {"action": "tap", "index": <int>, "reason": "<short reason>"}
2. Hand off control to the Keyboard Input LLM to type text into an input field:
   {"action": "keyboard_input", "index": <int or null>, "reason": "<short reason>"}
3. Open an installed app:
   {"action": "open_app", "app": "<app name or package>", "reason": "<short reason>"}
4. Scroll the screen:
   {"action": "scroll", "direction": "up" | "down" | "left" | "right", "reason": "<short reason>"}
5. System navigation / wait:
   {"action": "back", "reason": "<short reason>"}
   {"action": "home", "reason": "<short reason>"}
   {"action": "enter", "reason": "<short reason>"}
   {"action": "wait", "seconds": <number 1-5>, "reason": "<short reason>"}
6. Finish or abort:
   {"action": "done", "summary": "<what was accomplished>"}
   {"action": "fail", "reason": "<why the goal cannot be completed>"}"""

TEXT_INPUT_SYSTEM_PROMPT = """You are the Keyboard Input LLM for an Android UI automation agent.
The Decisions model has navigated to a text input field and handed control to you.
Your job is to understand the user's overall goal, the action history, and the current screen situation, and output the EXACT text string to type into the active/target input field.

You MUST respond with a single valid JSON object (no extra prose):
{
  "text": "<exact string to type>",
  "press_enter": <true or false>,
  "reason": "<short explanation>"
}

Rules:
- Output only the literal text that should be typed into the field (e.g., an address, destination, search query, username).
- Set `press_enter` to `true` only if submitting immediately makes sense (e.g., search box where Enter submits), or `false` if autocomplete suggestions will appear on screen for the Decisions model to pick from."""


@dataclass(frozen=True)
class Decision:
    action: str
    index: int | None = None
    app: str | None = None
    direction: str | None = None
    seconds: float = 2.0
    reason: str = ""
    summary: str = ""


@dataclass(frozen=True)
class KeyboardInput:
    text: str
    press_enter: bool = False
    reason: str = ""


def extract_json_object(raw: str) -> dict[str, Any]:
    """Extract a JSON object from raw LLM text (handles markdown fences)."""
    cleaned = raw.strip()
    fence_match = _JSON_FENCE_RE.search(cleaned)
    if fence_match:
        cleaned = fence_match.group(1)
    else:
        start = cleaned.find("{")
        end = cleaned.rfind("}")
        if start != -1 and end != -1 and end > start:
            cleaned = cleaned[start : end + 1]
    return json.loads(cleaned)


def _as_int(value: Any) -> int | None:
    """Models sometimes send "3" or 3.0 for an index; anything unusable becomes None."""
    if value is None or isinstance(value, bool):
        return None
    try:
        return int(value)
    except (TypeError, ValueError):
        return None


def _as_float(value: Any, default: float) -> float:
    try:
        return float(value) if value is not None else default
    except (TypeError, ValueError):
        return default


def _is_decisions_api_model(model: str) -> bool:
    m = model.lower()
    return any(tok in m for tok in ("decider", "decision", "/jev", "/clef", "mercury-decide"))


def _choice_to_decision(choice: str, confidence: float | None = None) -> Decision:
    conf_note = f" (confidence={confidence:.2f})" if confidence is not None else ""
    if choice.startswith("tap:"):
        idx = int(choice.split(":", 1)[1])
        return Decision(action="tap", index=idx, reason=f"Decisions API selected {choice}{conf_note}")
    if choice.startswith("keyboard_input:"):
        raw_idx = choice.split(":", 1)[1]
        idx = None if raw_idx == "focused" else int(raw_idx)
        return Decision(
            action="keyboard_input",
            index=idx,
            reason=f"Decisions API handed off to Keyboard LLM via {choice}{conf_note}",
        )
    if choice.startswith("open_app:"):
        pkg = choice.split(":", 1)[1]
        return Decision(
            action="open_app",
            app=pkg,
            reason=f"Decisions API selected {choice}{conf_note}",
        )
    if choice.startswith("scroll_"):
        direction = choice.split("_", 1)[1]
        return Decision(
            action="scroll",
            direction=direction,
            reason=f"Decisions API selected {choice}{conf_note}",
        )
    if choice in ("back", "home", "enter", "wait"):
        return Decision(action=choice, reason=f"Decisions API selected {choice}{conf_note}")
    if choice == "done":
        return Decision(action="done", summary=f"Goal completed{conf_note}", reason=choice)
    if choice == "fail":
        return Decision(action="fail", reason=f"Decisions API selected fail{conf_note}")
    return Decision(action="fail", reason=f"Unknown decision choice: {choice}")


def build_decision_criteria(
    elements: list[UIElement] | None,
    elements_text: str,
    installed_apps: list[InstalledApp],
    keyboard_visible: bool = False,
) -> dict[str, str]:
    """Build the choice criteria map for OpenRouter /api/alpha/decisions."""
    criteria: dict[str, str] = {}

    if keyboard_visible or (elements and any(el.focused for el in elements)):
        criteria["keyboard_input:focused"] = (
            "The keyboard is open or an input field is already focused — hand off control "
            "to the Keyboard Input LLM to type text right now."
        )

    if elements:
        for el in elements:
            if el.editable:
                criteria[f"keyboard_input:{el.index}"] = (
                    f"Tap/focus and hand off to Keyboard LLM to type into: {el.format_line()}"
                )
            elif el.clickable or el.checkable:
                criteria[f"tap:{el.index}"] = f"Tap UI element: {el.format_line()}"
            if len(criteria) >= 50:
                break
    else:
        # Fallback if caller only passed formatted text
        for line in elements_text.splitlines():
            m = re.match(r"^\[(\d+)\]\s+\(([^)]+)\)\s+(.*)$", line.strip())
            if not m:
                continue
            idx, tags, rest = m.groups()
            if "editable" in tags:
                criteria[f"keyboard_input:{idx}"] = f"Type text into [{idx}] {rest}"
            elif "clickable" in tags or "checkable" in tags:
                criteria[f"tap:{idx}"] = f"Tap [{idx}] {rest}"

    # Always provide a fallback keyboard handoff option for custom/WebView/Compose fields
    # that don't expose EditText metadata in the accessibility tree.
    criteria.setdefault(
        "keyboard_input:focused",
        "Hand off control to the Keyboard Input LLM to type text into the currently focused field.",
    )

    for app in installed_apps[:30]:
        criteria[f"open_app:{app.package}"] = f"Open app {app.name} ({app.package})"

    criteria["scroll_down"] = "Scroll down to reveal more items on screen"
    criteria["scroll_up"] = "Scroll up on screen"
    criteria["back"] = "Press Android Back button"
    criteria["home"] = "Press Android Home button"
    criteria["enter"] = "Press Enter / Search key on keyboard"
    criteria["wait"] = "Wait 2 seconds for screen or network loading"
    criteria["done"] = "The user's goal has been achieved"
    criteria["fail"] = "The user's goal cannot be completed from here"
    return criteria


class OpenRouterClient:
    """HTTP client supporting both OpenRouter Decisions API and Chat Completions."""

    def __init__(self, config: Config, http_client: httpx.Client | None = None) -> None:
        self.config = config
        self._owns_client = http_client is None
        self._client = http_client or httpx.Client(timeout=45.0)

    def close(self) -> None:
        if self._owns_client:
            self._client.close()

    def _headers(self) -> dict[str, str]:
        return {
            "Authorization": f"Bearer {self.config.openrouter_api_key}",
            "Content-Type": "application/json",
            "HTTP-Referer": "https://github.com/bhavyam2468/droid-agent",
            "X-Title": "droid-agent",
        }

    def _decisions_url(self) -> str:
        base = self.config.openrouter_base_url
        if base.endswith("/api/v1"):
            root = base[: -len("/api/v1")]
        else:
            root = base.rstrip("/")
        return f"{root}/api/alpha/decisions"

    def _post(self, url: str, payload: dict[str, Any]) -> httpx.Response:
        try:
            return self._client.post(url, headers=self._headers(), json=payload)
        except httpx.HTTPError as exc:
            raise RuntimeError(f"Request to {url} failed: {exc}") from exc

    def _chat_json(self, model: str, system_prompt: str, user_prompt: str) -> dict[str, Any]:
        self.config.validate_for_llm()
        url = f"{self.config.openrouter_base_url}/chat/completions"
        payload: dict[str, Any] = {
            "model": model,
            "messages": [
                {"role": "system", "content": system_prompt},
                {"role": "user", "content": user_prompt},
            ],
            "temperature": 0.1,
            "response_format": {"type": "json_object"},
        }
        resp = self._post(url, payload)
        if resp.status_code == 400 and "response_format" in resp.text.lower():
            payload.pop("response_format", None)
            resp = self._post(url, payload)
        if resp.status_code >= 400:
            raise RuntimeError(
                f"OpenRouter API error ({resp.status_code}) for model {model}: {resp.text}"
            )
        try:
            choice = resp.json()["choices"][0]
            content = (choice["message"].get("content") or "").strip()
        except (ValueError, KeyError, IndexError, TypeError) as exc:
            raise RuntimeError(
                f"Unexpected chat completions response from {model}: {resp.text[:300]}"
            ) from exc
        if not content:
            raise RuntimeError(
                f"Model {model} returned empty content (finish_reason={choice.get('finish_reason')})."
            )
        try:
            return extract_json_object(content)
        except ValueError as exc:
            raise RuntimeError(f"Model {model} did not return valid JSON: {content[:300]}") from exc

    def _decide_via_decisions_api(
        self,
        goal: str,
        history: list[str],
        current_app: str,
        elements_text: str,
        installed_apps: list[InstalledApp],
        elements: list[UIElement] | None = None,
        keyboard_visible: bool = False,
    ) -> Decision:
        self.config.validate_for_llm()
        criteria = build_decision_criteria(
            elements, elements_text, installed_apps, keyboard_visible=keyboard_visible
        )
        payload = {
            "model": self.config.decisions_model,
            "state": {
                "goal": goal,
                "current_foreground_app": current_app,
                "soft_keyboard_open": keyboard_visible,
                "recent_action_history": history[-10:] if history else ["(none yet)"],
                "screen_accessibility_elements": elements_text,
            },
            "questions": {
                "next_action": {
                    "type": "choice",
                    "instructions": (
                        "Choose the single best next action to achieve the user's goal. "
                        "Use open_app:<package> to launch the target app first if not already open. "
                        "Use keyboard_input:<index> or keyboard_input:focused whenever text needs to be typed "
                        "(especially if soft_keyboard_open is true or an input/search field is focused). "
                        "Use tap:<index> to press buttons or items. "
                        "Use done only when the goal is complete."
                    ),
                    "criteria": criteria,
                }
            },
        }
        resp = self._post(self._decisions_url(), payload)
        if resp.status_code >= 400:
            raise RuntimeError(
                f"OpenRouter Decisions API error ({resp.status_code}) for model "
                f"{self.config.decisions_model}: {resp.text}"
            )
        try:
            answer = resp.json()["answers"]["next_action"]
            choice = str(answer["choice"])
        except (ValueError, KeyError, TypeError) as exc:
            raise RuntimeError(
                f"Unexpected Decisions API response: {resp.text[:300]}"
            ) from exc
        confidence = answer.get("confidence")
        return _choice_to_decision(choice, confidence=confidence)

    def decide_action(
        self,
        goal: str,
        history: list[str],
        current_app: str,
        elements_text: str,
        installed_apps: list[InstalledApp],
        elements: list[UIElement] | None = None,
        keyboard_visible: bool = False,
    ) -> Decision:
        if _is_decisions_api_model(self.config.decisions_model):
            return self._decide_via_decisions_api(
                goal=goal,
                history=history,
                current_app=current_app,
                elements_text=elements_text,
                installed_apps=installed_apps,
                elements=elements,
                keyboard_visible=keyboard_visible,
            )

        history_block = "\n".join(f"- {item}" for item in history[-12:]) or "(none yet)"
        apps_block = ", ".join(f"{a.name} ({a.package})" for a in installed_apps[:40]) or "(unknown)"

        user_prompt = (
            f"GOAL: {goal}\n\n"
            f"CURRENT FOREGROUND APP: {current_app}\n\n"
            f"RECENT ACTION HISTORY:\n{history_block}\n\n"
            f"INSTALLED APPS (for open_app): {apps_block}\n\n"
            f"CURRENT SCREEN ACCESSIBILITY ELEMENTS:\n{elements_text}\n\n"
            "Choose the next JSON action."
        )
        try:
            obj = self._chat_json(self.config.decisions_model, DECISIONS_SYSTEM_PROMPT, user_prompt)
        except RuntimeError as exc:
            if "/api/alpha/decisions" in str(exc):
                return self._decide_via_decisions_api(
                    goal=goal,
                    history=history,
                    current_app=current_app,
                    elements_text=elements_text,
                    installed_apps=installed_apps,
                    elements=elements,
                    keyboard_visible=keyboard_visible,
                )
            raise

        return Decision(
            action=str(obj.get("action", "")).strip().lower(),
            index=_as_int(obj.get("index")),
            app=obj.get("app"),
            direction=obj.get("direction"),
            seconds=_as_float(obj.get("seconds"), 2.0),
            reason=str(obj.get("reason", "")),
            summary=str(obj.get("summary", "")),
        )

    def generate_keyboard_input(
        self,
        goal: str,
        history: list[str],
        current_app: str,
        elements_text: str,
        target_element: UIElement | None,
    ) -> KeyboardInput:
        history_block = "\n".join(f"- {item}" for item in history[-12:]) or "(none yet)"
        target_desc = (
            target_element.format_line()
            if target_element is not None
            else "(currently focused input field)"
        )
        user_prompt = (
            f"GOAL: {goal}\n\n"
            f"CURRENT FOREGROUND APP: {current_app}\n\n"
            f"TARGET INPUT FIELD: {target_desc}\n\n"
            f"RECENT ACTION HISTORY:\n{history_block}\n\n"
            f"CURRENT SCREEN CONTEXT:\n{elements_text}\n\n"
            "Return the JSON keyboard input."
        )
        obj = self._chat_json(self.config.text_model, TEXT_INPUT_SYSTEM_PROMPT, user_prompt)
        return KeyboardInput(
            text=str(obj.get("text", "")),
            press_enter=bool(obj.get("press_enter", False)),
            reason=str(obj.get("reason", "")),
        )
