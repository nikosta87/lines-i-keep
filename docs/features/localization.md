# Android localization

Lines I Keep uses Android string resources. English is the default in [values](../../app/src/main/res/values/), as declared by [resources.properties](../../app/src/main/res/resources.properties). German lives in [values-de](../../app/src/main/res/values-de/). The [supported language list](../../app/supported-locales.txt) drives both the system language settings and the in-app picker on Android 8–12.

## Editing text

Use the same resource type and key in every language. Write whole sentences and use numbered formatter arguments so translators can change word order. For example, a source string containing `%1$d` and `%2$s` can put `%2$s` first in another language. Preserve each index and conversion. Use `%%` for a literal percent in formatted text.

Use Android plurals for quantities. Select the form using the count that controls the noun. Supply that count as a formatting argument as well when the translation displays it. The [weekday descriptions](../../app/src/main/res/values/i18n_calendar.xml) use the second argument as the count. Keep ordered string arrays aligned by position.

Use [localized display formats](../../app/src/main/java/app/linesikeep/android/LocalizedFormats.kt) for dates and clocks. Keep storage keys, IDs, wire formats, user writing and server questions intact. See [settings and starter names](library-and-settings.md#writing-prompts-and-starter-names).

## Adding a language

1. Translate the default catalog into the matching Android resource directory. Omit resources marked `translatable="false"`. Keep the app name unchanged.
2. Add one canonical language tag per line in [supported-locales.txt](../../app/supported-locales.txt). Use a language, optional script and optional region. For example, `pt-BR` uses `values-pt-rBR` and `zh-Hant` uses `values-b+zh+Hant`. The [build](../../app/build.gradle) converts the tags to Android resource qualifiers.
3. Run the checks below. Build the APK and confirm the language appears in both pickers. Verify regional calendar labels, 12- and 24-hour settings, widget text, TalkBack, narrow views and large text. Check right-to-left layouts when appropriate.
4. Have a speaker review the wording and test a language switch with a draft open. Verify the draft, saved writing and linked IDs are unchanged.

## Local checks

Run these commands from the repository root with Python 3.9 or later. They use the standard library and read only local files.

```sh
python3 tools/test_check_i18n.py
python3 tools/check_i18n.py
```

The [checker](../../tools/check_i18n.py) compares strings, string arrays and plurals across complete enabled catalogs. It reports missing, duplicate or unexpected keys, empty translations, invalid plural categories and incompatible formatter arguments. It requires `other` everywhere and `one` in English and German. Extra language-specific forms may use a compatible source form. Night-mode and API-specific overlays do not count as complete translations.

[GitHub Actions](../../.github/workflows/android.yml) runs the [checker tests](../../tools/test_check_i18n.py) and the catalog check before Android compilation. Keep [Android lint and device checks](../verification.md) for additional plural rules, packaging, text layout and real language switching. Matching keys alone cannot establish translation quality.
