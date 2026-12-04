from __future__ import annotations

import json
import os
from dataclasses import dataclass
from pathlib import Path


APP_HOME = Path(os.environ.get("PSLINK_HOME", Path.home() / ".pslink-local"))
MODEL_DIR = APP_HOME / "models"
WORK_DIR = APP_HOME / "work"


@dataclass
class TranslationSettings:
    source_language: str = "English"
    target_language: str = "Arabic"
    profile: str = "gta6_fusha"
    batch_size: int = 4
    context_size: int = 8192
    max_output_tokens: int = 1024
    temperature: float = 0.0
    port: int = 18991
    parallel_slots: int = 2

    @classmethod
    def load(cls, path: Path | None = None) -> "TranslationSettings":
        if path is None or not path.exists():
            return cls()
        payload = json.loads(path.read_text(encoding="utf-8"))
        allowed = {field for field in cls.__dataclass_fields__}
        clean = {key: value for key, value in payload.items() if key in allowed}
        return cls(**clean)
