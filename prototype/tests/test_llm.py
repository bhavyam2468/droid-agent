"""Tests for OpenRouter LLM client (Decisions API + Chat Completions) and JSON extraction."""

import json
import httpx

from droid_agent.a11y import UIElement
from droid_agent.adb import InstalledApp
from droid_agent.config import Config
import pytest

from droid_agent.llm import OpenRouterClient, extract_json_object


def _make_config(decisions_model: str = "perplexity/pplx-decider-flash-v1.3:free") -> Config:
    return Config(
        openrouter_api_key="test-key",
        openrouter_base_url="https://openrouter.ai/api/v1",
        decisions_model=decisions_model,
        text_model="test/text-model",
        adb_serial=None,
        max_steps=10,
        step_delay=0.0,
    )


def test_extract_json_object_with_markdown_fence():
    raw = 'Here is the action:\n```json\n{"action": "tap", "index": 2, "reason": "click search"}\n```'
    parsed = extract_json_object(raw)
    assert parsed == {"action": "tap", "index": 2, "reason": "click search"}


def test_decisions_api_endpoint_and_keyboard_handoff():
    seen_urls: list[str] = []

    def handler(request: httpx.Request) -> httpx.Response:
        seen_urls.append(str(request.url))
        body = json.loads(request.content.decode())
        if str(request.url).endswith("/api/alpha/decisions"):
            assert "questions" in body
            assert "next_action" in body["questions"]
            assert body["questions"]["next_action"]["type"] == "choice"
            assert "keyboard_input:0" in body["questions"]["next_action"]["criteria"]
            assert "open_app:com.ubercab" in body["questions"]["next_action"]["criteria"]
            return httpx.Response(
                200,
                json={
                    "id": "dec-1",
                    "model": body["model"],
                    "answers": {
                        "next_action": {
                            "type": "choice",
                            "choice": "keyboard_input:0",
                            "confidence": 0.97,
                        }
                    },
                },
            )
        reply = {"text": "SFO Airport", "press_enter": False, "reason": "Match user goal"}
        return httpx.Response(
            200,
            json={"choices": [{"message": {"content": json.dumps(reply)}}]},
        )

    target = UIElement(
        index=0,
        class_name="android.widget.EditText",
        text="Where to?",
        content_desc="",
        resource_id="com.ubercab:id/search",
        bounds=(100, 250, 900, 350),
        center=(500, 300),
        clickable=True,
        editable=True,
        scrollable=False,
        checkable=False,
        checked=False,
        focused=True,
    )

    transport = httpx.MockTransport(handler)
    with httpx.Client(transport=transport) as http_client:
        client = OpenRouterClient(_make_config(), http_client=http_client)
        decision = client.decide_action(
            goal="Book an Uber to SFO Airport",
            history=["Opened app Uber (com.ubercab)"],
            current_app="com.ubercab",
            elements_text=target.format_line(),
            installed_apps=[InstalledApp(name="Uber", package="com.ubercab")],
            elements=[target],
        )
        assert decision.action == "keyboard_input"
        assert decision.index == 0

        kb = client.generate_keyboard_input(
            goal="Book an Uber to SFO Airport",
            history=["Opened app Uber (com.ubercab)"],
            current_app="com.ubercab",
            elements_text=target.format_line(),
            target_element=target,
        )
        assert kb.text == "SFO Airport"
        assert kb.press_enter is False

    assert seen_urls == [
        "https://openrouter.ai/api/alpha/decisions",
        "https://openrouter.ai/api/v1/chat/completions",
    ]


def test_decisions_api_exposes_keyboard_input_focused_when_keyboard_open():
    captured: dict = {}

    def handler(request: httpx.Request) -> httpx.Response:
        captured.update(json.loads(request.content.decode()))
        return httpx.Response(
            200,
            json={
                "id": "dec-2",
                "model": captured["model"],
                "answers": {
                    "next_action": {
                        "type": "choice",
                        "choice": "keyboard_input:focused",
                        "confidence": 0.92,
                    }
                },
            },
        )

    non_edit = UIElement(
        index=0,
        class_name="android.view.View",
        text="Search",
        content_desc="",
        resource_id="",
        bounds=(0, 0, 500, 100),
        center=(250, 50),
        clickable=True,
        editable=False,
        scrollable=False,
        checkable=False,
        checked=False,
        focused=True,
    )

    with httpx.Client(transport=httpx.MockTransport(handler)) as http_client:
        client = OpenRouterClient(_make_config(), http_client=http_client)
        decision = client.decide_action(
            goal="Search for OpenRouter",
            history=["Tapped Search"],
            current_app="org.lineageos.jelly",
            elements_text=non_edit.format_line(),
            installed_apps=[],
            elements=[non_edit],
            keyboard_visible=True,
        )
        assert decision.action == "keyboard_input"
        assert decision.index is None
        assert captured["state"]["soft_keyboard_open"] is True
        assert "keyboard_input:focused" in captured["questions"]["next_action"]["criteria"]


def test_chat_decision_coerces_string_index():
    def handler(request: httpx.Request) -> httpx.Response:
        reply = {"action": "tap", "index": "3", "seconds": "soon", "reason": "x"}
        return httpx.Response(200, json={"choices": [{"message": {"content": json.dumps(reply)}}]})

    with httpx.Client(transport=httpx.MockTransport(handler)) as http_client:
        client = OpenRouterClient(_make_config("test/chat-model"), http_client=http_client)
        decision = client.decide_action(
            goal="g", history=[], current_app="a", elements_text="", installed_apps=[]
        )
    assert decision.index == 3
    assert decision.seconds == 2.0


def test_network_errors_become_runtime_errors():
    def handler(request: httpx.Request) -> httpx.Response:
        raise httpx.ConnectError("offline", request=request)

    with httpx.Client(transport=httpx.MockTransport(handler)) as http_client:
        client = OpenRouterClient(_make_config("test/chat-model"), http_client=http_client)
        with pytest.raises(RuntimeError, match="offline"):
            client.generate_keyboard_input(
                goal="g", history=[], current_app="a", elements_text="", target_element=None
            )
