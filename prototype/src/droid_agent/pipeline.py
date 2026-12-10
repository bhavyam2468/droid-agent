"""Core dual-LLM Android automation pipeline."""

from __future__ import annotations

import time
from dataclasses import dataclass, field
from typing import Callable, Protocol

from droid_agent.a11y import UIElement, format_elements_for_llm, parse_ui_tree
from droid_agent.adb import ADBController, ADBError, InstalledApp
from droid_agent.llm import Decision, KeyboardInput


class LLMBackend(Protocol):
    def decide_action(
        self,
        goal: str,
        history: list[str],
        current_app: str,
        elements_text: str,
        installed_apps: list[InstalledApp],
        elements: list[UIElement] | None = None,
        keyboard_visible: bool = False,
    ) -> Decision: ...

    def generate_keyboard_input(
        self,
        goal: str,
        history: list[str],
        current_app: str,
        elements_text: str,
        target_element: UIElement | None,
    ) -> KeyboardInput: ...


@dataclass
class PipelineResult:
    success: bool
    summary: str
    steps_taken: int
    history: list[str] = field(default_factory=list)


def _default_log(msg: str) -> None:
    print(msg, flush=True)


class DroidPipeline:
    """Executes the Decisions LLM <-> Accessibility Tree <-> Keyboard LLM loop."""

    def __init__(
        self,
        adb: ADBController,
        llm: LLMBackend,
        max_steps: int = 25,
        step_delay: float = 1.5,
        logger: Callable[[str], None] = _default_log,
    ) -> None:
        self.adb = adb
        self.llm = llm
        self.max_steps = max_steps
        self.step_delay = step_delay
        self.log = logger

    def run(self, goal: str) -> PipelineResult:
        serial = self.adb.ensure_connected()
        self.log(f"[pipeline] Connected to {serial}")
        installed_apps = self.adb.list_installed_apps()
        history: list[str] = []

        for step in range(1, self.max_steps + 1):
            current_app = self.adb.get_current_app()
            keyboard_visible = self.adb.is_keyboard_visible()
            xml_str = self.adb.dump_ui_xml()
            elements = parse_ui_tree(xml_str)
            elements_text = format_elements_for_llm(elements)

            self.log(
                f"\n[step {step}/{self.max_steps}] app={current_app} "
                f"elements={len(elements)} keyboard={'open' if keyboard_visible else 'closed'}"
            )
            decision = self.llm.decide_action(
                goal=goal,
                history=history,
                current_app=current_app,
                elements_text=elements_text,
                installed_apps=installed_apps,
                elements=elements,
                keyboard_visible=keyboard_visible,
            )
            self.log(f"[decisions-llm] {decision.action} ({decision.reason})")

            if decision.action == "done":
                summary = decision.summary or decision.reason or "Goal completed."
                history.append(f"DONE: {summary}")
                return PipelineResult(
                    success=True, summary=summary, steps_taken=step, history=history
                )

            if decision.action == "fail":
                reason = decision.reason or "Decisions model reported failure."
                history.append(f"FAIL: {reason}")
                return PipelineResult(
                    success=False, summary=reason, steps_taken=step, history=history
                )

            try:
                step_record = self._execute_decision(
                    decision=decision,
                    goal=goal,
                    history=history,
                    current_app=current_app,
                    elements=elements,
                    elements_text=elements_text,
                    installed_apps=installed_apps,
                )
            except (IndexError, ValueError, ADBError) as exc:
                # A bad index or an app that won't launch shouldn't end the run. Put the
                # error in the history so the Decisions model can pick something else.
                step_record = f"Action {decision.action} failed: {exc}"
                self.log(f"[pipeline] {step_record}")
            history.append(step_record)

            if self.step_delay > 0 and decision.action != "wait":
                time.sleep(self.step_delay)

        return PipelineResult(
            success=False,
            summary=f"Reached max steps ({self.max_steps}) without completing goal.",
            steps_taken=self.max_steps,
            history=history,
        )

    def _execute_decision(
        self,
        decision: Decision,
        goal: str,
        history: list[str],
        current_app: str,
        elements: list[UIElement],
        elements_text: str,
        installed_apps: list[InstalledApp] | None = None,
    ) -> str:
        action = decision.action

        if action == "tap":
            el = self._get_element(elements, decision.index)
            self.adb.tap(*el.center)
            return f"Tapped [{el.index}] {el.label or el.short_class} at {el.center}"

        if action == "keyboard_input":
            target: UIElement | None = None
            if decision.index is not None:
                target = self._get_element(elements, decision.index)
                self.adb.tap(*target.center)
                if self.step_delay > 0:
                    time.sleep(min(0.8, self.step_delay))
                # Refresh tree after focusing so the Keyboard LLM sees any newly opened input/suggestions
                xml_str = self.adb.dump_ui_xml()
                refreshed = parse_ui_tree(xml_str)
                if refreshed:
                    elements_text = format_elements_for_llm(refreshed)
                    target = self._refocus_target(refreshed, target)

            self.log(
                f"[pipeline] Handing off to Keyboard LLM "
                f"(target={target.format_line() if target else 'focused field'})..."
            )
            kb = self.llm.generate_keyboard_input(
                goal=goal,
                history=history,
                current_app=current_app,
                elements_text=elements_text,
                target_element=target,
            )
            self.log(
                f"[text-llm] typing={kb.text!r} press_enter={kb.press_enter} ({kb.reason})"
            )
            self.adb.type_text(kb.text, press_enter=kb.press_enter)
            return f"Typed {kb.text!r} (enter={kb.press_enter}) into {target.label if target else 'focused field'}"

        if action == "open_app":
            if not decision.app:
                raise ValueError("open_app decision missing 'app' field.")
            pkg = self.adb.open_app(decision.app, apps=installed_apps)
            return f"Opened app {decision.app} ({pkg})"

        if action == "scroll":
            direction = decision.direction or "down"
            self.adb.scroll(direction)
            return f"Scrolled {direction}"

        if action == "back":
            self.adb.back()
            return "Pressed Back"

        if action == "home":
            self.adb.home()
            return "Pressed Home"

        if action == "enter":
            self.adb.enter()
            return "Pressed Enter"

        if action == "wait":
            secs = max(0.5, min(10.0, decision.seconds))
            time.sleep(secs)
            return f"Waited {secs:.1f}s"

        return f"Ignored unknown action: {action}"

    @staticmethod
    def _refocus_target(refreshed: list[UIElement], tapped: UIElement) -> UIElement:
        """Find the field we just tapped in the re-dumped tree.

        Prefer whatever now has focus. Otherwise look for the same field by bounds,
        and only then fall back to the element we tapped. Picking "the first editable"
        would hand the Keyboard LLM the wrong field on screens with several inputs.
        """
        focused = next((e for e in refreshed if e.focused), None)
        if focused is not None:
            return focused
        same = next((e for e in refreshed if e.bounds == tapped.bounds), None)
        return same if same is not None else tapped

    @staticmethod
    def _get_element(elements: list[UIElement], index: int | None) -> UIElement:
        if index is None or index < 0 or index >= len(elements):
            raise IndexError(
                f"Element index {index} out of range (0..{len(elements) - 1})."
            )
        return elements[index]
