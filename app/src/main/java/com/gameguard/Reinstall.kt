package com.gameguard

import android.content.*

/**
 * Blocking matches by package name, so a reinstalled blocked app is blocked again without any new record.
 * This receiver refreshes its record and keeps it out of the "new app" flow. Updates and removals change nothing.
 */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val pkg = i.data?.schemeSpecificPart ?: return
        val p = c.prefs()
        if (pkg in p.blocked()) { Store.sync(c); return }
        if (i.getBooleanExtra(Intent.EXTRA_REPLACING, false) || pkg in c.essential()) return
        val info = runCatching { c.packageManager.getApplicationInfo(pkg, 0) }.getOrNull() ?: return
        if (c.packageManager.getLaunchIntentForPackage(pkg) == null) return
        if (p.getBoolean("auto", false) && info.isGame())
            p.edit().putStringSet("blocked", p.blocked() + pkg).apply()
        else if (p.getBoolean("ask", false))
            p.edit().putStringSet("pending", p.getStringSet("pending", emptySet())!! + pkg).apply()
    }
}
