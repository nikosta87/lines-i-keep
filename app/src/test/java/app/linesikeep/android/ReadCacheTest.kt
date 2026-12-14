package app.linesikeep.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ReadCacheTest {
    @Test fun cachedMediaReplacesOnlyTheSourceAndPreservesNestedMetadata() {
        val address = "https://example.test/media/photo/preview?expires=1"
        val photo = JournalPhoto("photo", "Morning", "ready", original = address)
        fun cached(json: String) = RichDocument(listOf(DeltaRun(EMBED_MARKER.toString(), embed = json)))
            .durable(listOf(photo))?.runs?.single()
        assertEquals("photo", cached("""{"image":"$address"}""")?.mediaSource())
        for (key in listOf("url", "src", "id")) {
            val nested = cached("""{"image":{"$key":"$address","alt":"Coffee"}}""")
            assertEquals("photo", nested?.mediaSource())
            val image = JSONObject(checkNotNull(nested?.embed)).getJSONObject("image")
            assertEquals("Coffee", image.getString("alt"))
            assertEquals("photo", image.getString(key))
        }
        assertNull(cached("""{"image":{"alt":"Missing source"}}"""))
    }

    private val day = LocalDate.of(2026, 11, 30)
    private val snapshot = Snapshot(emptyList(), listOf(Mood("m", "Calm", 3)), listOf(Journal("j", "Journal")),
        Prompt("Write", "p"), weekStart = 1, clock = "twenty_four_hour", zoneId = "America/New_York", plus = true)

    private fun entry(id: String, text: String, revision: String) = Moment(id, day, "Title", text,
        journalId = "j", entryId = "entry-$id", revision = revision, rich = RichDocument.plain(text))

    @Test fun completedBackgroundSendsRemainVisibleAfterRefreshAndHaveBoundedHistory() {
        val cached = ReadCache.encode(snapshot, null)
        assertTrue(ReadCache.sentIds(cached).isEmpty())
        repeat(101) { ReadCache.recordDelivery(cached, "moment-$it") }
        val refreshed = ReadCache.decode(ReadCache.encode(snapshot, JSONObject(cached.toString())))
        assertEquals(100, refreshed.sentIds.size)
        assertFalse("moment-0" in refreshed.sentIds)
        assertTrue("moment-100" in refreshed.sentIds)
    }

    @Test fun savedMoodColorSupportsUnsignedArgbAndOldUncoloredCache() {
        val mood = snapshot.moods.single().copy(colorValue = 0xffcc3355L)
        val data = ReadCache.encode(snapshot.copy(moods = listOf(mood)), null)
        assertEquals(mood, ReadCache.decode(data).moods.single())
        data.getJSONArray("moods").getJSONObject(0).remove("color_value")
        assertNull(ReadCache.decode(data).moods.single().colorValue)
    }

    @Test fun offlineSearchUsesServerIdsEvenWhenCategoriesShareAName() {
        val response = JSONObject("""{
            "id":"moment","logged_date_tz":"2026-11-30",
            "tags":[{"id":"tag-1","name":"Alex"}],
            "people":[{"id":"person-1","name":"Alex"}],
            "completed_goals":[{"goal_id":"goal-1","title":"Alex","status":"success"}],
            "mood_activity":[{"activity":{"id":"activity-2","name":"Alex"},"mood":{"id":"extra-mood"}},{"activity":null}]
        }""")
        val moment = response.toMoment()
        val cached = ReadCache.encode(snapshot.copy(moments = listOf(moment)), null)
        val restored = ReadCache.decode(JSONObject(cached.toString())).moments.single()
        assertEquals(mapOf("tag-1" to "Alex"), restored.tags)
        assertEquals(mapOf("goal-1" to "Alex"), restored.goals)
        assertEquals(mapOf("person-1" to "Alex"), restored.people)
        assertEquals(mapOf("activity-2" to "Alex"), restored.activities)
        assertEquals(setOf("extra-mood"), restored.linkedMoodIds)

        val legacyRow = cached.getJSONArray("moments").getJSONObject(0)
        legacyRow.put("tags", org.json.JSONArray().put(JSONObject().put("name", "Alex")))
        legacyRow.remove("completed_goals")
        legacyRow.remove("people")
        legacyRow.remove("mood_activity")
        val legacy = ReadCache.decode(cached).moments.single()
        assertEquals(listOf("Alex"), legacy.labels)
        assertTrue(legacy.goals.isEmpty())
        assertEquals(listOf("Alex"), legacy.tagNames)
        assertTrue(legacy.tags.isEmpty())
        assertTrue(legacy.people.isEmpty())
        assertTrue(legacy.activities.isEmpty())
    }

    @Test fun confirmedWriteCanBeReadAfterRestartWithDraftStateAndPreferences() {
        val first = ReadCache.encode(snapshot, null)
        val written = entry("new", "all of my new prose", "r1").copy(draftEntry = true, pinned = true,
            zone = "America/New_York", place = "Station", labels = listOf("Trip", "Mia"), tagNames = listOf("Trip"))
        val bytes = ReadCache.upsert(first, written).toString()
        val offline = ReadCache.decode(JSONObject(bytes))
        assertEquals(written, offline.moments.single())
        assertTrue(offline.cached)
        assertEquals(snapshot.copy(moments = listOf(written), cached = true), offline)
    }

    @Test fun aPreviewRetainsFullTextOnlyForSameEntryAndRevision() {
        val original = entry("moment", "old complete text", "r1")
        val saved = ReadCache.encode(snapshot.copy(moments = listOf(original)), null)
        val preview = original.copy(body = "preview", rich = null)
        fun fresh(m: Moment) = ReadCache.decode(ReadCache.encode(snapshot.copy(moments = listOf(m)), saved)).moments.single()
        assertEquals(original.rich, fresh(preview).rich)
        assertEquals(original.body, fresh(preview).body)
        assertNull(fresh(preview.copy(revision = "r2")).rich)
        assertNull(fresh(preview.copy(entryId = "different")).rich)
        assertNull(fresh(preview.copy(revision = null)).rich)
        val changed = preview.copy(revision = "r2", body = "replacement", rich = RichDocument.plain("replacement"), draftEntry = true)
        assertEquals(changed, ReadCache.decode(ReadCache.upsert(saved, changed)).moments.single())
    }

    @Test fun preservesLegacyCacheWithoutInventingKnownDraftStatus() {
        val encoded = ReadCache.encode(snapshot.copy(moments = listOf(entry("x", "old text", "1"))), null)
        listOf("week_start", "zone", "clock", "prompt_id", "plus").forEach(encoded::remove)
        encoded.getJSONArray("moments").getJSONObject(0).getJSONObject("entry").remove("is_draft")
        val legacy = ReadCache.decode(encoded)
        assertEquals("old text", legacy.moments.single().body)
        assertFalse(legacy.moments.single().draftStatusKnown)
        assertEquals(0, legacy.weekStart)
        assertEquals("system", legacy.clock)
        assertEquals(ZoneId.systemDefault().id, legacy.zoneId)
        assertFalse(ReadCache.decode(ReadCache.encode(legacy, encoded)).moments.single().draftStatusKnown)
    }

    @Test fun stripsSignedMediaUrlsAndRetainsIdsAndType() {
        val id = "59d4bb7a-0f40-4e80-beda-d0d9289a2123"
        val signed = "https://example.invalid/thumbnail?token=secret"
        val photo = JournalPhoto(id, "cat.jpg", "ready", thumbnail = signed, original = signed, immichId = "asset")
        val attached = entry("moment", "", "r2").copy(photos = listOf(photo), mediaCount = 1,
            rich = RichDocument(listOf(DeltaRun(EMBED_MARKER.toString(), embed = JSONObject().put("image", signed).toString()))))
        val encoded = ReadCache.encode(snapshot.copy(moments = listOf(attached)), null).toString()
        assertFalse(encoded.contains("secret"))
        val decoded = ReadCache.decode(JSONObject(encoded)).moments.single()
        assertEquals(photo.copy(thumbnail = null, original = null), decoded.photos.single())
        assertEquals(id, decoded.rich!!.runs.single().mediaSource())
    }

    @Test fun backdatedWriteRemainsInTheBoundedCache() {
        val initial = (1..100).map { entry(it.toString(), "text", "r1").copy(date = day.minusDays(it.toLong())) }
        val before = ReadCache.encode(snapshot.copy(moments = initial), null)
        val old = entry("backdated", "Recovered writing", "r2").copy(date = day.minusYears(3))
        val after = ReadCache.decode(ReadCache.upsert(before, old))
        assertEquals(100, after.moments.size)
        assertTrue(old in after.moments)
        assertFalse(initial.last() in after.moments)
    }
}
