"""Local GGUF model registry for the fast dialogue translator."""
from dataclasses import dataclass


@dataclass(frozen=True)
class ModelSpec:
    key: str
    label: str
    repo_id: str
    filename: str
    size_gb: float
    quality: str


MODELS: dict[str, ModelSpec] = {
    "fast": ModelSpec(
        key="fast",
        label="Qwen2.5-0.5B-Instruct Q4_K_M",
        repo_id="Qwen/Qwen2.5-0.5B-Instruct-GGUF",
        filename="qwen2.5-0.5b-instruct-q4_k_m.gguf",
        size_gb=0.40,
        quality="خفيف وسريع للحوار والعامية؛ مناسب للهواتف والأجهزة محدودة الذاكرة",
    ),
    "balanced": ModelSpec(
        key="balanced",
        label="Hy-MT3 7B Q4_K_M",
        repo_id="tencent/Hy-MT3-7B-GGUF",
        filename="Hy-MT3-7B-Q4_K_M.gguf",
        size_gb=5.15,
        quality="خيار جودة أعلى للأجهزة ذات الذاكرة الكبيرة",
    ),
    "quality": ModelSpec(
        key="quality",
        label="Hy-MT3 30B-A3B Q4_K_M",
        repo_id="tencent/Hy-MT3-30B-A3B-GGUF",
        filename="Hy-MT3-30B-A3B-Q4_K_M.gguf",
        size_gb=19.5,
        quality="الخيار المستهدف لجودة التوطين؛ يحتاج ذاكرة كبيرة",
    ),
}

DEFAULT_MODEL = "fast"
