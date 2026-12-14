package app.linesikeep.android

import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

private const val LAN_HOST = "journiv-lan.invalid"

internal class LocalNetworkPermissionRequired : UnknownHostException()

internal fun InetAddress.requiresLocalAccess() = !isLoopbackAddress && isLocalDestination()

internal class JournalTransport(
    private val hasLocalAccess: () -> Boolean,
    private val resolver: Dns = Dns.SYSTEM,
    private val route: (String) -> JournalTarget = { JournalTarget(it) },
) {
    // Android gates mDNS itself. Check .local before resolving it, and check ordinary
    // names after resolution so that split DNS is handled on the current network.
    private fun checkedDns(dns: Dns) = Dns { host ->
        checkName(host)
        dns.lookup(host).also { addresses ->
            if (addresses.any { it.requiresLocalAccess() } && !hasLocalAccess()) {
                throw LocalNetworkPermissionRequired()
            }
        }
    }

    private fun checkName(host: String) {
        if (host.trimEnd('.').endsWith(".local", ignoreCase = true) && !hasLocalAccess()) {
            throw LocalNetworkPermissionRequired()
        }
    }

    private val client = OkHttpClient.Builder()
        .dns(checkedDns(resolver))
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .build()

    fun journalRequest(
        address: String, method: String = "GET", body: RequestBody? = null,
        token: String? = null, isJson: Boolean = true,
    ): Response = journalCall(address, method, body, token, isJson).execute()

    internal fun journalCall(
        address: String, method: String = "GET", body: RequestBody? = null,
        token: String? = null, isJson: Boolean = true,
    ): Call {
        val target = route(address)
        val url = target.url.toHttpUrl()
        val network = target.wifi
        // Bind DNS and sockets to the selected Wi-Fi. A disappearing network must never
        // redirect an internal request to cellular, another Wi-Fi or a system proxy.
        val dns = if (network == null) resolver else Dns { network.getAllByName(it).toList() }
        val connection = if (network == null) client else client.newBuilder()
            .socketFactory(network.socketFactory)
            .proxy(Proxy.NO_PROXY)
            .dns(checkedDns(dns))
            .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
            .addNetworkInterceptor { chain ->
                if (route(address) != target) throw UnknownHostException("Wi-Fi changed")
                chain.proceed(chain.request())
            }
            .build()
        // A proxy can return 503 with Retry-After: 0 after a write has reached the server.
        // Replaying a bulk DELETE could include newly unused records beyond the first deletion.
        val mutationBody = if (method == "DELETE" && body == null) ByteArray(0).toRequestBody() else body
        val requestBody = if ((method == "POST" || method == "DELETE") && mutationBody != null && !mutationBody.isOneShot()) object : RequestBody() {
            override fun contentType() = mutationBody.contentType()
            override fun contentLength() = mutationBody.contentLength()
            override fun writeTo(sink: BufferedSink) = mutationBody.writeTo(sink)
            override fun isDuplex() = mutationBody.isDuplex()
            override fun isOneShot() = true
        } else mutationBody
        val request = Request.Builder().method(method, requestBody)
        if (isJson) request.header("Accept", "application/json").header("X-Journiv-Client", "legacy")
        if (token != null) request.header("Authorization", "Bearer $token")
        if (url.isHttps) {
            checkName(url.host)
            // OkHttp can skip its DNS hook for a literal IP.
            if ((':' in url.host || url.host.all { it.isDigit() || it == '.' }) &&
                InetAddress.getByName(url.host).requiresLocalAccess() && !hasLocalAccess()
            ) throw LocalNetworkPermissionRequired()
            return connection.newCall(request.url(url).build())
        }

        // Resolve once, reject mixed/public answers, then pin this call to the resulting local IPs.
        // The synthetic name is the sole Android cleartext exception and never uses public DNS.
        checkName(url.host)
        val addresses = dns.lookup(url.host)
        require(addresses.isNotEmpty() && addresses.all { it.isLocalDestination() }) {
            tr(R.string.text_http_is_only_available_for_servers_with_a)
        }
        if (addresses.any { it.requiresLocalAccess() } && !hasLocalAccess()) {
            throw LocalNetworkPermissionRequired()
        }
        val host = if (':' in url.host) "[${url.host}]" else url.host
        val hostHeader = if (url.port == 80) host else "$host:${url.port}"
        val lanClient = connection.newBuilder()
            .proxy(Proxy.NO_PROXY)
            .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
            .dns { name -> if (name == LAN_HOST) addresses else throw UnknownHostException(name) }
            .build()
        return lanClient.newCall(request.url(url.newBuilder().host(LAN_HOST).build()).header("Host", hostHeader).build())
    }
}

private fun InetAddress.isLocalDestination() = isSiteLocalAddress || isLinkLocalAddress || isLoopbackAddress ||
    (address.size == 16 && (address.first().toInt() and 0xfe) == 0xfc)
