# Lines I Keep roadmap

Lines I Keep is a standalone Android diary. Core writing, local storage, reading and recovery must work without a server account. The optional Journiv integration follows the [reviewed upstream revision](https://github.com/journiv/journiv-app/tree/c5ea6b171db2b9cc5f97c353766adea5801f43d2).

## Next milestone · Backup and restore

**Proposed for 2.1.3. Planning only.** A writer who connects to Journiv loses the backup entry in Settings. They should be able to answer three questions without signing out. What will be saved? When did it last succeed? Can I recover it on a new phone without a server?

**Shipped behavior in [2.1.2](https://github.com/nikosta87/lines-i-keep/releases/tag/v2.1.2).** Device mode offers encrypted backups. A Journiv session hides those controls and pauses the weekly job, even when the network is offline. **Settings → Data transfer → Export** can request a server archive with media. The device restore reader cannot open that ZIP. See the [current backup contract](docs/features/backups.md).

### Planned work

1. [ ] **One place in Settings.** Show **Backup and restore** in both modes. Label the device diary and the connected account separately. Keep the existing server export reachable and explain which files can be restored locally.
2. [ ] **Device backup while signed in.** Back up the device journals, entries and attachments without switching sessions. Include private device drafts only on request. Exclude account drafts, pending sends, credentials and cached server entries.
3. [ ] **Journiv backup with media.** Let the user explicitly select server content and attachments for an encrypted backup. Verify the supported export format and how to obtain media before choosing a conversion strategy. Report skipped files and linked media. A partial cache or a link alone cannot satisfy an offline restore.
4. [ ] **Automatic backups.** Keep an opted-in device schedule running across sign-in, sign-out and process restarts. Keep the selected folder or HTTPS WebDAV destination. A server schedule needs separate consent, a specific account and a valid session. Never silently expand an existing device schedule to include server data.
5. [ ] **Recover to a device diary.** Offer an offline local destination for supported backups from either source. Preview the scope and conflicts. Keep existing entries and drafts, avoid duplicates on repeat restore and never trigger a sign-in or upload. Preserve compatibility with `LIK-backup-1`.
6. [ ] **Show the last successful backup per source.** Show destination, time and the next useful action for an incomplete, paused or failed attempt. Keep the previous good copy and its timestamp. Distinguish a completed file write from confirmed cloud delivery.

### First step after implementation is requested

Reproduce the missing row with a device diary and a separate test account. Start with a regression test for ownership. [BackupActions](app/src/main/java/app/linesikeep/android/BackupActions.kt) controls visibility, [JournalData](app/src/main/java/app/linesikeep/android/JournalData.kt) checks the session and loads drafts by owner, and [DiaryBackupWorker](app/src/main/java/app/linesikeep/android/BackupDestinations.kt) skips connected sessions. Removing the guards alone could put the wrong drafts into an archive.

For server recovery, inspect [TransferPanel](app/src/main/java/app/linesikeep/android/TransferPanel.kt) and the upstream export routes, job results and archive contents. **Open question** — which fields and media can a real export recover offline? Document unsupported cases before promising a complete restore.

### Acceptance checks

- [ ] In English and German, find the same settings row locally, while connected and while offline. Switch between two accounts during a scheduled run. Check the resulting contents against distinct entries and photos for each owner.
- [ ] Restore an old backup and a newly created one on another installation offline. Check formatting, dates, attachments and optional drafts after a cold start. Restore twice and verify the counts and empty upload queue.
- [ ] Exercise wrong passwords, corrupted files, low space, revoked folder access, interrupted WebDAV writes and process death. Verify that a failed attempt preserves existing data and the previous successful backup.
- [ ] Extend the [backup tests](docs/features/backups.md#verification) and [transfer tests](app/src/test/java/app/linesikeep/android/TransferOptionsTest.kt). Check server export and media recovery against an isolated Journiv instance. Record fixture, device and live results separately.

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
