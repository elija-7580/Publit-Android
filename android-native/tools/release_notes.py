#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-only
# SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
"""Release notes for a GitHub Release from the newest entry of ReleaseNotes.json.

Usage: release_notes.py <ReleaseNotes.json>
Prints Markdown (English, then German) from the newest entry's "notes" to stdout.
Prints nothing and exits 0 when the file has no usable notes, so the caller can fall back
to the tag message. Exits 1 when the file is missing or not valid JSON.
"""
import json
import sys

LANGUAGES = (("en", "What's new"), ("de", "Neu in dieser Version"))


def newest_notes(document):
    entries = document.get("entries") if isinstance(document, dict) else None
    if not isinstance(entries, list) or not entries or not isinstance(entries[0], dict):
        return {}
    notes = entries[0].get("notes")
    return notes if isinstance(notes, dict) else {}


def section(heading, lines):
    items = [line.strip() for line in lines if isinstance(line, str) and line.strip()]
    if not items:
        return ""
    return "\n".join([f"### {heading}", ""] + [f"- {item}" for item in items])


def render(notes):
    sections = [section(heading, notes.get(lang) or []) for lang, heading in LANGUAGES]
    return "\n\n".join(s for s in sections if s)


def main(argv):
    if len(argv) != 2:
        print("usage: release_notes.py <ReleaseNotes.json>", file=sys.stderr)
        return 2
    try:
        with open(argv[1], encoding="utf-8") as handle:
            document = json.load(handle)
    except (OSError, json.JSONDecodeError) as error:
        print(f"release_notes.py: cannot read {argv[1]}: {error}", file=sys.stderr)
        return 1
    text = render(newest_notes(document))
    if text:
        print(text)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
