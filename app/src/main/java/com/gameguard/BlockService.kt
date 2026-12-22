package com.gameguard

import android.accessibilityservice.AccessibilityService
import android.content.*
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat

class BlockService : AccessibilityService() {
    private val installed = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
            val pkg = i.data?.schemeSpecificPart ?: return
            val p = c.prefs()
            val info = runCatching { c.packageManager.getApplicationInfo(pkg, 0) }.getOrNull() ?: return
            if (pkg in c.essential() || c.packageManager.getLaunchIntentForPackage(info.packageName) == null) return
            if (p.getBoolean("auto", false) && info.isGame())
                p.edit().putStringSet("blocked", p.blocked() + pkg).apply()
            else if (p.getBoolean("ask", false))
                p.edit().putStringSet("pending", p.getStringSet("pending", emptySet())!! + pkg).apply()
        }
    }

    override fun onServiceConnected() {
        val filter = IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply { addDataScheme("package") }
        ContextCompat.registerReceiver(this, installed, filter, ContextCompat.RECEIVER_EXPORTED)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        val p = prefs()
        if (pkg !in p.blocked() || !p.activeNow() || pkg in essential()) return
        startActivity(Intent(this, BlockActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        runCatching { unregisterReceiver(installed) }
        super.onDestroy()
    }
}
