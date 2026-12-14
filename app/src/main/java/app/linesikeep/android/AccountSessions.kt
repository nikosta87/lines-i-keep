package app.linesikeep.android

import java.util.concurrent.CancellationException

internal data class AccountTokens(val refresh: String, val access: String?)

/** Identity is per login, including a second login to the same server and user. */
internal class AccountSession(server: String?, val owner: String, initial: AccountTokens? = null, home: HomeWifi? = null) {
    @Volatile var addresses = server?.let { ServerAddresses(it, home) }
        private set
    val server get() = addresses?.external

    fun changeAddresses(next: ServerAddresses, persist: (AccountTokens) -> Unit) = synchronized(this) {
        checkValid()
        persist(checkNotNull(tokens))
        addresses = next
    }

    @Volatile var tokens = initial
        private set
    @Volatile private var retired = false

    fun checkValid() {
        if (retired) throw CancellationException("The journal account changed")
    }

    fun retire() { retired = true }
    fun update(value: AccountTokens) { tokens = value }
}

internal class AccountSessions {
    @Volatile var current = AccountSession(null, "demo")
        private set

    @Synchronized
    fun activate(session: AccountSession, persist: () -> Unit) {
        persist()
        current.retire()
        current = session
    }

    @Synchronized
    fun <T> whileValid(session: AccountSession, action: () -> T): T {
        session.checkValid()
        return action()
    }

    // Serialize refreshes per account. Other accounts (and logout) never wait for this network call.
    fun access(session: AccountSession, rejected: String?, renew: (String) -> AccountTokens,
               persist: (AccountTokens) -> Unit): String = synchronized(session) {
        session.checkValid()
        val previous = checkNotNull(session.tokens)
        val available = previous.access
        if (available != null && available != rejected) return@synchronized available
        val replacement = renew(previous.refresh)
        whileValid(session) {
            if (current === session && replacement.refresh != previous.refresh) persist(replacement)
            session.update(replacement)
            checkNotNull(replacement.access)
        }
    }
}
