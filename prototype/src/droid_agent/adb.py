"""ADB & Waydroid device controller."""

from __future__ import annotations

import difflib
import re
import subprocess
import time
from dataclasses import dataclass


class ADBError(RuntimeError):
    """Raised when an ADB command fails or no authorized device is available."""


@dataclass(frozen=True)
class InstalledApp:
    name: str
    package: str


class ADBController:
    """Thin, reliable wrapper around adb for Waydroid / Android devices."""

    DEFAULT_WAYDROID_TARGET = "192.168.240.112:5555"

    def __init__(self, serial: str | None = None) -> None:
        self.serial = serial
        self._screen_size: tuple[int, int] | None = None

    def _run_adb(self, *args: str, timeout: float = 15.0) -> str:
        cmd = ["adb"]
        if self.serial:
            cmd.extend(["-s", self.serial])
        cmd.extend(args)
        return self._run(cmd, timeout)

    @staticmethod
    def _run(cmd: list[str], timeout: float) -> str:
        try:
            proc = subprocess.run(
                cmd,
                capture_output=True,
                text=True,
                timeout=timeout,
                check=False,
            )
        except FileNotFoundError as exc:
            raise ADBError("`adb` was not found on PATH. Install Android platform-tools.") from exc
        except subprocess.TimeoutExpired as exc:
            raise ADBError(f"Command `{' '.join(cmd)}` timed out after {timeout:.0f}s.") from exc
        if proc.returncode != 0:
            err = (proc.stderr or proc.stdout).strip()
            raise ADBError(f"Command `{' '.join(cmd)}` failed: {err}")
        return proc.stdout

    def ensure_connected(self) -> str:
        """Ensure an authorized ADB device is connected, auto-connecting Waydroid if needed."""
        devices = self._list_devices()
        if self.serial:
            state = devices.get(self.serial)
            if state == "device":
                return self.serial
            if state == "unauthorized":
                raise ADBError(
                    f"Device {self.serial} is unauthorized. "
                    "Accept the 'Allow USB debugging' prompt inside Waydroid/Android."
                )
            self._try_connect(self.serial)
            devices = self._list_devices()
            if devices.get(self.serial) == "device":
                return self.serial
            raise ADBError(f"Could not connect to device {self.serial}: {devices}")

        for dev, state in devices.items():
            if state == "device":
                self.serial = dev
                return dev

        if any(state == "unauthorized" for state in devices.values()):
            unauth = [d for d, s in devices.items() if s == "unauthorized"]
            raise ADBError(
                f"ADB device(s) unauthorized: {', '.join(unauth)}. "
                "Please tap 'Allow' on the USB debugging dialog inside Waydroid."
            )

        # Auto-discover Waydroid IP if running.
        waydroid_ip = self._detect_waydroid_ip() or self.DEFAULT_WAYDROID_TARGET.split(":")[0]
        target = f"{waydroid_ip}:5555"
        self._try_connect(target)
        devices = self._list_devices()
        state = devices.get(target)
        if state == "device":
            self.serial = target
            return target
        if state == "unauthorized":
            raise ADBError(
                f"Waydroid ({target}) is unauthorized. "
                "Please open Waydroid and tap 'Allow' on the USB debugging prompt."
            )
        raise ADBError(
            "No authorized Android/Waydroid device found. "
            "Make sure Waydroid is running (`waydroid show-full-ui`) and ADB is authorized."
        )

    def _list_devices(self) -> dict[str, str]:
        out = self._run(["adb", "devices"], timeout=15.0)
        devices: dict[str, str] = {}
        for line in out.splitlines()[1:]:
            parts = line.split()
            if len(parts) >= 2:
                devices[parts[0]] = parts[1]
        return devices

    def _try_connect(self, target: str) -> None:
        try:
            subprocess.run(
                ["adb", "connect", target],
                capture_output=True,
                text=True,
                timeout=5.0,
                check=False,
            )
        except (FileNotFoundError, subprocess.TimeoutExpired):
            pass

    def is_keyboard_visible(self) -> bool:
        """Return True if Android's soft keyboard (IME) is currently shown."""
        try:
            out = self._run_adb("shell", "dumpsys", "input_method", timeout=5.0)
            return "mInputShown=true" in out
        except ADBError:
            return False

    @staticmethod
    def _detect_waydroid_ip() -> str | None:
        try:
            proc = subprocess.run(
                ["waydroid", "status"],
                capture_output=True,
                text=True,
                timeout=3.0,
                check=False,
            )
        except (FileNotFoundError, subprocess.TimeoutExpired):
            return None
        match = re.search(r"IP address:\s*(\d+\.\d+\.\d+\.\d+)", proc.stdout)
        return match.group(1) if match else None

    def dump_ui_xml(self) -> str:
        """Dump the current Android accessibility tree XML."""
        remote_path = "/sdcard/droid_agent_window_dump.xml"
        last_out = ""
        for attempt in range(3):
            args = ["shell", "uiautomator", "dump"]
            if attempt > 0:
                args.append("--compressed")
            args.append(remote_path)
            last_out = self._run_adb(*args, timeout=20.0)
            if "ERROR:" not in last_out and "UI hierchary dumped to:" in last_out:
                return self._run_adb("exec-out", "cat", remote_path, timeout=10.0)
            time.sleep(0.6)
        raise ADBError(f"uiautomator dump failed after retries: {last_out.strip()}")

    def get_screen_size(self) -> tuple[int, int]:
        if self._screen_size is not None:
            return self._screen_size
        out = self._run_adb("shell", "wm", "size")
        match = re.search(r"(\d+)x(\d+)", out)
        if match:
            self._screen_size = (int(match.group(1)), int(match.group(2)))
        else:
            self._screen_size = (1080, 1920)
        return self._screen_size

    def get_current_app(self) -> str:
        """Return the current foreground package/activity if detectable."""
        out = self._run_adb("shell", "dumpsys", "activity", "activities", timeout=10.0)
        for pattern in (
            r"topResumedActivity=ActivityRecord\{[^\s]+ [^\s]+ ([^\s\}]+)",
            r"mResumedActivity: ActivityRecord\{[^\s]+ [^\s]+ ([^\s\}]+)",
        ):
            match = re.search(pattern, out)
            if match:
                return match.group(1)

        win_out = self._run_adb("shell", "dumpsys", "window", "windows", timeout=10.0)
        for pattern in (
            r"mCurrentFocus=Window\{[^\s]+ [^\s]+ ([^\s\}]+)",
            r"mFocusedApp=ActivityRecord\{[^\s]+ [^\s]+ ([^\s\}]+)",
        ):
            match = re.search(pattern, win_out)
            if match:
                return match.group(1)
        return "unknown"

    def list_installed_apps(self) -> list[InstalledApp]:
        """List installed launcher-capable apps, combining Waydroid names with pm/package query."""
        apps: dict[str, InstalledApp] = {}

        # Try waydroid app list for human-readable names (e.g., "Uber" -> "com.ubercab").
        try:
            proc = subprocess.run(
                ["waydroid", "app", "list"],
                capture_output=True,
                text=True,
                timeout=5.0,
                check=False,
            )
            current_name: str | None = None
            for line in proc.stdout.splitlines():
                line = line.strip()
                if line.startswith("Name:"):
                    current_name = line.split(":", 1)[1].strip()
                elif line.startswith("packageName:") and current_name:
                    pkg = line.split(":", 1)[1].strip()
                    apps[pkg] = InstalledApp(name=current_name, package=pkg)
                    current_name = None
        except (FileNotFoundError, subprocess.TimeoutExpired):
            pass

        # Query all launcher-capable packages via adb cmd package query-activities.
        try:
            out = self._run_adb(
                "shell",
                "cmd",
                "package",
                "query-activities",
                "-a",
                "android.intent.action.MAIN",
                "-c",
                "android.intent.category.LAUNCHER",
                timeout=10.0,
            )
            for match in re.finditer(r"packageName=([a-zA-Z0-9_.]+)", out):
                pkg = match.group(1)
                if pkg not in apps:
                    friendly = pkg.rsplit(".", 1)[-1].capitalize()
                    apps[pkg] = InstalledApp(name=friendly, package=pkg)
        except ADBError:
            pass

        return sorted(apps.values(), key=lambda a: a.name.lower())

    def open_app(self, query: str, apps: list[InstalledApp] | None = None) -> str:
        """Resolve an app name or package and launch it.

        Pass ``apps`` (from :meth:`list_installed_apps`) to skip listing them again.
        """
        if apps is None:
            apps = self.list_installed_apps()
        q = query.strip().lower()

        target_pkg: str | None = None
        # 1. Exact package or exact name match
        for app in apps:
            if app.package.lower() == q or app.name.lower() == q:
                target_pkg = app.package
                break

        # 2. Substring match on name or package
        if not target_pkg:
            for app in apps:
                if q in app.name.lower() or q in app.package.lower():
                    target_pkg = app.package
                    break

        # 3. Fuzzy match
        if not target_pkg and apps:
            candidates = {app.name.lower(): app.package for app in apps}
            matches = difflib.get_close_matches(q, candidates.keys(), n=1, cutoff=0.5)
            if matches:
                target_pkg = candidates[matches[0]]

        # 4. If query already looks like a package name, try launching it directly
        if not target_pkg and "." in query:
            target_pkg = query.strip()

        if not target_pkg:
            raise ADBError(f"Could not find an installed app matching '{query}'.")

        # Prefer resolving the main launcher activity and starting via `am start`.
        try:
            resolved = self._run_adb(
                "shell", "cmd", "package", "resolve-activity", "--brief", target_pkg
            )
            component = next(
                (line.strip() for line in reversed(resolved.splitlines()) if "/" in line),
                None,
            )
            if component:
                self._run_adb("shell", "am", "start", "-n", component)
                return target_pkg
        except ADBError:
            pass

        self._run_adb(
            "shell",
            "monkey",
            "-p",
            target_pkg,
            "-c",
            "android.intent.category.LAUNCHER",
            "1",
        )
        return target_pkg

    def tap(self, x: int, y: int) -> None:
        self._run_adb("shell", "input", "tap", str(x), str(y))

    def type_text(self, text: str, press_enter: bool = False) -> None:
        """Type text into the currently focused field via adb input."""
        if text:
            escaped = self._escape_adb_text(text)
            self._run_adb("shell", "input", "text", escaped)
        if press_enter:
            time.sleep(0.2)
            self.keyevent(66)  # KEYCODE_ENTER

    @staticmethod
    def _escape_adb_text(text: str) -> str:
        """Quote text for `adb shell input text`.

        adb hands the command line to the device's `sh`, so the text is wrapped in
        single quotes (nothing inside is special to sh). `input text` itself treats
        `%s` as a space and splits on real spaces, so spaces become `%s`.
        """
        encoded = text.replace(" ", "%s")
        return "'" + encoded.replace("'", "'\\''") + "'"

    def scroll(self, direction: str) -> None:
        w, h = self.get_screen_size()
        cx, cy = w // 2, h // 2
        d = direction.lower().strip()
        if d == "down":
            # Swipe finger up to scroll content down
            coords = (cx, int(h * 0.75), cx, int(h * 0.25))
        elif d == "up":
            coords = (cx, int(h * 0.25), cx, int(h * 0.75))
        elif d == "left":
            coords = (int(w * 0.8), cy, int(w * 0.2), cy)
        elif d == "right":
            coords = (int(w * 0.2), cy, int(w * 0.8), cy)
        else:
            raise ValueError(f"Unsupported scroll direction: {direction}")

        self._run_adb(
            "shell",
            "input",
            "swipe",
            str(coords[0]),
            str(coords[1]),
            str(coords[2]),
            str(coords[3]),
            "300",
        )

    def keyevent(self, keycode: int) -> None:
        self._run_adb("shell", "input", "keyevent", str(keycode))

    def back(self) -> None:
        self.keyevent(4)

    def home(self) -> None:
        self.keyevent(3)

    def enter(self) -> None:
        self.keyevent(66)
