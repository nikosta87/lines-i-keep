# Device backup review · 14 December 2026

This source review covered the 2.1.2 device archive and scheduled keys at `e88d2be`. A separate coding assistant reviewed the code independently of the new account backup work. An external cryptography review is still open.

## Checks and changes

- **Format recognition.** A JVM check with the project's JSON library showed that `getInt` interprets both `"1"` and `1.5` as version 1. [DiaryArchive](../../app/src/main/java/app/linesikeep/android/DiaryArchive.kt) now requires integer archive and draft schema versions, a journal array and string media IDs before staging files. Existing integer versions and legacy draft rows remain supported. The wire format stays `LIK-backup-1`.
- **Key handling.** The previous Kotlin data class could include key bytes in its generated string representation. No logging of these values was observed in the reviewed paths. The key holder now omits those values from diagnostics and checks the 16-byte salt and 32-byte key even when reconstructed from a weekly plan. Password derivation clears the temporary character array and the key specification. Android and the cryptography provider can retain other copies in memory.
- **Restore boundary.** The [reader](backups.md#encrypted-archive) authenticates the stream, checks referenced UUIDs and verifies attachment digests. [PrivateMedia](../../app/src/main/java/app/linesikeep/android/PrivateMedia.kt) stages encrypted files with a per-file size limit. [DiaryRestore](../../app/src/main/java/app/linesikeep/android/DiaryRestore.kt) compares reused file contents before committing. A valid password proves neither the provenance of the diary nor sufficient free space for all attachments.

## Evidence and limits

All 141 JVM tests passed, including six [archive tests](../../app/src/test/java/app/linesikeep/android/BackupTest.kt) and the [local HTTPS WebDAV fixture](../../app/src/test/java/app/linesikeep/android/BackupDavTest.kt). The two new tests cover key dimensions, diagnostic output, derivation with a mutable input salt, authenticated manifest versions and draft schema types. The debug APK built successfully.

Follow the [device verification steps](backups.md#verification) for Android Keystore behavior, low storage, interrupted restores and provider delivery. The review did not evaluate a physical device, real cloud storage, the newly proposed account conversion or the underlying cryptographic libraries themselves.
