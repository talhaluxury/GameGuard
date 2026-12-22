package com.gameguard

import android.Manifest
import android.os.Build
import android.app.TimePickerDialog
import androidx.compose.foundation.horizontalScroll
import kotlinx.coroutines.delay
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.firebase.firestore.*
import java.security.SecureRandom

@Composable
fun RemoteScreen() {
    val context = LocalContext.current
    val p = context.prefs()
    if (!Remote.ready(context)) { Text("Remote control is not set up. Add app/google-services.json and rebuild."); return }
    var uid by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var role by remember { mutableStateOf(p.getString("role", null)) }
    var switching by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) { error = ""; Remote.signIn({ error = it }) { uid = it } }
    fun choose(id: String) { p.edit().putString("role", id).apply(); role = id }
    Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
        if (uid.isEmpty()) {
            Text(if (error.isEmpty()) "Connecting…" else "Could not connect: $error")
            if (error.isNotEmpty()) Button({ attempt++ }) { Text("Retry") }
        } else if (role == null) {
            Text("Which phone is this?", style = MaterialTheme.typography.headlineSmall)
            listOf(Triple("guardian", "🧑 Guardian Phone", "My phone. Controls the other one."),
                Triple("protected", "🛡️ Protected Phone", "Brother’s phone. Receives restrictions.")).forEach { (id, title, text) ->
                ElevatedCard(onClick = { choose(id) }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp)) { Text(title, style = MaterialTheme.typography.titleLarge); Text(text) }
                }
            }
        } else {
            if (role == "protected") Protected(uid) else Guardian(uid)
            HorizontalDivider()
            Text("Remote settings", style = MaterialTheme.typography.titleMedium)
            OutlinedButton({ switching = true }) { Text("Switch device role") }
        }
    }
    if (switching) AlertDialog(onDismissRequest = { switching = false },
        title = { Text("Switch device role?") },
        text = { Text("Pairing, blocked apps and schedules are kept. A phone in Guardian role does not receive remote commands.") },
        confirmButton = { TextButton({ choose(if (role == "protected") "guardian" else "protected"); switching = false }) { Text("Switch") } },
        dismissButton = { TextButton({ switching = false }) { Text("Cancel") } })
}

@Composable
private fun Protected(uid: String) {
    val context = LocalContext.current
    var code by remember { mutableStateOf("") }
    var guardian by remember { mutableStateOf("") }
    var requests by remember { mutableStateOf(listOf<String>()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    DisposableEffect(uid) {
        Remote.publish(context, uid)
        val a = Remote.device(uid).addSnapshotListener { d, _ -> guardian = d?.getString("guardian").orEmpty() }
        val b = Remote.device(uid).collection("requests").addSnapshotListener { s, _ -> requests = s?.documents?.map { it.id }.orEmpty() }
        onDispose { a.remove(); b.remove() }
    }
    Text("Protected phone", style = MaterialTheme.typography.headlineSmall)
    if (guardian.isEmpty()) {
        Button({
            val abc = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
            val random = SecureRandom()
            code = (1..8).map { abc[random.nextInt(abc.length)] }.joinToString("")
            Remote.db().collection("codes").document(code)
                .set(mapOf("owner" to uid, "created" to FieldValue.serverTimestamp()))
                .addOnFailureListener { code = "Failed: check internet and Firestore rules" }
        }) { Text("Show pairing code") }
        if (code.isNotEmpty()) Text("$code (valid for 10 minutes)", style = MaterialTheme.typography.headlineMedium)
        requests.forEach { id ->
            Text("Guardian …${id.takeLast(6)} asks to block, unblock and unlock games on this phone.")
            Row {
                Button({
                    if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                    Remote.device(uid).set(mapOf("guardian" to id), SetOptions.merge())
                    Remote.device(uid).collection("requests").document(id).delete()
                }) { Text("Approve") }
                TextButton({ Remote.device(uid).collection("requests").document(id).delete() }) { Text("Reject") }
            }
        }
    } else {
        Text("⚠️ This phone is remotely managed by guardian …${guardian.takeLast(6)}.")
        OutlinedButton({ Remote.device(uid).set(mapOf("guardian" to ""), SetOptions.merge()) }) { Text("Remove guardian") }
        Text("Keep Accessibility on to receive commands.")
    }
}

@Composable
private fun Guardian(uid: String) {
    val context = LocalContext.current
    val p = context.prefs()
    var child by remember { mutableStateOf(p.getString("child", "")!!) }
    var code by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var minutes by remember { mutableStateOf("45") }
    var refresh by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf<DocumentSnapshot?>(null) }
    var log by remember { mutableStateOf(listOf<DocumentSnapshot>()) }
    var confirm by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var start by remember { mutableIntStateOf(1260) }
    var end by remember { mutableIntStateOf(420) }
    var days by remember { mutableStateOf((1..7).map { "$it" }.toSet()) }
    var loaded by remember { mutableStateOf(false) }
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(15000); value = System.currentTimeMillis() } }
    LaunchedEffect(state) {
        val d = state
        if (!loaded && d?.getLong("start") != null) {
            start = d.getLong("start")!!.toInt(); end = d.getLong("end")!!.toInt()
            days = (d.get("days") as List<*>).filterIsInstance<String>().toSet(); loaded = true
        }
    }
    fun pick(value: Int, set: (Int) -> Unit) = TimePickerDialog(context, { _, h, m -> set(h * 60 + m) }, value / 60, value % 60, false).show()
    fun send(type: String, mins: Int, extra: Map<String, Any> = emptyMap()) {
        message = ""
        Remote.device(child).collection("commands")
            .add(mapOf("type" to type, "minutes" to mins, "status" to "Pending", "at" to FieldValue.serverTimestamp()) + extra)
            .addOnFailureListener { message = "Command failed: ${it.message}" }
    }
    Text("Guardian dashboard", style = MaterialTheme.typography.headlineSmall)
    if (child.isEmpty()) {
        OutlinedTextField(code, { code = it.uppercase().trim().take(8) }, label = { Text("Pairing code") })
        Button(enabled = code.length == 8, onClick = {
            Remote.db().collection("codes").document(code).get().addOnSuccessListener { d ->
                val owner = d.getString("owner") ?: run { message = "Code not found"; return@addOnSuccessListener }
                Remote.device(owner).collection("requests").document(uid).set(mapOf("code" to code)).addOnSuccessListener {
                    p.edit().putString("child", owner).apply(); child = owner
                    message = "Ask for approval on the protected phone, then press Refresh"
                }
            }.addOnFailureListener { message = "Code invalid or expired" }
        }) { Text("Pair") }
    } else {
        DisposableEffect(child, refresh) {
            val a = Remote.device(child).addSnapshotListener { d, e -> state = d; if (e != null) message = "Waiting for approval, or access removed. Press Refresh." }
            val b = Remote.device(child).collection("commands").orderBy("at", Query.Direction.DESCENDING).limit(10)
                .addSnapshotListener { s, _ -> log = s?.documents.orEmpty() }
            onDispose { a.remove(); b.remove() }
        }
        val seen = state?.getTimestamp("seen")?.toDate()
        val left = (state?.getLong("unlockUntil") ?: 0) - now
        val online = seen != null && now - seen.time < 660000
        Text("Connection: ${if (online) "🟢 Online" else "⚪ Offline or not approved"}")
        Text("Last sync: ${seen ?: "never"}")
        Text("Blocked games: ${state?.getLong("blocked") ?: "-"} • Blocking: ${if (state?.getBoolean("enabled") == true) "On" else "Off"}")
        Text("Schedule: ${state?.getString("schedule") ?: "-"}")
        Text("Selected games: ${(state?.get("games") as? List<*>)?.joinToString()?.ifEmpty { "none chosen on that phone" } ?: "-"}")
        if (left > 0) Text("Temporary unlock: about ${(left + 59999) / 60000} min left")
        Row {
            Button({ send("block", 0) }) { Text("BLOCK ALL") }
            TextButton({ confirm = "unblock" to 0 }) { Text("UNBLOCK ALL") }
            TextButton({ refresh++ }) { Text("Refresh") }
        }
        Row { listOf(10, 20, 30, 60).forEach { m -> TextButton({ confirm = "unlock" to m }) { Text("$m min") } } }
        OutlinedTextField(minutes, { v -> minutes = v.filter { it.isDigit() }.take(3) }, label = { Text("Custom minutes (1-240)") })
        TextButton({ minutes.toIntOrNull()?.takeIf { it in 1..240 }?.let { confirm = "unlock" to it } }) { Text("Unlock custom") }
        Text("Blocking schedule", style = MaterialTheme.typography.titleMedium)
        fun clock(v: Int) = "%02d:%02d".format(v / 60, v % 60)
        Row {
            TextButton({ pick(start) { start = it } }) { Text("Start ${clock(start)}") }
            TextButton({ pick(end) { end = it } }) { Text("End ${clock(end)}") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat").forEachIndexed { i, d ->
                val id = "${i + 1}"
                FilterChip(id in days, { days = if (id in days) days - id else days + id }, { Text(d) }, Modifier.padding(end = 4.dp))
            }
        }
        Button({ send("schedule", 0, mapOf("start" to start, "end" to end, "days" to days.toList())) }, enabled = days.isNotEmpty()) { Text("Save schedule") }
        log.forEach {
            val result = when (val s = it.getString("status")) { "Pending" -> "Pending (waiting for phone)"; "Failed" -> "Failed (expired or invalid)"; else -> s }
            Text("${it.getString("type")} ${it.getLong("minutes")?.takeIf { m -> m > 0 } ?: ""}: $result")
        }
        TextButton({ p.edit().remove("child").apply(); child = "" }) { Text("Forget device") }
    }
    Text(message)
    confirm?.let { (type, m) ->
        AlertDialog(onDismissRequest = { confirm = null },
            title = { Text(if (type == "unblock") "Turn blocking off?" else "Unlock for $m minutes?") },
            confirmButton = { TextButton({ send(type, m); confirm = null }) { Text("Confirm") } },
            dismissButton = { TextButton({ confirm = null }) { Text("Cancel") } })
    }
}
