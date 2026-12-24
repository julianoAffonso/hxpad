package br.app.hxpad

import android.app.Notification
import android.os.Looper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What keeps a firmware's install going: Android asked to leave the app alive, and a "stop" that comes too late. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 35], application = android.app.Application::class)
class WorkServiceTest {
    private val app = RuntimeEnvironment.getApplication()

    @After fun end() { while (UnitWork.running.value > 0) UnitWork.end(firmware = true) }

    @Test fun `the app is kept alive while the work runs, and not after it`() {
        UnitWork.begin(app, firmware = true)
        assertEquals(WorkService::class.java.name, shadowOf(app).nextStartedService.component!!.className)
        val service = Robolectric.buildService(WorkService::class.java).create().startCommand(0, 1)
        val shadow = shadowOf(service.get())
        assertEquals(app.getString(R.string.work_title), shadow.lastForegroundNotification.extras.getString(Notification.EXTRA_TITLE))
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse("it runs", shadow.isStoppedBySelf)
        val lock = org.robolectric.shadows.ShadowPowerManager.getLatestWakeLock()
        assertNotNull(lock); assertTrue(lock.isHeld)
        UnitWork.end(firmware = true)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("it ended with the work", shadow.isStoppedBySelf)
        service.destroy()
        assertFalse(lock.isHeld)
    }

    @Test fun `the screen going away stops an install only before the first image`() {
        val stop = GiveUp()
        stop.ask(); assertTrue(stop.asked)
        stop.reset(); assertFalse(stop.asked)
        stop.close()
        stop.ask()
        assertFalse("half written, it goes to its end", stop.asked)
    }
}
