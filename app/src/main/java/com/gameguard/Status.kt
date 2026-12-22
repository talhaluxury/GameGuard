package com.gameguard

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun Status(serviceOn: Boolean) {
    val context = LocalContext.current
    val p = context.prefs()
    val usage = context.hasUsage()
    fun state(on: Boolean) = if (on) "Active" else "Inactive"
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Protection status", style = MaterialTheme.typography.headlineSmall)
        Text("Accessibility Service: ${state(serviceOn)}")
        Text("Usage Access: ${state(usage)}")
        Text("Blocking Engine: ${state(serviceOn && p.activeNow())}")
        Text("Blocked apps: ${p.blocked().size}")
        Text("Database: ${p.getString("db", "Saved")}")
        if (!serviceOn) {
            Text("⚠️ Blocking cannot work without Accessibility.", color = MaterialTheme.colorScheme.error)
            Button({ context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("Restore Accessibility") }
        }
        if (!usage) {
            Text("⚠️ Usage statistics are unavailable. Blocking does not need this permission.")
            Button({ context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }) { Text("Restore Usage Access") }
        }
    }
}
