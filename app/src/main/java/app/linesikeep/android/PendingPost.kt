package app.linesikeep.android

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Written into the encrypted draft before sending a POST whose server ID is not known yet. */
data class PendingPost(
    val date: LocalDate,
    val time: String,
    val fingerprint: String,
    val previousIds: Set<String>,
    val pickId: String? = null,
    val serverDraft: Boolean = false,
    val draftEntryPost: Boolean = false,
    val matchQuickPlace: Boolean = false,
) {
    fun json() = JSONObject().put("date", date.toString()).put("time", time)
        .put("fingerprint", fingerprint).put("previous", JSONArray(previousIds.toList()))
        .put("pick", pickId).put("serverDraft", serverDraft).put("draftEntryPost", draftEntryPost).put("matchQuickPlace", matchQuickPlace)

    companion object {
        fun parse(value: JSONObject): PendingPost {
            val ids = value.getJSONArray("previous")
            return PendingPost(LocalDate.parse(value.getString("date")), value.getString("time"),
                value.getString("fingerprint"), (0 until ids.length()).map { ids.getString(it) }.toSet(),
                value.textOrNull("pick"), value.optBoolean("serverDraft"), value.optBoolean("draftEntryPost"), value.optBoolean("matchQuickPlace"))
        }
    }
}

internal fun momentZone(recorded: String?, preferred: String): ZoneId =
    sequenceOf(recorded, preferred).filterNotNull().firstNotNullOfOrNull {
        runCatching { ZoneId.of(it) }.getOrNull()
    } ?: ZoneId.systemDefault()

/** Keep the moment's local clock time when moving to another day, including its offset in a DST overlap. */
internal fun momentOnDay(date: LocalDate, previous: ZonedDateTime): ZonedDateTime =
    ZonedDateTime.ofLocal(date.atTime(previous.toLocalTime()), previous.zone, previous.offset)

internal fun Snapshot.todayInJournalZone(): LocalDate = LocalDate.now(momentZone(null, zoneId))

internal fun postTime(date: LocalDate, override: String?, zoneId: String, now: Instant = Instant.now()): String {
    val zone = runCatching { ZoneId.of(zoneId) }.getOrDefault(ZoneId.systemDefault())
    val instant = override?.let(Instant::parse) ?: if (date == now.atZone(zone).toLocalDate()) now
        else date.atTime(12, 0).atZone(zone).toInstant()
    return instant.truncatedTo(ChronoUnit.MICROS).toString()
}

internal fun postFingerprint(journal: String?, title: String, mood: String?, prompt: String?, note: String, document: RichDocument?,
                             matchQuickPlace: Boolean = false, placeJson: String? = null): String {
    val fields = JSONArray().put(journal).put(title).put(mood).put(prompt).put(note).put(document?.toDelta())
    if (matchQuickPlace) {
        val place = placeJson?.let(::JSONObject)
        fields.put(place?.optString("name")).put(place?.optDouble("latitude")).put(place?.optDouble("longitude"))
    }
    val encoded = canonicalPostJson(fields)
    return MessageDigest.getInstance("SHA-256").digest(encoded.toByteArray()).hexDigest()
}

// PostgreSQL JSONB can reorder object keys. Array order carries the rich-text operation order.
internal fun canonicalPostJson(value: Any?): String = when (value) {
    null, JSONObject.NULL -> "null"
    is JSONObject -> value.keys().asSequence().sorted().joinToString(",", "{", "}") { key ->
        JSONObject.quote(key) + ":" + canonicalPostJson(value.get(key))
    }
    is JSONArray -> (0 until value.length()).joinToString(",", "[", "]") { canonicalPostJson(value.opt(it)) }
    is String -> JSONObject.quote(value)
    else -> value.toString()
}

internal fun ByteArray.hexDigest() = joinToString("") { "%02x".format(it) }

internal fun <T> PendingPost.newMatches(rows: List<T>, id: (T) -> String, fingerprintOf: (T) -> String?): List<T> =
    rows.filter { id(it) !in previousIds && fingerprintOf(it) == fingerprint }
