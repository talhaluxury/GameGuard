package com.gameguard

import android.app.Application
import android.app.TimePickerDialog
import android.content.*
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*

data class App(val name: String, val pkg: String, val game: Boolean, val icon: ImageBitmap)

class AppsModel(app: Application) : AndroidViewModel(app) {
    var apps by mutableStateOf(listOf<App>())
        private set
    fun refresh() {
        viewModelScope.launch {
            apps = withContext(Dispatchers.IO) {
                val c = getApplication<Application>()
                val pm = c.packageManager
                val skip = c.essential()
                pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                    .map { it.activityInfo.applicationInfo }.distinctBy { it.packageName }
                    .filter { it.packageName !in skip }
                    .map { App(pm.getApplicationLabel(it).toString(), it.packageName, it.isGame(), pm.getApplicationIcon(it).toBitmap(96, 96).asImageBitmap()) }
                    .sortedBy { it.name.lowercase() }
            }
        }
    }
}

@Composable
fun GuardTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = lightColorScheme(primary = Color(0xFF2563EB), secondary = Color(0xFF7C3AED), background = Color.White, surface = Color.White),
    content = { Surface(Modifier.fillMaxSize(), content = content) }
)

class MainActivity : ComponentActivity() {
    private val model: AppsModel by viewModels()
    private fun readDeepLink(i: Intent) {
        if (i.action != Intent.ACTION_VIEW) return
        i.data?.getQueryParameter("code")?.uppercase()?.takeIf { it.length == 8 }?.let { PendingPair.code = it }
    }
    private var unlocked by mutableStateOf(false)
    private var serviceOn by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readDeepLink(intent)
        setContent {
            GuardTheme {
                Box(Modifier.safeDrawingPadding().padding(16.dp)) {
                    var splash by remember { mutableStateOf(true) }
                    var onboarded by remember { mutableStateOf(prefs().getBoolean("onboarded", false)) }
                    var page by remember { mutableIntStateOf(0) }
                    LaunchedEffect(Unit) { delay(900); splash = false }
                    Crossfade(when { splash -> 0; !onboarded -> 1; !unlocked -> 2; else -> 3 }, label = "screen") { screen ->
                        when (screen) {
                            0 -> Box(Modifier.fillMaxSize(), Alignment.Center) { Text("🛡️ Game Guard", style = MaterialTheme.typography.headlineLarge) }
                            1 -> Onboarding { prefs().edit().putBoolean("onboarded", true).apply(); onboarded = true }
                            2 -> Lock { unlocked = true }
                            else -> Column {
                                Box(Modifier.weight(1f)) {
                                    when (page) {
                                        0 -> Home(model, serviceOn)
                                        1 -> Usage(model.apps)
                                        2 -> Setup(serviceOn) { prefs().edit().remove("pin").apply(); unlocked = false }
                                        3 -> Status(serviceOn)
                                        else -> RemoteScreen()
                                    }
                                }
                                TabRow(page) {
                                    listOf("Apps", "Usage", "Setup", "Status", "Remote").forEachIndexed { i, t -> Tab(page == i, { page = i }, text = { Text(t) }) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readDeepLink(intent)
    }

    override fun onResume() {
        super.onResume()
        val me = ComponentName(this, BlockService::class.java)
        serviceOn = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty().split(':').any { ComponentName.unflattenFromString(it) == me }
        model.refresh()
    }

    override fun onStop() {
        super.onStop()
        unlocked = false
    }
}

@Composable
fun Lock(done: () -> Unit) {
    val p = LocalContext.current.prefs()
    val new = !p.contains("pin")
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        Text("🛡️ Game Guard", style = MaterialTheme.typography.headlineMedium)
        Text(if (new) "Create a PIN (4–8 digits)" else "Enter your PIN", Modifier.padding(16.dp))
        OutlinedTextField(pin, { v -> pin = v.filter { it.isDigit() }.take(8) }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
        Text(error, color = MaterialTheme.colorScheme.error)
        Button(enabled = pin.length >= 4, onClick = {
            val wait = p.getLong("wait", 0) - System.currentTimeMillis()
            if (wait > 0) error = "Wait ${wait / 1000 + 1} seconds"
            else if (new || Pin.hash(pin) == p.getString("pin", null)) {
                p.edit().putString("pin", Pin.hash(pin)).putInt("fails", 0).apply()
                done()
            } else {
                val fails = p.getInt("fails", 0) + 1
                p.edit().putInt("fails", fails).putLong("wait", if (fails >= 5) System.currentTimeMillis() + 30000 else 0).apply()
                error = "Wrong PIN"
                pin = ""
            }
        }) { Text("Continue") }
    }
}

@Composable
fun Toggle(label: String, value: Boolean, change: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(value, change)
    }

@Composable
fun Home(model: AppsModel, serviceOn: Boolean) {
    val context = LocalContext.current
    val p = context.prefs()
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> version++ }
        p.registerOnSharedPreferenceChangeListener(l)
        onDispose { p.unregisterOnSharedPreferenceChangeListener(l) }
    }
    version // recompose when saved settings change
    val blocked = p.blocked()
    var selected by remember { mutableStateOf(blocked) }
    LaunchedEffect(blocked) { selected = selected + blocked }
    val pending = p.getStringSet("pending", emptySet())!!.toList()
    var query by remember { mutableStateOf("") }
    var tab by remember { mutableIntStateOf(0) }
    val shown = model.apps.filter {
        it.name.contains(query, true) && when (tab) { 1 -> it.game; 2 -> !it.game; 3 -> it.pkg in blocked; 4 -> it.pkg in selected; else -> true }
    }
    fun time(key: String, def: Int) {
        val v = p.getInt(key, def)
        TimePickerDialog(context, { _, h, m -> p.edit().putInt(key, h * 60 + m).apply() }, v / 60, v % 60, false).show()
    }
    fun clock(v: Int) = "%02d:%02d".format(v / 60, v % 60)

    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                version // keeps the switches in step with saved settings
                Card {
                    Column(Modifier.padding(16.dp)) {
                        Text("Game Guard", style = MaterialTheme.typography.headlineSmall)
                        Text("${model.apps.size} apps • ${blocked.size} blocked")
                        Text(if (serviceOn) "✅ Accessibility is ON" else "⚠️ Accessibility is OFF: nothing will be blocked")
                        TextButton({ context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("Accessibility settings") }
                        Toggle("Blocking enabled", p.getBoolean("enabled", false)) { p.edit().putBoolean("enabled", it).apply() }
                        Toggle("Auto block new games", p.getBoolean("auto", false)) { p.edit().putBoolean("auto", it).apply() }
                        Toggle("Use schedule", p.getBoolean("schedule", false)) { p.edit().putBoolean("schedule", it).putBoolean("force", false).apply() }
                        if (p.getBoolean("schedule", false)) {
                            Row {
                                TextButton({ time("start", 1260) }) { Text("Start ${clock(p.getInt("start", 1260))}") }
                                TextButton({ time("end", 420) }) { Text("End ${clock(p.getInt("end", 420))}") }
                            }
                            val days = p.getStringSet("days", (1..7).map { "$it" }.toSet())!!.toSet()
                            Row(Modifier.horizontalScroll(rememberScrollState())) {
                                listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat").forEachIndexed { i, d ->
                                    val id = "${i + 1}"
                                    FilterChip(id in days, { p.edit().putStringSet("days", if (id in days) days - id else days + id).apply() },
                                        { Text(d) }, Modifier.padding(end = 4.dp))
                                }
                            }
                        }
                    }
                }
            }
            item {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search") }, singleLine = true)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    listOf("All", "Games", "Other", "Blocked", "Selected").forEachIndexed { i, t ->
                        FilterChip(tab == i, { tab = i }, { Text(t) }, Modifier.padding(end = 6.dp))
                    }
                }
                Row {
                    TextButton({ selected = selected + shown.map { it.pkg } }) { Text("Select all") }
                    TextButton({ selected = selected - shown.map { it.pkg }.toSet() }) { Text("Deselect all") }
                    TextButton({ model.refresh() }) { Text("Refresh") }
                }
            }
            items(pending, key = { "new:$it" }) { pkg ->
                fun answer(block: Boolean) {
                    val e = p.edit().putStringSet("pending", pending.toSet() - pkg)
                    if (block) e.putStringSet("blocked", p.blocked() + pkg)
                    e.apply()
                }
                Card {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text("New app: ${model.apps.find { it.pkg == pkg }?.name ?: pkg}")
                        Row {
                            TextButton({ answer(true) }) { Text("Block") }
                            TextButton({ answer(false) }) { Text("Allow") }
                        }
                    }
                }
            }
            items(shown, key = { it.pkg }) { a ->
                Card(Modifier.animateItem()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Image(a.icon, null, Modifier.size(44.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(a.name + if (a.pkg in blocked) " 🔒" else "")
                            Text(a.pkg, style = MaterialTheme.typography.bodySmall)
                        }
                        Checkbox(a.pkg in selected, { selected = if (it) selected + a.pkg else selected - a.pkg })
                    }
                }
            }
        }
        Button({ p.edit().putStringSet("blocked", selected).putBoolean("enabled", true).apply() }, Modifier.fillMaxWidth()) {
            Text("BLOCK SELECTED (${selected.size})")
        }
    }
}
