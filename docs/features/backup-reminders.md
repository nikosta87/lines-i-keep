# Backup reminders

[User guide](../using-lines-i-keep.md#backup-reminders) · [Backup history](backups.md) · [Reminder rules](../../app/src/main/java/app/linesikeep/android/BackupReminder.kt) · [Storage](../../app/src/main/java/app/linesikeep/android/BackupSchedule.kt)

## Choosing what counts

Reminders are off by default. **Settings → Backup and restore → Backup reminders** offers separate controls for the device diary and the signed-in Journiv account. Enabling a reminder captures the latest complete encrypted backup’s recorded selection and completion time. Older records without a selection need a fresh backup. Changing the selection requires turning the reminder off and enabling it again after a complete copy with the desired contents.

A complete one-time, manual or scheduled copy resets the age and clears any postponement if it covers the saved selection. The destination can change.

| Tracked source | Required in a later copy |
| --- | --- |
| Device diary | All device journals and attachments, plus private drafts if originally selected |
| Journiv account | The same account, all previously selected journal IDs and attachments if originally selected |

A broader copy counts without expanding the reminder’s requirements. A narrower copy can update the last successful date in Settings while the reminder stays due. Browsing, verifying, downloading and restoring an existing file do not record a new backup.

## When the reminder appears

**Entries** shows one row below the journal shortcuts for the active source after 14 elapsed 24-hour periods since the last matching copy. **Open backups** opens the normal backup screen. **In 7 days** postpones the row for seven full days from the tap. Time zone and daylight saving changes do not change either interval.

A failed attempt, skipped files, links without a copy or unavailable history suppress the row. Show the outcome in Settings and preserve the last matching time. A future last-success date also suppresses the row. The reminder reads local history only. It cannot confirm that a provider finished syncing or that a file still exists.

## Storage and verification

The encrypted history for each source holds the last successful selection. Enabling a reminder adds the required selection, last matching time and any postponement. Turning it off removes those reminder fields and preserves backup history and plans. Before updating, compare the displayed history with the current account and stored state. Reject stale actions and leave unreadable history intact.

- [JVM tests](../../app/src/test/java/app/linesikeep/android/BackupReminderTest.kt) cover legacy history, exact day boundaries, overlapping selections and incomplete copies.
- [Device tests](../../app/src/androidTest/java/app/linesikeep/android/BackupReminderDeviceTest.kt) cover account isolation, stale actions, encrypted storage, reopening, unreadable history and plan replacement.
- Check **Entries** in both workspaces. Open backups, postpone a due reminder and reopen the app. A narrower copy should preserve the postponement. A matching copy should start a fresh 14-day interval. No reminder action requests notification access, schedules copies or starts an upload.
