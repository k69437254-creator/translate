import gzip
import json
import tempfile
import unittest
from pathlib import Path

from pslink_local.checkpoint import Checkpoint
from pslink_local.dataset import detect_compression, iter_jsonl
from pslink_local.integrity import validate_translation
from pslink_local.pipeline import TranslationPipeline, export_merged, export_sidecar, parse_model_json


class FakeLocalEngine:
    """Deterministic engine double: tests orchestration without claiming a real model run."""

    def translate_prompt(self, prompt: str, max_tokens: int = 1024, temperature: float = 0.0) -> str:
        block = prompt.split("INPUT JSON\n", 1)[1].split("\n\nOUTPUT FORMAT EXAMPLE", 1)[0]
        records = json.loads(block)
        translations = []
        for item in records:
            mapping = {
                "Hello there!": "مرحبًا بك!",
                "Get out of my way!": "ابتعد عن طريقي!",
                "Keep {player_name} safe.": "حافظ على سلامة {player_name}.",
            }
            translations.append({"id": item["id"], "target_ar": mapping[item["text"]], "dialect_hint": "General American", "register_hint": "casual", "confidence": "medium"})
        return json.dumps(translations, ensure_ascii=False)


class PipelineTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.plain = self.root / "source.jsonl.partial"
        rows = [
            {"id": "a/001", "text": "Hello there!", "speaker": "A"},
            {"id": "a/002", "text": "Get out of my way!", "speaker": "B"},
            {"id": "a/003", "text": "Keep {player_name} safe."},
        ]
        self.plain.write_text("".join(json.dumps(row, ensure_ascii=False) + "\n" for row in rows), encoding="utf-8")

    def tearDown(self):
        self.temp.cleanup()

    def test_detects_plain_and_gzip_by_magic(self):
        self.assertEqual(detect_compression(self.plain), "plain JSONL")
        gz = self.root / "mislabeled.partial"
        with gzip.open(gz, "wt", encoding="utf-8") as stream:
            stream.write(self.plain.read_text(encoding="utf-8"))
        self.assertEqual(detect_compression(gz), "gzip")
        self.assertEqual(len(list(iter_jsonl(gz))), 3)

    def test_model_json_parser(self):
        parsed = parse_model_json('[{"id":"x","target_ar":"مرحبا"}]')
        self.assertEqual(parsed[0]["id"], "x")

    def test_translation_cache_reuses_duplicate_source_text(self):
        checkpoint = Checkpoint(self.root / "cache.sqlite3")
        checkpoint.save_cached_translation("Same line", "السطر نفسه", {"confidence": "high"})
        checkpoint.commit()
        self.assertEqual(checkpoint.get_cached_translation("Same line"), ("السطر نفسه", {"confidence": "high"}))
        self.assertIsNone(checkpoint.get_cached_translation("Different line"))
        checkpoint.close()

    def test_placeholder_guard(self):
        self.assertEqual(validate_translation("Use {name} now", "استخدم {name} الآن"), [])
        self.assertTrue(validate_translation("Use {name} now", "استخدم الاسم الآن"))
        self.assertTrue(validate_translation("{first} then {second}", "{second} ثم {first}"))

    def test_pipeline_checkpoint_resume_and_exports(self):
        checkpoint_path = self.root / "state.sqlite3"
        checkpoint = Checkpoint(checkpoint_path)
        pipeline = TranslationPipeline(FakeLocalEngine(), checkpoint, batch_size=2)
        stats = pipeline.run(self.plain, progress_every=10000)
        self.assertEqual(stats["completed_this_run"], 3)
        self.assertEqual(stats["failed"], 0)

        second = TranslationPipeline(FakeLocalEngine(), checkpoint, batch_size=2)
        second_stats = second.run(self.plain, progress_every=10000)
        self.assertEqual(second_stats["completed_this_run"], 0)

        sidecar = self.root / "sidecar.jsonl"
        side_stats = export_sidecar(self.plain, sidecar, checkpoint)
        self.assertEqual(side_stats["exported"], 3)
        first_sidecar = json.loads(sidecar.read_text(encoding="utf-8").splitlines()[0])
        self.assertEqual(first_sidecar["dialect_hint"], "General American")
        self.assertEqual(first_sidecar["confidence"], "medium")
        merged = self.root / "merged.jsonl"
        merge_stats = export_merged(self.plain, merged, checkpoint)
        self.assertEqual(merge_stats["merged"], 3)
        merged_rows = [json.loads(line) for line in merged.read_text(encoding="utf-8").splitlines()]
        self.assertEqual(merged_rows[2]["target_ar"], "حافظ على سلامة {player_name}.")
        self.assertFalse(any("target_ar" in row for _, row in iter_jsonl(self.plain)))
        checkpoint.close()


if __name__ == "__main__":
    unittest.main()
