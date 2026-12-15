package dev.honify.aware

import android.app.*
import android.content.*
import android.graphics.PixelFormat
import android.media.AudioManager
import android.hardware.display.DisplayManager
import android.os.SystemClock
import androidx.core.view.doOnPreDraw
import android.os.PowerManager
import android.provider.Settings
import android.view.*
import androidx.compose.ui.platform.ComposeView
import androidx.compose.runtime.*
import java.time.LocalDate
import androidx.core.content.ContextCompat
import androidx.lifecycle.*
import androidx.savedstate.*
import androidx.work.*
import kotlinx.coroutines.*
import java.util.concurrent.TimeUnit

private const val PREVIEW = "dev.honify.aware.PREVIEW"

fun Aware.monitor(preview: Boolean = false) {
    if (!overlayEnabled || !allowed() || !Settings.canDrawOverlays(this)) return
    try {
        val intent = Intent(this, AwarenessService::class.java)
        if (preview) intent.action = PREVIEW
        startForegroundService(intent)
    } catch (e: RuntimeException) {
        status.value = "Open Aware to restart monitoring • " + e.javaClass.simpleName
    }
}

fun Context.scheduleSync() {
    val job = PeriodicWorkRequestBuilder<RecoveryWorker>(6, TimeUnit.HOURS).build()
    WorkManager.getInstance(this).enqueueUniquePeriodicWork("recover", ExistingPeriodicWorkPolicy.KEEP, job)
}

class RecoveryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.aware
        return if (!app.allowed() || app.collect()) Result.success() else Result.retry()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.aware
        if (!app.prefs.getBoolean("configured", false)) return
        app.scheduleSync()
        app.monitor()
        WorkManager.getInstance(app).enqueue(OneTimeWorkRequestBuilder<RecoveryWorker>().build())
    }
}

class AwarenessService : LifecycleService(), SavedStateRegistryOwner {
    private val saved = SavedStateRegistryController.create(this)
    override val savedStateRegistry get() = saved.savedStateRegistry
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val callListener = AudioManager.OnModeChangedListener { mode ->
        if (mode != AudioManager.MODE_NORMAL) dismiss()
    }
    private val windowContext by lazy {
        val display = requireNotNull(getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY))
        createWindowContext(display, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    }
    private val windows by lazy { requireNotNull(windowContext.getSystemService(WindowManager::class.java)) }
    private var pending: Job? = null
    private val power by lazy { getSystemService(PowerManager::class.java) }
    private val guard by lazy { getSystemService(KeyguardManager::class.java) }
    private lateinit var gate: UnlockGate
    private var overlay: ComposeView? = null
    private var registered = false
    private var block by mutableStateOf<Block?>(null)
    private var earlyIntro = false
    private val focus by lazy { FocusWatch(aware, lifecycleScope, ::unlocked, ::applyBlock) }

    private fun applyBlock(next: Block?) {
        if (next == null) {
            if (block != null && (!earlyIntro || !aware.focus.timer.value.resting ||
                    block?.night == true || block?.until?.let { it <= System.currentTimeMillis() } == true)) dismiss()
            return
        }
        if (audio.mode != AudioManager.MODE_NORMAL) return
        if (next.night) earlyIntro = false
        block = next
        show(if (next.night) "Night" else "Break")
    }

    private fun leave(target: Intent) {
        try {
            startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            dismiss()
        } catch (_: RuntimeException) {
            if (target.hasCategory(Intent.CATEGORY_HOME)) dismiss() else leave(homeIntent())
        }
    }

    private fun continueMindfully() {
        if (block?.mindful != true) return
        aware.focus.update(FocusTimer(SystemClock.elapsedRealtime()))
        dismiss()
        focus.resume()
    }

    private val ops by lazy { getSystemService(AppOpsManager::class.java) }
    private val changed = AppOpsManager.OnOpChangedListener { _, _ ->
        lifecycleScope.launch {
            if (!allowed() || !Settings.canDrawOverlays(this@AwarenessService)) {
                dismiss()
                if (!allowed()) aware.scope.launch { aware.collect() }
                stopSelf()
            }
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val t = System.currentTimeMillis()
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    pending?.cancel()
                    focus.screenOff()
                    dismiss()
                    gate.screenOff()
                    aware.prefs.edit().putBoolean("armed", true).apply()
                    aware.scope.launch { aware.collect(listOf(Entry(t, "OFF"))) }
                }
                Intent.ACTION_SCREEN_ON -> {
                    // A missed screen-off must not leave the listener disarmed indefinitely.
                    val elapsed = t - aware.prefs.getLong("lastUnlock", 0)
                    if (!gate.waiting && overlay == null && elapsed > 2000) gate.screenOff()
                    awaitUnlock(fromPresent = false)
                }
                Intent.ACTION_USER_PRESENT -> awaitUnlock(fromPresent = true)
                Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED -> {
                    focus.resume()
                    aware.scope.launch { aware.collect() }
                }
            }
        }
    }

    override fun onCreate() {
        saved.performAttach()
        super.onCreate()
        saved.performRestore(null)
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel("listener", "Unlock summaries", NotificationManager.IMPORTANCE_LOW))
        val launch = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val note = Notification.Builder(this, "listener").setSmallIcon(R.drawable.mark)
            .setContentTitle("Aware is listening for unlocks").setContentText("Tap for reports and settings")
            .setOngoing(true).setContentIntent(launch).build()
        try {
            startForeground(1, note)
        } catch (e: RuntimeException) {
            aware.status.value = "Service unavailable • " + e.javaClass.simpleName
            stopSelf()
            return
        }
        if (!aware.overlayEnabled || !allowed() || !Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        gate = UnlockGate(!power.isInteractive || guard.isKeyguardLocked || aware.prefs.getBoolean("armed", true))
        ContextCompat.registerReceiver(this, receiver, IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        registered = true
        audio.addOnModeChangedListener(mainExecutor, callListener)
        ops.startWatchingMode(AppOpsManager.OPSTR_GET_USAGE_STATS, packageName, changed)
        ops.startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, packageName, changed)
        aware.service.value = true
        lifecycleScope.launch { aware.focus.rules.collect { focus.resume() } }
        aware.scope.launch { aware.collect() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (registered && intent?.action == PREVIEW) {
            show("Test")
            aware.scope.launch { aware.collect() }
        }
        return START_STICKY
    }

    private fun unlocked() = power.isInteractive && !guard.isDeviceLocked && !guard.isKeyguardLocked

    // Both broadcasts converge here. Allow keyguard transitions to settle and stop
    // checking when the screen goes off, the window opens, or the wake attempt expires.
    private fun awaitUnlock(fromPresent: Boolean) {
        if (!gate.waiting) return
        pending?.cancel()
        pending = lifecycleScope.launch {
            val start = SystemClock.elapsedRealtime()
            val source = if (fromPresent) "Unlock" else "Wake"
            aware.reportPopup("$source received • waiting for unlock")
            var attempts = 0
            if (!fromPresent) delay(300)
            while (SystemClock.elapsedRealtime() - start < 30_000) {
                if (unlocked()) {
                    // Recheck immediately before the window is added, including on biometric unlock.
                    delay(80)
                    if (!gate.waiting) return@launch
                    if (!unlocked()) continue
                    if (!allowed() || !Settings.canDrawOverlays(this@AwarenessService) || !aware.overlayEnabled) {
                        aware.reportPopup("Dashboard disabled or permission missing")
                        stopSelf()
                        return@launch
                    }
                    val t = System.currentTimeMillis()
                    val rules = aware.focus.rules.value
                    val elapsed = SystemClock.elapsedRealtime()
                    val timer = aware.focus.timer.value.awake(elapsed, rules)
                    aware.focus.update(timer)
                    if (timer.resting && audio.mode == AudioManager.MODE_NORMAL) {
                        earlyIntro = true
                        block = Block(t + timer.deadline(rules) - elapsed, mindful = rules.mode == FocusMode.Mindful)
                    }
                    if (show(source)) {
                        if (rules.mode != FocusMode.Off) {
                            aware.focus.recordUnlock(LocalDate.now().toString(), timer.resting)
                        }
                        focus.resume()
                        gate.accept(interactive = true, locked = false)
                        aware.prefs.edit().putBoolean("armed", false).putLong("lastUnlock", t).apply()
                        aware.scope.launch { aware.collect(listOf(Entry(t, "ON"), Entry(t, "UNLOCKED"))) }
                        return@launch
                    }
                    if (++attempts >= 3) return@launch
                }
                delay(if (SystemClock.elapsedRealtime() - start < 2000) 150L else 750L)
            }
            aware.reportPopup("Still locked • waiting for Android unlock signal")
        }
    }

    private fun show(source: String): Boolean {
        if (!unlocked()) return false
        if (audio.mode != AudioManager.MODE_NORMAL) {
            aware.reportPopup("Skipped during call")
            return true
        }
        if (overlay != null) return true
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT
        )
        try {
            val host = ComposeView(windowContext).apply {
                setViewTreeLifecycleOwner(this@AwarenessService)
                setViewTreeSavedStateRegistryOwner(this@AwarenessService)
                setContent {
                    AwareTheme {
                        val active = block
                        if (active == null) UnlockDashboard(aware, ::dismiss)
                        else BreakScreen(aware, active, ::leave, ::continueMindfully)
                    }
                }
            }
            windows.addView(host, params)
            overlay = host
            host.doOnPreDraw {
                if (overlay === host) {
                    val kind = when {
                        block?.night == true -> "night"
                        block != null -> "break"
                        else -> "dashboard"
                    }
                    aware.reportPopup("$source • $kind drawn")
                }
            }
            return true
        } catch (e: RuntimeException) {
            dismiss()
            aware.reportPopup("Overlay unavailable • " + e.javaClass.simpleName)
            return false
        }
    }

    private fun dismiss() {
        overlay?.let {
            if (it.parent != null) windows.removeViewImmediate(it)
            it.disposeComposition()
        }
        overlay = null
        block = null
        earlyIntro = false
    }

    override fun onDestroy() {
        pending?.cancel()
        focus.stop()
        dismiss()
        if (registered) {
            unregisterReceiver(receiver)
            audio.removeOnModeChangedListener(callListener)
        }
        ops.stopWatchingMode(changed)
        aware.service.value = false
        super.onDestroy()
    }
}
