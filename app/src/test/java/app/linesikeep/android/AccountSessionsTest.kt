package app.linesikeep.android

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class AccountSessionsTest {
    @Test fun delayedRefreshCannotPublishIntoAnotherLogin() {
        val sessions = AccountSessions()
        val a = AccountSession("https://a.example", "a", AccountTokens("a-refresh", "a-old"))
        sessions.activate(a) {}
        val started = CountDownLatch(1)
        val reply = CountDownLatch(1)
        val persisted = mutableListOf<String>()
        val executor = Executors.newSingleThreadExecutor()
        try {
            val stale = executor.submit<Boolean> {
                try {
                    sessions.access(a, "a-old", {
                        started.countDown()
                        check(reply.await(5, TimeUnit.SECONDS))
                        AccountTokens("rotated-a", "late-a")
                    }, { persisted.add(it.refresh) })
                    false
                } catch (_: CancellationException) { true }
            }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            val b = AccountSession("https://b.example", "b", AccountTokens("b-refresh", "b-access"))
            sessions.activate(b) { persisted.add("b-refresh") }
            reply.countDown()
            assertTrue(stale.get(5, TimeUnit.SECONDS))
            assertSame(b, sessions.current)
            assertEquals(AccountTokens("b-refresh", "b-access"), b.tokens)
            assertEquals(listOf("b-refresh"), persisted)
        } finally {
            reply.countDown()
            executor.shutdownNow()
        }
    }

    @Test fun simultaneousUnauthorizedRequestsReuseTheNewToken() {
        val sessions = AccountSessions()
        val account = AccountSession("https://a.example", "a", AccountTokens("refresh", "expired"))
        sessions.activate(account) {}
        val renewals = AtomicInteger()
        val ready = CountDownLatch(2)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val calls = List(2) {
                executor.submit<String> {
                    ready.countDown()
                    check(ready.await(5, TimeUnit.SECONDS))
                    sessions.access(account, "expired", { refresh ->
                        renewals.incrementAndGet()
                        AccountTokens(refresh, "new")
                    }, { fail("An unchanged refresh token should not be rewritten") })
                }
            }
            assertEquals(listOf("new", "new"), calls.map { it.get(5, TimeUnit.SECONDS) })
            assertEquals(1, renewals.get())
        } finally { executor.shutdownNow() }
    }

    @Test fun failedLoginPersistenceKeepsThePreviousSessionActive() {
        val sessions = AccountSessions()
        val a = AccountSession("https://a.example", "a", AccountTokens("refresh-a", null))
        sessions.activate(a) {}
        val candidate = AccountSession("https://b.example", "b", AccountTokens("refresh-b", null))
        assertEquals("access-b", sessions.access(candidate, null, { AccountTokens("rotated-b", "access-b") },
            { fail("Candidate must not replace the stored login before activation") }))
        assertThrows(java.io.IOException::class.java) { sessions.activate(candidate) { throw java.io.IOException() } }
        assertSame(a, sessions.current)
        sessions.whileValid(a) {}
    }
}
