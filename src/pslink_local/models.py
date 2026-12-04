"""Official Tencent Hy-MT3 GGUF model registry."""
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
        label="Hy-MT3 1.8B Q4_K_M",
        repo_id="tencent/Hy-MT3-1.8B-GGUF",
        filename="Hy-MT3-1.8B-Q4_K_M.gguf",
        size_gb=1.35,
        quality="أسرع وأقل استهلاكًا للذاكرة؛ مناسب لاختبار الدفعات",
    ),
    "balanced": ModelSpec(
        key="balanced",
        label="Hy-MT3 7B Q4_K_M",
        repo_id="tencent/Hy-MT3-7B-GGUF",
        filename="Hy-MT3-7B-Q4_K_M.gguf",
        size_gb=5.15,
        quality="توازن بين الجودة والموارد",
    ),
    "quality": ModelSpec(
        key="quality",
        label="Hy-MT3 30B-A3B Q4_K_M",
        repo_id="tencent/Hy-MT3-30B-A3B-GGUF",
        filename="Hy-MT3-30B-A3B-Q4_K_M.gguf",
        size_gb=19.5,
        quality="الخيار المستهدف لجودة توطين الألعاب؛ يحتاج ذاكرة GPU أكبر",
    ),
}

DEFAULT_MODEL = "quality"
