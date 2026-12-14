package app.linesikeep.android

import java.io.IOException
import java.util.concurrent.CancellationException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ServerAddressesTest {
    private val external = "https://diary.example.org/journiv"
    private val internal = "http://192.168.1.15:8080/home"
    private val home = HomeWifi("My Wi-Fi", internal)
    private val servers = ServerAddresses(external, home)

    @Test fun existingHttpAddressBecomesInternalAndRequiresExplicitConsent() {
        val form = ServerForm(ServerAddresses(internal))
        form.toggle(true)
        assertEquals(internal, form.internal)
        assertEquals("", form.external)
        assertTrue(form.needsConsent)
        assertFalse(form.confirmed)
        assertNull(form.addresses)
        form.external = external
        form.name = home.ssid
        assertEquals(servers, form.addresses)
        form.toggle(false)
        assertEquals(ServerAddresses(external), form.addresses)
        assertFalse(form.needsConsent)
    }

    @Test fun formNeverSubmitsAHiddenWifiRuleOrAnInvalidAddress() {
        val form = ServerForm(servers)
        form.name = ""
        assertNull(form.addresses)
        form.name = home.ssid
        form.external = internal
        assertNull(form.addresses)
        form.external = external
        form.internal = external
        assertNull(form.addresses)
        form.internal = "https://home.example.test//api/v1"
        assertNull(form.addresses)
        form.toggle(false)
        assertEquals(ServerAddresses(external), form.addresses)
    }

    @Test fun exactNameRequiredAndUnknownOrChangedWifiAlwaysUsesExternal() {
        assertEquals(internal, servers.active("My Wi-Fi"))
        for (ssid in listOf(null, "", "my wi-fi", " My Wi-Fi", "My Wi-Fi ", "My Wi-Fi Guest", "<unknown ssid>")) {
            assertEquals(external, servers.active(ssid))
        }
        assertEquals(internal, ServerAddresses(internal).active(null))
        assertEquals(external, ServerAddresses(external).active(home.ssid))
    }

    @Test fun namesPreserveQuotesSpacesCaseAndNonAsciiOctets() {
        assertEquals(" Küche 5G ", wifiName("\" Küche 5G \""))
        assertEquals("a\"b", wifiName("\"a\"b\""))
        assertEquals("Café", wifiName("436166c3a9"))
        assertEquals("Cafe", wifiName("\"Cafe\""))
        for (name in listOf(null, "", "ff", "00", "12a", "<unknown ssid>", "\"<unknown ssid>\"", "\" \"")) {
            assertNull(wifiName(name))
        }
        assertTrue(validSsid("ä".repeat(16)))
        assertFalse(validSsid("ä".repeat(17)))
    }

    @Test fun requestsSwitchWithoutChangingTheOwnerOrRewritingEncodedMediaPaths() {
        var ssid: String? = home.ssid
        val transport = JournalTransport({ true }, route = { JournalTarget(servers.route(it, ssid)) })
        for (path in listOf("/api/v1/auth/refresh", "/api/v1/media/asset/file?signature=a%2Bb%3D", "/api/v1/moments/1")) {
            ssid = home.ssid
            val local = transport.journalCall(external + path).request()
            assertEquals("192.168.1.15:8080", local.header("Host"))
            assertEquals("http://journiv-lan.invalid:8080/home$path", local.url.toString())
            ssid = null
            assertEquals(external + path, transport.journalCall(external + path).request().url.toString())
        }
        assertThrows(IllegalArgumentException::class.java) { servers.route("${external}evil/api", home.ssid) }
        assertThrows(IllegalArgumentException::class.java) { servers.route("https://other.example.org/api", home.ssid) }
    }

    @Test fun onlyHttpsMayBeTheDefaultWhenSwitching() {
        assertThrows(IllegalArgumentException::class.java) { ServerAddresses("http://192.168.1.1", home) }
        assertThrows(IllegalArgumentException::class.java) { ServerAddresses(external, home.copy(internal = external)) }
        assertThrows(IllegalArgumentException::class.java) { HomeWifi(" ", internal) }
        assertThrows(IllegalArgumentException::class.java) { HomeWifi("Home", "http://user:pass@server") }
        assertTrue(servers.needsHttpConsent)
        assertFalse(servers.copy(home = home.copy(internal = "https://diary.local")).needsHttpConsent)
    }

    @Test fun oldCredentialsRoundTripAndRemovingWifiErasesTheName() {
        val data = JSONObject().put("server", internal).put("owner", "old").put("refresh", "token")
        assertEquals(ServerAddresses(internal), ServerAddresses.read(data))
        servers.writeTo(data)
        assertEquals(servers, ServerAddresses.read(JSONObject(data.toString())))
        assertEquals("old", data.getString("owner"))
        assertEquals("token", data.getString("refresh"))
        ServerAddresses(external).writeTo(data)
        assertFalse(data.has("home_wifi"))
        assertEquals(external, ServerAddresses.read(data).active(home.ssid))
    }

    @Test fun failedChangesKeepTheOriginalAddressesAndRotatedCredentials() {
        val account = AccountSession(internal, "local-owner", AccountTokens("token", "access"))
        account.update(AccountTokens("refreshed", "access2"))
        assertThrows(IOException::class.java) { account.changeAddresses(servers) { throw IOException() } }
        assertEquals(internal, account.server)
        account.changeAddresses(servers) { assertEquals("refreshed", it.refresh) }
        assertEquals("local-owner", account.owner)
        assertEquals(servers, account.addresses)
        account.retire()
        assertThrows(CancellationException::class.java) {
            account.changeAddresses(ServerAddresses(internal)) { fail("A retired session must not write credentials") }
        }
    }
}
