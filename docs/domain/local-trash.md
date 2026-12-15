# Local Trash

[User guide](../using-lines-i-keep.md#recover-a-device-entry) · [Reader actions](../../app/src/main/java/app/linesikeep/android/ReaderActions.kt) · [Moments](moments.md) · [Device backups](../features/backups.md)

## Moving and restoring

**Move to Trash** is an explicit choice in the device reader. Confirmation moves the entire saved moment, including a check-in without writing. The move takes effect immediately. **Undo** restores that particular removal. Closing the message, navigating away or restarting the app leaves the item in Trash. There is no automatic expiry.

**Settings → Journal → Trash** lists removals newest first, including entries from journals hidden on the timeline. **Restore** preserves the original ID, date, journal, formatting, pin and attachments. It leaves journal visibility unchanged. **Delete permanently** in Trash needs confirmation and has no Undo. The separate permanent deletion action in the reader, deleting just the writing, discarding drafts and deleting on Journiv keep their existing behavior.

For untitled items, the card, accessibility labels and confirmation use the first meaningful line of writing or notes and the original local time when available. A check-in without text uses its mood or the check-in label. This helps distinguish removals from the same day.

## Storage and concurrent edits

[LocalTrash](../../app/src/main/java/app/linesikeep/android/LocalTrash.kt) moves the original JSON row between `moments` and an optional `trash` array in the encrypted device diary. Older diaries without the array start with an empty Trash. Each removal wraps the row in a fresh `trashId` and a `removedAt` timestamp. A stale confirmation cannot move a changed moment. Undo, restore and permanent deletion check the removal ID and contents so they cannot affect a later removal of the same moment.

[JournalData](../../app/src/main/java/app/linesikeep/android/JournalData.kt) checks the active device workspace and writes both arrays together under the media lock. It reopens the diary to verify the write. A saved or recoverable edit, a voice recording tied to the edit or an unfinished copy to a Journiv account blocks the move. Resolve that work first. Completed copies and transfer receipts remain intact.

Trash retains local media references. After permanent deletion, cleanup checks the live diary, other Trash items, drafts, recovery records, transfer checkpoints, recordings and active Undo references. If storage cannot be inspected safely, leave the files for a later cleanup.

## Copies and recovery

The timeline, calendar, search, collection exports, new device backups and [copies to Journiv](../../app/src/main/java/app/linesikeep/android/DiaryTransfer.kt) use live moments. A copy offer checks the remaining IDs again before sending. Moving a moment cannot change earlier exports, backups or server copies.

[Backup restore](../../app/src/main/java/app/linesikeep/android/DiaryRestore.kt) reserves the IDs of moments in Trash. Preview and restore skip those moments and drafts that edit them, even if the draft ID is new. Use **Restore** in Trash to recover one. Permanent deletion releases the ID, so a later restore from an older backup can add it again.

## Verification

- [JVM tests](../../app/src/test/java/app/linesikeep/android/TrashArchiveTransferTest.kt) cover draft references, changed transfer selections and completed receipts.
- [Device tests](../../app/src/androidTest/java/app/linesikeep/android/LocalTrashDeviceTest.kt) cover reopening, restoring pinned entries with inline media, stale actions, blocked moves, shared files and archive conflicts.
- Check the reader with a device check-in and an entry from a hidden journal. Try Undo, then repeat the move and reopen the app. Restore one item, cancel permanent deletion on the other and confirm that the journal stays hidden. Check that the Journiv reader offers no local Trash action.
