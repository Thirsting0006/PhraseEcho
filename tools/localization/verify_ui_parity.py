#!/usr/bin/env python3
"""Check that shared Android/iOS UI copy stays identical for supported locales."""

from __future__ import annotations

import ast
import json
import re
import sys
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
ANDROID = ROOT / "app/src/main/java/com/example/phraseecho/domain/UiStrings.kt"
IOS = ROOT / "ios/PhraseEcho/Localizable.xcstrings"
LOCALES = {
    "CHINESE": "zh-Hans",
    "ENGLISH": "en",
    "SPANISH": "es",
    "JAPANESE": "ja",
    "FRENCH": "fr",
    "GERMAN": "de",
    "KOREAN": "ko",
}


def kotlin_string(value: str) -> str:
    return ast.literal_eval(f'"{value}"')


def android_strings() -> dict[str, dict[str, str]]:
    source = ANDROID.read_text(encoding="utf-8")
    languages = list(LOCALES)
    result: dict[str, dict[str, str]] = {}
    for index, language in enumerate(languages):
        start = source.index(f"UiLanguage.{language} -> UiStrings(")
        end = (
            source.index(f"UiLanguage.{languages[index + 1]} -> UiStrings(", start)
            if index + 1 < len(languages)
            else source.index("\n            }", start)
        )
        block = source[start:end]
        result[language] = {
            field: kotlin_string(value)
            for field, value in re.findall(
                r'^\s+(\w+)\s*=\s*"((?:\\.|[^"\\])*)"', block, re.MULTILINE
            )
        }
    return result


def main() -> int:
    android = android_strings()
    ios = json.loads(IOS.read_text(encoding="utf-8"))["strings"]
    errors: list[str] = []

    for language, locale in LOCALES.items():
        for field, chinese_key in android["CHINESE"].items():
            if field == "statsLevelFormat":
                ios_key = "Lv.%lld"
                expected = android[language][field].replace("%d", "%lld")
            else:
                if "%" in chinese_key:
                    continue
                ios_key = chinese_key
                expected = android[language].get(field)

            entry = ios.get(ios_key, {})
            if locale not in entry.get("localizations", {}):
                continue
            actual = (
                entry.get("localizations", {})
                .get(locale, {})
                .get("stringUnit", {})
                .get("value")
            )
            if expected is not None and actual is not None and expected != actual:
                errors.append(
                    f"{language}/{field}: Android={expected!r}, iOS={actual!r}"
                )

    if errors:
        print("UI localization parity check failed:")
        print("\n".join(f"- {error}" for error in errors))
        return 1

    print("UI localization parity check passed for 7 locales.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
