# Testing and building

Run the relevant Gradle tasks from the repository root. See the [app module](../app/build.gradle) for the required SDK and Java versions and the [build guide](../README.md) for instructions on opening the project in Android Studio.

| Check | Command | Coverage |
| --- | --- | --- |
| [Android translations](features/localization.md) | `python3 tools/check_i18n.py` | Compares every enabled catalog with the default. Run `python3 tools/test_check_i18n.py` to test the checker itself. |
| JVM regression tests | `./gradlew :app:testDebugUnitTest` | Covers search logic, draft formats, account sessions, the read cache and networking, among other areas. [Tests](../app/src/test/java/app/linesikeep/android/) |
| Android Lint and debug APK | `./gradlew :app:lintDebug :app:assembleDebug` | Generates the lint report and an installable APK at `app/build/outputs/apk/debug/app-debug.apk`. |
| Instrumented tests | `./gradlew :app:connectedDebugAndroidTest` | Requires a running emulator or a device connected via ADB. Tests editor media history and local photo file handling on Android. [Instrumented tests](../app/src/androidTest/java/app/linesikeep/android/) |

**UI.** Start the changed workflow from its normal entry point. For example, open the editor with the keyboard visible, select some text, apply formatting, continue typing, save and reopen the entry. When changing state handling or permissions, include the relevant scenarios, such as rotation, returning from the system picker or denying the permission.

**Contextual headers.** Check the [first control on each screen](design.md#contextual-headers) in both languages. From a scrolled timeline, reveal the journal shortcuts, switch journals and verify the writing destination. Combine a search term with a person and tag, collapse the other filters and clear the choices while keeping the term. In Media, scroll past a month divider before checking the title. Change journals and check the title and first tile again. Open an untitled entry, change its date and check the editor with the keyboard visible and large text. [Media grid tests](../app/src/test/java/app/linesikeep/android/MediaLibraryGridTest.kt)

**Calendar.** Scroll the strip across December without changing the selection, then tap January. Swipe from January 31 through February to March 31. Test a Sunday week start, adjacent dates, the heading and handle, Today, the editor date and a compact photo preview. With a paginated account, check the last entry of the selected day and exclude adjacent dates from monthly totals. Reopen offline and compare with the available cache. [Calendar tests](../app/src/test/java/app/linesikeep/android/CalendarDatesTest.kt)

**Calendar and timeline.** Swipe across a photo, an empty day and a long list. Verify year boundaries, short pulls, reversal and the date in the editor. Swipe up over the grid and the list, then down from the middle and from the top of a long day. Check short landscape windows. Switch between Compact, Large and Text only on a mixed-media timeline. Check the thumbnail limit, extra count, pin action and persistence after a cold start.

**Languages.** Check the calendar and insights on a narrow phone with large text. Try German and English, system language, a 12-hour clock in German and a 24-hour clock in English. Verify full weekday names and counts of zero, one and two with TalkBack. Pin the compact and wide New entry widgets, switch only the app language, and verify both labels. Reopen an older device diary with a custom journal and compare it with a new one. [Display format tests](../app/src/androidTest/java/app/linesikeep/android/LocalizedFormatsTest.kt) · [Device starter tests](../app/src/androidTest/java/app/linesikeep/android/StarterLanguageTest.kt)

Check the local prompt rotation, the server question, a personal prompt and a custom activity. Switch between On device and Journiv in the prompt browser. Ensure local search terms stay local and the original question ID survives saving. Open Settings → Open-source licenses without a network connection. Check the copyright and warranty information, versioned source URL and full GNU GPLv3 text. Check the Public Suffix List source URL and return to the same position in the list. Search in German for a name stored in English. Change the app language with cached content available. Reopen an entry and verify the writing and linked IDs are unchanged.

**Adaptive layout and toolbar.** Cover phone, short window and tablet sizes. Exercise the bottom bar and navigation rail, reselect Entries after scrolling and check that all journal shortcuts can be restored. Apply a rarely used format repeatedly, close the editor and verify its next position. A long press shows the label. With the IME open choose a source, switch tabs, insert media, undo, redo and type at the same caret. [Layout tests](../app/src/test/java/app/linesikeep/android/JournalLayoutTest.kt) · [Format ranking](../app/src/test/java/app/linesikeep/android/FormatUsageTest.kt)

**Expressive interactions.** Run the [interaction regressions](../app/src/test/java/app/linesikeep/android/ExpressiveInteractionTest.kt) and [on-device contrast checks](../app/src/androidTest/java/app/linesikeep/android/PaletteContrastTest.kt). Check a day with enough entries to scroll past the month, then reselect Calendar. Remove a single search chip, inspect the next request and test a zero-result suggestion. Select a different journal while typing, indent and check off an item, format a selection and reopen the saved data. Check both panes after changing the window size. Confirm that undoing a local removal preserves the original item and that a waiting submission still cancels immediately. Test with animations disabled and enlarged fonts.

**Data.** Use the device diary to check interactions and appearance. Server behavior such as revision conflicts, pagination cursors, uploads and Immich integration requires a suitable test instance or controlled responses. When comparing behavior with Journiv, report whether you tested against a real server, used test data or exercised only the local app. The [roadmap](../ROADMAP.md) records previous verification results.

**Release artifacts.** Follow the [release checks](releases/signing.md) for the application ID, English and German labels, launcher, signature and installed data. Test updates over the previous signed release in place. The debug build uses its own package and disposable key.

**Backup destinations.** Run the [provider and migration checks](features/backup-management.md#checks) and the [WebDAV folder checks](verification/webdav-files.md). Verify the listed files from an independent client. Test changing an app password separately from changing the backup password.

**Device data.** Follow the [restore and export checks](features/backups.md#verification) on a separate installation. Check app storage before and after the upgrade, including a photo whose original is unavailable.

**First launch.** Start with a fresh installation. Try both choices, Back from sign-in, a rejected password, process death, an offline restart and the write widget. Check a large font and a dark theme. Sign in with an isolated account and check the timeline on restart. Signing out must reopen the device diary without showing setup again.

**Quality checks.** Run `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease :app:lintDebug :app:lintRelease :checkReleaseCredits` and then `python3 tools/check_lint.py` and `python3 tools/check_distribution.py app/build/outputs/apk/release/app-release-unsigned.apk`. The [GitHub workflow](../.github/workflows/android.yml) runs these checks without signing secrets. For releases, it also downloads the published files and compares the tag, version, checksum and certificate. Device tests are run locally with `:app:connectedDebugAndroidTest`. [Release regressions](../app/src/androidTest/java/app/linesikeep/android/ReleaseRegressionTest.kt) cover both languages, the Android 8 image decoder and the development package.

## Local server access when targeting Android 17

The app targets API 37. [Transport tests](../app/src/test/java/app/linesikeep/android/JournalTransportTest.kt) cover direct addresses, split DNS, mDNS gating and loopback. [Device tests](../app/src/androidTest/java/app/linesikeep/android/LocalNetworkDeviceTest.kt) exercise cleartext policy, public and mixed answers and the two consent checks. Also exercise the following on Android 17 with a manually configured server. Android treats direct local network access and cleartext HTTP as separate decisions. [Android local network permission](https://developer.android.com/privacy-and-security/local-network-permission)

- Upgrade from the previous release with a saved LAN address, a cached timeline, a private draft and an entry waiting to send. Check permission state before and after the update. Verify that only the queued entry is sent after granting access.
- Disable mobile data and use the emulator’s Wi-Fi connection and the host alias `10.0.2.2` for an HTTP fixture. Using `127.0.0.1` on the device would only test same-device loopback. Check the original Host header and port in the server log. Repeat sign-in on an older Android version.
- On a fresh install, connect to a LAN server by IP and by local hostname. Check the permission explanation, grant access and sign in. Repeat for local HTTPS and for explicitly confirmed local HTTP.
- Deny access, return to settings, grant it and retry in the same account. Verify a useful error and that local drafts and queued attachments survive.
- Revoke access after signing in. Check timeline refresh, preview loading and a queued upload. Restore access and verify that the pending entry reaches the server exactly once.
- Switch between home Wi-Fi and cellular. A public HTTPS server should still work without LAN access. A LAN-only server should resume when reachable. Keep the existing public HTTP and redirect rejection tests.

## Wi-Fi address switching

- Upgrade a LAN-only installation with a cached timeline and a draft. Open Settings → Server addresses, enable switching and verify that the existing HTTP address is prefilled as internal. Add the external HTTPS address. Save and reopen the same draft.
- At sign-in, test a current Wi-Fi name, manual entry and a different network. Check permission denial, location services off, a case mismatch, switching to cellular and returning to Wi-Fi. Verify the selected destination using both the account card and server logs. Test rotation and a cold start.
- With switching disabled, confirm that only the external address remains. Verify that a different account does not inherit the rule. Run [routing tests](../app/src/test/java/app/linesikeep/android/ServerAddressesTest.kt) and [encrypted session tests](../app/src/androidTest/java/app/linesikeep/android/OutboxDeviceTest.kt).

## Device diary and interrupted delivery

- Run [DeviceDiaryTest](../app/src/androidTest/java/app/linesikeep/android/DeviceDiaryTest.kt) and [OutboxDeviceTest](../app/src/androidTest/java/app/linesikeep/android/OutboxDeviceTest.kt). Check a fresh installation and an in-place upgrade with saved entries, untouched examples and a private draft.
- Against an isolated Journiv account, defer the offer and check that no device content reached the server. Confirm in Settings. Drop a successful POST response and resume. Compare API records, attachment bytes and entry counts. Reconnect and verify that the same entries are skipped. Sign out and check the originals.
- Reproduce a dropped moments read with [EarlyCloseTest](../app/src/test/java/app/linesikeep/android/EarlyCloseTest.kt). On the emulator queue a save offline, background the app and kill the idle process without force-stopping it. Restore connectivity and check server-side delivery before reopening. Check for a stale offline banner on return.
