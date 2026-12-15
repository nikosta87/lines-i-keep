# Backup destinations, plans and files

[User guide](../using-lines-i-keep.md#back-up-and-restore) · [Archive and recovery](backups.md) · [Settings screen](../../app/src/main/java/app/linesikeep/android/BackupManager.kt)

## Destinations

A destination represents an existing folder. [BackupTargets](../../app/src/main/java/app/linesikeep/android/BackupTargets.kt) stores the stable ID, revision, label, provider, optional owner and settings in a Keystore-protected catalog. New destinations stay available on this device across sign-ins. A destination imported solely from an account plan remains private to that account. The editor displays a summary without exposing the saved password.

Test a candidate before replacing a destination. Require a fresh credential if the user manually changes the URL or login. Recheck the revision before saving. Every linked plan uses the new configuration on its next run. Files remain where they were created. Removing a destination requires unlinking all plans first. Release a persistent Android folder grant only after its last reference is removed.

- **Nextcloud.** The [address helper](../../app/src/main/java/app/linesikeep/android/NextcloudLogin.kt) follows [Nextcloud’s WebDAV instructions](https://docs.nextcloud.com/server/stable/user_manual/de/files/access_webdav.html) and the [reviewed documentation](https://github.com/nextcloud/documentation/blob/d302ecfdc8f118c38c0623b0ec0e230c548e3db9/user_manual/files/access_webdav.rst). Append `remote.php/dav/files/<user-id>/` to the HTTPS installation, preserving the port and installation path. Encode the user as one path segment. A pasted full WebDAV address may contain a different file user ID from the login. Preserve custom folders when login details change. Require the same origin and installation.
- **QR codes.** The optional [scanner](../../app/src/main/java/app/linesikeep/android/NextcloudScanner.kt) uses Camera2 and ZXing locally. It recognizes the [app-password QR code produced by Nextcloud security settings](https://github.com/nextcloud/server/blob/1fe53bfd3151ae73c51af2bef8bdb0b4ba995efa/apps/settings/src/components/AuthTokenSetupDialog.vue#L121-L123). Confirm the server and login first. Bind the scanned secret to that installation, DAV path and login. Manual entry remains available with no camera permission. Keep frames, codes and passwords out of logs and saved activity state.
- **HTTPS WebDAV.** Use a direct URL with trusted TLS. The folder probe requests `DAV:current-user-privilege-set` at depth 0. Honor explicit restrictions on creating and deleting children. Some servers omit the property. A successful check alone cannot prove write access. Confirm with a real backup. Never follow redirects with credentials.
- **Android folders.** Request a persisted read/write tree grant and verify that the directory supports creation. Some Android storage apps offer only individual files. Those still work with the one-time file picker.

## Choosing a folder

The [folder chooser](../../app/src/main/java/app/linesikeep/android/BackupFolderChooser.kt) opens at the current destination. It requests one level at a time and shows only folders. A tap opens a child, the up action removes one path segment, and **Use this folder** updates the form. Cancellation, denial and navigation do not write to the catalog or move files. A separate save checks the folder and confirms edits to a linked destination. Android document trees use the system picker with the current tree as a hint.

[Directory navigation](../../app/src/main/java/app/linesikeep/android/BackupDirectories.kt) keeps a provider-defined root separate from the selected folder. On Nextcloud the root includes the installation and the file user ID from the DAV URL, which can differ from the login. Preserve legacy `remote.php/webdav` paths. Generic WebDAV starts at the entered address. Older saved destinations without a separate base treat their saved URL as the starting folder. Retain the base in the encrypted catalog so the user can choose siblings later.

Only explicit navigation inside that base can reuse an existing credential for a different URL. Rebuild the address from the validated base and individual child names. Check the stored revision, account, login, provider and root before using stored credentials. DAV folder requests use depth 1 with only `resourcetype`. Reject redirects and ambiguous child names. Keep the final depth 0 check for permissions. A parent without write access may contain a writable folder.

## Plans and migration

[Plans](../../app/src/main/java/app/linesikeep/android/ManagedBackups.kt) keep a destination ID, encryption key and source options. The device and Journiv plans can share a destination. A complete first backup commits a new plan or a changed selection. Manual plans retain their key for **Back up now**. Periodic work runs every 1, 7 or 30 days subject to Android constraints. The next displayed time is the earliest scheduled time. Switching to manual cancels periodic work. Removing the plan removes its saved key. Changing the backup password creates a new key for future files. Previous files still require their original password.

[Migration](../../app/src/main/java/app/linesikeep/android/BackupSchedule.kt) imports legacy inline WebDAV or Android folder settings before rewriting each weekly plan. Preserve job ID, source, derived key, salt, status, grant and scheduling state. Retry after interruption by matching the original configuration including the secret and owner restrictions. A prior one-time copy stored no reusable login. Do not infer credentials from the last successful destination label.

## Files in a folder

[Browse backup files](../../app/src/main/java/app/linesikeep/android/BackupBrowser.kt) reads direct children at the selected destination, including files created by another installation. Filter safe `.lik` filenames locally. Show the provider’s modification time and size when available, newest first. Refresh queries the provider again. Listing never opens the archive. Download copies ciphertext. Verification authenticates the full archive without committing. Restore requires a new read and matching preview before merging into the device diary.

- [WebDAV](../../app/src/main/java/app/linesikeep/android/WebDavFiles.kt) requests depth 1. Limit the decoded XML to 2 MiB, 40,000 elements and 16 levels. Reject ambiguous paths. Build requests from the configured root and validated filename. Require a matching strong ETag on HEAD and send If-Match for a confirmed deletion. [Some servers ignore conditions](../verification/webdav-files.md#local-compatibility-checks).
- [Android storage](../../app/src/main/java/app/linesikeep/android/SafBackupFiles.kt) uses child document IDs from the selected tree. Recheck ID, name, size and timestamp before opening or removing a file. Require delete support and a usable timestamp. Android has no atomic conditional deletion. Avoid concurrent changes.

[File picker requests](../../app/src/main/java/app/linesikeep/android/BackupPicker.kt) retain sensitive choices only in an activity ViewModel for up to ten minutes. The random request token can survive screen recreation. Reject late results, changes of workspace or account, a changed download target and results after process death. Never repeat a request automatically.

## Adding a provider

Register a stable ID, translated labels, setup type, network constraint, supported actions and storage factory in [BackupProviders](../../app/src/main/java/app/linesikeep/android/BackupProviders.kt). Implement the storage operations and scope every opaque item ID to its destination. Declare only supported actions. A restricted folder or file can further narrow those actions. Reuse an existing setup flow where appropriate. Implement the optional directory interface to share in-app navigation, or use the system picker for document trees. A new authentication method needs an editor, encrypted settings codec, safe summary and credential cleanup. Keep provider-specific credentials and folder parsing out of plans, WorkManager data and archive manifests.

## Checks

- Run [directory tests](../../app/src/test/java/app/linesikeep/android/BackupDirectoryTest.kt), [plan and credential tests](../../app/src/test/java/app/linesikeep/android/ManagedBackupsTest.kt), [Nextcloud tests](../../app/src/test/java/app/linesikeep/android/NextcloudTest.kt), [Android folder tests](../../app/src/test/java/app/linesikeep/android/SafBackupFilesTest.kt) and [WebDAV tests](../verification/webdav-files.md).
- Run [migration tests](../../app/src/androidTest/java/app/linesikeep/android/BackupMigrationTest.kt) and [camera checks](../../app/src/androidTest/java/app/linesikeep/android/NextcloudCameraTest.kt) on an isolated installation. Exercise an invalid code, denial, retry, cancellation, app lock and rotation. Verify that a failed password change preserves the working destination.
- Add a file from another phone. Check filename filtering, refresh, a byte-for-byte encrypted download and an offline restore. Test the file picker with Journal lock enabled. Replace a disposable file before confirming deletion and verify that the replacement survives. Never use personal archives for destructive tests.
