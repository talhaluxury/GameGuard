package com.gameguard

import android.content.*
import android.content.pm.ApplicationInfo
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.telecom.TelecomManager
import android.util.Base64
import java.security.KeyStore
import java.util.Calendar
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

fun Context.prefs(): SharedPreferences = getSharedPreferences("guard", Context.MODE_PRIVATE)
fun SharedPreferences.blocked(): Set<String> = getStringSet("blocked", emptySet())!!.toSet()

fun Context.essential(): Set<String> {
    val set = mutableSetOf(packageName, "com.android.systemui", "com.android.phone", "com.android.emergency")
    listOf(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), Intent(Settings.ACTION_SETTINGS)).forEach { i ->
        packageManager.queryIntentActivities(i, 0).forEach { set += it.activityInfo.packageName }
    }
    getSystemService(TelecomManager::class.java)?.defaultDialerPackage?.let { set += it }
    return set
}

fun deviceLabel() = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim()

fun Context.launchableApps(): List<Pair<String, String>> {
    val skip = essential()
    return packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { it.activityInfo.applicationInfo }.distinctBy { it.packageName }
        .filter { it.packageName !in skip }
        .map { packageManager.getApplicationLabel(it).toString() to it.packageName }
        .sortedBy { it.first.lowercase() }
}

@Suppress("DEPRECATION")
fun ApplicationInfo.isGame() = category == ApplicationInfo.CATEGORY_GAME || flags and ApplicationInfo.FLAG_IS_GAME != 0

/** Overnight windows belong to the day on which they start. */
fun SharedPreferences.activeNow(): Boolean {
    if (!getBoolean("enabled", false)) return false
    if (getLong("unlockEnd", 0) > android.os.SystemClock.elapsedRealtime()) return false
    if (getBoolean("force", false) || !getBoolean("schedule", false)) return true
    val c = Calendar.getInstance()
    val now = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    val today = c.get(Calendar.DAY_OF_WEEK)
    val yesterday = if (today == 1) 7 else today - 1
    val days = getStringSet("days", (1..7).map { "$it" }.toSet())!!
    val start = getInt("start", 1260)
    val end = getInt("end", 420)
    return when {
        start == end -> "$today" in days
        start < end -> "$today" in days && now >= start && now < end
        else -> ("$today" in days && now >= start) || ("$yesterday" in days && now < end)
    }
}

/** PIN is stored only as an HMAC made with a non-exportable Android Keystore key. */
object Pin {
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("pin", null) as SecretKey?)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder("pin", KeyProperties.PURPOSE_SIGN).build())
            generateKey()
        }
    }
    fun hash(pin: String): String = Mac.getInstance("HmacSHA256").run {
        init(key())
        Base64.encodeToString(doFinal(pin.toByteArray()), Base64.NO_WRAP)
    }
}
