package io.github.susieethelinuxuser.drip

import android.app.Application
import android.app.KeyguardManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class AppLockTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private fun phoneLock(on: Boolean) = shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(on)

    @Before fun secure() = phoneLock(true)

    @Test fun offNeverLocks() {
        val lock = AppLock(app)
        lock.left()
        assertFalse(lock.arrived())
        assertFalse(lock.locked.value)
    }

    @Test fun locksOnLeavingAndInANewProcess() {
        val lock = AppLock(app)
        lock.turn(true)
        assertFalse(lock.locked.value)
        lock.left()
        assertTrue(lock.locked.value)
        assertTrue(AppLock(app).locked.value)
        lock.turn(false)
        assertFalse(AppLock(app).locked.value)
    }

    @Test fun promptsByItselfOncePerLock() {
        AppLock(app).turn(true)
        val lock = AppLock(app)
        assertTrue(lock.arrived())
        // The prompt was cancelled, or it covered the app and came back.
        lock.left()
        assertFalse(lock.arrived())
        assertTrue(lock.locked.value)
        lock.open()
        assertFalse(lock.arrived())
        lock.left()
        assertTrue(lock.arrived())
    }

    @Test fun removingThePhoneLockDoesNotShutTheOwnerOut() {
        AppLock(app).turn(true)
        phoneLock(false)
        val lock = AppLock(app)
        assertFalse(lock.arrived())
        assertFalse(lock.locked.value)
    }
}
