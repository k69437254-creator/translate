from __future__ import annotations

import json
import os
import re
import tempfile
import time
from pathlib import Path
from typing import Any, Callable, Iterable

from .checkpoint import Checkpoint
from .dataset import detect_fields, iter_jsonl
from .integrity import validate_translation
from .prompting import build_batch_prompt, load_glossary


class TranslationFailure(RuntimeError):
    pass


def parse_model_json(raw: str) -> list[dict[str, str]]:
    cleaned = raw.strip()
    cleaned = re.sub(r"^```(?:json)?\s*", "", cleaned, flags=re.IGNORECASE)
    cleaned = re.sub(r"\s*```$", "", cleaned)
    start = cleaned.find("[")
    end = cleaned.rfind("]")
    if start >= 0 and end > start:
        payload = json.loads(cleaned[start : end + 1])
    else:
        obj_start = cleaned.find("{")
        obj_end = cleaned.rfind("}")
        if obj_start < 0 or obj_end <= obj_start:
            raise TranslationFailure("model_output_not_json")
        payload = [json.loads(cleaned[obj_start : obj_end + 1])]
    if isinstance(payload, dict):
        payload = [payload]
    if not isinstance(payload, list):
        raise TranslationFailure("model_output_not_array")
    results: list[dict[str, str]] = []
    for item in payload:
        if not isinstance(item, dict) or "id" not in item or "target_ar" not in item:
            raise TranslationFailure("model_output_missing_id_or_target_ar")
        results.append({
            "id": str(item["id"]),
            "target_ar": str(item["target_ar"]),
            "dialect_hint": str(item.get("dialect_hint", "unknown")),
            "register_hint": str(item.get("register_hint", "unknown")),
            "confidence": str(item.get("confidence", "low")),
        })
    return results


class TranslationPipeline:
    def __init__(
        self,
        engine: Any,
        checkpoint: Checkpoint,
        profile: str = "gta6_fusha",
        batch_size: int = 4,
        glossary_path: Path | None = None,
        max_output_tokens: int = 1024,
        temperature: float = 0.0,
        id_field: str | None = None,
        text_field: str | None = None,
        max_batch_chars: int = 9000,
        dialect_analysis: bool = True,
    ):
        if batch_size < 1 or batch_size > 32:
            raise ValueError("batch_size must be between 1 and 32")
        self.engine = engine
        self.checkpoint = checkpoint
        self.profile = profile
        self.batch_size = batch_size
        self.glossary = load_glossary(glossary_path)
        self.max_output_tokens = max_output_tokens
        self.temperature = temperature
        self.id_field = id_field
        self.text_field = text_field
        self.max_batch_chars = max_batch_chars
        self.dialect_analysis = dialect_analysis
        self.completed_this_run = 0
        self.failed_this_run = 0
        self.review_count = 0

    def _translate_items(self, batch: list[dict[str, Any]], attempts: int = 1) -> None:
        pending: list[dict[str, Any]] = []
        for item in batch:
            cached = self.checkpoint.get_cached_translation(item["text"])
            if cached:
                target, metadata = cached
                issues = validate_translation(item["text"], target)
                self.checkpoint.save_success(item["id"], item["text"], target, issues, attempts, metadata)
                self.completed_this_run += 1
                if issues:
                    self.review_count += 1
            else:
                pending.append(item)
        if not pending:
            self.checkpoint.commit()
            return
        batch = pending
        prompt = build_batch_prompt(
            batch, profile=self.profile, glossary=self.glossary, dialect_analysis=self.dialect_analysis
        )
        try:
            raw = self.engine.translate_prompt(
                prompt, max_tokens=self.max_output_tokens * max(1, len(batch)), temperature=self.temperature
            )
            translated = parse_model_json(raw)
            expected_ids = [str(item["id"]) for item in batch]
            received_ids = [item["id"] for item in translated]
            if received_ids != expected_ids:
                raise TranslationFailure(
                    f"id_or_order_mismatch: expected={expected_ids}, received={received_ids}"
                )
            for source_item, translated_item in zip(batch, translated):
                issues = validate_translation(source_item["text"], translated_item["target_ar"])
                metadata = {key: translated_item.get(key, "unknown") for key in ("dialect_hint", "register_hint", "confidence")}
                self.checkpoint.save_success(
                    source_item["id"], source_item["text"], translated_item["target_ar"], issues, attempts, metadata
                )
                self.checkpoint.save_cached_translation(source_item["text"], translated_item["target_ar"], metadata)
                self.completed_this_run += 1
                if issues:
                    self.review_count += 1
            self.checkpoint.commit()
        except Exception as exc:
            if len(batch) > 1:
                midpoint = len(batch) // 2
                self._translate_items(batch[:midpoint], attempts + 1)
                self._translate_items(batch[midpoint:], attempts + 1)
                return
            item = batch[0]
            self.checkpoint.save_failure(item["id"], item["text"], str(exc), attempts)
            self.checkpoint.commit()
            self.failed_this_run += 1

    def run(self, source_path: str | Path, progress_every: int = 100) -> dict[str, int]:
        path = Path(source_path)
        batch: list[dict[str, Any]] = []
        batch_chars = 0
        scanned = 0
        started = time.monotonic()
        id_key: str | None = self.id_field
        text_key: str | None = self.text_field

        def flush() -> None:
            nonlocal batch, batch_chars
            if batch:
                self._translate_items(batch)
                batch = []
                batch_chars = 0

        for line_no, record in iter_jsonl(path):
            scanned += 1
            if id_key is None or text_key is None:
                id_key, text_key = detect_fields(record, id_key, text_key)
            record_id = str(record[id_key])
            source_text = record[text_key]
            if not isinstance(source_text, str):
                raise ValueError(f"Line {line_no}: source text is not a string")
            if not source_text.strip():
                continue
            if self.checkpoint.is_complete(record_id, source_text):
                continue
            item: dict[str, Any] = {"id": record_id, "text": source_text}
            for context_key in ("speaker", "character", "scene", "context", "previous_line", "next_line"):
                value = record.get(context_key)
                if isinstance(value, str) and value.strip():
                    item[context_key] = value[:1200]
            item_chars = len(json.dumps(item, ensure_ascii=False))
            if batch and (len(batch) >= self.batch_size or batch_chars + item_chars > self.max_batch_chars):
                flush()
            batch.append(item)
            batch_chars += item_chars
            if progress_every > 0 and scanned % progress_every == 0:
                counts = self.checkpoint.counts()
                elapsed = max(time.monotonic() - started, 0.001)
                speed = self.completed_this_run / elapsed * 60
                print(
                    f"Scanned {scanned:,} | DB complete {counts.get('complete', 0):,} | "
                    f"DB failed {counts.get('failed', 0):,} | this-run speed {speed:.1f} records/min"
                )
        flush()
        self.checkpoint.commit()
        counts = self.checkpoint.counts()
        elapsed = max(time.monotonic() - started, 0.001)
        return {
            "scanned": scanned,
            "complete": counts.get("complete", 0),
            "failed": counts.get("failed", 0),
            "completed_this_run": self.completed_this_run,
            "failed_this_run": self.failed_this_run,
            "needs_review": self.review_count,
            "elapsed_seconds": int(elapsed),
            "records_per_minute": int(self.completed_this_run / elapsed * 60),
        }


def export_sidecar(source_path: str | Path, output_path: str | Path, checkpoint: Checkpoint,
                   id_field: str | None = None, text_field: str | None = None) -> dict[str, int]:
    source = Path(source_path)
    output = Path(output_path)
    output.parent.mkdir(parents=True, exist_ok=True)
    fd, temp_name = tempfile.mkstemp(prefix=output.name + ".", suffix=".tmp", dir=output.parent)
    exported = missing = 0
    try:
        with os.fdopen(fd, "w", encoding="utf-8", newline="\n") as stream:
            id_key = id_field
            text_key = text_field
            for _, record in iter_jsonl(source):
                if id_key is None or text_key is None:
                    id_key, text_key = detect_fields(record, id_key, text_key)
                record_id = str(record[id_key])
                source_text = record[text_key]
                target = checkpoint.get_target(record_id, source_text)
                if target is None:
                    missing += 1
                    continue
                metadata = checkpoint.get_metadata(record_id, source_text)
                stream.write(json.dumps({"id": record_id, "target_ar": target, **metadata}, ensure_ascii=False) + "\n")
                exported += 1
            stream.flush()
            os.fsync(stream.fileno())
        os.replace(temp_name, output)
    except Exception:
        try:
            os.unlink(temp_name)
        except OSError:
            pass
        raise
    return {"exported": exported, "missing_or_failed": missing}


def export_merged(source_path: str | Path, output_path: str | Path, checkpoint: Checkpoint,
                  id_field: str | None = None, text_field: str | None = None,
                  target_field: str = "target_ar") -> dict[str, int]:
    source = Path(source_path)
    output = Path(output_path)
    output.parent.mkdir(parents=True, exist_ok=True)
    fd, temp_name = tempfile.mkstemp(prefix=output.name + ".", suffix=".tmp", dir=output.parent)
    merged = missing = 0
    try:
        with os.fdopen(fd, "w", encoding="utf-8", newline="\n") as stream:
            id_key = id_field
            text_key = text_field
            for _, record in iter_jsonl(source):
                if id_key is None or text_key is None:
                    id_key, text_key = detect_fields(record, id_key, text_key)
                record_id = str(record[id_key])
                target = checkpoint.get_target(record_id, record[text_key])
                clone = dict(record)
                if target is None:
                    missing += 1
                else:
                    clone[target_field] = target
                    merged += 1
                stream.write(json.dumps(clone, ensure_ascii=False) + "\n")
            stream.flush()
            os.fsync(stream.fileno())
        os.replace(temp_name, output)
    except Exception:
        try:
            os.unlink(temp_name)
        except OSError:
            pass
        raise
    return {"merged": merged, "without_translation": missing}
