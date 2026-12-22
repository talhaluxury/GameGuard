package com.gameguard

import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun Status(serviceOn: Boolean) {
    val context = LocalContext.current
    val p = context.prefs()
    val usage = context.hasUsage()
    var admin by remember { mutableStateOf(context.isAdminActive()) }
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
        Text("Uninstall protection: ${if (admin) "Active" else "Inactive"}")
        if (!admin) {
            Text("Makes uninstalling require an extra step first. Does not make uninstall impossible.")
            Button({
                context.startActivity(Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                    .putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN, context.adminComponent())
                    .putExtra(android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                        "Requires deactivating admin here before Game Guard can be uninstalled."))
            }) { Text("Turn on uninstall protection") }
        } else OutlinedButton({
            (context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager).removeActiveAdmin(context.adminComponent())
            admin = false
        }) { Text("Turn off uninstall protection") }
    }
}
