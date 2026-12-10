"""Tests for environment config parsing."""

import pytest

from droid_agent.config import Config


def test_blank_numbers_fall_back_to_defaults(monkeypatch, tmp_path):
    monkeypatch.setenv("MAX_STEPS", "")
    monkeypatch.setenv("STEP_DELAY", " ")
    config = Config.from_env(tmp_path / "missing.env")
    assert config.max_steps == 25
    assert config.step_delay == 1.5


def test_bad_number_has_a_readable_error(monkeypatch, tmp_path):
    monkeypatch.setenv("MAX_STEPS", "lots")
    with pytest.raises(ValueError, match="MAX_STEPS"):
        Config.from_env(tmp_path / "missing.env")
