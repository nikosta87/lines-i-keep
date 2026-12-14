# Device data and recovery

[User guide](../using-lines-i-keep.md#back-up-and-restore) · [Settings](../../app/src/main/java/app/linesikeep/android/BackupManager.kt) · [Storage](../../app/src/main/java/app/linesikeep/android/JournalData.kt)

## Sources

**Settings → Backup and restore** works both locally and while signed in. Device backups read the encrypted device diary and local attachments under the shared media lock. Only explicit draft consent adds private drafts and recoverable edits from the legacy `demo` owner. Exclude pending sends, server drafts, unfinished imports, account shelves, credentials and reading caches. Disconnecting or signing in never changes that scope.

[Local Trash](../domain/local-trash.md) stays on this device. Device archives and readable collection exports contain live moments only. Even with private drafts enabled, exclude drafts that edit a moment in Trash. Earlier archives remain unchanged.

[Selected Journiv journals](journiv-backup.md) require a reachable matching account. Use full saved entries and, when selected, verified original media. Report linked and skipped files. The server ZIP under Data transfer can include private drafts and account data. Never use it as input to device restore.

## Encrypted archive

[DiaryArchive](../../app/src/main/java/app/linesikeep/android/DiaryArchive.kt) writes the ASCII prefix `LIK-backup-1` followed by LF and a 16-byte random salt. PBKDF2-HMAC-SHA256 derives 32 bytes from the password with 600,000 iterations. The prefix and salt are authenticated as associated data. [Tink streaming AEAD](https://developers.google.com/tink/streaming-aead) uses AES-256-GCM, HKDF-SHA256 and 256 KiB segments. Each stream has fresh randomness, even when repeated copies share a derived key.

Inside the authenticated stream, integers are big-endian. A four-byte length precedes a UTF-8 JSON manifest capped at 16 MiB. It includes a schema version, creation time, the source journals and moments, a draft shelf and a list of media UUIDs. A missing source field identifies an older device archive. Journiv archives carry an empty shelf and authenticated file omission counts. In that order each file is encoded as length-prefixed chunks of up to 64 KiB, a zero length and its 32-byte SHA-256 digest. The final integer is `0x4c494b31`. Require authenticated end of stream. The per-attachment limit is 50 MiB. Keep an older reader when changing the version.

## Destinations and schedules

[BackupDestinations](../../app/src/main/java/app/linesikeep/android/BackupDestinations.kt) stages the encrypted archive before writing to an Android document provider or WebDAV. Direct PUT uses `If-None-Match: *` and a new filename. Never follow redirects with credentials. A provider write may finish before a cloud upload. A successful direct PUT confirms the WebDAV response. Neither replaces a recovery test.

[Backup management](backup-management.md) separates the encrypted destination catalog from the device and optional Journiv plans. A plan references a destination ID and stores the derived key, salt, frequency and inclusion choices. Device plans keep the private draft choice. Journiv plans require separate consent, the account identity, selected journal IDs and attachment choice. A different or absent login pauses the account job.

[BackupSchedule](../../app/src/main/java/app/linesikeep/android/BackupSchedule.kt) installs a plan after a complete first copy. Manual plans use no periodic work. For a schedule, WorkManager receives the plan ID and source flag. Persist a pending flag before replacing the job. At startup, register any unfinished plan under its unique work name. Both jobs wait for adequate battery. Journiv and network destinations also require connectivity. Check the plan ID before delivery and status updates. Removing a plan leaves the destination and previous archives intact.

Encrypted history tracks a complete copy’s date and destination per device or account, separately from the latest outcome. A partial copy reports omissions and leaves the last success and schedule unchanged. A failure to update status after delivery must never trigger another upload. A damaged schedule must leave the other schedule accessible.

[Backup reminders](backup-reminders.md) use the latest complete copy’s selection when enabled. A later backup resets the reminder only if it covers that selection. The reminder reads encrypted history independently of the plan and never schedules a backup.

## Restore transaction

[DiaryRestore](../../app/src/main/java/app/linesikeep/android/DiaryRestore.kt) authenticates the entire file and previews the source, new records, duplicates, attachment totals and omissions. Confirmation reopens the input and compares a SHA-256 fingerprint of the archive and each conflict decision. Reject a replacement file or changed conflict set. The preview holds no diary contents, attachment bytes or password.

Stage media encrypted under the destination Keystore before merging. Existing IDs win. Preview and restore count moments still in Trash and drafts editing them as skipped. Permanent deletion from Trash releases the moment ID for a later restore. A reused media ID with different contents aborts the merge. Only newly installed files can be removed on rollback. One encrypted device diary write commits the new entries and an optional draft shelf. Replay the shelf before reading or writing device drafts and keep its media referenced through process death. Local edits patch the affected row under the shared lock so an older screen cannot drop newly restored records. Never initiate sign-in, account transfer or upload from an archive.

[Readable exports](../../app/src/main/java/app/linesikeep/android/DiaryExport.kt) have a separate contract. The ZIP file contains Markdown, JSON and optional media. The JSON preserves rich-text deltas and attachment references. PDF and plain text are reading copies. CSV summarizes mood and activity data. None of these files are accepted as backup input.

## Verification

The [device backup review](backup-review.md) records format checks, scheduled key handling and verification limits.

- Run [archive and filter tests](../../app/src/test/java/app/linesikeep/android/BackupTest.kt) and [WebDAV transport tests](../../app/src/test/java/app/linesikeep/android/BackupDavTest.kt). Exercise an HTTPS round trip, conflict and redirect refusal.
- Run [device recovery tests](../../app/src/androidTest/java/app/linesikeep/android/BackupDeviceTest.kt) and [voice recovery tests](../../app/src/androidTest/java/app/linesikeep/android/VoiceRecoveryDeviceTest.kt). Test wrong passwords, truncation, changed ciphertext, a failed commit, repeat restore, missing credentials and draft opt-in.
- Use two installations with distinct Keystores. Restore offline and check text, media, formatting, dates and drafts. Test a real provider separately. File creation does not guarantee a completed cloud sync.
- Run the [ownership](../../app/src/test/java/app/linesikeep/android/BackupOwnershipTest.kt), [scheduling](../../app/src/test/java/app/linesikeep/android/BackupScheduleTest.kt) and [Journiv](../../app/src/test/java/app/linesikeep/android/JournivBackupTest.kt) tests. Use distinct accounts, journals, drafts and photos. Replace the input after preview and repeat with a changed set of duplicates.
- Verify that removing a plan keeps its saved folder. Removing the last destination for that folder should release its grant and preserve earlier files. Switch accounts during a scheduled run. The device job should continue and the account job must never include another owner. Test low storage and revoked access. Document device and provider limits separately from simulated failures.
