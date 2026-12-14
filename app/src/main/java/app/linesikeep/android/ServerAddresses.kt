package app.linesikeep.android

import org.json.JSONObject

/** The external base is also used for public links. A single-address account can still be LAN-only. */
internal data class ServerAddresses(val external: String, val home: HomeWifi? = null) {
    init {
        require(normalizedServerAddress(external) == external)
        if (home != null) {
            require(external.startsWith("https://"))
            require(home.internal != external)
        }
    }

    val needsHttpConsent get() = external.startsWith("http://") || home?.internal?.startsWith("http://") == true

    fun active(ssid: String?): String = home?.takeIf { it.ssid == ssid }?.internal ?: external

    fun route(address: String, ssid: String?): String {
        // Never rewrite a foreign origin, query, or a stale URL from an earlier configuration.
        require(address.startsWith("$external/"))
        return active(ssid) + address.removePrefix(external)
    }

    fun writeTo(data: JSONObject): JSONObject = data.put("server", external).put(
        "home_wifi", home?.let { JSONObject().put("ssid", it.ssid).put("internal", it.internal) }
    )

    companion object {
        fun read(data: JSONObject): ServerAddresses {
            val external = data.getString("server")
            val wifi = data.optJSONObject("home_wifi") ?: return ServerAddresses(external)
            return ServerAddresses(external, HomeWifi(wifi.getString("ssid"), wifi.getString("internal")))
        }
    }
}

internal data class HomeWifi(val ssid: String, val internal: String) {
    init {
        require(validSsid(ssid))
        require(normalizedServerAddress(internal) == internal)
    }
}

internal fun validSsid(name: String): Boolean =
    name.isNotBlank() && !name.equals("<unknown ssid>", ignoreCase = true) &&
        name.none { it.isISOControl() } && name.toByteArray().size <= 32

internal fun utf8Ssid(bytes: ByteArray): String? =
    bytes.decodeToString().takeIf { it.toByteArray().contentEquals(bytes) && validSsid(it) }

// WifiInfo returns a quoted UTF-8 string or unquoted hex bytes. Never trim significant spaces.
internal fun wifiName(raw: String?): String? {
    if (raw == null) return null
    val name = when {
        raw.length >= 2 && raw.first() == '"' && raw.last() == '"' -> raw.substring(1, raw.lastIndex)
        raw.length in 2..64 && raw.length % 2 == 0 && raw.all { it.digitToIntOrNull(16) != null } -> {
            val bytes = raw.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            utf8Ssid(bytes)
        }
        else -> null
    }
    return name?.takeIf(::validSsid)
}
