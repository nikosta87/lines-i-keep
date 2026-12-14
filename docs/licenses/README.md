# Source and distribution notices

[GNU GPL version 3 only](../../LICENSE) (`GPL-3.0-only`) covers the original project contributions to the extent their authors can grant those rights. The application is distributed under GPLv3. See [the corresponding source downloads](runtime-sources.md) and the [distribution checklist](../releases/maintenance.md). See the [project notice](../../NOTICE). Third-party work keeps its own terms. **Settings → Open-source licenses** provides offline copies of the notices for the app. A user keeps their rights in their diary, recordings, attachments and backups.

## Original work and interoperability

- The Android implementation, the eight local writing themes in [English](../../app/src/main/res/values/writing_questions.xml) and [German](../../app/src/main/res/values-de/writing_questions.xml), and the [Ink blue color roles](../../app/src/main/java/app/linesikeep/android/JournalPalette.kt) were developed for this project with OpenAI Codex. The project owner directed design and testing. The layout references informed the design. No Stitch HTML, hosted photos, Journiv question index or prebuilt web client ships with this version.
- [Journal icon keys](../../app/src/main/java/app/linesikeep/android/JournalIconCatalog.kt), starter-name matching and server fields support interoperability. The optional connection retrieves server prompts from the user's own instance. Server content stays subject to its own terms. [Journiv licensing](https://github.com/journiv/journiv-app/blob/c5ea6b171db2b9cc5f97c353766adea5801f43d2/LICENSE.md).
- The folded page, three lines and bookmark are project artwork. The source [SVG](../lines-i-keep.svg) and [launcher vectors](../../app/src/main/res/drawable/) can be used under the project license. The license grants no general trademark rights. A fork may describe its origin. Choose distinct branding for a modified distribution so readers can identify its publisher. Journiv and Immich are independent projects.
- The [screenshots](../screenshots/) show sample data on Android. System UI belongs to its respective owners. The [test image](../../app/src/androidTest/assets/demo_coffee.jpg) and screenshots use a photograph by Rachel Michetti, courtesy of Pikolo Espresso Bar, from [scikit-image](https://scikit-image.org/docs/0.23.x/api/skimage.data.html#skimage.data.coffee). [CC0](https://creativecommons.org/publicdomain/zero/1.0/) · [Credit](../../app/src/androidTest/assets/demo_coffee.txt). Keep this fixture in the test package.

## Fonts, vectors and colors

- [Inter](https://github.com/google/fonts/tree/main/ofl/inter) and [Newsreader](https://github.com/google/fonts/tree/main/ofl/newsreader), upright and italic, are bundled as unmodified fonts under SIL OFL 1.1. Preserve [Inter's notice](../../app/src/main/assets/licenses/inter_OFL.txt) and [Newsreader's notice](../../app/src/main/assets/licenses/newsreader_OFL.txt).
- All 42 journal symbols, ten editor icons, the microphone and the play symbol come from [lucide-static 0.577.0](https://www.npmjs.com/package/lucide-static/v/0.577.0). Each XML header names the SVG. The [converter](../../tools/import_icons.py) checks the source archive SHA-512 before translating the SVG primitives to Android paths. Keep the [ISC and Feather MIT notices](../../app/src/main/assets/licenses/lucide.txt). To reproduce the vectors from the repository root, run

```sh
curl -fsSL https://registry.npmjs.org/lucide-static/-/lucide-static-0.577.0.tgz -o /tmp/lucide-static-0.577.0.tgz
python3 tools/import_icons.py /tmp/lucide-static-0.577.0.tgz
git diff --exit-code -- app/src/main/res/drawable app/src/main/assets/licenses/lucide.txt
```

- The 22 interoperable mood swatches correspond to the [Tailwind CSS v3.4.17 palette at shade 500](https://github.com/tailwindlabs/tailwindcss/blob/v3.4.17/src/public/colors.js). Retain the [MIT notice](../../app/src/main/assets/licenses/Tailwind-MIT.txt).

## Runtime packages

The [Apache 2.0 text](../../app/src/main/assets/licenses/Apache-2.0.txt) applies to relevant dependencies. [Apache explains how Apache 2.0 code may be included in GPLv3 software](https://www.apache.org/licenses/GPL-compatibility.html). The [component list](../../app/src/main/assets/licenses/Components.txt) records the release classpath. Preserve applicable Apache 2.0 notices. Account for embedded software when reviewing a dependency upgrade.

| Package | Additional material |
| --- | --- |
| Tink Android | [Repackaged Protocol Buffers](https://github.com/tink-crypto/tink-java/blob/v1.24.0/MODULE.bazel) · [BSD-3-Clause notice](../../app/src/main/assets/licenses/Protobuf-33.6.txt) |
| ZXing Core | [Barcode4J notice](../../app/src/main/assets/licenses/ZXing-Barcode4J.txt) from [ZXing 3.5.4](https://github.com/zxing/zxing/blob/f651b0a0375676e47144f73397dddff8868b0e4c/NOTICE#L1-L11) |
| OkHttp | [Compiled Public Suffix List source](public_suffix_list.dat) · [Version and source URL](../../app/src/main/assets/licenses/OkHttp-PSL.txt) · [Mozilla Public License 2.0](../../app/src/main/assets/licenses/MPL-2.0.txt) |
| OkHttp | [IDNA mapping data](https://github.com/lysine-dev/okhttp/blob/be5151ac3b63d3db405b9dbb62632c36cc6a657e/okhttp-idna-mapping-table/src/main/resources/okhttp3/internal/idna/IdnaMappingTable.txt) · [Unicode license](../../app/src/main/assets/licenses/Unicode-3.0.txt) |
| Kotlin | [Kotlin license inventory](https://github.com/JetBrains/kotlin/blob/v2.3.21/license/README.md) · [ThreeTenBP](../../app/src/main/assets/licenses/Kotlin-ThreeTenBP.txt) · [Boost](../../app/src/main/assets/licenses/Kotlin-Boost.txt) |

The QR scanner uses [ZXing Core](https://github.com/zxing/zxing/blob/f651b0a0375676e47144f73397dddff8868b0e4c/core/pom.xml) under Apache 2.0. Its JAR includes Barcode4J code in the encoders. Keep the applicable section of the upstream NOTICE even though the Maven JAR omits it. JCommander and jai-imageio belong to the separate [Java SE module](https://github.com/zxing/zxing/blob/f651b0a0375676e47144f73397dddff8868b0e4c/javase/pom.xml), which the app does not ship.

Tink uses JSR 305 for annotation metadata. The build declares JSR 305 as compile-only and excludes its classes from the app. Four concurrency annotations in the [3.0.2 source](https://repo.maven.apache.org/maven2/com/google/code/findbugs/jsr305/3.0.2/jsr305-3.0.2-sources.jar) carry a separate [Brian Goetz attribution](JCIP.txt) under CC BY 2.5. Review the terms before packaging this dependency.

The Gradle wrapper keeps its original script headers and the JAR license. The [Gradle notice](Gradle-NOTICE.txt) describes the full distribution. The full Gradle distribution, CI actions and test dependencies are separate from the release APK. Review the [build configuration](../../app/build.gradle) if distributing test binaries.

## Changing a dependency

Run `./gradlew :checkReleaseCredits :app:assembleRelease` and `python3 tools/check_distribution.py app/build/outputs/apk/release/app-release-unsigned.apk`. Review newly added or changed packages, including their source headers and embedded code. Update the [download links and hashes](runtime-sources.md), inventory, relevant texts and the [license browser](../../app/src/main/java/app/linesikeep/android/LicenseBrowser.kt) together. The checker verifies the exact source for the compiled suffix list. For a new list, refresh its source, URL, revision and hash in the same change. Never replace the list with the current live data without comparing it to the shipped APK.
