package app.linesikeep.android

import java.io.IOException
import java.net.ServerSocket
import java.net.InetAddress
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Test

class EarlyCloseTest {
    @Test fun connectionClosedAfterReadingTheRequestBeforeSendingAnyHeaders() {
        val loopback = InetAddress.getByName("127.0.0.1")
        ServerSocket(0, 1, loopback).use { server ->
            server.soTimeout = 5000
            val responder = thread(isDaemon = true) {
                server.accept().use { socket ->
                    socket.soTimeout = 5000
                    val input = socket.getInputStream().bufferedReader()
                    while (!input.readLine().isNullOrEmpty()) {}
                }
            }
            val error = assertThrows(IOException::class.java) {
                JournalTransport({ true }).journalRequest("http://127.0.0.1:${server.localPort}/api/v1/moments").close()
            }
            responder.join(6000)
            assertEquals(SendStatus.Waiting, sendFailureStatus(error))
        }
    }

    @Test fun connectionLossDoesNotExcuseAnInvalidCertificate() {
        val disconnected = javax.net.ssl.SSLException("connection lost")
        assertEquals(SendStatus.Waiting, sendFailureStatus(disconnected, offline = true))
        assertEquals(SendStatus.Review, sendFailureStatus(disconnected))
        val badCertificate = javax.net.ssl.SSLHandshakeException("handshake").apply {
            initCause(java.security.cert.CertificateException("invalid", java.io.EOFException()))
        }
        assertEquals(SendStatus.Review, sendFailureStatus(badCertificate, offline = true))
        assertEquals(SendStatus.Review, sendFailureStatus(IOException(badCertificate)))
        assertEquals(SendStatus.Review, sendFailureStatus(java.io.EOFException(), importUnconfirmed = true))
    }
}
