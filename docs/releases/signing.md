# Lines I Keep release signing

Keep the release application ID `app.linesikeep.android` and increment the version code. The debug build uses `app.linesikeep.android.debug` and a disposable key under the checkout’s ignored `.gradle` directory. Only the signed release APK can update a release installation.

## Signing identity

All supported Android versions use the dedicated 4096-bit RSA Lines I Keep certificate. Its SHA-256 fingerprint is `e8e5beb31c2da0c6e6d934440be69fbdebc798880cabac53f83cc64afeb6889b`. Keep the encrypted PKCS#12 file and verified recovery copies outside the repository. Store the password separately. Recover the original key if needed. Generating a new key with the same name cannot restore update compatibility. See [Android app signing](https://developer.android.com/studio/publish/app-signing).

## Build and sign

1. Run the [quality checks](../verification.md) and device tests. Check that the release APK is unsigned and that the version, release notes and download links agree.
2. Put Android Build Tools 36.1.0 on the path. On the signing machine, run `bash tools/sign_release.sh "$SIGNING_DIRECTORY"` from the project root. Supply the password using a secure prompt or password manager. The script expects `release.p12` with alias `release`. Keep passwords out of command arguments.
3. Keep the APK and its checksum together in `app/build/distributions`. Prepare the [corresponding source archive](maintenance.md#source-distribution) from the reviewed checkout. The [verifier](../../tools/verify_release.py) checks alignment, package metadata, labels, launcher, signature schemes and the signing certificate on API levels 26, 28, 32, 33 and 37.

## Installation tests

Install the previous Lines I Keep APK. Create a draft with a local photo. Move the original out of the picker’s location and restart the app. With a test account, also cache entries and queue a separate save while disconnected.

Install the exact candidate using `adb install -r` with the device selected. Never uninstall or clear storage during this test. Compare the package UID, initial installation time and certificate before and after the update. Reopen the draft offline and check its text and image. Restore connectivity and confirm that the queued entry arrives once, the draft stays local and the account remains signed in.

After publication, download the APK, checksum and source ZIP from GitHub. From the clean checkout of that tag, run `python3 tools/verify_release.py path/to/Lines-I-Keep-VERSION.apk --tag vVERSION --source path/to/Lines-I-Keep-VERSION-source.zip` with the actual version. Compare the download byte for byte with the tested APK.
