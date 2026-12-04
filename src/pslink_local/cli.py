from __future__ import annotations

import argparse
import json
import os
import sys
from pathlib import Path

from . import __version__
from .checkpoint import Checkpoint
from .engine import EngineError, LocalLlamaServer
from .model_manager import download_model, resolve_model
from .models import DEFAULT_MODEL, MODELS
from .pipeline import TranslationPipeline, export_merged, export_sidecar
from .settings import WORK_DIR


def _checkpoint_path(source: Path, explicit: str | None) -> Path:
    if explicit:
        return Path(explicit)
    safe_name = source.name.replace(".", "_")
    return WORK_DIR / f"{safe_name}.sqlite3"


def cmd_models_list(_: argparse.Namespace) -> int:
    print("Official Tencent Hy-MT3 GGUF models (Apache-2.0 model license):")
    for key, spec in MODELS.items():
        print(f"  {key:9} {spec.label:32} ~{spec.size_gb:>5.2f} GB  {spec.quality}")
        print(f"            {spec.repo_id}/{spec.filename}")
    return 0


def cmd_models_download(args: argparse.Namespace) -> int:
    path = download_model(args.model)
    print(f"Model ready: {path}")
    return 0


def cmd_translate(args: argparse.Namespace) -> int:
    source = Path(args.source).expanduser().resolve()
    if not source.is_file():
        raise FileNotFoundError(f"Source file does not exist: {source}")
    spec, model_path = resolve_model(args.model)
    if not model_path.exists():
        message = (
            f"The selected model is not installed: {spec.label}\n"
            f"The official weights are about {spec.size_gb:.2f} GB. They will be downloaded once."
        )
        if not args.yes:
            print(message)
            answer = input("Download the model now? [y/N] ").strip().lower()
            if answer not in ("y", "yes"):
                print("Cancelled. No translation was started.")
                return 2
        model_path = download_model(args.model)

    checkpoint_path = _checkpoint_path(source, args.checkpoint)
    checkpoint = Checkpoint(checkpoint_path)
    server = LocalLlamaServer(
        model_path=model_path,
        runtime_path=args.runtime,
        host="127.0.0.1",
        port=args.port,
        context_size=args.context_size,
        parallel_slots=args.parallel,
        model_key=args.model,
        log_path=checkpoint_path.with_suffix(".llama.log"),
    )
    try:
        print(f"Starting local engine: {spec.label}")
        print("Network mode: local-only inference; no remote translation API and no API key.")
        server.start(timeout_seconds=args.startup_timeout)
        pipeline = TranslationPipeline(
            engine=server,
            checkpoint=checkpoint,
            profile=args.profile,
            batch_size=args.batch_size,
            glossary_path=Path(args.glossary) if args.glossary else None,
            max_output_tokens=args.max_output_tokens,
            temperature=args.temperature,
            id_field=args.id_field,
            text_field=args.text_field,
            max_batch_chars=args.max_batch_chars,
            dialect_analysis=not args.no_dialect_analysis,
        )
        print(f"Source format: {source}")
        print(f"Checkpoint: {checkpoint_path}")
        stats = pipeline.run(source, progress_every=args.progress_every)
        print("Translation run finished.")
        print(json.dumps(stats, ensure_ascii=False, indent=2))
        sidecar = Path(args.output) if args.output else source.with_name(source.stem + ".pslink-ar.jsonl")
        export_stats = export_sidecar(source, sidecar, checkpoint, args.id_field, args.text_field)
        print(f"Sidecar output: {sidecar}")
        print(json.dumps(export_stats, ensure_ascii=False))
        if args.merged_output:
            merged_stats = export_merged(
                source, args.merged_output, checkpoint, args.id_field, args.text_field, args.target_field
            )
            print(f"Merged copy: {args.merged_output}")
            print(json.dumps(merged_stats, ensure_ascii=False))
        print("Original source file was not modified.")
        return 0 if stats["failed"] == 0 else 3
    finally:
        server.stop()
        checkpoint.close()


def cmd_status(args: argparse.Namespace) -> int:
    checkpoint_path = Path(args.checkpoint)
    if not checkpoint_path.exists():
        print(f"No checkpoint found: {checkpoint_path}")
        return 1
    checkpoint = Checkpoint(checkpoint_path)
    try:
        counts = checkpoint.counts()
        print(json.dumps({"checkpoint": str(checkpoint_path), **counts}, ensure_ascii=False, indent=2))
    finally:
        checkpoint.close()
    return 0


def cmd_export(args: argparse.Namespace) -> int:
    source = Path(args.source).expanduser().resolve()
    checkpoint = Checkpoint(args.checkpoint)
    try:
        stats = export_sidecar(source, args.output, checkpoint, args.id_field, args.text_field)
        print(json.dumps(stats, ensure_ascii=False, indent=2))
        if args.merged_output:
            merged = export_merged(
                source, args.merged_output, checkpoint, args.id_field, args.text_field, args.target_field
            )
            print(json.dumps(merged, ensure_ascii=False, indent=2))
    finally:
        checkpoint.close()
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="pslink-local",
        description="Offline local-model translator for large PS-Link JSONL datasets.",
    )
    parser.add_argument("--version", action="version", version=f"PS-Link Local Translator {__version__}")
    sub = parser.add_subparsers(dest="command", required=True)

    models_parser = sub.add_parser("models", help="List or install local translation models")
    models_sub = models_parser.add_subparsers(dest="models_command", required=True)
    models_list = models_sub.add_parser("list", help="List supported local models")
    models_list.set_defaults(func=cmd_models_list)
    models_download = models_sub.add_parser("download", help="Download one official GGUF model")
    models_download.add_argument("--model", choices=MODELS, default=DEFAULT_MODEL)
    models_download.set_defaults(func=cmd_models_download)

    translate = sub.add_parser("translate", help="Translate a large JSONL/JSONL.GZ source locally")
    translate.add_argument("source", help="Input JSONL, JSONL.GZ, or gzip data with any extension")
    translate.add_argument("--model", choices=MODELS, default=DEFAULT_MODEL)
    translate.add_argument("--profile", choices=("gta6_fusha", "gta6_gritty", "cinematic", "literal_review"), default="gta6_fusha")
    translate.add_argument("--batch-size", type=int, default=4)
    translate.add_argument("--max-batch-chars", type=int, default=9000)
    translate.add_argument("--max-output-tokens", type=int, default=1024)
    translate.add_argument("--temperature", type=float, default=0.7)
    translate.add_argument("--context-size", type=int, default=8192)
    translate.add_argument("--parallel", type=int, default=1)
    translate.add_argument("--port", type=int, default=18991)
    translate.add_argument("--runtime", default=os.environ.get("PSLINK_LLAMA_SERVER", str(Path.home() / ".local/bin/llama-server") if (Path.home() / ".local/bin/llama-server").exists() else "llama-server"))
    translate.add_argument("--startup-timeout", type=int, default=240)
    translate.add_argument("--checkpoint", help="SQLite checkpoint file; defaults under ~/.pslink-local/work")
    translate.add_argument("--output", help="Sidecar JSONL output path")
    translate.add_argument("--merged-output", help="Optional new JSONL file with target_ar merged; source stays untouched")
    translate.add_argument("--target-field", default="target_ar")
    translate.add_argument("--id-field", help="Override ID field auto-detection")
    translate.add_argument("--text-field", help="Override English source-text field auto-detection")
    translate.add_argument("--glossary", help="CSV with source,target_ar columns")
    translate.add_argument("--no-dialect-analysis", action="store_true", help="Skip dialect/register estimates to reduce output work")
    translate.add_argument("--progress-every", type=int, default=100)
    translate.add_argument("--yes", action="store_true", help="Automatically approve first-time model download")
    translate.set_defaults(func=cmd_translate)

    status = sub.add_parser("status", help="Show checkpoint progress")
    status.add_argument("--checkpoint", required=True)
    status.set_defaults(func=cmd_status)

    export = sub.add_parser("export", help="Rebuild sidecar from the SQLite checkpoint")
    export.add_argument("--source", required=True)
    export.add_argument("--checkpoint", required=True)
    export.add_argument("--output", required=True)
    export.add_argument("--merged-output")
    export.add_argument("--target-field", default="target_ar")
    export.add_argument("--id-field")
    export.add_argument("--text-field")
    export.set_defaults(func=cmd_export)
    return parser


def main() -> None:
    parser = build_parser()
    args = parser.parse_args()
    try:
        exit_code = args.func(args)
    except (EngineError, ValueError, FileNotFoundError, OSError) as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        exit_code = 1
    raise SystemExit(exit_code)


if __name__ == "__main__":
    main()
