package dev.honify.aware

import android.Manifest
import android.app.NotificationManager
import android.content.*
import android.net.Uri
import android.os.*
import android.provider.Settings
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

class MainActivity : ComponentActivity() {
    private var revision by mutableIntStateOf(0)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AwareTheme { Home(aware, revision) } }
    }
    override fun onResume() {
        super.onResume()
        revision++
        if (aware.prefs.getBoolean("configured", false)) {
            aware.monitor()
            aware.scope.launch { aware.collect() }
        }
    }
}

@Composable fun Home(app: Aware, revision: Int) {
    var configured by remember { mutableStateOf(app.prefs.getBoolean("configured", false)) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var archive by rememberSaveable { mutableStateOf(false) }
    val titles = listOf("Today", "Lifetime", "Reports", "Focus", "Settings")
    BackHandler(selected != null || archive || tab != 0) {
        when { archive -> archive = false; selected != null -> selected = null; else -> tab = 0 }
    }
    Scaffold(bottomBar = {
        if (configured) Surface(color = Slate) {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 5.dp)) {
                titles.forEachIndexed { index, title ->
                    TextButton(onClick = { selected = null; archive = false; tab = index },
                        contentPadding = PaddingValues(0.dp), modifier = Modifier.weight(1f)) {
                        Text(title, color = if (tab == index) Mint else Muted, fontSize = 14.sp)
                    }
                }
            }
        }
    }) { insets ->
        Column(Modifier.padding(insets).padding(horizontal = 20.dp).fillMaxSize()) {
            val status by app.status.collectAsState()
            Row(Modifier.padding(vertical = 12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Label("Aware")
                Spacer(Modifier.weight(1f))
                if (archive || selected != null) TextButton(onClick = {
                    if (archive) archive = false else selected = null
                }) { Text("Back") }
                else if (configured) TextButton(onClick = { app.scope.launch { app.collect() } }) { Text("Refresh") }
            }
            if (configured && status != "Up to date") Caption(status, Amber)
            when {
                !configured || tab == 4 -> SettingsPage(app, revision, configured) {
                    configured = true
                    tab = 0
                }
                tab == 3 -> FocusPage(app) { tab = 4 }
                archive -> HistoryPage(app, selected)
                else -> ReportPage(app, tab, selected, { selected = it }, { archive = true })
            }
        }
    }
}

@Composable private fun SettingsPage(app: Aware, revision: Int, configured: Boolean, done: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var tick by remember(revision) { mutableIntStateOf(0) }
    val access = remember(revision, tick) { app.allowed() }
    val overlay = remember(revision, tick) { Settings.canDrawOverlays(app) }
    val notifications = remember(revision, tick) { app.getSystemService(NotificationManager::class.java).areNotificationsEnabled() }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val running by app.service.collectAsState()
    val popup by app.popupStatus.collectAsState()
    val c by remember { app.dao.changes() }.collectAsState(null)
    val gaps by produceState(emptyList<Gap>(), c) { value = withContext(Dispatchers.IO) { app.dao.gaps() } }
    fun settings(action: String, target: Boolean = true) {
        val intent = Intent(action)
        if (target) intent.data = Uri.parse("package:" + app.packageName)
        runCatching { context.startActivity(intent) }.onFailure {
            context.startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
    fun configure(enabled: Boolean) {
        app.prefs.edit().putBoolean("configured", true).putBoolean("enabled", enabled).apply()
        app.scheduleSync()
        if (enabled) app.monitor() else app.stopService(Intent(app, AwarenessService::class.java))
        app.scope.launch { app.collect() }
        tick++
        done()
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(if (configured) "Settings" else "A moment to pause", fontSize = 30.sp)
        Caption("Aware stores app names, times and unlocks on your phone. Optional Focus rules run on this device. No internet or analytics.")
        Panel {
            Label("1   Usage access")
            Caption("Choose Aware in Usage data access. This lets you import the history Android still has.")
            if (access) Text("Granted", color = Mint)
            else WideButton("Open usage access") { settings(Settings.ACTION_USAGE_ACCESS_SETTINGS, false) }
        }
        Panel {
            Label("2   Unlock dashboard")
            Caption("Allow Aware to appear on top after you unlock. You can also use reports alone.")
            if (overlay) Text("Granted", color = Mint)
            else WideButton("Allow on top") { settings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION) }
        }
        Panel {
            Label("3   Service notification")
            Caption("The notification shows when the unlock listener is running.")
            if (notifications) Text("Enabled", color = Mint)
            else TextButton(onClick = {
                if (Build.VERSION.SDK_INT >= 33) request.launch(Manifest.permission.POST_NOTIFICATIONS)
                else settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            }) { Text("Enable notifications") }
        }
        if (access && overlay) {
            if (running) {
                WideButton("Test popup") { app.monitor(preview = true) }
                Caption("Dashboard enabled • $popup")
            } else WideButton("Enable dashboard") { configure(true) }
        }
        if (access || configured) OutlinedButton(onClick = { configure(false) }, modifier = Modifier.fillMaxWidth()) {
            Text("Use reports only • turn off dashboard and Focus")
        }
        if (!configured) Caption("Grant usage access to continue. Initial import may take a moment.")
        Panel {
            Label("Diagnostics")
            val power = app.getSystemService(PowerManager::class.java)
            Caption("Unlock listener  •  " + if (running) "Running" else "Stopped")
            Caption("Battery optimization  •  " + if (power.isIgnoringBatteryOptimizations(app.packageName)) "Exempt" else "Managed by Android")
            Caption("Last sync  •  " + (c?.synced?.date("d MMM HH:mm:ss") ?: "No sync yet"))
            val last = app.prefs.getLong("lastUnlock", 0)
            Caption("Last live unlock  •  " + if (last == 0L) "None observed" else last.date("d MMM HH:mm:ss"))
            gaps.take(5).forEach { Caption("${it.first.date()} – ${it.last.date()}  ${it.reason}", Amber) }
            Caption("On Samsung, open App info → Battery → Unrestricted. Under Battery → Background usage limits, add Aware to Never auto sleeping apps.")
            TextButton(onClick = { settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS) }) { Text("Open app info") }
            Caption("Android can delay recovery after a reboot. Force-stop, restricted battery use and sensitive apps can prevent an overlay. Reopen Aware to resume.")
        }
        TransferPanel(app)
    }
}
