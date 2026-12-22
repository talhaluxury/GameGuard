package com.gameguard

import android.accessibilityservice.AccessibilityService
import android.content.*
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat

class BlockService : AccessibilityService() {
    private val installed = InstallReceiver()

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var current = ""
    private var stop: () -> Unit = {}
    private val recheck = Runnable { block(current) }

    private fun block(pkg: String) {
        val p = prefs()
        if (pkg !in p.blocked() || !p.activeNow() || pkg in essential()) return
        startActivity(Intent(this, BlockActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
    }

    private fun restart() {
        stop()
        stop = Remote.listen(this) { arm() }
    }
    private val heartbeat: Runnable = object : Runnable {
        override fun run() { restart(); handler.postDelayed(this, 300_000) }
    }
    private val watch = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "role") restart()
        else if (key in setOf("blocked", "enabled", "schedule", "start", "end", "days") &&
            Remote.ready(this) && prefs().getString("role", null) == "protected")
            com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.let { Remote.publish(this, it.uid) }
    }

    private fun arm() {
        handler.removeCallbacks(recheck)
        val left = prefs().getLong("unlockEnd", 0) - android.os.SystemClock.elapsedRealtime()
        if (left > 0) handler.postDelayed(recheck, left + 500) else block(current)
    }

    override fun onServiceConnected() {
        prefs().edit().remove("unlockEnd").commit() // a restart ends any temporary unlock
        prefs().registerOnSharedPreferenceChangeListener(watch)
        handler.removeCallbacks(heartbeat)
        heartbeat.run()
        val filter = IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply { addAction(Intent.ACTION_PACKAGE_REPLACED); addDataScheme("package") }
        Store.sync(this)
        ContextCompat.registerReceiver(this, installed, filter, ContextCompat.RECEIVER_EXPORTED)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (pkg in essential() || packageManager.getLaunchIntentForPackage(pkg) != null) current = pkg
        block(pkg)
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        stop()
        handler.removeCallbacks(recheck)
        handler.removeCallbacks(heartbeat)
        prefs().unregisterOnSharedPreferenceChangeListener(watch)
        runCatching { unregisterReceiver(installed) }
        super.onDestroy()
    }
}
