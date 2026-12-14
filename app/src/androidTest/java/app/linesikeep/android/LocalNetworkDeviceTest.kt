package app.linesikeep.android

import android.Manifest
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.security.NetworkSecurityPolicy
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress

@RunWith(AndroidJUnit4::class)
class LocalNetworkDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun onlyInternalRoutingNameIsExemptFromCleartextPolicy() {
        val policy = NetworkSecurityPolicy.getInstance()
        assertTrue(policy.isCleartextTrafficPermitted("journiv-lan.invalid"))
        assertFalse(policy.isCleartextTrafficPermitted("journal.example.test"))
        assertFalse(policy.isCleartextTrafficPermitted("192.168.1.12"))
        assertFalse(policy.isCleartextTrafficPermitted("other.journiv-lan.invalid"))
    }

    @Test fun permissionIsSeparateFromCleartextConsent() {
        initWorkerResources(context)
        val denied = object : ContextWrapper(context) {
            override fun checkSelfPermission(permission: String): Int {
                check(Build.VERSION.SDK_INT >= 37 && permission == Manifest.permission.ACCESS_LOCAL_NETWORK)
                return PackageManager.PERMISSION_DENIED
            }
        }
        assertEquals(Build.VERSION.SDK_INT < 37, hasLocalNetworkAccess(denied))
        val repository = JournalData(denied)
        val url = "http://192.168.1.12:8000"
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.login(url, "test@example.test", "fixture", false) }
        }
        if (Build.VERSION.SDK_INT >= 37) {
            assertThrows(LocalNetworkPermissionRequired::class.java) {
                runBlocking { repository.login(url, "test@example.test", "fixture", true) }
            }
            assertThrows(LocalNetworkPermissionRequired::class.java) {
                runBlocking { repository.publicConfig("https://journal.local") }
            }
        }
    }

    @Test fun publicOrMixedDnsIsRejectedEvenWithPermission() {
        initWorkerResources(context)
        val public = InetAddress.getByName("203.0.113.1")
        val local = InetAddress.getByName("192.168.1.12")
        for (answers in listOf(listOf(public), listOf(local, public), emptyList())) {
            val transport = JournalTransport({ true }, Dns { answers })
            assertThrows(IllegalArgumentException::class.java) {
                transport.journalCall("http://journal.example.test:8080")
            }
        }
    }
}
