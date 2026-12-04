from __future__ import annotations

import csv
import json
from pathlib import Path
from typing import Any


PROFILE_TEXT = {
    "gta6_fusha": """Modern, natural, conversational Modern Standard Arabic (الفصحى الحوارية المعاصرة). This must not become Iraqi, Egyptian, Levantine, Gulf, or any other local Arabic dialect. Make dialogue sound spoken, concise, emotionally credible, and idiomatic rather than stiff or literal. Preserve the speaker's personality, intent, subtext, sarcasm, humor, tension, and rhythm. Translate American slang and vernacular by meaning and register, not word-for-word. Preserve profanity, insults, threats, and vulgarity at equivalent force when present in the source; do not sanitize, invent, or exaggerate beyond the source.""",
    "gta6_gritty": """Use forceful, natural conversational Modern Standard Arabic. Do not use a regional Arabic dialect. Preserve street-level directness, anger, sarcasm, vulgarity, insults, and profanity at equivalent force to the source. Never sanitize and never add aggression that is not supported by the original.""",
    "cinematic": """Use polished, expressive Modern Standard Arabic suitable for cinematic dialogue. Keep the speech natural and character-driven, not literary narration. Do not use a regional dialect. Preserve emotional intent, humor, sarcasm, and profanity faithfully.""",
    "literal_review": """Prioritize precise meaning and close semantic fidelity in clear Modern Standard Arabic. Avoid unnecessary adaptation. Preserve ambiguity when the source is ambiguous. Do not use a regional dialect.""",
}


def load_glossary(path: Path | None) -> list[tuple[str, str]]:
    if not path or not path.exists():
        return []
    rows: list[tuple[str, str]] = []
    with path.open("r", encoding="utf-8-sig", newline="") as stream:
        reader = csv.DictReader(stream)
        for row in reader:
            source = (row.get("source") or "").strip()
            target = (row.get("target_ar") or "").strip()
            if source and target:
                rows.append((source, target))
    return rows


def build_batch_prompt(
    records: list[dict[str, Any]],
    profile: str = "gta6_fusha",
    glossary: list[tuple[str, str]] | None = None,
    dialect_analysis: bool = True,
) -> str:
    if profile not in PROFILE_TEXT:
        raise ValueError(f"Unknown style profile: {profile}")
    glossary = glossary or []
    glossary_text = "\n".join(f"- {src} => {dst}" for src, dst in glossary[:150])
    input_json = json.dumps(records, ensure_ascii=False)
    analysis_rules = ("For each line, also estimate the source English dialect/variety and speech register. Use conservative labels such as General American, Southern US English, Northeastern US English, AAE linguistic features (only when clear language evidence supports it), other, or unknown. Do not infer race, ethnicity, identity, or location of the speaker. Set confidence to low, medium, or high. If there is not enough evidence in this short line, use unknown and low.") if dialect_analysis else "Set dialect_hint and register_hint to not_requested, and confidence to low."
    return f"""You are a professional English-to-Arabic video-game localization engine for the PS-Link project.

TASK
Translate every source dialogue item into Arabic. Return only one valid JSON array. Each output item must contain exactly these keys: id, target_ar, dialect_hint, register_hint, and confidence. Preserve the input item order and copy every id exactly. Do not omit any item. Do not add commentary, markdown fences, or explanations.

ARABIC STYLE PROFILE
{PROFILE_TEXT[profile]}

DIALOGUE AND DIALECT RULES
- {analysis_rules}
- Infer the meaning of American English slang, contractions, idioms, insults, and regional speech from context.
- Recognize speech register and likely vernacular cues, but do not invent a specific city, ethnicity, or regional origin when the words do not establish it.
- Render the intended meaning and social force in natural conversational Fusha, not in an Arabic local dialect.
- Keep character voices distinct where the context reveals them.
- Use surrounding context if supplied in an item; never fabricate missing context.

DATA-INTEGRITY RULES
- Keep all IDs unchanged and in the same order.
- Preserve placeholders, variables, markup, tags, control tokens, and literal delimiters exactly, including forms such as {{name}}, ${{name}}, %s, %d, <tag>, and bracketed game tokens.
- Do not translate keys, IDs, filenames, code, or metadata. Translate only the dialogue text.
- Do not merge separate lines or split one line into several items.
- If the source is ambiguous, choose the most contextually defensible meaning without adding facts.

PROJECT GLOSSARY
{glossary_text if glossary_text else '(No custom glossary entries supplied.)'}

INPUT JSON
{input_json}

OUTPUT FORMAT EXAMPLE
[{{"id":"sample/001","target_ar":"الترجمة العربية هنا","dialect_hint":"General American","register_hint":"casual","confidence":"medium"}}]
"""
