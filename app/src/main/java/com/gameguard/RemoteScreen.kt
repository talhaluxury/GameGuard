package com.gameguard

import android.Manifest
import android.os.Build
import android.app.TimePickerDialog
import androidx.compose.foundation.horizontalScroll
import kotlinx.coroutines.delay
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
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
    if (!Remote.ready(context)) { Text("Remote control is not set up. Add app/google-services.json and rebuild.", Modifier.padding(16.dp)); return }
    var uid by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var role by remember { mutableStateOf(p.getString("role", null)) }
    var switching by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) { error = ""; Remote.signIn({ error = it }) { uid = it } }
    fun choose(id: String) { p.edit().putString("role", id).apply(); role = id }
    if (uid.isEmpty() || role == null) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(10.dp)) {
            if (uid.isEmpty()) {
                Text(if (error.isEmpty()) "Connecting…" else "Could not connect: $error")
                if (error.isNotEmpty()) Button({ attempt++ }) { Text("Retry") }
            } else {
                Text("Which phone is this?", style = MaterialTheme.typography.headlineSmall)
                listOf(Triple("guardian", "🧑 Guardian Phone", "My phone. Controls the others."),
                    Triple("protected", "🛡️ Protected Phone", "This family member's phone. Receives restrictions.")).forEach { (id, title, text) ->
                    ElevatedCard(onClick = { choose(id) }, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(20.dp)) { Text(title, style = MaterialTheme.typography.titleLarge); Text(text) }
                    }
                }
            }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) { if (role == "protected") Protected(uid) else Guardian() }
            HorizontalDivider()
            Row(Modifier.padding(12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("Remote settings", style = MaterialTheme.typography.titleMedium)
                OutlinedButton({ switching = true }) { Text("Switch device role") }
            }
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
    LaunchedEffect(guardian) {
        val doc = Remote.db().collection("discoverable").document(uid)
        if (guardian.isEmpty()) doc.set(mapOf("name" to deviceLabel(), "created" to FieldValue.serverTimestamp()))
        else doc.delete()
    }
    var requests by remember { mutableStateOf(listOf<String>()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    DisposableEffect(uid) {
        Remote.publish(context, uid)
        val a = Remote.device(uid).addSnapshotListener { d, _ -> guardian = d?.getString("guardian").orEmpty() }
        val b = Remote.device(uid).collection("requests").addSnapshotListener { s, _ -> requests = s?.documents?.map { it.id }.orEmpty() }
        onDispose { a.remove(); b.remove() }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(8.dp)) {
        Text("Protected phone", style = MaterialTheme.typography.headlineSmall)
        Text("This phone's ID ends in …${uid.takeLast(6)}.")
        if (guardian.isEmpty()) {
            Button({
                val abc = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
                val random = SecureRandom()
                code = (1..8).map { abc[random.nextInt(abc.length)] }.joinToString("")
                Remote.db().collection("codes").document(code)
                    .set(mapOf("owner" to uid, "created" to FieldValue.serverTimestamp()))
                    .addOnFailureListener { code = "Failed: check internet and Firestore rules" }
            }) { Text("Show pairing code") }
            if (code.isNotEmpty() && !code.startsWith("Failed")) {
                Text("$code (valid for 10 minutes)", style = MaterialTheme.typography.headlineMedium)
                val qr = remember(code) { qrBitmap("gameguard://pair?code=$code") }
                Image(qr, "Pairing QR code", Modifier.size(220.dp))
                Text("Scan this with the guardian phone's camera, or just tap this phone's name on the Guardian phone's Remote tab.")
            } else if (code.isNotEmpty()) Text(code)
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
            LaunchedEffect(Unit) { Remote.db().collection("discoverable").document(uid).delete() }
            Text("⚠️ This phone is remotely managed by guardian …${guardian.takeLast(6)}.")
            OutlinedButton({ Remote.device(uid).set(mapOf("guardian" to ""), SetOptions.merge()) }) { Text("Remove guardian") }
            Text("Keep Accessibility on to receive commands.")
        }
    }
}

/** A guardian phone can control several protected phones; their ids are kept in "children". */
@Composable
private fun Guardian() {
    val context = LocalContext.current
    val p = context.prefs()
    var children by remember {
        mutableStateOf(p.getStringSet("children", emptySet())!!.toList() +
            listOfNotNull(p.getString("child", null)?.takeIf { it.isNotEmpty() }))
            .also { st -> if (p.contains("child")) { p.edit().putStringSet("children", st.value.toSet()).remove("child").apply() } }
    }
    var selected by remember { mutableStateOf(children.firstOrNull()) }
    var pairing by remember { mutableStateOf(children.isEmpty()) }
    var code by remember { mutableStateOf("") }
    LaunchedEffect(PendingPair.code) {
        PendingPair.code?.let { c -> code = c; pairing = true; PendingPair.code = null }
    }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun forget(id: String) {
        children = children - id
        p.edit().putStringSet("children", children.toSet()).apply()
        if (selected == id) selected = children.firstOrNull()
    }
    fun pair(myUid: String) {
        if (code.length != 8) return
        busy = true
        Remote.db().collection("codes").document(code).get().addOnSuccessListener { d ->
            busy = false
            val owner = d.getString("owner") ?: run { message = "Code not found"; return@addOnSuccessListener }
            if (owner in children) { message = "Already paired with that phone"; return@addOnSuccessListener }
            Remote.device(owner).collection("requests").document(myUid).set(mapOf("code" to code)).addOnSuccessListener {
                children = children + owner
                p.edit().putStringSet("children", children.toSet()).apply()
                selected = owner; pairing = false; code = ""
                message = "Ask for approval on that phone, then open it and press Refresh"
            }
        }.addOnFailureListener { busy = false; message = "Code invalid or expired" }
    }
    fun connect(pid: String, myUid: String, onDone: (List<String>) -> Unit) {
        Remote.device(pid).collection("requests").document(myUid).set(mapOf("code" to "")).addOnSuccessListener {
            val updated = children + pid
            children = updated
            p.edit().putStringSet("children", updated.toSet()).apply()
            message = "Ask for approval on that phone, then open it and press Refresh"
            onDone(updated)
        }.addOnFailureListener { message = "Could not send request: ${it.message}" }
    }
    fun broadcast(type: String) = children.forEach { c ->
        Remote.device(c).collection("commands").add(mapOf("type" to type, "minutes" to 0, "status" to "Pending", "at" to FieldValue.serverTimestamp()))
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(16.dp, 16.dp, 16.dp, 8.dp), Arrangement.spacedBy(8.dp)) {
            Text("Guardian dashboard", style = MaterialTheme.typography.headlineSmall)
            if (children.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
                children.forEach { c -> FilterChip(selected == c, { selected = c }, { Text("…${c.takeLast(6)}") }) }
                AssistChip({ pairing = true }, { Text("+ Add phone") })
            }
            if (children.size > 1) Row {
                TextButton({ broadcast("block") }) { Text("BLOCK ALL on every phone") }
                TextButton({ broadcast("unblock") }) { Text("UNBLOCK ALL on every phone") }
            }
        }
        if (pairing) Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            Text("Pair a protected phone", style = MaterialTheme.typography.titleMedium)
            DiscoverList(children, message = { message = it }) { pid, myUid -> connect(pid, myUid) { children = it; selected = pid; pairing = false } }
            HorizontalDivider()
            Text("Or type the code shown on that phone:")
            OutlinedTextField(code, { code = it.uppercase().trim().take(8) }, label = { Text("Pairing code") })
            Row {
                UserIdButton(busy, code.length == 8) { pair(it) }
                if (children.isNotEmpty()) TextButton({ pairing = false }) { Text("Cancel") }
            }
        }
        Text(message, Modifier.padding(horizontal = 16.dp))
        selected?.let { DeviceDashboard(it, ::forget) } ?: if (!pairing) Text("Add a phone to get started.", Modifier.padding(16.dp)) else {}
    }
}

/** Needs the guardian's own signed-in id to send the pairing request as them. */
@Composable
private fun DiscoverList(children: List<String>, message: (String) -> Unit, onPick: (String, String) -> Unit) {
    var myUid by remember { mutableStateOf("") }
    var list by remember { mutableStateOf(listOf<Pair<String, String>>()) }
    LaunchedEffect(Unit) { Remote.signIn({}, { myUid = it }) }
    DisposableEffect(Unit) {
        val reg = Remote.db().collection("discoverable").addSnapshotListener { s, _ ->
            list = s?.documents.orEmpty().filter { it.id != myUid && it.id !in children }
                .mapNotNull { d -> d.getString("name")?.let { d.id to it } }
        }
        onDispose { reg.remove() }
    }
    if (list.isEmpty()) Text("No unpaired phones found yet on this account. Make sure the other phone is open on its Remote tab.")
    else list.forEach { (pid, name) ->
        ElevatedCard(onClick = { onPick(pid, myUid) }, Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("📱", Modifier.padding(end = 12.dp))
                Column(Modifier.weight(1f)) { Text(name, style = MaterialTheme.typography.titleMedium); Text("Tap to connect") }
            }
        }
    }
}

@Composable
private fun UserIdButton(busy: Boolean, ready: Boolean, onClick: (String) -> Unit) {
    var uid by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { Remote.signIn({}, { uid = it }) }
    Button(enabled = ready && !busy && uid.isNotEmpty(), onClick = { onClick(uid) }) { Text(if (busy) "Pairing…" else "Pair") }
}

@Composable
private fun DeviceDashboard(child: String, onForget: (String) -> Unit) {
    val context = LocalContext.current
    var message by remember(child) { mutableStateOf("") }
    var minutes by remember(child) { mutableStateOf("45") }
    var refresh by remember(child) { mutableIntStateOf(0) }
    var state by remember(child) { mutableStateOf<DocumentSnapshot?>(null) }
    var log by remember(child) { mutableStateOf(listOf<DocumentSnapshot>()) }
    var confirm by remember(child) { mutableStateOf<Pair<String, Int>?>(null) }
    var start by remember(child) { mutableIntStateOf(1260) }
    var end by remember(child) { mutableIntStateOf(420) }
    var days by remember(child) { mutableStateOf((1..7).map { "$it" }.toSet()) }
    var scheduleLoaded by remember(child) { mutableStateOf(false) }
    var selection by remember(child) { mutableStateOf(mapOf<String, Boolean>()) }
    var appsLoaded by remember(child) { mutableStateOf(false) }
    var query by remember(child) { mutableStateOf("") }
    val now by produceState(System.currentTimeMillis(), child) { while (true) { delay(15000); value = System.currentTimeMillis() } }

    DisposableEffect(child, refresh) {
        val a = Remote.device(child).addSnapshotListener { d, e -> state = d; if (e != null) message = "Waiting for approval, or access removed. Press Refresh." }
        val b = Remote.device(child).collection("commands").orderBy("at", Query.Direction.DESCENDING).limit(10)
            .addSnapshotListener { s, _ -> log = s?.documents.orEmpty() }
        onDispose { a.remove(); b.remove() }
    }
    LaunchedEffect(state) {
        val d = state ?: return@LaunchedEffect
        if (!scheduleLoaded && d.getLong("start") != null) {
            start = d.getLong("start")!!.toInt(); end = d.getLong("end")!!.toInt()
            days = (d.get("days") as List<*>).filterIsInstance<String>().toSet(); scheduleLoaded = true
        }
        if (!appsLoaded) {
            val apps = (d.get("apps") as? List<*>)?.filterIsInstance<Map<String, Any>>()
            if (apps != null) { selection = apps.associate { (it["p"] as String) to (it["b"] as? Boolean ?: false) }; appsLoaded = true }
        }
    }
    fun pick(value: Int, set: (Int) -> Unit) = TimePickerDialog(context, { _, h, m -> set(h * 60 + m) }, value / 60, value % 60, false).show()
    fun send(type: String, mins: Int, extra: Map<String, Any> = emptyMap()) {
        message = ""
        Remote.device(child).collection("commands")
            .add(mapOf("type" to type, "minutes" to mins, "status" to "Pending", "at" to FieldValue.serverTimestamp()) + extra)
            .addOnFailureListener { message = "Command failed: ${it.message}" }
    }

    val seen = state?.getTimestamp("seen")?.toDate()
    val left = (state?.getLong("unlockUntil") ?: 0) - now
    val online = seen != null && now - seen.time < 660000
    val apps = (state?.get("apps") as? List<*>)?.filterIsInstance<Map<String, Any>>().orEmpty()
        .map { (it["n"] as String) to (it["p"] as String) }
    val shown = apps.filter { (name, _) -> name.contains(query, true) }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Text("Phone …${child.takeLast(6)}", style = MaterialTheme.typography.titleLarge)
            Text("Connection: ${if (online) "🟢 Online" else "⚪ Offline or not approved"}")
            Text("Last sync: ${seen ?: "never"}")
            Text("Blocked games: ${state?.getLong("blocked") ?: "-"} • Blocking: ${if (state?.getBoolean("enabled") == true) "On" else "Off"}")
            Text("Schedule: ${state?.getString("schedule") ?: "-"}")
            if (left > 0) Text("Temporary unlock: about ${(left + 59999) / 60000} min left")
            Row {
                Button({ send("block", 0) }) { Text("BLOCK ALL") }
                TextButton({ confirm = "unblock" to 0 }) { Text("UNBLOCK ALL") }
                TextButton({ refresh++; appsLoaded = false; scheduleLoaded = false }) { Text("Refresh") }
            }
            Row { listOf(10, 20, 30, 60).forEach { m -> TextButton({ confirm = "unlock" to m }) { Text("$m min") } } }
            OutlinedTextField(minutes, { v -> minutes = v.filter { it.isDigit() }.take(3) }, label = { Text("Custom minutes (1-240)") })
            TextButton({ minutes.toIntOrNull()?.takeIf { it in 1..240 }?.let { confirm = "unlock" to it } }) { Text("Unlock custom") }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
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
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("Apps on this phone", style = MaterialTheme.typography.titleMedium)
            if (apps.isEmpty()) Text("No app list yet. Press Refresh once the phone is online.")
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search") }, singleLine = true)
            Row {
                TextButton({ selection = selection + apps.associate { it.second to true } }) { Text("Select all") }
                TextButton({ selection = selection + apps.associate { it.second to false } }) { Text("Deselect all") }
            }
        }
        items(shown, key = { it.second }) { (name, pkg) ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f))
                Checkbox(selection[pkg] == true, { checked -> selection = selection + (pkg to checked) })
            }
        }
        item {
            Button({ send("set", 0, mapOf("pkgs" to selection.filterValues { it }.keys.toList())) }, Modifier.fillMaxWidth()) {
                Text("Apply selection (${selection.count { it.value }} apps)")
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            log.forEach {
                val result = when (val s = it.getString("status")) { "Pending" -> "Pending (waiting for phone)"; "Failed" -> "Failed (expired or invalid)"; else -> s }
                Text("${it.getString("type")} ${it.getLong("minutes")?.takeIf { m -> m > 0 } ?: ""}: $result")
            }
            TextButton({ onForget(child) }) { Text("Forget this phone") }
            Spacer(Modifier.height(16.dp))
        }
    }
    confirm?.let { (type, m) ->
        AlertDialog(onDismissRequest = { confirm = null },
            title = { Text(if (type == "unblock") "Turn blocking off?" else "Unlock for $m minutes?") },
            confirmButton = { TextButton({ send(type, m); confirm = null }) { Text("Confirm") } },
            dismissButton = { TextButton({ confirm = null }) { Text("Cancel") } })
    }
}
