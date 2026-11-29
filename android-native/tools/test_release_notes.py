# SPDX-License-Identifier: AGPL-3.0-only
# SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
"""Tests for release_notes.py. Run: python3 -m unittest discover -s android-native/tools -p 'test_*.py'"""
import json
import os
import unittest

from release_notes import newest_notes, render

ASSET = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "ReleaseNotes.json")


class ReleaseNotesTest(unittest.TestCase):
    def test_renders_english_then_german_from_newest_entry(self):
        document = {"entries": [{"notes": {"en": ["New map"], "de": ["Neue Karte"]}}, {"notes": {"en": ["Old"]}}]}
        text = render(newest_notes(document))
        self.assertEqual(text, "### What's new\n\n- New map\n\n### Neu in dieser Version\n\n- Neue Karte")

    def test_empty_when_newest_entry_has_no_notes(self):
        self.assertEqual(render(newest_notes({"entries": [{"build": 1}, {"notes": {"en": ["Old"]}}]})), "")

    def test_empty_for_unexpected_shapes(self):
        for document in ({}, [], {"entries": []}, {"entries": ["x"]}, {"entries": [{"notes": ["x"]}]}):
            self.assertEqual(render(newest_notes(document)), "")

    def test_skips_blank_and_non_text_lines(self):
        self.assertEqual(render({"en": ["  ", 3, "Kept"]}), "### What's new\n\n- Kept")

    def test_shipped_file_has_notes(self):
        with open(ASSET, encoding="utf-8") as handle:
            self.assertIn("### What's new", render(newest_notes(json.load(handle))))


if __name__ == "__main__":
    unittest.main()
