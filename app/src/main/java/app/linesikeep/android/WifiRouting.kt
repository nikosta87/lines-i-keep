package app.linesikeep.android

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow

internal data class ActiveWifi(val ssid: String, val network: Network)
internal data class JournalTarget(val url: String, val wifi: Network? = null)

internal class WifiRouting(context: Context) {
    private val app = context.applicationContext
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private val wifi by lazy { app.getSystemService(WifiManager::class.java) }

    fun defaultNetwork(): Network? = connectivity.activeNetwork

    fun permitted() = app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

    fun locationEnabled() = LocationManagerCompat.isLocationEnabled(app.getSystemService(LocationManager::class.java))

    // A worker can start before any Activity or network callback. Use the synchronous
    // snapshot for each call and never retain the last reported SSID as authorization.
    @Suppress("DEPRECATION")
    fun current(): ActiveWifi? {
        if (!permitted() || !locationEnabled()) return null
        return try {
            val network = connectivity.activeNetwork ?: return null
            val caps = connectivity.getNetworkCapabilities(network) ?: return null
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return null
            val name = wifiName(wifi?.connectionInfo?.ssid) ?: return null
            if (network == connectivity.activeNetwork) ActiveWifi(name, network) else null
        } catch (_: SecurityException) {
            null
        }
    }

    fun target(address: String, servers: ServerAddresses?): JournalTarget {
        if (servers?.home == null) return JournalTarget(address)
        val active = current()?.takeIf { it.ssid == servers.home.ssid }
        return JournalTarget(servers.route(address, active?.ssid), active?.network)
    }

    // Use Android's last results only when the user opens the chooser. Never initiate a scan.
    @Suppress("DEPRECATION")
    fun availableNames(): List<String> {
        if (!permitted() || !locationEnabled()) return emptyList()
        return try {
            wifi?.scanResults.orEmpty().mapNotNull { result ->
                if (Build.VERSION.SDK_INT >= 33) result.wifiSsid?.bytes?.let(::utf8Ssid) else result.SSID
            }.filter(::validSsid).distinct().sorted()
        } catch (_: SecurityException) {
            emptyList()
        }
    }

    // Only the foreground UI observes changes. The transport also checks at dispatch time.
    fun changes() = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { trySend(Unit) }
            override fun onLost(network: Network) { trySend(Unit) }
        }
        val provider = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { trySend(Unit) }
        }
        connectivity.registerDefaultNetworkCallback(callback)
        ContextCompat.registerReceiver(app, provider, IntentFilter(LocationManager.MODE_CHANGED_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        trySend(Unit)
        awaitClose {
            connectivity.unregisterNetworkCallback(callback)
            app.unregisterReceiver(provider)
        }
    }
}
