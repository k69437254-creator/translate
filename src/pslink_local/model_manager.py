from __future__ import annotations

from pathlib import Path

from huggingface_hub import hf_hub_download

from .models import MODELS, ModelSpec
from .settings import MODEL_DIR


def resolve_model(model_key: str, model_dir: Path = MODEL_DIR) -> tuple[ModelSpec, Path]:
    if model_key not in MODELS:
        raise ValueError(f"Unknown model profile: {model_key}. Choose: {', '.join(MODELS)}")
    spec = MODELS[model_key]
    return spec, model_dir / spec.filename


def download_model(model_key: str, model_dir: Path = MODEL_DIR) -> Path:
    """Download one official GGUF file once; Hugging Face cache supports resuming."""
    spec, expected_path = resolve_model(model_key, model_dir)
    model_dir.mkdir(parents=True, exist_ok=True)
    if expected_path.exists() and expected_path.stat().st_size > 100_000_000:
        return expected_path

    print(f"Model: {spec.label}")
    print(f"Source: https://huggingface.co/{spec.repo_id}")
    print(f"Expected download size: approximately {spec.size_gb:.2f} GB")
    print("Downloading model weights once. Inference runs locally after this step.")
    path = hf_hub_download(
        repo_id=spec.repo_id,
        filename=spec.filename,
        local_dir=str(model_dir),
    )
    final_path = Path(path)
    if not final_path.exists() or final_path.stat().st_size < 100_000_000:
        raise RuntimeError("Model download finished without a valid GGUF file.")
    return final_path
