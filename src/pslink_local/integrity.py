from __future__ import annotations

import re

# Common game/script placeholders that must remain byte-for-byte equivalent.
TOKEN_RE = re.compile(
    r"\{\{[^{}]+\}\}|\$\{[^{}]+\}|\{[A-Za-z_][^{}]*\}|"
    r"%(?:\d+\$)?[-+#0 ]*\d*(?:\.\d+)?[a-zA-Z]|"
    r"<\/?[A-Za-z][^>]*>|\[[A-Z0-9_:. -]{2,}\]|\\[nrt]"
)


def protected_tokens(text: str) -> list[str]:
    return TOKEN_RE.findall(text)


def validate_translation(source: str, target: str) -> list[str]:
    issues: list[str] = []
    if not target or not target.strip():
        issues.append("empty_translation")
        return issues
    source_tokens = protected_tokens(source)
    target_tokens = protected_tokens(target)
    if not any("\u0600" <= char <= "\u06ff" for char in target):
        issues.append("target_not_arabic_script")
    if source_tokens != target_tokens:
        issues.append(f"protected_tokens_mismatch:source={source_tokens[:5]}:target={target_tokens[:5]}")
    return issues
