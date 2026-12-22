package com.gameguard

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.*
import android.os.Process
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import java.util.Calendar
import kotlinx.coroutines.*

@Suppress("DEPRECATION")
fun Context.hasUsage() = getSystemService(AppOpsManager::class.java)
    .checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName) == AppOpsManager.MODE_ALLOWED

/** Foreground milliseconds per package since midnight. */
@Suppress("DEPRECATION")
fun Context.usageToday(): Map<String, Long> {
    val midnight = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val now = System.currentTimeMillis()
    val events = getSystemService(UsageStatsManager::class.java).queryEvents(midnight, now)
    val e = UsageEvents.Event()
    val open = mutableMapOf<Pair<String, String?>, Long>()
    val seen = mutableSetOf<Pair<String, String?>>()
    val total = mutableMapOf<String, Long>()
    while (events.getNextEvent(e)) {
        val key = e.packageName to e.className
        if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) { open[key] = e.timeStamp; seen += key }
        else if (e.eventType == UsageEvents.Event.MOVE_TO_BACKGROUND) {
            val start = open.remove(key) ?: if (seen.add(key)) midnight else continue
            total.merge(e.packageName, e.timeStamp - start, Long::plus)
        }
    }
    open.forEach { (key, start) -> total.merge(key.first, now - start, Long::plus) }
    return total
}

@Composable
fun Onboarding(done: () -> Unit) {
    Column(Modifier.fillMaxSize(), Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
        Text("Stay focused with Game Guard", style = MaterialTheme.typography.headlineMedium)
        Text("1. Create a PIN, so only you can change the block list.")
        Text("2. Turn on Accessibility. It tells Game Guard which app was opened.")
        Text("3. Choose your games and press Block.")
        Text("Usage access is optional and only used for today's statistics.")
        Button(done, Modifier.fillMaxWidth()) { Text("Get started") }
    }
}

@Composable
fun Usage(apps: List<App>) {
    val context = LocalContext.current
    val allowed = context.hasUsage()
    var usage by remember { mutableStateOf<Map<String, Long>?>(null) }
    LaunchedEffect(allowed) { if (allowed) usage = withContext(Dispatchers.IO) { context.usageToday() } }
    val rows = apps.mapNotNull { a -> usage?.get(a.pkg)?.takeIf { it >= 60000 }?.let { a to it } }.sortedByDescending { it.second }
    fun time(ms: Long) = "${ms / 3600000}h ${ms / 60000 % 60}m"
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("Today's usage", style = MaterialTheme.typography.headlineSmall)
            if (!allowed) {
                Text("Usage access is off. Turn it on to see your most used apps.")
                Button({ context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }) { Text("Open usage access") }
            } else if (usage == null) CircularProgressIndicator()
            else Text("Total: ${time(rows.sumOf { it.second })}")
        }
        items(rows, key = { it.first.pkg }) { (a, ms) ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("${a.name}: ${time(ms)}")
                    LinearProgressIndicator({ ms.toFloat() / rows.first().second }, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
fun Setup(serviceOn: Boolean, changePin: () -> Unit) {
    val context = LocalContext.current
    val p = context.prefs()
    var ask by remember { mutableStateOf(p.getBoolean("ask", false)) }
    fun open(action: String) = context.startActivity(Intent(action))
    @Composable
    fun Health(title: String, status: String, why: String, action: String) = Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("$title: $status", style = MaterialTheme.typography.titleMedium)
            Text(why)
            TextButton({ open(action) }) { Text("Open settings") }
        }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("Permission health", style = MaterialTheme.typography.headlineSmall)
            Health("Accessibility", if (serviceOn) "ON" else "OFF", "Required to block apps and notice new installs.", Settings.ACTION_ACCESSIBILITY_SETTINGS)
            Health("Usage access", if (context.hasUsage()) "ON" else "OFF", "Optional, for usage statistics.", Settings.ACTION_USAGE_ACCESS_SETTINGS)
            Health("Battery", "check manually", "Some phones stop background services. Allow Game Guard to run.", Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            Text("General settings", style = MaterialTheme.typography.headlineSmall)
            Toggle("Ask me about new apps", ask) { ask = it; p.edit().putBoolean("ask", it).apply() }
            OutlinedButton(changePin) { Text("Change PIN") }
        }
    }
}
