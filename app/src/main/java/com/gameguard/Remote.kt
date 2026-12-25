package com.gameguard

import android.app.*
import android.content.Context
import android.os.*
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.*

object Remote {
    fun ready(c: Context) = FirebaseApp.getApps(c).isNotEmpty()
    fun db() = FirebaseFirestore.getInstance()
    fun device(id: String) = db().collection("devices").document(id)

    fun signIn(fail: (String) -> Unit, then: (String) -> Unit) {
        val auth = FirebaseAuth.getInstance()
        auth.currentUser?.let { then(it.uid) } ?: run { auth.signInAnonymously().addOnSuccessListener { then(it.user!!.uid) }.addOnFailureListener { fail(it.message ?: "Sign-in failed") } }
    }

    fun publish(c: Context, id: String, serverNow: Long? = null) {
        val p = c.prefs()
        val left = p.getLong("unlockEnd", 0) - SystemClock.elapsedRealtime()
        val data = mutableMapOf<String, Any>(
            "seen" to FieldValue.serverTimestamp(), "blocked" to p.blocked().size, "enabled" to p.getBoolean("enabled", false),
            "schedule" to if (p.getBoolean("schedule", false))
                "%02d:%02d-%02d:%02d".format(p.getInt("start", 1260) / 60, p.getInt("start", 1260) % 60, p.getInt("end", 420) / 60, p.getInt("end", 420) % 60)
            else "Always"
        )
        if (left <= 0) data["unlockUntil"] = 0L else if (serverNow != null) data["unlockUntil"] = serverNow + left
        val blockedSet = p.blocked()
        data["apps"] = c.launchableApps().map { (name, pkg) -> mapOf("n" to name, "p" to pkg, "b" to (pkg in blockedSet)) }
        data["force"] = p.getBoolean("force", false)
        data["scheduleOn"] = p.getBoolean("schedule", false)
        data["start"] = p.getInt("start", 1260)
        data["end"] = p.getInt("end", 420)
        data["days"] = p.getStringSet("days", (1..7).map { "$it" }.toSet())!!.toList()
        device(id).set(data, SetOptions.merge())
    }

    /** Runs on the protected phone. Returns a function that stops listening. */
    fun listen(c: Context, changed: () -> Unit): () -> Unit {
        if (!ready(c) || c.prefs().getString("role", null) != "protected") return {}
        val id = FirebaseAuth.getInstance().currentUser?.uid ?: return {}
        publish(c, id)
        // Home-use design: no code, no tap-to-approve. Whoever is in the family's app shows up
        // as discoverable while unpaired, and any pairing request against this phone is accepted
        // the moment it arrives, with no human step on this phone at all.
        val discoverableDoc = db().collection("discoverable").document(id)
        val deviceReg = device(id).addSnapshotListener { d, _ ->
            if (d?.getString("guardian").isNullOrEmpty())
                discoverableDoc.set(mapOf("name" to deviceLabel(), "created" to FieldValue.serverTimestamp()))
            else discoverableDoc.delete()
        }
        val requestsReg = device(id).collection("requests").addSnapshotListener { s, _ ->
            s?.documents?.firstOrNull()?.let { req ->
                device(id).set(mapOf("guardian" to req.id), SetOptions.merge())
                req.reference.delete()
            }
        }
        val reg = device(id).collection("commands").whereEqualTo("status", "Pending").addSnapshotListener(MetadataChanges.INCLUDE) { snap, _ ->
            if (snap == null || snap.isEmpty || snap.metadata.isFromCache) return@addSnapshotListener
            // Ask the server for its own time, so a changed phone clock cannot stretch an unlock.
            device(id).set(mapOf("seen" to FieldValue.serverTimestamp()), SetOptions.merge()).addOnSuccessListener {
                device(id).get(Source.SERVER).addOnSuccessListener { d ->
                    val now = d.getTimestamp("seen")?.toDate()?.time ?: return@addOnSuccessListener
                    snap.documents.sortedBy { it.getTimestamp("at") }.forEach { apply(c, it, now) }
                    publish(c, id, now)
                    changed()
                }
            }
        }
        return { reg.remove(); deviceReg.remove(); requestsReg.remove() }
    }

    private fun apply(c: Context, cmd: DocumentSnapshot, now: Long) {
        val at = cmd.getTimestamp("at")?.toDate()?.time ?: return
        val minutes = cmd.getLong("minutes") ?: 0
        val done = c.prefs().getStringSet("done", emptySet())!!
        if (cmd.id in done) { cmd.reference.update("status", "Applied"); return }
        val e = c.prefs().edit()
        var ok = true
        val message = when (cmd.getString("type")) {
            "block" -> { e.putBoolean("enabled", true).putBoolean("force", true).remove("unlockEnd"); "All selected games blocked" }
            "unblock" -> { e.putBoolean("enabled", false).putBoolean("force", false).remove("unlockEnd"); "All selected games unblocked" }
            "set" -> {
                val pkgs = (cmd.get("pkgs") as? List<*>)?.filterIsInstance<String>()?.toSet()
                if (pkgs != null) e.putStringSet("blocked", pkgs).apply { if (pkgs.isNotEmpty()) putBoolean("enabled", true) }
                else ok = false
                "Blocked app list updated"
            }
            "schedule" -> {
                val start = cmd.getLong("start")?.toInt()
                val end = cmd.getLong("end")?.toInt()
                val days = (cmd.get("days") as? List<*>)?.filterIsInstance<String>()?.toSet()
                if (start != null && end != null && start in 0..1439 && end in 0..1439 && !days.isNullOrEmpty()) {
                    e.putBoolean("schedule", true).putBoolean("enabled", true).putBoolean("force", false)
                        .putInt("start", start).putInt("end", end).putStringSet("days", days)
                } else ok = false
                "Blocking schedule changed"
            }
            "unlock" -> {
                val left = at + minutes * 60000 - now
                if (left > 0) e.putLong("unlockEnd", SystemClock.elapsedRealtime() + left) else ok = false
                "Unlocked for ${(left + 59999) / 60000} minutes"
            }
            else -> { ok = false; "" }
        }
        if (ok) e.putStringSet("done", done + cmd.id)
        e.commit()
        cmd.reference.update("status", if (ok) "Applied" else "Failed")
        if (ok) tell(c, "$message by your guardian")
    }

    private fun tell(c: Context, text: String) {
        Toast.makeText(c, text, Toast.LENGTH_LONG).show()
        val manager = c.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("remote", "Remote changes", NotificationManager.IMPORTANCE_DEFAULT))
        manager.notify(Timestamp.now().seconds.toInt(), NotificationCompat.Builder(c, "remote")
            .setSmallIcon(android.R.drawable.ic_lock_lock).setContentTitle("Game Guard").setContentText(text).build())
    }
}
