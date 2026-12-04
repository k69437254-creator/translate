from __future__ import annotations

import hashlib
import json
import sqlite3
from pathlib import Path
from typing import Any, Iterable


class Checkpoint:
    def __init__(self, path: str | Path):
        self.path = Path(path)
        self.path.parent.mkdir(parents=True, exist_ok=True)
        self.db = sqlite3.connect(self.path)
        self.db.execute("PRAGMA journal_mode=WAL")
        self.db.execute("PRAGMA synchronous=FULL")
        self.db.execute(
            """CREATE TABLE IF NOT EXISTS translations (
                id TEXT PRIMARY KEY,
                source_hash TEXT NOT NULL,
                source_text TEXT NOT NULL,
                target_ar TEXT,
                status TEXT NOT NULL,
                issues_json TEXT NOT NULL DEFAULT '[]',
                metadata_json TEXT NOT NULL DEFAULT '{}',
                attempts INTEGER NOT NULL DEFAULT 0,
                updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
            )"""
        )
        columns = {row[1] for row in self.db.execute("PRAGMA table_info(translations)").fetchall()}
        if "metadata_json" not in columns:
            self.db.execute("ALTER TABLE translations ADD COLUMN metadata_json TEXT NOT NULL DEFAULT '{}' ")
        self.db.commit()

    @staticmethod
    def source_hash(text: str) -> str:
        return hashlib.sha256(text.encode("utf-8")).hexdigest()

    def is_complete(self, record_id: str, source_text: str) -> bool:
        row = self.db.execute(
            "SELECT source_hash,status,target_ar FROM translations WHERE id=?", (record_id,)
        ).fetchone()
        return bool(row and row[0] == self.source_hash(source_text) and row[1] in ("complete", "needs_review") and row[2])

    def save_success(
        self, record_id: str, source_text: str, target_ar: str, issues: list[str], attempts: int = 1, metadata: dict | None = None
    ) -> None:
        self.db.execute(
            """INSERT INTO translations(id,source_hash,source_text,target_ar,status,issues_json,metadata_json,attempts)
               VALUES(?,?,?,?,?,?,?,?)
               ON CONFLICT(id) DO UPDATE SET
                 source_hash=excluded.source_hash, source_text=excluded.source_text,
                 target_ar=excluded.target_ar, status=excluded.status,
                 issues_json=excluded.issues_json, metadata_json=excluded.metadata_json, attempts=excluded.attempts,
                 updated_at=CURRENT_TIMESTAMP""",
            (record_id, self.source_hash(source_text), source_text, target_ar, "needs_review" if issues else "complete", json.dumps(issues, ensure_ascii=False), json.dumps(metadata or {}, ensure_ascii=False), attempts),
        )

    def save_failure(self, record_id: str, source_text: str, issue: str, attempts: int) -> None:
        self.db.execute(
            """INSERT INTO translations(id,source_hash,source_text,target_ar,status,issues_json,metadata_json,attempts)
               VALUES(?,?,?,?,?,?,?,?)
               ON CONFLICT(id) DO UPDATE SET
                 source_hash=excluded.source_hash, source_text=excluded.source_text,
                 target_ar=NULL, status='failed', issues_json=excluded.issues_json, metadata_json='{}',
                 attempts=excluded.attempts, updated_at=CURRENT_TIMESTAMP""",
            (record_id, self.source_hash(source_text), source_text, None, "failed", json.dumps([issue], ensure_ascii=False), "{}", attempts),
        )

    def commit(self) -> None:
        self.db.commit()

    def counts(self) -> dict[str, int]:
        rows = self.db.execute("SELECT status,COUNT(*) FROM translations GROUP BY status").fetchall()
        result = {"complete": 0, "needs_review": 0, "failed": 0}
        result.update({str(status): int(count) for status, count in rows})
        return result

    def get_target(self, record_id: str, source_text: str) -> str | None:
        row = self.db.execute(
            "SELECT source_hash,target_ar,status FROM translations WHERE id=?", (record_id,)
        ).fetchone()
        if row and row[0] == self.source_hash(source_text) and row[2] in ("complete", "needs_review"):
            return row[1]
        return None

    def get_metadata(self, record_id: str, source_text: str) -> dict:
        row = self.db.execute(
            "SELECT source_hash,metadata_json,status FROM translations WHERE id=?", (record_id,)
        ).fetchone()
        if row and row[0] == self.source_hash(source_text) and row[2] in ("complete", "needs_review"):
            try:
                return json.loads(row[1] or "{}")
            except json.JSONDecodeError:
                return {}
        return {}

    def iter_results(self) -> Iterable[tuple[str, str, str]]:
        cursor = self.db.execute(
            "SELECT id,source_text,target_ar FROM translations WHERE status IN ('complete','needs_review') ORDER BY rowid"
        )
        yield from cursor

    def close(self) -> None:
        self.db.commit()
        self.db.close()
