"""Exercise the localization checker on small, isolated Android resource trees."""

import subprocess
import sys
import tempfile
import unittest
from pathlib import Path


CHECKER = Path(__file__).with_name("check_i18n.py").resolve()
TITLE = '<string name="title">Journal</string>'


def plurals(*quantities):
    items = "".join(f'<item quantity="{q}">%d</item>' for q in quantities)
    return f'<plurals name="entries">{items}</plurals>'


class LocalizationTest(unittest.TestCase):
    def setUp(self):
        project = tempfile.TemporaryDirectory()
        self.addCleanup(project.cleanup)
        self.root = Path(project.name)
        self.res = self.root / "app/src/main/res"
        self.res.mkdir(parents=True)
        self.locales = self.root / "app/supported-locales.txt"
        self.properties = self.res / "resources.properties"
        self.properties.write_text("unqualifiedResLocale=en\n", encoding="utf-8")
        self.languages("en", "de")
        self.xml("values", TITLE)
        self.xml("values-de", TITLE)

    def languages(self, *tags):
        self.locales.write_text("\n".join(tags) + "\n", encoding="utf-8")

    def xml(self, directory, body, filename="strings.xml"):
        path = self.res / directory / filename
        path.parent.mkdir(exist_ok=True)
        path.write_text(f"<resources>{body}</resources>", encoding="utf-8")

    def check(self, *errors):
        result = subprocess.run(
            [sys.executable, "-B", str(CHECKER), "--root", str(self.root)],
            capture_output=True, text=True, timeout=10,
        )
        self.assertNotIn("Traceback", result.stderr)
        self.assertEqual(result.returncode, 1 if errors else 0, result.stdout + result.stderr)
        for error in errors:
            self.assertIn(error.lower(), result.stderr.lower(), result.stderr)

    def test_resource_names_are_compared_across_files(self):
        self.xml("values", '<string name="day">Day</string>', "calendar.xml")
        self.check("missing", "de", "string/day")
        self.xml("values-de", TITLE + '<string name="day">Tag</string>')
        self.check()
        self.xml("values-de", '<string name="removed">Alt</string>', "old.xml")
        self.check("extra", "de", "string/removed")

    def test_duplicate_names_in_default_and_localized_resources(self):
        self.xml("values", TITLE + TITLE)
        self.check("duplicate", "string/title")
        self.xml("values", TITLE)
        self.xml("values-de", TITLE, "other.xml")
        self.check("duplicate", "de", "string/title")

    def test_brand_and_non_text_resources_need_no_translation(self):
        brand = '<string name="app_name" translatable="false">Lines I Keep</string>'
        self.xml("values", TITLE + brand + '<color name="ink">#000000</color>')
        self.xml("values-night", '<color name="ink">#ffffff</color>')
        self.check()

    def test_indexed_arguments_may_move_but_keep_their_types(self):
        self.xml("values", '<string name="count">%1$d entries in %2$s</string>')
        self.xml("values-de", '<string name="count">In %2$s liegen %1$d Einträge</string>')
        self.check()
        for invalid in ("%1$s %2$d", "%1$d", "%2$s %3$d", "%1$d %2$s %3$s", "%d %s"):
            with self.subTest(invalid=invalid):
                self.xml("values-de", f'<string name="count">{invalid}</string>')
                self.check("placeholder", "de", "string/count")

    def test_percent_literals_and_formatted_growth(self):
        self.xml("values", '<string name="growth">Change %1$+.1f%%</string>'
                 '<string name="full">100%</string>')
        self.xml("values-de", '<string name="growth">%1$+.1f%% Änderung</string>'
                 '<string name="full">Voll</string>')
        self.check()
        for invalid in ("%1$d%%", "%1$+.1f%", "%1$q%%"):
            with self.subTest(invalid=invalid):
                self.xml("values-de", f'<string name="growth">{invalid} Änderung</string>'
                         '<string name="full">100%</string>')
                self.check("placeholder", "string/growth")

    def test_array_size_and_placeholders_are_checked_per_item(self):
        def choices(*items):
            body = "".join(f"<item>{item}</item>" for item in items)
            return f'<string-array name="choices">{body}</string-array>'

        self.xml("values", choices("Name %s", "Count %d"))
        self.xml("values-de", choices("Name %s", "Anzahl %d"))
        self.check()
        self.xml("values-de", choices("Name %s"))
        self.check("de", "string-array/choices", "array items")
        self.xml("values-de", choices("Anzahl %d", "Name %s"))
        self.check("placeholder", "choices")

    def test_german_plural_categories(self):
        self.xml("values", plurals("one", "other"))
        invalid = (("other",), ("one",), ("one", "other", "invalid"), ("one", "other", "one"))
        for quantities in invalid:
            with self.subTest(quantities=quantities):
                self.xml("values-de", plurals(*quantities))
                self.check("plural", "entries")

    def test_other_locales_can_use_different_plural_categories(self):
        self.languages("en", "de", "ru", "pl", "ja")
        for directory in ("values", "values-de"):
            self.xml(directory, plurals("one", "other"))
        forms = plurals("one", "few", "many", "other")
        for directory in ("values-ru", "values-pl"):
            self.xml(directory, forms)
        self.xml("values-ja", plurals("other"))
        self.check()
        self.xml("values-pl", plurals("one", "few", "many"))
        self.check("plural", "entries", "other")
        self.xml("values-pl", forms.replace('quantity="few">%d', 'quantity="few">%s'))
        self.check("placeholder", "pl", "entries")

    def test_region_and_script_qualifiers(self):
        self.languages("en", "de", "pt-BR", "zh-Hans")
        directories = ("values-pt-rBR", "values-b+zh+Hans")
        for directory in directories:
            self.xml(directory, TITLE)
        self.check()
        for directory in directories:
            with self.subTest(directory=directory):
                self.xml(directory, "")
                self.check("missing", "string/title")
                self.xml(directory, TITLE)

    def test_empty_text_is_not_a_translation(self):
        for blank in ("", "  ", '""'):
            with self.subTest(blank=blank):
                self.xml("values-de", f'<string name="title">{blank}</string>')
                self.check("string/title", "empty translation")
        self.xml("values", TITLE + plurals("one", "other"))
        self.xml("values-de", TITLE + plurals("one", "other").replace("%d", " ", 1))
        self.check("plurals/entries", "empty translation one")

    def test_empty_reference_catalog_cannot_pass_silently(self):
        for directory in ("values", "values-de"):
            self.xml(directory, "")
        self.check("no translatable resources")

    def test_bad_xml_identifies_the_file(self):
        self.xml("values-de", '<string name="open">', "broken.xml")
        self.check("broken.xml")

    def test_declared_language_needs_resources(self):
        self.languages("en", "de", "it")
        self.check("it", "missing")

    def test_language_list_ignores_surrounding_whitespace_and_blank_lines(self):
        self.languages("  en", "", "  ", "de  ")
        self.check()

    def test_an_unlisted_language_does_not_change_the_result(self):
        self.xml("values-fr", '<string name="unpublished">Brouillon</string>')
        self.check()

    def test_default_language_comes_from_resource_properties(self):
        self.properties.write_text("unqualifiedResLocale=de\n", encoding="utf-8")
        self.xml("values-en", TITLE)
        self.check()
        self.xml("values-en", "")
        self.check("en", "missing", "string/title")

    def test_invalid_language_lists(self):
        for tags in (("en", "de", "de"), ("de",), ("en", "de_DE"), ("en", "# de"), ()):
            with self.subTest(tags=tags):
                self.languages(*tags)
                self.check("supported-locales.txt")

    def test_missing_language_declaration_or_defaults(self):
        self.locales.unlink()
        self.check("supported-locales.txt")
        self.languages("en", "de")
        for invalid in ("", "unqualifiedResLocale=de_DE", "unqualifiedResLocale=en\nunqualifiedResLocale=de"):
            with self.subTest(invalid=invalid):
                self.properties.write_text(invalid, encoding="utf-8")
                self.check("unqualifiedResLocale")
        self.properties.unlink()
        self.check("resources.properties")


if __name__ == "__main__":
    unittest.main()
