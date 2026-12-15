# WebDAV backup browser checks

Run the [TLS fixture](../../app/src/test/java/app/linesikeep/android/WebDavFilesTest.kt) from the repository root.

```sh
./gradlew :app:testDebugUnitTest --tests '*WebDavFilesTest'
```

The fixture checks the [WebDAV transport](../../app/src/main/java/app/linesikeep/android/WebDavFiles.kt) against a loopback HTTPS server. It exercises folder access, path encoding, namespace handling, response limits, redirects and conditional deletion. The test certificate is trusted only by the fixture.

## Checking a provider

Use an isolated HTTPS test account and a disposable folder. Keep personal archives and credentials out of screenshots, logs and test reports. For archive contents and restore behavior, follow the [backup checks](../features/backups.md#verification).

1. Check the folder with read-only credentials. A successful `PROPFIND` at depth 0 confirms an accessible collection. It cannot establish write access. If the server explicitly reports a lack of create privileges, the app must keep a linked destination unchanged. A new read-only destination should still allow browsing. Revoking the credentials or returning a sign-in redirect should cause the check to fail.
2. Add two disposable backups, including one named `Ä +#.lik`. Add a text file, a folder named `folder.lik` and an archive inside that folder. Refresh the browser. The depth 1 listing should show just the two direct backup files. Listing reads metadata without downloading or decrypting archive contents.
3. Replace one test file from another client after listing it. Try deleting it from the stale list. If the ETag changed, verify that the app refuses to delete it. Refresh and verify that the replacement remains. A missing or weak ETag in the listing should disable deletion.
4. With write access, delete the other disposable file. Verify that only that file disappeared. The app requires one matching strong ETag from `HEAD` and sends it in `If-Match` on `DELETE`. A changed file should produce HTTP 412 if it was replaced between those requests. Check provider support for this behavior before relying on it.

## Choosing a folder

1. Save a destination and open **Choose folder** without entering the password again. Check the current directory and immediate subfolders. A directory named `Archive.lik` belongs here. A file with the same extension belongs in **Browse backup files**.
2. Enter a subfolder with spaces, non-ASCII characters, a literal plus sign and a hash. Open an empty folder. Tap **Cancel**. Check the saved address from another screen. Repeat, tap **Use this folder**, then **Check and save**. Open the destination again and navigate to a sibling.
3. On Nextcloud, verify the upper limit using a file user ID that differs from the login. On generic WebDAV, use a server where credentials must stay within a particular service path. Confirm that navigation stops at the original base.
4. Simulate a missing subfolder and navigate up. Return a 401 or reject listing with 403. No write, credential change or schedule change should occur while browsing.

On 14 December 2026 a temporary Robolectric API 36 harness exercised the folder query against isolated WsgiDAV 4.4.1 and rclone v1.60.1-DEV servers over loopback HTTP. Each received 50 read-only PROPFIND requests. Checks covered empty directories, special characters, nested paths and return to the original root. Separate HTTPS fixtures exercised TLS, authentication and refusal to follow redirects.

## Local compatibility checks

Loopback HTTPS tests with disposable files exercised WsgiDAV 4.4.1 and rclone v1.60.1-DEV. WsgiDAV returned an unquoted ETag in the listing and the corresponding quoted ETag on `HEAD`. It rejected deletion with HTTP 412 when the file changed after `HEAD`. On rclone the preflight caught changes made before `HEAD`, but the server ignored `If-Match`. On such servers a concurrent replacement between `HEAD` and `DELETE` can still be deleted. Repeat these checks on the target Nextcloud deployment and Android device.
