#!/usr/bin/env python3
"""Tests of translations_check.py: python3 -I tools/translations_check_test.py"""
import importlib.util
import pathlib
import unittest

spec = importlib.util.spec_from_file_location("translations_check", pathlib.Path(__file__).with_name("translations_check.py"))
check = importlib.util.module_from_spec(spec)
spec.loader.exec_module(check)

BASE = check.texts("""<resources>
    <string name="app_name">HXpad</string>
    <string name="save">Save</string>
    <string name="saved">%1$d saved to %2$s</string>
    <string name="url" translatable="false">https://example.com</string>
</resources>""")


def other(body):
    return check.texts(f"<resources>{body}</resources>")


class Strings(unittest.TestCase):
    def test_a_complete_translation_has_no_problem(self):
        done = other('<string name="save">Salvar</string><string name="saved">%1$d salvos em %2$s</string>')
        self.assertEqual([], check.strings_problems(BASE, done))

    def test_a_missing_text_is_named(self):
        problems = check.strings_problems(BASE, other('<string name="save">Salvar</string>'))
        self.assertEqual(1, len(problems))
        self.assertIn("saved", problems[0])

    def test_names_and_untranslatable_texts_may_be_left_out(self):
        problems = check.strings_problems(BASE, other(""))
        self.assertNotIn("app_name", problems[0])
        self.assertNotIn("url", problems[0])

    def test_a_text_the_base_does_not_have_is_refused(self):
        extra = other('<string name="save">Salvar</string><string name="saved">%1$d em %2$s</string><string name="old">Velho</string>')
        self.assertTrue(any("old" in p for p in check.strings_problems(BASE, extra)))

    def test_a_lost_placeholder_is_refused(self):
        lost = other('<string name="save">Salvar</string><string name="saved">%1$d salvos</string>')
        self.assertTrue(any(p.startswith("saved:") for p in check.strings_problems(BASE, lost)))

    def test_placeholders_may_change_order(self):
        moved = other('<string name="save">Salvar</string><string name="saved">Em %2$s, %1$d salvos</string>')
        self.assertEqual([], check.strings_problems(BASE, moved))


class Labels(unittest.TestCase):
    def test_sections_of_texts_pass(self):
        self.assertEqual([], check.labels_problems({"en": {"SnpshtUp": "Snapshot up"}, "pt": {"SnpshtUp": "Snapshot acima"}}))

    def test_the_english_section_is_needed(self):
        self.assertEqual(1, len(check.labels_problems({"pt": {}})))

    def test_an_empty_text_is_refused(self):
        self.assertEqual(1, len(check.labels_problems({"en": {}, "es": {"On": " "}})))


class Settings(unittest.TestCase):
    CATALOG = [{"page": "Ins/Outs", "name": "Input Level", "options": [{"value": False, "label": "Inst"}, {"value": True, "label": "Line"}]},
               {"page": "Ins/Outs", "name": "USB In 1/2 Trim"},
               {"page": "MIDI/Tempo", "name": "MIDI Base Channel", "options": [{"value": 0, "label": "1"}, {"value": 16, "label": "Omni"}]}]
    KOTLIN = r'''Def(202, "Global EQ", "Apply EQ", "enum", 1f, 3f, listOf(1 to "1/4\"", 2 to "Send"), false),'''

    def test_every_text_is_met_once_in_order(self):
        texts = check.settings_texts(self.CATALOG, self.KOTLIN)
        self.assertEqual(["Ins/Outs", "Input Level", "Inst", "Line", "USB In 1/2 Trim", "MIDI/Tempo", "MIDI Base Channel", "1", "Omni", "Global EQ", "Apply EQ", '1/4"', "Send"], texts)

    def test_a_setting_or_a_value_with_no_translation_is_named(self):
        texts = check.settings_texts(self.CATALOG, self.KOTLIN)
        done = {t: t for t in texts}
        self.assertEqual([], check.settings_problems(texts, {"en": {}, "pt": done}))
        del done["Omni"], done["Apply EQ"]
        problems = check.settings_problems(texts, {"en": {}, "pt": done})
        self.assertEqual(1, len(problems))
        self.assertIn("Omni", problems[0])
        self.assertIn("Apply EQ", problems[0])

    def test_a_number_needs_no_translation(self):
        self.assertEqual([], check.settings_problems(["12", "0.5 s", '1/4"'], {"en": {}, "pt": {}}))

    def test_english_is_the_base(self):
        self.assertEqual([], check.settings_problems(["Omni"], {"en": {}}))


if __name__ == "__main__":
    unittest.main()
