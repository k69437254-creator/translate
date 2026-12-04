from __future__ import annotations

import gzip
import json
from pathlib import Path
from typing import Any, Iterator, TextIO


TEXT_CANDIDATES = ("text", "source_text", "source_en", "text_en", "en", "content", "dialogue", "line", "source")
ID_CANDIDATES = ("id", "record_id", "uid")


def _open_text_auto(path: Path) -> TextIO:
    with path.open("rb") as handle:
        magic = handle.read(2)
    if magic == b"\x1f\x8b":
        return gzip.open(path, "rt", encoding="utf-8", newline="")  # type: ignore[return-value]
    return path.open("r", encoding="utf-8-sig", newline="")


def detect_fields(record: dict[str, Any], id_field: str | None, text_field: str | None) -> tuple[str, str]:
    chosen_id = id_field or next((name for name in ID_CANDIDATES if name in record), None)
    chosen_text = text_field or next(
        (name for name in TEXT_CANDIDATES if isinstance(record.get(name), str)), None
    )
    if not chosen_id or chosen_id not in record:
        raise ValueError(f"Could not identify ID field; available fields: {list(record)[:30]}")
    if not chosen_text or not isinstance(record.get(chosen_text), str):
        raise ValueError(f"Could not identify English text field; available fields: {list(record)[:30]}")
    return chosen_id, chosen_text


def iter_jsonl(path: str | Path) -> Iterator[tuple[int, dict[str, Any]]]:
    file_path = Path(path)
    with _open_text_auto(file_path) as handle:
        for line_no, raw in enumerate(handle, start=1):
            if not raw.strip():
                continue
            try:
                item = json.loads(raw)
            except json.JSONDecodeError as exc:
                raise ValueError(f"Invalid JSON at line {line_no}: {exc}") from exc
            if not isinstance(item, dict):
                raise ValueError(f"Line {line_no} is not a JSON object")
            yield line_no, item


def count_records(path: str | Path) -> int:
    return sum(1 for _ in iter_jsonl(path))


def detect_compression(path: str | Path) -> str:
    with Path(path).open("rb") as handle:
        return "gzip" if handle.read(2) == b"\x1f\x8b" else "plain JSONL"
