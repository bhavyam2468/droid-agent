"""Configuration loader for droid-agent."""

from __future__ import annotations

import os
from dataclasses import dataclass
from pathlib import Path
from dotenv import load_dotenv


def _env_number[T: (int, float)](key: str, default: T, cast: type[T]) -> T:
    raw = os.getenv(key, "").strip()
    if not raw:
        return default
    try:
        return cast(raw)
    except ValueError as exc:
        raise ValueError(f"{key} must be a number, got {raw!r}.") from exc


@dataclass(frozen=True)
class Config:
    openrouter_api_key: str
    openrouter_base_url: str
    decisions_model: str
    text_model: str
    adb_serial: str | None
    max_steps: int
    step_delay: float

    @classmethod
    def from_env(cls, env_path: Path | None = None) -> "Config":
        if env_path is not None:
            load_dotenv(env_path, override=False)
        else:
            load_dotenv(override=False)

        return cls(
            openrouter_api_key=os.getenv("OPENROUTER_API_KEY", "").strip(),
            openrouter_base_url=os.getenv(
                "OPENROUTER_BASE_URL", "https://openrouter.ai/api/v1"
            ).rstrip("/"),
            decisions_model=os.getenv(
                "DECISIONS_MODEL", "google/gemini-2.5-flash"
            ).strip(),
            text_model=os.getenv("TEXT_MODEL", "google/gemini-2.5-flash").strip(),
            adb_serial=os.getenv("ADB_SERIAL", "").strip() or None,
            max_steps=_env_number("MAX_STEPS", 25, int),
            step_delay=_env_number("STEP_DELAY", 1.5, float),
        )

    def validate_for_llm(self) -> None:
        if not self.openrouter_api_key:
            raise ValueError(
                "OPENROUTER_API_KEY is not set. Add it to .env or your environment."
            )
        if not self.decisions_model:
            raise ValueError("DECISIONS_MODEL is not set.")
        if not self.text_model:
            raise ValueError("TEXT_MODEL is not set.")
