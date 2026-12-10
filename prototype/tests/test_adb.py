"""Tests for ADB helpers that don't need a device."""

import shutil
import subprocess

import pytest

from droid_agent.adb import ADBController


@pytest.mark.skipif(shutil.which("sh") is None, reason="needs a POSIX sh")
@pytest.mark.parametrize(
    "text",
    [
        "#hashtag",
        "~/notes",
        "it's (ok) & done; $HOME `id` \"q\" back\\slash",
        "[a]*?{b}!c",
    ],
)
def test_escape_adb_text_survives_device_shell(text):
    # adb runs `input text <arg>` through the device's sh. Run the same line through a
    # local sh and check that `input text` would get exactly one argument back.
    escaped = ADBController._escape_adb_text(text)
    out = subprocess.run(
        ["sh", "-c", f"printf '%s\\n' {escaped}"], capture_output=True, text=True, check=True
    ).stdout
    assert out == text.replace(" ", "%s") + "\n"


def test_escape_adb_text_plain():
    assert ADBController._escape_adb_text("SFO Airport") == "'SFO%sAirport'"
