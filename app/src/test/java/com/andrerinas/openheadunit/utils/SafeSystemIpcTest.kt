package com.andrerinas.openheadunit.utils

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.DeadObjectException
import android.os.DeadSystemException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@ConscryptMode(ConscryptMode.Mode.OFF)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33], manifest = Config.NONE)
class SafeSystemIpcTest {

    private fun appContext(): Context = RuntimeEnvironment.getApplication()

    @Test
    fun `isDeadBinder detects DeadSystemException wrapped in RuntimeException`() {
        val wrapped = RuntimeException(DeadSystemException())
        assertTrue(wrapped.isDeadBinder())
        assertTrue(DeadSystemException().isDeadBinder())
        assertTrue(DeadObjectException().isDeadBinder())
    }

    @Test
    fun `isDeadBinder returns false for ordinary exceptions and handles cause cycles`() {
        val a = IllegalStateException("a")
        val b = RuntimeException("b", a)
        a.initCause(b)

        assertFalse(a.isDeadBinder())
        assertFalse(IllegalArgumentException("ordinary").isDeadBinder())
    }

    @Test
    fun `safeSendBroadcast swallows RuntimeException wrapping DeadSystemException`() {
        val deadContext = object : ContextWrapper(appContext()) {
            override fun sendBroadcast(intent: Intent) {
                throw RuntimeException(DeadSystemException())
            }
        }

        val delivered = deadContext.safeSendBroadcast(Intent("com.andrerinas.openheadunit.TEST_ACTION"))
        assertFalse(delivered)
    }

    @Test
    fun `safeSendBroadcast swallows permissioned broadcast DeadSystemException`() {
        val deadContext = object : ContextWrapper(appContext()) {
            override fun sendBroadcast(intent: Intent, receiverPermission: String?) {
                throw RuntimeException(DeadSystemException())
            }
        }

        val delivered = deadContext.safeSendBroadcast(
            Intent("com.andrerinas.openheadunit.TEST_ACTION"),
            "com.example.PERM",
        )
        assertFalse(delivered)
    }

    @Test
    fun `safeSendBroadcast delivers normal broadcasts and returns true`() {
        val sent = mutableListOf<Intent>()
        val okContext = object : ContextWrapper(appContext()) {
            override fun sendBroadcast(intent: Intent) {
                sent += intent
            }
        }

        val intent = Intent("com.andrerinas.openheadunit.ACTION_NIGHT_MODE_CHANGED")
        assertTrue(okContext.safeSendBroadcast(intent))
        assertEquals(1, sent.size)
        assertEquals("com.andrerinas.openheadunit.ACTION_NIGHT_MODE_CHANGED", sent.single().action)
    }

    @Test
    fun `safeSendBroadcast rethrows non-dead-binder exceptions`() {
        val badContext = object : ContextWrapper(appContext()) {
            override fun sendBroadcast(intent: Intent) {
                throw SecurityException("not allowed")
            }
        }

        try {
            badContext.safeSendBroadcast(Intent("com.andrerinas.openheadunit.TEST_ACTION"))
            fail("Expected SecurityException to be rethrown")
        } catch (expected: SecurityException) {
            assertEquals("not allowed", expected.message)
        }
    }
}
