# Using Lines I Keep

[Overview](../README.md) · [Writing](#write-find-and-revisit-entries) · [Backup and restore](#back-up-and-restore) · [Media](#photos-video-and-voice) · [Optional server setup](#optional-journiv-connection) · [Export](#journiv-account-export-and-sharing)

## First launch

Open the APK, choose **Install** and launch **Lines I Keep**. Choose where to write.

- **On this device** opens an empty diary. You can write, search, record audio and add media offline.
- **Connect to Journiv** opens the sign-in form for your own server. Back returns to the choice. Signing in shows your server entries.

The app remembers your choice. To connect later, open **Settings → Optional sync → Connect to Journiv**. Signing out reopens your local diary.

## Start on this device

Tap the pencil to write your first entry. You can create journals, use formatting, add attachments, record a quick log and search your entries without signing in. The app encrypts saved text, metadata and its local copies of media files. **Uninstalling or clearing app storage erases the device diary.** Keep an independent copy of anything irreplaceable.

## Write, find and revisit entries

### Timeline, calendar and prompts

- Open **Entries → View** to change the timeline. **Compact** starts with a short preview and up to four thumbnails. The last thumbnail shows how many more photos the entry has. **Large** shows a cover photo. **Text only** replaces media with an attachment count. Your choice stays on this device. Open any entry to see its full content.
- Swipe left or right below the calendar to move one day forward or back, including on days without entries. Swipe up to focus on the week. Pull down at the top of the list to see the month again. In a short landscape window, the day list appears beside the grid.
- Choose **Insert → Writing prompts** in an empty editor to browse 128 device questions. Search or shuffle in English and German. When connected, choose **On device** for local prompts or **Journiv** for questions in their original language. Changing languages leaves saved writing intact.
- To read third-party notices offline, scroll to the bottom of **Settings** and choose **Open-source licenses**. Tap a title to read it. Long-press to copy text.

### Everyday actions

- **Writing and reading.** Tap the pencil to start writing or edit the open entry. The journal shortcuts scroll away with the timeline and return when you scroll back. On tall, wide windows the pencil moves to the navigation rail. On larger tablets, select an entry to read it beside the list or open **Details** beside the editor.
- **Calendar.** Swipe across the days to move one month or week. Scroll the month strip and tap a month to jump further. Tap the month heading or drag the handle above your entries to switch between month and week. **Today** returns to the current date. Open the three-dot menu for monthly totals and mood colors. Select a day and use the pencil or **Write an entry** to write for that date.
- **Journal shortcuts.** Swipe the shortcuts at the top and tap a journal to filter entries and drafts. Tap **Entries** again to return to the shortcuts from further down the list. New writing starts in that journal. Tap it again or choose **All** to see all visible journals. Use the eye icon beside the journal shortcuts to hide or restore journals on this device for the current account. Search, Calendar, the library and the editor still include them. Use the journal lock to restrict access to the app.
- **Home screen widget.** Add the **Lines I Keep → New entry** widget from your launcher. Tap the bookmark icon to open the editor. Widen the widget to show its label. It follows Android’s dynamic system colors on Android 12 and later and the light or dark system appearance on earlier versions. If a writing session is already open, you return to it.
- **Quick log.** Tap **Quick log** below the journal shortcuts to capture just a photo or a place. A mood and note are optional. Use your device location or enter coordinates manually.
- **Rich text.** Format a selection or the text you type next with the toolbar above the keyboard. It includes bold, italic, headings, checklists and quotes. Your most frequently used formats move to the left the next time you open the editor. The first two stay in place while the next tools adapt to selected text, links, lists and headings. Swipe for more tools. Undo and Redo stay on the right. Hold an icon to see its name. You can also use Markdown shortcuts and check off tasks inline. The app reads and writes Quill Delta documents.
- **Entry details.** Tap the date at the top of the reader, editor or quick log. Choose **Yesterday** or **Today**, or pick a day and tap **Apply**. Save the entry to keep the change. Use the journal menu in the top bar or at the start of **Details** on smaller screens. Open **Details** to change the time or mood, or add tags, people, activities, location and weather. Open **More actions** in the reader to turn a check-in into a written entry, remove just the writing or save an entry as a PDF. The pencil edits both written entries and check-ins.
- **Search.** Type or tap the microphone to search. Choose **Date range**, **People** and **Tags** directly below the search field. Tap the sliders next to the field for moods, activities, journals, goals, photos, checklists and date presets. Each active filter group must match. Within tags, activities or moods, any selected item matches. For people, choose **any** or **all**. Filters apply as you load older results. Tap a selected value with an × to remove only that filter. **Clear filters** keeps your search text.

### Recover a device entry

In the upcoming version, open a saved entry or check-in in **On this device** mode. Choose **More actions → Move to Trash** and confirm. Tap **Undo** to bring it back immediately. If an edit, voice recording or copy to Journiv is unfinished, resolve it first.

For later recovery, open **Settings → Journal → Trash**. Find the item and tap **Restore**. Trash includes entries from hidden journals. Restoring an entry keeps its original date and leaves a hidden journal hidden.

Items and their attachments stay on this device until you restore them or confirm **Delete permanently** in Trash. They never expire automatically. The separate permanent deletion action in the reader bypasses Trash. Drafts and server deletions have separate controls. Earlier backups, exports and copies on Journiv stay unchanged.

### Drafts and offline use

Choose **Save as draft** to keep an encrypted local draft. Reopen it with **Continue draft**, or use the trash icon beside it to delete it offline. For a local draft without a pending transfer, you can tap **Undo** on the timeline before removal completes. Each account and the device diary have separate drafts. Editing an entry again resumes its existing draft. To continue on another device, choose **Save draft on server** and open it from the library.

When signed in, choose **Save** (or **Done**) to send an entry. If your server is unreachable, the entry and its staged attachments stay on your device. The timeline shows the pending transfer. Android retries in the background when the server can be reached. Opening a queued draft pauses its delivery while you edit. Choose **Save as draft** for work you want to keep on your phone.

The encrypted reading cache holds up to 100 recent moments. Entries you opened within that window can be read in full offline. Open the app online to refresh the cache and its search data, including archived people and goal associations. Signing out clears that account’s reading cache.

If another device changes an entry while you are editing, the app lets you resolve the conflict. After an interrupted submission or attachment upload, it checks what the server received, resumes a confirmed match and asks before resending an ambiguous one.

## Back up and restore

Save current edits and open **Settings → Backup and restore**. These instructions cover the upcoming version. Release 2.1.2 offers backups in **On this device** mode only.

### Choose what to save

- **Device diary** includes all local journals, even hidden ones, notes without a journal, formatted writing and attachments. Turn on **Include private drafts** to add device drafts. Trash, account drafts, cached entries, queued submissions, passwords, system settings and unfinished recordings are excluded.
- **Journiv journals** requires a connection. Select active journals and leave **Include attachments** on for available originals. Only saved entries in those journals are included. Check missing or linked file counts before relying on the copy. See [what a Journiv backup can recover](features/journiv-backup.md#offline-contents).

Choose a unique **Backup password** of at least 12 characters. Store it separately from the file. The app cannot reset it.

For a single copy, choose **Create a one-time backup** or **One-time Journiv backup**. Use **Files**, **WebDAV** or a **Saved destination**. This leaves any plan unchanged. Keep a copy off the phone in case you lose it.

### Save a destination

Choose **Add destination** or tap a saved destination to change its folder. Select **Choose folder**.

- **Android folder** opens Android’s system picker. If the storage app only offers individual files, use **Files** for a one-time copy.
- **Nextcloud** uses your server address, username and app password to suggest your files address. You can also scan the app-password QR code from Nextcloud security settings. Check the server and username before applying it. If the login and file user ID differ, tap **Edit WebDAV address** and paste the [WebDAV address](https://docs.nextcloud.com/server/latest/user_manual/en/files/access_webdav.html) from Files settings.
- **WebDAV** needs the HTTPS address of a starting folder and your login details. Use a trusted certificate and avoid sign-in redirects. For a local server, allow local network access on Android 17 or later.

In Nextcloud and WebDAV, tap a subfolder to open it. Use the back arrow to go up one level. You can go up to **My files** on Nextcloud or to the original starting folder on WebDAV. Choose **Use this folder**, even if it is empty. This returns to the form. If listing is unavailable, you can still enter the folder URL yourself.

Use **Test connection** to check folder access, then **Check and save**. A successful backup confirms write access. If the server reports a read-only folder, you can still add it to browse files. Use a writable folder for a plan. The device keeps new destinations across account changes and encrypts saved login details.

For a saved destination, leave the password blank when choosing another folder. Manually changing the URL or username requires the app password again. Confirming a change affects future copies for all linked plans. Earlier files stay in their original folder.

### Set up a plan

Under **Backup plans**, tap **Device diary** or **Journiv journals**. Choose a destination, content and frequency. Select **Manual only**, **Daily**, **Weekly** or **Every 30 days**. **Save plan and back up** makes the first copy. Check that it completed and the plan was saved. Earlier weekly schedules become weekly plans automatically. For a previous one-time copy, add the destination once to save its login.

- **Back up now** reuses the saved settings and encrypted key. **Change backup password** applies to future copies. Keep the original passwords for earlier files.
- Android can delay scheduled copies for battery or network reasons. The device plan continues while signed in. Signing out or changing accounts pauses the Journiv plan. Sign back in to resume. Select new journals explicitly.
- **Switch to manual backups** stops automatic copies. **Remove plan** also removes the saved key. The destination and previous files remain. Before removing a destination, change or remove its plans.

Check the last successful copy for each source. A failed or incomplete attempt leaves that result in place. For Android folders, check cloud sync in the storage app. Keep an older verified copy and monitor free space.

### Backup reminders

After a complete encrypted backup, open **Settings → Backup and restore → Backup reminders**. Turn reminders on separately for the device diary and the signed-in Journiv account. Both switches are off by default. If an older backup lacks information about what it included, make a new copy first.

The reminder tracks what the latest complete copy included when you turned it on. For example, if that copy included private drafts, a backup without drafts leaves the reminder date unchanged. For Journiv, select at least the same journals and keep **Include attachments** on if you used it before. To track a different selection, turn the reminder off, make the desired backup and turn it on again.

After 14 days without a matching copy, look below the journal shortcuts in **Entries**. Only the current diary or account appears. Tap the reminder and choose **Open backups** or **In 7 days**. Reminders send no Android notifications and never schedule or upload a backup. If a copy fails or is incomplete, check **Backup and restore** for details. The reminder stays hidden while that warning applies.

### Find and restore a backup

On another phone, add the same destination and choose **Browse backup files**. Select the folder to list its `.lik` files, including those created on other devices. **Filter by filename** checks names only. The app never searches inside the encrypted files.

Open a file’s menu to **Verify backup**, **Restore backup** or **Download encrypted copy**. Verification checks the file with its original backup password and leaves your diary unchanged. Where supported, **Delete** removes the file from the shared folder after confirmation. To open a separate file, choose **Open another backup** and use Android’s file picker or enter the WebDAV folder details and exact filename.

For recovery, enter the original backup password. Review the source, new entries, drafts, skipped duplicates and any missing files. Choose **Restore to device**. Allow space for attachments and keep the file accessible. A downloaded copy works offline without an account.

Restoring adds data to the device diary without signing in or uploading. If signed in, return to **On this device** to see restored entries. Existing entries and drafts with the same IDs keep their current contents. Restoring a backup skips entries still in Trash and drafts that edit them. [Restore those entries from Trash](#recover-a-device-entry). To recover an older version or add attachments missing from a text-only restore, use a separate empty installation first.

### Export readable copies

Open an entry and choose **More → Export text** for PDF, Markdown or plain text. These include attachment names. In device mode, use **Settings → Backup and restore → Export readable files** to select journals and a date range. Choose ZIP for Markdown, structured JSON with formatting and optional media. Choose CSV for dates, mood identifiers and activities. These exports are readable by anyone with file access and cannot be restored as a backup.

## Photos, video and voice

Tap **Photos and videos** in the editor toolbar, Insert menu or attachment section. When both sources are available, the photo key lets you choose **Device** or **Immich** above the keyboard before opening the picker. You can also switch sources in the sheet. On supported devices the Android photo picker opens inside the sheet. Earlier devices use the system selection dialog. Pull the sheet up to browse more thumbnails. Selections from both sources stay in order until you tap **Add**. **Audio file** opens the system document picker. The app copies each selection to the draft with a limit of 50 MiB per file. Your server or reverse proxy can enforce a lower upload limit. Under **Insert**, place a photo, an Immich item or an existing attachment at the cursor. The editor also supports the camera, video, audio files and voice memos. **Insert → Accepted file formats** lists the extensions your server accepts. The app asks for location and microphone access when you use those features.

Undoing a photo selection also removes its queued upload or Immich import. Redo restores it while the editor is open. If the process ends after an undo, the app releases the temporary photo data while preserving files used by other drafts. If it ends *during a voice memo*, the next launch recovers the complete recorded audio frames as an M4A attachment in the original local draft.

When connected, open **Library → Media** for a monthly grid across journals. The month at the top follows the visible items. Tap the journal name below it to filter the grid. Tap a photo or video to open the full-screen gallery. Swipe between items, pinch or double-tap to zoom a photo, or pause and seek through a video. Audio and video also play directly from the timeline. If an entry has several audio tracks, you can choose one.

### Immich and media previews through Journiv

When signed in, open **Settings → Immich** to manage the connection. Enter the Immich base URL that **your Journiv server** can reach. Use **Edit connection** to update the address or API key. Choose **Photos and videos → Immich** to select photos and videos together. Journiv links or copies them according to your integration settings. Uploads and imports require the Journiv background worker. See the [server setup guide](https://github.com/journiv/journiv-app#quick-start).

Use **Refresh photos** to check processing status. For missing thumbnails, open **Library → Media → Repair previews**. You can regenerate local photo and video previews for a single moment, or ask the worker to repair missing Immich previews across your account.

## Language, appearance and privacy

Open **Settings → Writing and appearance → Language** to choose English, German or the system language. On Android 13 and later, this opens the system language settings for Lines I Keep. On Android 8–12, choose the language inside the app. Your entries stay in the language you wrote them in. In the upcoming version, the calendar, built-in journal labels and the New entry widget follow the app language. The widget can use a different language from the home screen. Backup times follow the device clock and time zone.

Choose the app’s Material palette, **Ink blue**, or **Dynamic system colors** under **Settings → Appearance → Color palette** on Android 12 and later. Light and dark appearance, journal typeface and text size can be changed independently. The optional journal lock uses Android device authentication. Daily writing reminders are scheduled locally and can be turned off.

## Optional Journiv connection

Open **Settings → Optional sync → Connect to Journiv**, enter your server’s base URL and sign in with your Journiv account. The app adds `/api/v1` automatically. Your server entries appear in **Entries**. For server installation instructions, see the [upstream Journiv project](https://github.com/journiv/journiv-app).

Lines I Keep is an independent app. The optional integration works with your own Journiv server. This project is unaffiliated with the Journiv team.

After signing in or registering, review the account, server address and counts. Choose **Copy all** to copy saved entries, quick logs and attachments. Matching journal names are reused. Journiv creates missing journals as needed. Private drafts stay on this device. Choose **Later** to skip the copy, or resume from **Settings → Data transfer → Copy device diary to Journiv**. If a response was lost, check the server before authorizing a second send.

While signed in, new entries go to your Journiv account. Sign out to return to the device diary. This is a one-time copy per entry and account. Later edits to an original stay local, and deleting the server copy does not cause the app to upload it again. New local entries can be copied on your next sign-in.

Signing in requires a Journiv password and a server that allows password authentication. Single sign-on currently takes you back to Journiv’s web interface.

HTTPS is the default. For a local HTTP server, enter the full address, such as `http://192.168.1.20:8000`, and confirm the HTTP option. HTTP sends credentials and journal content unencrypted. Use it only on a trusted network. The app restricts HTTP to addresses that resolve locally, refuses redirects and encrypts the stored refresh token using Android Keystore.

On Android 17 or later, choose **Allow local network access** and allow **Nearby devices** when connecting to a local server over HTTP or HTTPS. After an update, the same prompt may appear above your entries. If you have denied access repeatedly, choose **Open app settings → Permissions → Nearby devices** and allow access. Return to Lines I Keep to reconnect. Public HTTPS servers do not need this permission.

### Switch addresses on home Wi-Fi

1. At sign-in or in **Settings → Server addresses**, turn on **Use a different address on home Wi-Fi**.
2. Enter both addresses for the **same Journiv server**. Use an external HTTPS address such as `https://journal.example.com` and an internal address such as `http://192.168.1.20:8000`. Lines I Keep moves an existing HTTP address into the internal field for you.
3. Tap **Show current Wi-Fi** and select the network name. You can also choose another network Android has detected or enter its exact name. Choose a trusted network and prefer HTTPS even at home, as different networks can share the same name.
4. Confirm the warning if you use local HTTP. Tap **Save** or finish signing in. The account card in **Settings** shows which address is active.

**Wi-Fi detection.** Android needs precise location access while you use the app and location services turned on to share the Wi-Fi name. This feature never requests background location or collects coordinates. Lines I Keep stores the network name and both addresses in the encrypted account session.

**Away from home.** Lines I Keep uses the external address on cellular, on a VPN, on a different Wi-Fi network or whenever Android hides the network name, including during background sync. To use only the external address again, turn off switching and tap **Save**.

## Library, goals and insights

When signed in, tap the book icon at the top of **Entries** or open **Settings → Library** to manage journals, tags, people, activities, groups and goals, or browse memories, media and writing prompts. On a person, tag or goal, use **Edit** or **Related moments** directly. The three-dot menu holds actions such as merging, archiving or viewing goal history. Library changes require a server connection.

| Task | How it works |
| --- | --- |
| Manage people | Change or remove a profile picture. To merge two people, start with the duplicate and choose the profile to keep. Journiv transfers moment and group associations and archives the source profile. Restoring it leaves the transferred associations with the destination. |
| Clean up tags | Merge a duplicate into the tag you want to keep. Bulk deletion removes unused tags across the entire account, even with a list filter active. The app reports how many the server removed. |
| Organize journals and moods | Change a journal’s icon or switch back to a colored dot. Set mood and group colors, edit group membership and reorder items. Deleting a mood group preserves its moods and their moments. |
| Work toward goals | Link goals to activities, assign categories, pause goals and set a reminder time. The editor reports newly reached goals. Per-goal times are stored on the server and do not schedule Android notifications. |
| Find a writing prompt | Filter prompts by category, difficulty and time required, pick a random match, or review your personal response history. |
| Explore insights | Review writing and mood trends, month-to-month changes, streaks and journal statistics. Advanced tag analytics require Journiv Plus. |

## Journiv account, export and sharing

Under **Settings → Profile**, manage your profile, week start, time format, time zone, daily writing goal and server-side appearance and reminder preferences. Search for a time zone by city, country, identifier or UTC offset, then tap **Save profile**. Import and export times use your profile time zone and clock format. Open **Settings → Data transfer** and choose **Import** or **Export** to go straight to your transfer options and job history.

Export all journals or select individual journals, with or without media files. Even an export of selected journals can include server drafts, account information and account-wide definitions such as people and goals. Keep the ZIP private. Device restore accepts encrypted `.lik` files only. Import and export jobs include progress and result reports. Deleting an export job also deletes its downloadable archive from the server. Deleting an import report keeps the imported content.

Journiv Plus accounts can publish or unpublish an entry from the reader and manage its public URL and search engine indexing. Published entries can share a public PDF link. Availability depends on your server and license.
