# Security and privacy

Lines I Keep starts with a device diary or an optional connection to a Journiv server. Treat the device, exported files and any server you choose as separate parts of your privacy setup.

## Stored on Android

- Android Keystore protects the keys for diary text, drafts, saved media, credentials, recovery data and cached server entries. The app needs access to keys for background work. **Journal lock** gates the interface. It does not derive the encryption key from your PIN.
- App preferences, display choices, file sizes and access times can reveal metadata. Hiding a journal changes the timeline only. Search and calendar can still show those entries.
- New media copies are encrypted in app storage. Earlier copies are migrated at launch. Interrupted migration retains the original for retry. Camera apps need temporary access to a capture file. Original photos, media saved by another app and files you export remain under their respective owners’ control.
- Plain media used during playback, processing or recording can exist in memory and unlinked temporary storage. A rooted or compromised device, a malicious keyboard and a person using an unlocked app fall outside this protection.
- [Local Trash](docs/domain/local-trash.md) keeps device entries and their attachments encrypted with no automatic expiry. Anyone who can open the device diary can access Trash, including items from hidden journals. New device backups omit Trash. Permanent deletion leaves shared attachments, previous backups, exports and copies on Journiv intact.
- Encrypted backup history records the last complete selection, including journal IDs and attachment or draft choices. [Backup reminders](docs/features/backup-reminders.md) use this local history separately for the device diary and each Journiv account. Checking a reminder requires no network request or Android notification.
- Android system backup is disabled. Save your own encrypted backup before clearing data, changing devices or uninstalling.

## Data leaving the device

- The Android file picker writes to the storage provider you choose. Its account, availability and synchronization rules apply. Backup names and file sizes remain visible to the provider.
- Direct WebDAV requires HTTPS and a trusted certificate. Use a separate app password and a dedicated folder. The optional Nextcloud QR scanner processes camera frames locally. Verify the server and username before accepting a code. Testing or saving the destination contacts that server.
- Android Keystore protects saved destination credentials and the separate backup keys for manual and scheduled plans. New destinations stay available on this device across sign-ins. Removing a plan forgets its key. Remove the destination separately to forget its credentials. Revoke obsolete app passwords at the provider.
- The device plan continues across sign-in. A Journiv plan pauses after sign-out. Encrypted history keeps the last complete date and destination label for each source. Browsing requests folder metadata. Deleting a file requires explicit confirmation and can affect other people with access to the folder. See [provider limitations](docs/verification/webdav-files.md#local-compatibility-checks).
- Restore adds local records to the device diary even while signed in. Anyone with access to that diary can read the restored contents. A Journiv ZIP can contain server drafts and account details even when only some journals are selected.
- A readable export is **unencrypted**. Only open backups you trust. Keep your backup password separate and test recovery. See the [backup guide](docs/using-lines-i-keep.md#back-up-and-restore).
- Journiv is optional. Signing in makes the configured server responsible for server entries. Copying the device diary requires confirmation. Use HTTPS. Optional HTTP on a trusted LAN exposes session data and content to anyone able to observe that traffic.
- Features such as voice input, location, camera capture and storage providers may use external apps or system services. Review their permissions and data handling.

## Reporting security issues

Use GitHub’s **Security → Report a vulnerability** option when available. If unavailable, request a private contact method without sharing details publicly. Include the app version, Android version and minimal steps using synthetic data. Never attach a real diary, backup, credentials, photos, signing material or raw logs containing personal information.
