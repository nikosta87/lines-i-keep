# Lines I Keep roadmap

Lines I Keep is a standalone Android diary. Core writing, local storage, reading and recovery must work without a server account. The optional Journiv integration follows the [reviewed upstream revision](https://github.com/journiv/journiv-app/tree/c5ea6b171db2b9cc5f97c353766adea5801f43d2).

## Android 2.1.2 · Public release candidate

- The project uses [GNU GPL version 3 only](LICENSE). The license browser provides the license, warranty notice and version-specific source location. The [runtime source guide](docs/licenses/runtime-sources.md) lists the published source archives and SHA-256 values for the 96 release coordinates. JSR 305 annotations are compile-only.
- Release verification compares the source ZIP with the files in the release checkout. Manually requested test APKs include a source ZIP.

- The [release notes](docs/releases/2.1.2.md) cover 128 local writing prompts, the Ink blue theme, six icon groups, offline notices, media protection and backups. Standard and personal questions received from Journiv now keep their original wording.
- The [third-party review](docs/licenses/README.md) records font, vector, sample photo and runtime sources. The build checks dependency changes, notice copies and the compiled Public Suffix List against its corresponding source.
- 139 JVM tests and 39 instrumented tests per emulator passed on Android 10, 16 and 17. HTTPS WebDAV checks used a local TLS fixture. The catalog checks use synthetic server responses. No live personal server or cloud storage account is required for these tests.
- In the previous test cycle, a signed in-place upgrade from 2.1.0 to 2.1.1 on Android 17 preserved the installation identity, title, earlier question, response and attached photo in a draft after the original photo was moved. Saving and reopening after a cold launch succeeded. Android 10 displayed the Apache and Public Suffix List notices offline. Android 17 showed the German daily prompt in dark Ink blue and kept the existing entry in English.
- [Backup and restore](docs/features/backups.md) covers the device diary, encrypted media and optional private drafts. Targets include Android document providers and HTTPS WebDAV. Weekly backups are opt-in. The previous candidate completed an offline transfer between Android 17 and 16 and a scheduled local backup with simulated clock advancement.

## Next verification and product work

- Check Google Drive and Nextcloud on physical devices, including background jobs with restricted battery use, revoked grants and full storage. Validate the server integration with a dedicated test account.
- Arrange an independent review of backup parsing and key handling. Keep the third-party inventory current with every dependency or asset change.
- Evaluate a local trash folder with undo, backup-age reminders and a recovery preview that shows counts before merging.
