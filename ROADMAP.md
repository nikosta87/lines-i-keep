# Lines I Keep roadmap

Lines I Keep is a standalone Android diary. Core writing, local storage, reading and recovery must work without a server account. The optional Journiv integration follows the [reviewed upstream revision](https://github.com/journiv/journiv-app/tree/c5ea6b171db2b9cc5f97c353766adea5801f43d2).

The [production channel](docs/releases/maintenance.md#production-channel) publishes stable releases. Maintainer beta testing happens privately. A merged candidate remains unreleased until the maintainer approves publication.

## Backup and restore · 2.1.3 candidate

**Implemented for review, unreleased.** In [2.1.2](https://github.com/nikosta87/lines-i-keep/releases/tag/v2.1.2), signing in hides device backups and pauses the weekly job. The next version keeps [Backup and restore](docs/features/backups.md) available in both workspaces.

### Implemented behavior

1. [x] [Settings](app/src/main/java/app/linesikeep/android/BackupManager.kt) separates the device diary from selected account journals. The existing server ZIP remains under Data transfer.
2. [x] A device backup works while signed in. It includes local attachments and optionally private device drafts. Account shelves, pending sends, cached records and credentials stay out.
3. [x] [Journiv backup](docs/features/journiv-backup.md) reads saved entries from selected active journals and optionally downloads originals. Missing and linked media are reported separately. A server ZIP can include private drafts and account information even with a journal filter.
4. [x] [Backup plans](app/src/main/java/app/linesikeep/android/BackupSchedule.kt) keep the existing device plan across sign-in and restart. A separate account plan requires explicit consent and pauses for other logins.
5. [x] [Device recovery](app/src/main/java/app/linesikeep/android/DiaryRestore.kt) authenticates old and new `LIK-backup-1` archives. Review additions and conflicts before confirming. Revalidate the file and conflict decisions before committing. Keep current entries and drafts without signing in or uploading.
6. [x] Settings shows the time and destination of the last complete copy per source. A failed or partial attempt preserves that result. A document provider write still needs a separate cloud sync check.

### Backup management · implemented for review

- [x] [Manage destinations](docs/features/backup-management.md) separately from plans. Test, edit and remove saved folders. Reuse an app password or replace it for linked plans. Migrate existing weekly jobs without losing their keys or grants.
- [x] [Register providers](app/src/main/java/app/linesikeep/android/BackupProviders.kt) with supported actions, setup and storage operations. Initial options are Nextcloud, Android folders and HTTPS WebDAV.
- [x] Scan a Nextcloud app-password QR code locally or enter credentials manually. Confirm the login and server before applying a scan. [Suggest the WebDAV URL](docs/features/backup-management.md#destinations) and preserve custom folders.
- [x] Configure one plan per source. Back up manually, daily, weekly or every 30 days. Show the previous complete copy and earliest next scheduled run when available. Change the backup password for future files.
- [x] [Browse the selected folder](docs/features/backup-management.md#files-in-a-folder) for direct `.lik` files, including files created elsewhere. Filter by name, verify, review a restore, download ciphertext or confirm deletion where supported.

### Folder selection · implemented for review

- [x] [Choose a folder](docs/features/backup-management.md#choosing-a-folder) when adding or editing a destination. Android opens the system document picker. Nextcloud and WebDAV use a shared folder browser. Generic WebDAV also offers the browser for one-time actions.
- [x] Start at the current folder. Allow navigation within the Nextcloud files root or the configured WebDAV base. Reuse credentials for a validated choice and retain manual entry. Preserve the existing plan and earlier files.
- **JVM and providers.** All 193 JVM tests passed, including folder navigation, encoded paths, credential boundaries and [directory listing checks](docs/verification/webdav-files.md#choosing-a-folder). Isolated WsgiDAV and rclone tests exercised read-only folder queries.
- **Simulated Android.** An isolated Robolectric API 36 harness with a substitute key provider and a TLS fixture tested Nextcloud setup without typing the DAV path, editing saved targets in German and English, cancellation, nested folders and navigating up from a missing folder. The Android picker check used a simulated document result. Running a migrated weekly plan manually sent a single encrypted copy to the new folder. The old selection failed before sending a request. The original backup password still opened the new copy.
- [ ] Repeat on a physical Android device with a live Nextcloud account, a restricted WebDAV share and a cloud document provider. Confirm the next scheduled copy lands in the newly selected folder.

### Backup management checks · 14 December 2026

- **JVM.** All 180 tests passed. They cover provider permissions, URL and QR handling, stale jobs and picker requests. Debug, unsigned release and Android test APKs built. Distribution verification checked 15 notices. Lint passed with an update advisory for the test dependency `org.json` in both variants.
- **Simulated Android.** An isolated Robolectric API 36 harness exercised encrypted catalog migration, interruption recovery, failed and successful login changes, backup key rotation and manual runs. English and narrow German dark-mode screens showed a file from another device using two HTTPS folder probes and no file download. Additional checks covered filtering, a byte-for-byte download, password verification, plan creation, a second upload with a new filename and restore preview after simulated lock teardown during file selection. These checks used synthetic data, a substitute key provider and a test TLS endpoint. Simulated Camera2 checks on API 36 and 37 covered invalid codes, retry, denial, pause and successful scanning.
- **Isolated providers.** A simulated Android document provider exercised folder operations. Loopback [WsgiDAV and rclone checks](docs/verification/webdav-files.md#local-compatibility-checks) covered encrypted file transfers, listings and deletion. A concurrent change can still race deletion on providers that ignore conditional requests.

### Earlier backup candidate checks · 14 December 2026

- **JVM.** All 150 unit tests passed, including ownership, legacy scope, incomplete copies, signed originals, cursor handling and stale journal counts. Debug, unsigned release and Android test APKs built. Lint found no errors. Both variants reported an available update for the test dependency `org.json`. Release credits and packaged notices passed verification.
- **Simulated Android.** An isolated Robolectric API 36 harness reproduced the hidden settings group on the previous checkout. It verified the new controls locally and under simulated online and cached sessions in English and German, including a narrow dark screen. It also checked draft opt-in, preview gating, separate histories, registration recovery, a damaged schedule, draft replay, changed files and conflicts, failed commits and saving from an older editor. These temporary checks used a substitute key provider. They did not run the Android instrumentation suite or the unrelated PDF assertion.
- **Compatibility.** A separate Robolectric process running the [2.1.2 source](https://github.com/nikosta87/lines-i-keep/tree/v2.1.2) wrote a device archive. The candidate restored the formatted entry, date, time zone, private draft and shared photo into a fresh store. Reopening preserved the original photo bytes. A second restore added nothing.
- **Isolated Journiv.** With the reviewed server revision and disposable accounts, one selected journal restored offline with formatted writing, date, time zone and the original photo. A second restore added nothing. A separate test excluded a draft despite a stale server count. Changing accounts after staging but before delivery stopped the copy with zero upload requests. See [server evidence and limits](docs/features/journiv-backup.md#verification).

### Acceptance checks still open

- [ ] Run the [device tests](docs/features/backups.md#verification) across supported Android versions. Restore a real 2.1.2 file and a new file offline on a second installation with a distinct Keystore. Check the draft shelf and attachments after process death. Repeat with large text and TalkBack.
- [ ] Verify actual periodic runs across reboot, sign-in, sign-out, account switches and restricted battery use. Exercise low storage, revoked access, interrupted transfers and a shared folder. Retrieve the last good copy independently.
- [ ] Check the camera, app-password renewal, filename filtering and encrypted download on a physical device. Return from the file picker with Journal lock enabled. Test a read-only share, a changed file and a revoked login.
- [ ] Test live storage providers and linked Immich media with dedicated test accounts. Keep provider receipts, remote delivery and verified recovery separate.

## Local Trash · implemented for review

- [x] [Move a device moment to Trash](docs/domain/local-trash.md) from the reader. Undo the move immediately or restore it in Settings. Permanent deletion still requires confirmation. Nothing expires automatically.
- [x] Preserve the original journal, ID, pin, date and attachments. Protect active edits, transfers and shared media. Keep removed rows out of new copies and skip them when merging an older backup.
- **Verification.** All 202 JVM tests passed. Debug and Android test APKs built. An isolated Robolectric API 36 harness with a substitute key provider exercised the six Trash storage cases and the German and English Undo, restore, cancel and permanent deletion flows.
- [ ] Check a signed upgrade, two windows, process death, large text and TalkBack on physical devices. Verify a real Journiv transfer after restoring an already copied entry.

## Backup reminders · implemented for review

- [x] Opt in to [backup reminders](docs/features/backup-reminders.md) in Settings after a complete encrypted backup. Keep the device diary separate from each signed-in account. Preserve the selected journals, attachment and draft requirements.
- [x] Show an in-app reminder under the Entries shortcuts after 14 days. Open backup settings or postpone for seven days. A matching copy clears the postponement. A narrower copy, failure or incomplete transfer cannot reset the matching date.
- **Verification.** All 206 JVM tests passed. A Robolectric API 36 harness with a substitute key provider exercised the six reminder storage cases, German and English controls, resuming after backgrounding, postponing and opening backups. A migrated weekly plan sent an encrypted copy to a local TLS fixture and reset a matching reminder.
- [ ] Check the lock screen, large text, TalkBack and real scheduled transfers on a physical device. Test a provider failure and recovery under Android battery restrictions.

## Internationalization · implemented for review

- [x] Keep English and German enabled through [one language list](app/supported-locales.txt). Preserve regional selections, existing diary titles and custom labels. The New entry widget follows the app language.
- [x] Use [localized calendar and clock formats](app/src/main/java/app/linesikeep/android/LocalizedFormats.kt) in the calendar, reader, editor, backup screens and transfer history. Preserve account clock overrides and device time zones. Give weekdays and counts full accessibility labels.
- **Verification.** All 210 JVM tests passed. An isolated Robolectric API 36 harness with a substitute key provider exercised the German and English calendar and insight labels, widgets in a host with another language, starter titles, plural forms, daylight saving changes and transfer times. A separate Android resource build verified regional and script tags using temporary fixtures.
- [ ] Try a physical launcher, large text, narrow calendar columns and TalkBack on Android 8–12 and 13 or later. Switch languages while a draft is open and verify the writing and its linked IDs after reopening.

### Translation checks · implemented for review

- [x] [Check enabled Android translations](docs/features/localization.md) before the Android build on GitHub. Compare keys, array items, plural forms and formatter arguments. Keep Android lint for platform-specific rules.
- **Verification.** All 18 checker tests passed, including incomplete catalogs, invalid language tags, empty text, reordered placeholders and different plural rules. The current English and German catalogs match across 1,271 translatable resources each.
- [ ] Before enabling another language, review the translation with a native speaker and check layout, accessibility and script direction. Community translation hosting remains a separate decision.

## Android 2.1.2 · Released 14 December 2026

[Published release](https://github.com/nikosta87/lines-i-keep/releases/tag/v2.1.2) · [Android checks](https://github.com/nikosta87/lines-i-keep/actions/runs/49186331859) · [CodeQL](https://github.com/nikosta87/lines-i-keep/actions/runs/49186351092) · [Release verification](https://github.com/nikosta87/lines-i-keep/actions/runs/49187202390)

- The project uses [GNU GPL version 3 only](LICENSE). The license browser provides the license, warranty notice and version-specific source location. The [runtime source guide](docs/licenses/runtime-sources.md) lists the published source archives and SHA-256 values for the 96 release coordinates. JSR 305 annotations are compile-only.
- Release verification compares the source ZIP with the files in the release checkout. The 2.1.2 workflow included a source ZIP with manually requested test APKs.
- The [release notes](docs/releases/2.1.2.md) cover 128 local writing prompts, the Ink blue theme, six icon groups, offline notices, media protection and backups. Standard and personal questions received from Journiv now keep their original wording.
- The [third-party review](docs/licenses/README.md) records font, vector, sample photo and runtime sources. The build checks dependency changes, notice copies and the compiled Public Suffix List against its corresponding source.
- 139 JVM tests and 39 instrumented tests per emulator passed on Android 10, 16 and 17. HTTPS WebDAV checks used a local TLS fixture. The catalog checks use synthetic server responses. No live personal server or cloud storage account is required for these tests.
- In the previous test cycle, a signed in-place upgrade from 2.1.0 to 2.1.1 on Android 17 preserved the installation identity, title, earlier question, response and attached photo in a draft after the original photo was moved. Saving and reopening after a cold launch succeeded. Android 10 displayed the Apache and Public Suffix List notices offline. Android 17 showed the German daily prompt in dark Ink blue and kept the existing entry in English.
- [Backup and restore](docs/features/backups.md) covers the device diary, encrypted media and optional private drafts. Targets include Android document providers and HTTPS WebDAV. Weekly backups are opt-in. The previous candidate completed an offline transfer between Android 17 and 16 and a scheduled local backup with simulated clock advancement.

## Further verification and product ideas

- Check Google Drive and Nextcloud on physical devices, including background jobs with restricted battery use, revoked grants and full storage. Validate the server integration with a dedicated test account.
- The [device backup review](docs/features/backup-review.md) covers archive parsing and key handling. All 141 JVM tests passed. An external cryptography review remains open. Keep the third-party inventory current with every dependency or asset change.
- Keep OIDC sign-in as a separate, deferred project.
