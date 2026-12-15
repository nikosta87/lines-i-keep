package app.linesikeep.android

import android.Manifest
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class NextcloudCameraTest {
    @Test fun denialReportsAnActionableErrorWithoutOpeningTheCamera() {
        assertEquals(listOf(R.string.nextcloud_scanner_denied), eventsAfterDenial(dismiss = false))
    }

    @Test fun dismissalSuppressesAnAlreadyPendingCameraResult() {
        assertTrue(eventsAfterDenial(dismiss = true).isEmpty())
    }

    private fun eventsAfterDenial(dismiss: Boolean): List<Int> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val events = mutableListOf<Int>()
        val queued = CountDownLatch(1)
        lateinit var camera: NextcloudCamera
        val context = object : ContextWrapper(instrumentation.targetContext) {
            override fun checkSelfPermission(permission: String): Int {
                check(permission == Manifest.permission.CAMERA)
                // Wait for this worker task to enqueue its result before draining the main queue.
                Handler(checkNotNull(Looper.myLooper())).post { queued.countDown() }
                if (dismiss) Handler(Looper.getMainLooper()).post { camera.close() }
                return PackageManager.PERMISSION_DENIED
            }
        }
        camera = NextcloudCamera(context, 0,
            onFrame = { _, _, _ -> events.add(-1) },
            onResult = { events.add(-2) },
            onError = { events.add(it) },
        )
        camera.use {
            it.start()
            assertTrue(queued.await(5, TimeUnit.SECONDS))
            instrumentation.waitForIdleSync()
        }
        return events
    }
}
