# Device data and recovery

[User guide](../using-lines-i-keep.md#back-up-and-restore) · [Settings](../../app/src/main/java/app/linesikeep/android/BackupActions.kt) · [Storage](../../app/src/main/java/app/linesikeep/android/JournalData.kt)

## Encrypted archive

[DiaryArchive](../../app/src/main/java/app/linesikeep/android/DiaryArchive.kt) writes the ASCII prefix `LIK-backup-1` followed by LF and a 16-byte random salt. PBKDF2-HMAC-SHA256 derives 32 bytes from the password with 600,000 iterations. The prefix and salt are authenticated as associated data. [Tink streaming AEAD](https://developers.google.com/tink/streaming-aead) uses AES-256-GCM, HKDF-SHA256 and 256 KiB segments. Each stream has fresh randomness, even when weekly copies share a derived key.

Inside the authenticated stream, integers are big-endian. A four-byte length precedes a UTF-8 JSON manifest capped at 16 MiB. It includes a schema version, creation time, all device journals and moments, a draft shelf and a list of media UUIDs. In that order each file is encoded as length-prefixed chunks of up to 64 KiB, a zero length and its 32-byte SHA-256 digest. The final integer is `0x4c494b31`. Require authenticated end of stream. The per-attachment limit is 50 MiB. Keep an older reader when changing the version.

Use [BackupDestinations](../../app/src/main/java/app/linesikeep/android/BackupDestinations.kt) for file creation, folder permissions and WebDAV. Direct PUT uses `If-None-Match: *` and a new filename. Never follow redirects with credentials. The weekly worker holds only a schedule ID in WorkManager. The encrypted plan contains the derived key, salt, draft choice and either a persisted folder URI or WebDAV configuration. The schedule pauses while using Journiv. Previous copies remain untouched.

## Restore transaction

[DiaryRestore](../../app/src/main/java/app/linesikeep/android/DiaryRestore.kt) validates local records and excludes pending sends and server integrations. Stage media encrypted under the destination Keystore before merging. Existing IDs win. A reused media ID with different contents aborts the merge. Only newly installed files can be removed on rollback. One encrypted diary write commits the new entries and an optional draft shelf. Replay the shelf before reading or writing drafts and keep its media referenced through process death. Never initiate sign-in, account transfer or upload from an archive.

[Readable exports](../../app/src/main/java/app/linesikeep/android/DiaryExport.kt) have a separate contract. The ZIP file contains Markdown, JSON and optional media. The JSON preserves rich-text deltas and attachment references. PDF and plain text are reading copies. CSV summarizes mood and activity data. None of these files are accepted as backup input.

## Verification

- Run [archive and filter tests](../../app/src/test/java/app/linesikeep/android/BackupTest.kt) and [WebDAV transport tests](../../app/src/test/java/app/linesikeep/android/BackupDavTest.kt). Exercise an HTTPS round trip, conflict and redirect refusal.
- Run [device recovery tests](../../app/src/androidTest/java/app/linesikeep/android/BackupDeviceTest.kt) and [voice recovery tests](../../app/src/androidTest/java/app/linesikeep/android/VoiceRecoveryDeviceTest.kt). Test wrong passwords, truncation, changed ciphertext, a failed commit, repeat restore, missing credentials and draft opt-in.
- Use two installations with distinct Keystores. Restore offline and check text, media, formatting, dates and drafts. Test a real provider separately. File creation does not guarantee a completed cloud sync.
- Verify that disabling a weekly job releases its folder grant, previous backups remain and switching to a server account pauses the job. Test low storage and revoked access. Document device and provider limits separately from simulated failures.
