package app.linesikeep.android

import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime

class PendingPostTest {
    private val date = LocalDate.of(2026, 11, 30)
    private val time = "2026-11-30T16:30:11.123456Z"
    private val attempt = PendingPost(date, time, "same", setOf("previous"))
    private fun matches(vararg rows: Pair<String, String>) =
        attempt.newMatches(rows.toList(), { it.first }, { it.second }).singleOrNull()?.first

    @Test fun distinguishesNewUploadFromIdenticalFilePreviouslyAttached() {
        assertEquals("new", matches("previous" to "same", "unrelated" to "different", "new" to "same"))
        assertNull(matches("previous" to "same"))
    }

    @Test fun ambiguousOrAbsentMatchesRequireExplicitUserDecision() {
        assertNull(matches("a" to "same", "b" to "same"))
        assertNull(matches("a" to "different"))
    }

    @Test fun postgresJsonbOrderingDoesNotChangeDocumentFingerprint() {
        val first = RichDocument(listOf(DeltaRun("text", """{"bold":true,"italic":true}""")))
        val second = RichDocument(listOf(DeltaRun("text", """{"italic":true,"bold":true}""")))
        fun signature(doc: RichDocument) = postFingerprint("journal", "entry", null, null, "", doc)
        assertEquals(signature(first), signature(second))
    }

    @Test fun serverDraftEntryIntentSurvivesCheckpointRoundtrip() {
        val draftEntry = attempt.copy(serverDraft = true, draftEntryPost = true)
        assertEquals(draftEntry, PendingPost.parse(draftEntry.json()))
    }

    @Test fun requestAndLookupUseServerPrecisionAndAccountZone() {
        assertEquals(time, postTime(date, "2026-11-30T16:30:11.123456789Z", "Europe/Berlin"))
        val now = Instant.parse("2026-12-01T00:30:00Z")
        assertEquals(now.toString(), postTime(date, null, "America/New_York", now))
        assertEquals("2026-11-30T11:00:00Z", postTime(date, null, "Europe/Berlin", now))
    }

    @Test fun movingADayHandlesMissingAndRepeatedLocalClockTimes() {
        val zone = momentZone("Europe/Berlin", "Asia/Tokyo")
        assertEquals("Europe/Berlin", zone.id)
        assertEquals("Asia/Tokyo", momentZone("", "Asia/Tokyo").id)
        val beforeGap = ZonedDateTime.of(2026, 3, 28, 2, 15, 30, 0, zone)
        val afterGap = momentOnDay(LocalDate.parse("2026-03-29"), beforeGap)
        assertEquals("2026-03-29T03:15:30+02:00[Europe/Berlin]", afterGap.toString())
        val afterOverlap = ZonedDateTime.of(2026, 10, 26, 2, 15, 30, 0, zone)
        val inOverlap = momentOnDay(LocalDate.parse("2026-10-25"), afterOverlap)
        assertEquals("2026-10-25T02:15:30+01:00[Europe/Berlin]", inOverlap.toString())
    }

    @Test fun quickLogRecoveryDistinguishesLocationsAndPhotoOnlyPlaceholders() {
        fun quick(place: String?) = postFingerprint(null, "", null, null, "", null, matchQuickPlace = true, placeJson = place)
        val berlin = """{"name":"Berlin","latitude":52.5,"longitude":13}"""
        val same = """{"longitude":13.0,"latitude":52.50,"name":"Berlin","city":"Berlin"}"""
        assertEquals(quick(berlin), quick(same))
        assertNotEquals(quick(berlin), quick(berlin.replace("52.5", "53.0")))
        assertNotEquals(quick(berlin), quick(null))
        val current = attempt.copy(matchQuickPlace = true)
        assertEquals(current, PendingPost.parse(current.json()))
        assertEquals(attempt, PendingPost.parse(attempt.json().apply { remove("matchQuickPlace") }))
    }

    @Test fun differentFormattingMustNotBeAcceptedAsTheOriginalAttempt() {
        fun fingerprint(attributes: String) = postFingerprint("journal", "title", null, null, "",
            RichDocument(listOf(DeltaRun("text", attributes))))
        assertNotEquals(fingerprint("""{"bold":true}"""), fingerprint("""{"italic":true}"""))
    }
}
