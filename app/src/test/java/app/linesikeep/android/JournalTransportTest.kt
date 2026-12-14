package app.linesikeep.android

import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

class JournalTransportTest {
    @Test fun privateAddressesRequirePermissionForBothProtocols() {
        val transport = JournalTransport({ false })
        for (host in listOf("10.0.2.2", "192.168.1.50", "172.20.1.1", "169.254.1.2", "[fd00::1]", "[fe80::2]")) {
            for (scheme in listOf("http", "https")) {
                assertThrows(LocalNetworkPermissionRequired::class.java) {
                    transport.journalCall("$scheme://$host:8000/api/v1/journals/")
                }
            }
        }
        assertEquals(SendStatus.Waiting, sendFailureStatus(LocalNetworkPermissionRequired()))
        assertEquals(SendStatus.Review, sendFailureStatus(LocalNetworkPermissionRequired(), importUnconfirmed = true))
    }

    @Test fun deniedMdnsNeverAttemptsResolution() {
        val transport = JournalTransport({ false }, Dns { error("No network access before permission") })
        listOf("http://Diary.LOCAL/", "https://diary.local.:8080/").forEach {
            assertThrows(LocalNetworkPermissionRequired::class.java) { transport.journalCall(it) }
        }
    }

    @Test fun splitDnsAndRevocationAreCheckedForEachHttpCall() {
        var granted = false
        var lookups = 0
        val transport = JournalTransport({ granted }, Dns {
            lookups++
            listOf(InetAddress.getByName("192.168.1.12"))
        })
        val address = "http://journal.example.test:8080/api/v1/media/upload"
        assertThrows(LocalNetworkPermissionRequired::class.java) { transport.journalCall(address) }
        granted = true
        val request = transport.journalCall(address).request()
        assertEquals("journal.example.test:8080", request.header("Host"))
        assertEquals("journiv-lan.invalid", request.url.host)
        assertEquals("/api/v1/media/upload", request.url.encodedPath)
        assertEquals(2, lookups)
        granted = false
        assertThrows(LocalNetworkPermissionRequired::class.java) { transport.journalCall(address) }
    }

    @Test fun httpsSplitDnsIsCheckedWithoutChangingHostnameOrTls() {
        val transport = JournalTransport({ false }, Dns { listOf(InetAddress.getByName("192.168.1.22")) })
        val url = "https://diary.example.test:8443/path"
        val call = transport.journalCall(url)
        assertEquals(url, call.request().url.toString())
        assertThrows(LocalNetworkPermissionRequired::class.java) { call.execute().close() }
        assertEquals("203.0.113.1", transport.journalCall("https://203.0.113.1").request().url.host)
    }

    @Test fun loopbackDoesNotRequireNearbyDevices() {
        val transport = JournalTransport({ false })
        assertEquals("[::1]:8100", transport.journalCall("http://[::1]:8100/").request().header("Host"))
        assertEquals("127.0.0.1", transport.journalCall("http://127.0.0.1/").request().header("Host"))
    }

    @Test fun momentPostIsNotReplayedAfterProxy503() {
        val json = """{"title":"One moment"}"""
        val calls = exercise("POST", json.toRequestBody("application/json".toMediaType()), 503)
        assertEquals(listOf(json), calls)
    }

    @Test fun mediaPostIsNotReplayedAfterProxy503() {
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", "test.txt", "fixture photo bytes".toRequestBody())
            .build()
        val calls = exercise("POST", form, 503)
        assertEquals(1, calls.size)
        assertTrue(calls.single().contains("fixture photo bytes"))
    }

    @Test fun bulkDeleteIsNotReplayedAfterProxy503() {
        assertEquals(listOf(""), exercise("DELETE", null, 503))
    }

    @Test fun readCanFollowImmediateRetryAfter() {
        assertEquals(2, exercise("GET", null, 200).size)
    }

    // The proxy sees a complete request and responds 503 after the simulated commit.
    // A second request would succeed, making an unwanted replay observable on both sides.
    private fun exercise(method: String, body: RequestBody?, expectedStatus: Int): List<String> {
        val requests = mutableListOf<String>()
        val failure = AtomicReference<Throwable>()
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val worker = thread(isDaemon = true, name = "linesikeep-test-proxy") {
            try {
                while (!server.isClosed && requests.size < 2) {
                    server.accept().use { socket ->
                        socket.soTimeout = 5000
                        val input = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                        check(input.readLine().startsWith("$method "))
                        var size = 0
                        while (true) {
                            val line = checkNotNull(input.readLine())
                            if (line.isEmpty()) break
                            if (line.startsWith("Content-Length:", true)) size = line.substringAfter(':').trim().toInt()
                        }
                        val text = CharArray(size)
                        var offset = 0
                        while (offset < size) {
                            val count = input.read(text, offset, size - offset)
                            check(count > 0)
                            offset += count
                        }
                        requests.add(text.concatToString())
                        val status = if (requests.size == 1) "503 Service Unavailable\r\nRetry-After: 0" else "200 OK"
                        socket.getOutputStream().write("HTTP/1.1 $status\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    }
                }
            } catch (e: Throwable) {
                if (!(server.isClosed && e is SocketException)) failure.set(e)
            }
        }
        try {
            JournalTransport({ false }).journalRequest("http://127.0.0.1:${server.localPort}/fixture", method, body).use {
                assertEquals(expectedStatus, it.code)
            }
        } finally {
            server.close()
            worker.join(6000)
            failure.get()?.let { throw AssertionError("Test proxy failed", it) }
            check(!worker.isAlive)
        }
        return requests
    }
}
