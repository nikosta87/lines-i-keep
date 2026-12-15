# Lines I Keep roadmap

Lines I Keep is a standalone Android diary. Core writing, local storage, reading and recovery must work without a server account. The optional Journiv integration follows the [reviewed upstream revision](https://github.com/journiv/journiv-app/tree/c5ea6b171db2b9cc5f97c353766adea5801f43d2).

## Backup and restore · 2.1.3 candidate

**Implemented for review, unreleased.** In [2.1.2](https://github.com/nikosta87/lines-i-keep/releases/tag/v2.1.2), signing in hides device backups and pauses the weekly job. The next version keeps [Backup and restore](docs/features/backups.md) available in both workspaces.

### Implemented behavior

1. [x] [Settings](app/src/main/java/app/linesikeep/android/BackupActions.kt) separates the device diary from selected account journals. The existing server ZIP remains under Data transfer.
2. [x] A device backup works while signed in. It includes local attachments and optionally private device drafts. Account shelves, pending sends, cached records and credentials stay out.
3. [x] [Journiv backup](docs/features/journiv-backup.md) reads saved entries from selected active journals and optionally downloads originals. Missing and linked media are reported separately. A server ZIP can include private drafts and account information even with a journal filter.
4. [x] [Weekly backups](app/src/main/java/app/linesikeep/android/BackupSchedule.kt) keep the existing device plan across sign-in and restart. A separate account plan requires explicit consent and pauses for other logins.
5. [x] [Device recovery](app/src/main/java/app/linesikeep/android/DiaryRestore.kt) authenticates old and new `LIK-backup-1` archives. Review additions and conflicts before confirming. Revalidate the file and conflict decisions before committing. Keep current entries and drafts without signing in or uploading.
6. [x] Settings shows the time and destination of the last complete copy per source. A failed or partial attempt preserves that result. A document provider write still needs a separate cloud sync check.

### Verification · 14 December 2026

- **JVM.** All 150 unit tests passed, including ownership, legacy scope, incomplete copies, signed originals, cursor handling and stale journal counts. Debug, unsigned release and Android test APKs built. Lint found no errors. Both variants reported an available update for the test dependency `org.json`. Release credits and packaged notices passed verification.
- **Simulated Android.** An isolated Robolectric API 36 harness reproduced the hidden settings group on the previous checkout. It verified the new controls locally and under simulated online and cached sessions in English and German, including a narrow dark screen. It also checked draft opt-in, preview gating, separate histories, registration recovery, a damaged schedule, draft replay, changed files and conflicts, failed commits and saving from an older editor. These temporary checks used a substitute key provider. They did not run the Android instrumentation suite or the unrelated PDF assertion.
- **Compatibility.** A separate Robolectric process running the [2.1.2 source](https://github.com/nikosta87/lines-i-keep/tree/v2.1.2) wrote a device archive. The candidate restored the formatted entry, date, time zone, private draft and shared photo into a fresh store. Reopening preserved the original photo bytes. A second restore added nothing.
- **Isolated Journiv.** With the reviewed server revision and disposable accounts, one selected journal restored offline with formatted writing, date, time zone and the original photo. A second restore added nothing. A separate test excluded a draft despite a stale server count. Changing accounts after staging but before delivery stopped the copy with zero upload requests. See [server evidence and limits](docs/features/journiv-backup.md#verification).

### Acceptance checks still open

- [ ] Run the [device tests](docs/features/backups.md#verification) across supported Android versions. Restore a real 2.1.2 file and a new file offline on a second installation with a distinct Keystore. Check the draft shelf and attachments after process death. Repeat with large text and TalkBack.
- [ ] Verify actual weekly runs across reboot, sign-in, sign-out, account switches and restricted battery use. Exercise low storage, revoked access, interrupted transfers and a shared folder. Retrieve the last good copy independently.
- [ ] Test live storage providers and linked Immich media with dedicated test accounts. Keep provider receipts, remote delivery and verified recovery separate.

## Android 2.1.2 · Released 14 December 2026

[Published release](https://github.com/nikosta87/lines-i-keep/releases/tag/v2.1.2) · [Android checks](https://github.com/nikosta87/lines-i-keep/actions/runs/49186331859) · [CodeQL](https://github.com/nikosta87/lines-i-keep/actions/runs/49186351092) · [Release verification](https://github.com/nikosta87/lines-i-keep/actions/runs/49187202390)

- The project uses [GNU GPL version 3 only](LICENSE). The license browser provides the license, warranty notice and version-specific source location. The [runtime source guide](docs/licenses/runtime-sources.md) lists the published source archives and SHA-256 values for the 96 release coordinates. JSR 305 annotations are compile-only.
- Release verification compares the source ZIP with the files in the release checkout. Manually requested test APKs include a source ZIP.
- The [release notes](docs/releases/2.1.2.md) cover 128 local writing prompts, the Ink blue theme, six icon groups, offline notices, media protection and backups. Standard and personal questions received from Journiv now keep their original wording.
- The [third-party review](docs/licenses/README.md) records font, vector, sample photo and runtime sources. The build checks dependency changes, notice copies and the compiled Public Suffix List against its corresponding source.
- 139 JVM tests and 39 instrumented tests per emulator passed on Android 10, 16 and 17. HTTPS WebDAV checks used a local TLS fixture. The catalog checks use synthetic server responses. No live personal server or cloud storage account is required for these tests.
- In the previous test cycle, a signed in-place upgrade from 2.1.0 to 2.1.1 on Android 17 preserved the installation identity, title, earlier question, response and attached photo in a draft after the original photo was moved. Saving and reopening after a cold launch succeeded. Android 10 displayed the Apache and Public Suffix List notices offline. Android 17 showed the German daily prompt in dark Ink blue and kept the existing entry in English.
- [Backup and restore](docs/features/backups.md) covers the device diary, encrypted media and optional private drafts. Targets include Android document providers and HTTPS WebDAV. Weekly backups are opt-in. The previous candidate completed an offline transfer between Android 17 and 16 and a scheduled local backup with simulated clock advancement.

## Further verification and product ideas

- Check Google Drive and Nextcloud on physical devices, including background jobs with restricted battery use, revoked grants and full storage. Validate the server integration with a dedicated test account.
- Arrange an independent review of backup parsing and key handling. Keep the third-party inventory current with every dependency or asset change.
- Evaluate a local trash folder with undo and backup-age reminders.
- Keep OIDC sign-in as a separate, deferred project.
