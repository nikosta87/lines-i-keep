<p align="center">
  <img src="docs/lines-i-keep.svg" width="88" height="88" alt="">
</p>

<h1 align="center">Lines I Keep</h1>

<p align="center">
  A diary for Android. Write a few lines, save a photo, or record a voice memo.<br>
  Start offline, without an account.
</p>

<p align="center">
  <strong><a href="https://github.com/nikosta87/lines-i-keep/releases/latest">Download the Android app</a></strong> ·
  <a href="docs/using-lines-i-keep.md">User guide</a> ·
  <a href="#privacy-and-backups">Privacy and backups</a> ·
  <a href="#build-and-contribute">Build from source</a>
</p>

<p align="center">Android 8.0+ &nbsp; · &nbsp; English and German &nbsp; · &nbsp; Light and dark themes</p>

<p align="center">
  <img src="docs/screenshots/timeline.png" width="30%" alt="Entries grouped by day, with a photo of a morning coffee">
  <img src="docs/screenshots/editor.png" width="30%" alt="Writing a journal entry with a photo and a formatting toolbar">
  <img src="docs/screenshots/calendar.png" width="30%" alt="A December calendar with a journal entry below the selected date">
</p>

## A journal at your own pace

**A moment is enough.** Tap **Quick log** to save a mood, a place or a photo. When you have more to say, open that moment and add the story.

**Room to write.** Start with a blank page or choose from 128 writing prompts in English and German. Add headings, quotes, lists and photos. The toolbar keeps the formats you use most within reach. Pick a date in the editor to write about yesterday.

**Find a day again.** Switch journals, pin an entry or search a date range. In the calendar, tap a date to see its entries. Tap the month name to focus on a single week.

**Make it feel familiar.** Choose your reading font and text size, match the colors to your wallpaper on Android 12 or later, and put a writing shortcut on your home screen.

**Keep a copy.** Make an encrypted backup on your device, in a folder offered by Android or on a WebDAV server. Export one entry as PDF, Markdown or text. Take a collection with you as a ZIP with JSON, Markdown and optional media.

## Get started

1. Open the [latest release](https://github.com/nikosta87/lines-i-keep/releases/latest) and download the **Lines-I-Keep** APK from **Assets**. The same release provides a SHA-256 checksum and a **source.zip** with the corresponding code, build scripts and [dependency source links](docs/licenses/runtime-sources.md). See [verification](docs/releases/signing.md).
2. Open the file on your Android device and follow the installation prompts.
3. Choose **On this device** and tap the pencil. You can write, read and search your device diary offline.

[See the first launch screen](docs/screenshots/welcome.png) · [First launch in German](docs/screenshots/welcome-de.png) · [Explore the user guide](docs/using-lines-i-keep.md)

## Privacy and backups

> [!IMPORTANT]
> **Keep your backup and its password somewhere safe.** Uninstalling the app, clearing its storage or losing your phone can erase your device diary. A lost backup password cannot be reset.

In the upcoming version, **Settings → Backup and restore** lets you save the device diary or selected Journiv journals as encrypted `.lik` files. Make a one-time copy or set up a manual or scheduled plan with an Android folder, Nextcloud or WebDAV. The [2.1.2 release](https://github.com/nikosta87/lines-i-keep/releases/tag/v2.1.2) offers encrypted backup in device mode only.

Tap a destination and select **Choose folder**. Browse Nextcloud or WebDAV subfolders in the app, or select an Android folder with the system picker. **Check and save** applies the change to future copies. Earlier backups stay in their original folder.

[Backup reminders](docs/using-lines-i-keep.md#backup-reminders) are optional. After 14 days without a matching copy, a reminder appears in **Entries**. It sends no Android notifications and starts no uploads.

Moving to another phone? Add the same destination there and choose **Browse backup files**. The app lists the folder’s `.lik` files, including copies made on other devices. Enter the original backup password to verify a file or preview it before restoring to the device diary. [Backup and restore guide](docs/using-lines-i-keep.md#back-up-and-restore)

Android Keystore protects the keys for diary text, drafts, saved media and cached reading data. You can enable **Journal lock** to require device authentication when you return. Files you explicitly export for reading are unencrypted. [What stays on your device](SECURITY.md)

In the upcoming version, **Move to Trash** keeps a device entry and its attachments until you restore or permanently delete it. New device backups exclude Trash. [Recover a device entry](docs/using-lines-i-keep.md#recover-a-device-entry)

Hiding a journal changes the Entries screen only. Its contents can still appear in search and the calendar.

## Optional Journiv connection

If you run [Journiv](https://github.com/journiv/journiv-app), choose **Connect to Journiv** at first launch or later in **Settings → Optional sync**. Use HTTPS whenever possible.

| On this device | Signed in to your server |
| --- | --- |
| Your entries stay on this device. | New entries go to your account. Offline saves wait for a connection. |
| You can keep private drafts and write offline. | You can access your server journals, people, activities, goals and media. |
| You decide whether to copy saved entries to a server. | Server exports and optional Immich access use your Journiv installation. |

Copying your device diary requires confirmation. Private drafts stay on the device. Signing out brings you back to your local diary. [How copying works](docs/using-lines-i-keep.md#optional-journiv-connection) · [Home Wi-Fi setup](docs/using-lines-i-keep.md#switch-addresses-on-home-wi-fi)

Lines I Keep is an independent project with no affiliation to the Journiv team.

## Build and contribute

The app uses Kotlin, Jetpack Compose and Material 3. With JDK 17 and Android SDK Platform 37 installed, run the following from the project root.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. It installs separately and has its own diary.

- [Development guide](docs/README.md) · [Project instructions](AGENTS.md) · [Tests](docs/verification.md) · [Roadmap](ROADMAP.md)
- Starting a new chat or switching coding assistants? Use the [AI development guide and starter prompt](docs/ai-workflow.md#start-a-new-conversation) to pick up the project's design decisions, coding practices and review process.
- [Report an issue](https://github.com/nikosta87/lines-i-keep/issues) with your app version, Android version and steps to reproduce it. Remove personal text, photos, server addresses and credentials before sharing.
- [Contributing](CONTRIBUTING.md) · [Release notes](docs/releases/2.1.2.md)

## License

Lines I Keep is free software under the [GNU General Public License, version 3 only](LICENSE) (`GPL-3.0-only`). You can use, modify, sell and share the app. If you distribute a modified version, keep the covered work under GPLv3 and provide the corresponding source to recipients when distributing binaries. You can keep private changes private.

The app comes without warranty to the extent permitted by law. Your diary and attachments remain yours. See [NOTICE](NOTICE), [third-party terms](docs/licenses/README.md) and [dependency sources](docs/licenses/runtime-sources.md). Read the licenses offline under **Settings → Open-source licenses**. The project license grants no general trademark rights.

**How the app was made.** The project owner directed the design, tested the app and guided its development. OpenAI Codex (GPT-6) wrote the Android implementation and ran the automated checks.
