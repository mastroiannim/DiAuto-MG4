package com.andrerinas.openheadunit.utils

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.os.DeadSystemException
import android.os.Looper
import android.provider.Settings as SystemSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.time.Duration

@ConscryptMode(ConscryptMode.Mode.OFF)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33], manifest = Config.NONE)
class NightModeManagerTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before
    fun resetPrefs() {
        context.getSharedPreferences(Settings.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun autoSettings(): Settings =
        Settings(context).apply {
            nightMode = Settings.NightMode.AUTO
            useFixedSunriseLocation = false
        }

    @Test
    fun `dead binder during lightsPoll keeps prior state and suppresses onUpdate`() {
        val settings = autoSettings()
        val emitted = mutableListOf<Boolean>()
        var carLightsOn = true
        var systemDead = false

        val manager = NightModeManager(context, settings) { isNight ->
            emitted += isNight
        }.apply {
            sunNightOverride = { false }
            carNightStrictReader = {
                if (systemDead) throw RuntimeException(DeadSystemException())
                carLightsOn
            }
        }

        manager.start()
        assertEquals(listOf(true), emitted)

        // Simulate normal live headlight change first via lightsPoll (true -> false -> true).
        carLightsOn = false
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        assertEquals(listOf(true, false), emitted)

        carLightsOn = true
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        assertEquals(listOf(true, false, true), emitted)

        // Simulate system_server dying while lightsPoll runs every 3 seconds.
        systemDead = true
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))

        // Must NOT fall back to sunNight (false) and emit a spurious broadcast.
        assertEquals(listOf(true, false, true), emitted)

        manager.stop()
        // Advancing past another poll period must not emit or crash after stop().
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6))
        assertEquals(listOf(true, false, true), emitted)
    }

    @Test
    fun `absent car skin key still falls back to sunNight when system is alive`() {
        val settings = autoSettings()
        val emitted = mutableListOf<Boolean>()

        val manager = NightModeManager(context, settings) { isNight ->
            emitted += isNight
        }.apply {
            sunNightOverride = { false }
            carNightStrictReader = { null }
        }

        manager.start()
        assertEquals(listOf(false), emitted)
        manager.stop()
    }

    @Test
    fun `resolveAutoNightStrict surfaces DeadSystemException while carNight swallows it`() {
        val settings = autoSettings()

        val result = NightModeManager.resolveAutoNightStrict(
            context = context,
            settings = settings,
            sunNight = { true },
            carNightReader = { false },
        )
        assertFalse(result)

        val fallback = try {
            NightModeManager.resolveAutoNightStrict(
                context = context,
                settings = settings,
                sunNight = { true },
                carNightReader = { throw RuntimeException(DeadSystemException()) },
            )
        } catch (e: Exception) {
            assertTrue(e.isDeadBinder())
            null
        }
        assertNull(fallback)
    }

    @Test
    fun `start and stop tolerate DeadSystemException on receiver registration`() {
        val deadContext = object : ContextWrapper(context) {
            override fun registerReceiver(
                receiver: BroadcastReceiver?,
                filter: IntentFilter?,
                flags: Int,
            ): Intent? {
                throw RuntimeException(DeadSystemException())
            }
        }
        val settings = autoSettings()
        val emitted = mutableListOf<Boolean>()
        val manager = NightModeManager(deadContext, settings) { isNight ->
            emitted += isNight
        }.apply {
            sunNightOverride = { false }
            carNightStrictReader = { throw RuntimeException(DeadSystemException()) }
        }

        manager.start()
        manager.stop()
        assertTrue(emitted.isEmpty())
    }

    @Test
    fun `carSkinNight reads SKIN_THEME_CONFIG 0 as dark and 1 as day`() {
        SystemSettings.System.putInt(context.contentResolver, NightModeManager.CAR_SKIN_KEY, 0)
        assertEquals(true, NightModeManager.carSkinNight(context))

        SystemSettings.System.putInt(context.contentResolver, NightModeManager.CAR_SKIN_KEY, 1)
        assertEquals(false, NightModeManager.carSkinNight(context))
    }
}
