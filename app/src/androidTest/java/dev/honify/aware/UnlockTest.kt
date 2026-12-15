package dev.honify.aware

import android.app.KeyguardManager
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Only run on the fresh, non-secure emulator provisioned by our workflow. */
class UnlockTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.aware

    private fun shell(command: String) {
        val output = instrumentation.uiAutomation.executeShellCommand(command)
        ParcelFileDescriptor.AutoCloseInputStream(output).bufferedReader().use { it.readText() }
    }

    private fun waitFor(label: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 20000
        while (!condition()) {
            if (SystemClock.elapsedRealtime() >= deadline) {
                fail("$label • ${app.popupStatus.value} • ${app.status.value}")
            }
            SystemClock.sleep(120)
        }
    }

    private fun visibleOverlays(): Int {
        var count = 0
        instrumentation.runOnMainSync {
            count = WindowInspector.getGlobalWindowViews().count {
                val params = it.layoutParams as? WindowManager.LayoutParams
                params?.type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY &&
                    it.isAttachedToWindow && it.isShown && it.width > 0
            }
        }
        return count
    }

    @Test fun dashboardAppearsAfterTwoRealWakeCyclesOutsideTheApp() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("unlockSmoke") == "true")
        val keyguard = requireNotNull(app.getSystemService(KeyguardManager::class.java))
        assertFalse(keyguard.isDeviceSecure)
        val pkg = app.packageName
        shell("appops set $pkg GET_USAGE_STATS allow")
        shell("appops set $pkg SYSTEM_ALERT_WINDOW allow")
        try {
            waitFor("Permissions") { app.allowed() && Settings.canDrawOverlays(app) }
            app.prefs.edit().putBoolean("enabled",true).putBoolean("configured",true).apply()
            ActivityScenario.launch(MainActivity::class.java).use {
                waitFor("Service ready") { app.service.value && app.dao.coverage() != null }
                app.monitor(preview = true)
                waitFor("Test popup") { app.popupStatus.value.contains("Test • dashboard drawn") && visibleOverlays() == 1 }
                assertEquals(0L, app.prefs.getLong("lastUnlock", 0))
                shell("input keyevent KEYCODE_HOME")
                repeat(2) {
                    val previous = app.prefs.getLong("lastUnlock", 0)
                    shell("input keyevent KEYCODE_SLEEP")
                    waitFor("Screen off") { app.prefs.getBoolean("armed", false) && visibleOverlays() == 0 }
                    shell("input keyevent KEYCODE_WAKEUP")
                    shell("wm dismiss-keyguard")
                    waitFor("Automatic dashboard") {
                        app.prefs.getLong("lastUnlock", 0) > previous &&
                            app.popupStatus.value.endsWith("dashboard drawn") && visibleOverlays() == 1
                    }
                    assertFalse(keyguard.isKeyguardLocked)
                    val unlock = app.prefs.getLong("lastUnlock", 0)
                    waitFor("Daily report refreshed") { (app.latest?.coverage?.synced ?: 0L) >= unlock }
                    assertEquals(1, visibleOverlays())
                    assertEquals(unlock, app.prefs.getLong("lastUnlock", 0))
                }

                val strict = FocusRules(mode = FocusMode.Strict)
                app.focus.save(strict)
                waitFor("Start regular session") { app.focus.timer.value.since != 0L }
                repeat(2) {
                    shell("input keyevent KEYCODE_SLEEP")
                    waitFor("Break saved") {
                        app.focus.timer.value.resting && app.prefs.getBoolean("armed", false) && visibleOverlays() == 0
                    }
                    val original = app.focus.timer.value
                    shell("input keyevent KEYCODE_WAKEUP")
                    shell("wm dismiss-keyguard")
                    waitFor("Early unlock") {
                        !app.prefs.getBoolean("armed", true) &&
                            app.popupStatus.value.endsWith("break drawn") && visibleOverlays() == 1
                    }
                    assertEquals(original, app.focus.timer.value)
                    assertEquals(original, FocusStore(app).timer.value)
                }

                // Select an actual launchable app from the emulator image. Exercise an
                // already foreground app, a relaunch, and the allowed launcher.
                app.focus.save(FocusRules())
                waitFor("Break disabled") { visibleOverlays() == 0 }
                val essentials = app.essentials()
                val apps = app.packageManager.queryIntentActivities(launcherIntent(), 0)
                    .map { it.activityInfo }.filter { it.packageName !in essentials }
                val target = apps.firstOrNull { it.packageName.contains("deskclock") } ?: apps.first()
                val component = android.content.ComponentName(target.packageName, target.name).flattenToString()
                shell("am start -W -n $component")
                val quiet = FocusRules(night = true, start = 0, end = 0, blocked = setOf(target.packageName))
                app.focus.save(quiet)
                repeat(2) { index ->
                    if (index > 0) shell("am start -W -n $component")
                    waitFor("Night restriction on ${target.packageName}") {
                        app.popupStatus.value.endsWith("night drawn") && visibleOverlays() == 1
                    }
                    shell("input keyevent KEYCODE_HOME")
                    waitFor("Launcher is available") { visibleOverlays() == 0 }
                }
            }
        } finally {
            app.focus.save(FocusRules())
            app.prefs.edit().remove("enabled").remove("configured").apply()
            app.stopService(Intent(app, AwarenessService::class.java))
            shell("appops set $pkg SYSTEM_ALERT_WINDOW default")
            shell("appops set $pkg GET_USAGE_STATS default")
        }
    }
}
