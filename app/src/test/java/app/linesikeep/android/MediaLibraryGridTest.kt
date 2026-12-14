package app.linesikeep.android

import java.time.YearMonth
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MediaLibraryGridTest {
    private fun item(id: String, date: String, kind: String = "image") = JSONObject().put("id", id)
        .put("moment_id", "moment-$id").put("media_type", kind).put("upload_status", "completed")
        .put("logged_date_tz", date).put("logged_at_utc", "2026-03-01T00:01:00Z").put("created_at", "2026-05-04T15:00:00Z")
        .put("signed_thumbnail_url", "/thumbnail/$id").put("signed_url", "/original/$id")

    private fun page(vararg rows: JSONObject) = JSONObject().put("items", JSONArray(rows.toList()))

    @Test fun barMonthFollowsScrolledMediaAndAccountsForFullWidthDividers() {
        val groups = mediaMonths(listOf(
            LibraryMediaItem.parse(item("first", "2026-03-20")),
            LibraryMediaItem.parse(item("second", "2026-03-01")),
            LibraryMediaItem.parse(item("third", "2026-02-01")),
            LibraryMediaItem.parse(item("fourth", "2025-12-31")),
        ))
        assertNull(mediaMonthAt(emptyMap(), 0))
        // Status, March tiles, February divider, February tile, December divider and tile, footer
        val march = YearMonth.of(2026, 3)
        val feb = YearMonth.of(2026, 2)
        val dec = YearMonth.of(2025, 12)
        assertEquals(listOf(march, march, march, march, feb, feb, dec, dec),
            (0..7).map { mediaMonthAt(groups, it) })
    }

    @Test fun groupsByLocalMomentMonthAcrossPagesAndKeepsTheOwningMoment() {
        var scope = LibraryMediaPage()
        val response = page(item("first", "2026-02-28"), item("second", "2026-03-01", "video").put("logged_at_utc", "2026-03-01T00:01:00+00:00"))
            .put("next_cursor_logged_at_utc", "2026-03-01T00:01:00+00:00").put("next_cursor_id", "second")
        scope = scope.withResponse(response, null)
        val cursor = requireNotNull(scope.next)
        assertTrue(mediaLibraryPath("a journal", cursor).contains("&journal_id=a+journal&cursor_logged_at_utc=2026-03-01T00%3A01%3A00%2B00%3A00&cursor_id=second"))
        scope = scope.withResponse(page(item("first", "2026-02-28"), item("third", "2026-02-27", "audio")), cursor)
        val months = mediaMonths(scope.items)
        assertEquals(listOf(YearMonth.of(2026, 3), YearMonth.of(2026, 2)), months.keys.toList())
        assertEquals(listOf("first", "third"), months.values.last().map { it.photo.id })
        val selected = months.values.first().single()
        assertEquals("moment-second", selected.momentId)
        assertEquals("video", selected.photo.mediaKind)
        assertEquals("/thumbnail/second", selected.photo.thumbnail)
        assertNull(scope.next)
    }

    @Test fun emptyCursorPageContinuesAndRepeatedCursorStops() {
        var scope = LibraryMediaPage()
        val empty = page().put("next_cursor_logged_at_utc", "2026-01-02T00:00:00Z").put("next_cursor_id", "media")
        scope = scope.withResponse(empty, null)
        val cursor = requireNotNull(scope.next)
        assertFalse(mediaLibraryPath(null, cursor).contains("journal_id"))
        scope = scope.withResponse(empty, cursor)
        assertNull(scope.next)
        scope = scope.withResponse(page(item("new", "2026-01-01")), null)
        assertEquals("new", scope.items.single().photo.id)
    }

    @Test fun midnightCursorUsesActualUtcOfMatchingMediaAndOtherwisePreservesServerCursor() {
        val response = page(item("boundary", "2026-03-01").put("logged_at_utc", "2026-02-28T22:45:13.123456Z"))
            .put("next_cursor_logged_at_utc", "2026-03-01T00:00:00Z").put("next_cursor_id", "boundary")
        val corrected = LibraryMediaPage().withResponse(response, null)
        assertEquals("&cursor_logged_at_utc=2026-02-28T22%3A45%3A13.123456Z&cursor_id=boundary", corrected.next)
        response.put("next_cursor_id", "unlisted")
        assertEquals(response.momentCursor(), LibraryMediaPage().withResponse(response, null).next)
        response.remove("next_cursor_id")
        assertNull(LibraryMediaPage().withResponse(response, null).next)
    }
}
