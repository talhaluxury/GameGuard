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

    fun signIn(then: (String) -> Unit) {
        val auth = FirebaseAuth.getInstance()
        auth.currentUser?.let { then(it.uid) } ?: run { auth.signInAnonymously().addOnSuccessListener { then(it.user!!.uid) } }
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
        if (serverNow != null) data["unlockUntil"] = if (left > 0) serverNow + left else 0L
        device(id).set(data, SetOptions.merge())
    }

    /** Runs on the protected phone. Returns a function that stops listening. */
    fun listen(c: Context, changed: () -> Unit): () -> Unit {
        if (!ready(c) || c.prefs().getString("role", null) != "protected") return {}
        val id = FirebaseAuth.getInstance().currentUser?.uid ?: return {}
        publish(c, id)
        val reg = device(id).collection("commands").whereEqualTo("status", "Pending").addSnapshotListener { snap, _ ->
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
        return { reg.remove() }
    }

    private fun apply(c: Context, cmd: DocumentSnapshot, now: Long) {
        val at = cmd.getTimestamp("at")?.toDate()?.time ?: return
        val minutes = cmd.getLong("minutes") ?: 0
        val e = c.prefs().edit()
        var ok = true
        val message = when (cmd.getString("type")) {
            "block" -> { e.putBoolean("enabled", true).putBoolean("schedule", false).remove("unlockEnd"); "Blocking turned on" }
            "unblock" -> { e.putBoolean("enabled", false).remove("unlockEnd"); "Blocking turned off" }
            "unlock" -> {
                val left = at + minutes * 60000 - now
                if (left > 0) e.putLong("unlockEnd", SystemClock.elapsedRealtime() + left) else ok = false
                "Unlocked for ${(left + 59999) / 60000} minutes"
            }
            else -> { ok = false; "" }
        }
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
