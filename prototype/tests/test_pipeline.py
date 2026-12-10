"""End-to-end mocked pipeline test simulating an Uber ride booking flow."""

from droid_agent.a11y import UIElement
from droid_agent.adb import InstalledApp
from droid_agent.llm import Decision, KeyboardInput
from droid_agent.pipeline import DroidPipeline


class FakeADB:
    def __init__(self) -> None:
        self.screen = "launcher"
        self.events: list[str] = []

    def ensure_connected(self) -> str:
        return "192.168.240.112:5555"

    def list_installed_apps(self) -> list[InstalledApp]:
        return [InstalledApp(name="Uber", package="com.ubercab")]

    def get_current_app(self) -> str:
        return "com.atrium.launcher" if self.screen == "launcher" else "com.ubercab"

    def is_keyboard_visible(self) -> bool:
        return self.screen == "uber_search"

    def dump_ui_xml(self) -> str:
        if self.screen == "launcher":
            return (
                "<hierarchy>"
                '<node text="Home" class="android.widget.TextView" bounds="[0,0][200,100]" clickable="false"/>'
                "</hierarchy>"
            )
        if self.screen == "uber_home":
            return (
                "<hierarchy>"
                '<node text="Where to?" class="android.widget.EditText" bounds="[40,300][1040,420]" clickable="true"/>'
                "</hierarchy>"
            )
        if self.screen == "uber_search":
            return (
                "<hierarchy>"
                '<node text="" class="android.widget.EditText" focused="true" bounds="[40,200][1040,300]" clickable="true"/>'
                "</hierarchy>"
            )
        if self.screen == "uber_suggestions":
            return (
                "<hierarchy>"
                '<node text="San Francisco International Airport" class="android.widget.TextView" bounds="[40,400][1040,520]" clickable="true"/>'
                "</hierarchy>"
            )
        return (
            "<hierarchy>"
            '<node text="Confirm UberX" class="android.widget.Button" bounds="[40,1600][1040,1750]" clickable="true"/>'
            "</hierarchy>"
        )

    def open_app(self, query: str, apps: list[InstalledApp] | None = None) -> str:
        self.events.append(f"open_app:{query}")
        self.screen = "uber_home"
        return "com.ubercab"

    def tap(self, x: int, y: int) -> None:
        self.events.append(f"tap:{x},{y}")
        if self.screen == "uber_home":
            self.screen = "uber_search"
        elif self.screen == "uber_suggestions":
            self.screen = "uber_confirm"
        elif self.screen == "uber_confirm":
            self.screen = "uber_requested"

    def type_text(self, text: str, press_enter: bool = False) -> None:
        self.events.append(f"type:{text}:{press_enter}")
        self.screen = "uber_suggestions"

    def scroll(self, direction: str) -> None:
        self.events.append(f"scroll:{direction}")

    def back(self) -> None:
        self.events.append("back")

    def home(self) -> None:
        self.events.append("home")

    def enter(self) -> None:
        self.events.append("enter")


class FakeLLM:
    def __init__(self) -> None:
        self.step = 0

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
        self.step += 1
        if self.step == 1:
            return Decision(action="open_app", app="uber", reason="Open Uber first")
        if self.step == 2:
            return Decision(action="keyboard_input", index=0, reason="Enter destination")
        if self.step == 3:
            return Decision(action="tap", index=0, reason="Pick SFO suggestion")
        if self.step == 4:
            return Decision(action="tap", index=0, reason="Confirm UberX")
        return Decision(action="done", summary="UberX ride requested to SFO Airport")

    def generate_keyboard_input(
        self,
        goal: str,
        history: list[str],
        current_app: str,
        elements_text: str,
        target_element: UIElement | None,
    ) -> KeyboardInput:
        return KeyboardInput(text="SFO Airport", press_enter=False, reason="Destination")


def test_uber_booking_pipeline_handoff():
    adb = FakeADB()
    llm = FakeLLM()
    pipeline = DroidPipeline(adb=adb, llm=llm, max_steps=10, step_delay=0.0, logger=lambda _: None)

    result = pipeline.run("Book an Uber ride to SFO Airport")

    assert result.success is True
    assert result.steps_taken == 5
    assert adb.events == [
        "open_app:uber",
        "tap:540,360",
        "type:SFO Airport:False",
        "tap:540,460",
        "tap:540,1675",
    ]


class ScriptedLLM:
    """Plays back a fixed list of decisions."""

    def __init__(self, decisions: list[Decision]) -> None:
        self.decisions = decisions
        self.histories: list[list[str]] = []

    def decide_action(self, goal, history, *args, **kwargs) -> Decision:
        self.histories.append(list(history))
        return self.decisions.pop(0)

    def generate_keyboard_input(self, goal, history, current_app, elements_text, target_element):
        self.target = target_element
        return KeyboardInput(text="hello", press_enter=False)


def test_bad_index_is_reported_back_instead_of_crashing():
    adb = FakeADB()
    llm = ScriptedLLM([
        Decision(action="tap", index=42, reason="hallucinated"),
        Decision(action="done", summary="gave up nicely"),
    ])
    pipeline = DroidPipeline(adb=adb, llm=llm, max_steps=5, step_delay=0.0, logger=lambda _: None)

    result = pipeline.run("anything")

    assert result.success is True
    assert adb.events == []
    assert "Action tap failed" in llm.histories[1][0]


class TwoFieldADB(FakeADB):
    """A form with two inputs where tapping the second one doesn't report focus."""

    def dump_ui_xml(self) -> str:
        return (
            "<hierarchy>"
            '<node text="Name" class="android.widget.EditText" bounds="[0,0][1000,100]" clickable="true"/>'
            '<node text="City" class="android.widget.EditText" bounds="[0,200][1000,300]" clickable="true"/>'
            "</hierarchy>"
        )

    def tap(self, x: int, y: int) -> None:
        self.events.append(f"tap:{x},{y}")

    def type_text(self, text: str, press_enter: bool = False) -> None:
        self.events.append(f"type:{text}")


def test_keyboard_handoff_keeps_the_field_that_was_tapped():
    adb = TwoFieldADB()
    llm = ScriptedLLM([
        Decision(action="keyboard_input", index=1),
        Decision(action="done", summary="typed"),
    ])
    pipeline = DroidPipeline(adb=adb, llm=llm, max_steps=5, step_delay=0.0, logger=lambda _: None)

    pipeline.run("fill in the city")

    assert llm.target.text == "City"
    assert adb.events == ["tap:500,250", "type:hello"]
