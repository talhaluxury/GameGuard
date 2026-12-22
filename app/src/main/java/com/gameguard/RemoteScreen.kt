package com.gameguard

import android.Manifest
import android.os.Build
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
import com.google.firebase.Timestamp
import com.google.firebase.firestore.*
import java.security.SecureRandom
import java.util.Date

@Composable
fun RemoteScreen() {
    val context = LocalContext.current
    val p = context.prefs()
    if (!Remote.ready(context)) { Text("Remote control is not set up. Add app/google-services.json and rebuild (see README)."); return }
    var uid by remember { mutableStateOf("") }
    var role by remember { mutableStateOf(p.getString("role", null)) }
    LaunchedEffect(Unit) { Remote.signIn { uid = it } }
    Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        if (uid.isEmpty()) Text("Connecting… internet is needed the first time.")
        else if (role == null) {
            Text("Which phone is this?", style = MaterialTheme.typography.headlineSmall)
            listOf("protected" to "Protected phone (being managed)", "guardian" to "Guardian phone (mine)").forEach { (id, label) ->
                Button({ p.edit().putString("role", id).apply(); role = id }) { Text(label) }
            }
        } else if (role == "protected") Protected(uid) else Guardian(uid)
    }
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
                .set(mapOf("owner" to uid, "expires" to Timestamp(Date(System.currentTimeMillis() + 600000))))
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
        Text("After approving, turn Accessibility off and on once to start receiving commands.")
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
    fun send(type: String, mins: Int) {
        Remote.device(child).collection("commands")
            .add(mapOf("type" to type, "minutes" to mins, "status" to "Pending", "at" to FieldValue.serverTimestamp()))
            .addOnFailureListener { message = "Not allowed or not approved yet" }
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
            val a = Remote.device(child).addSnapshotListener { d, _ -> state = d }
            val b = Remote.device(child).collection("commands").orderBy("at", Query.Direction.DESCENDING).limit(10)
                .addSnapshotListener { s, _ -> log = s?.documents.orEmpty() }
            onDispose { a.remove(); b.remove() }
        }
        val seen = state?.getTimestamp("seen")?.toDate()
        val left = (state?.getLong("unlockUntil") ?: 0) - System.currentTimeMillis()
        val online = seen != null && System.currentTimeMillis() - seen.time < 600000
        Text("Connection: ${if (online) "Recently online" else "Offline or not approved"}")
        Text("Last sync: ${seen ?: "never"}")
        Text("Blocked games: ${state?.getLong("blocked") ?: "-"} • Blocking: ${if (state?.getBoolean("enabled") == true) "On" else "Off"}")
        Text("Schedule: ${state?.getString("schedule") ?: "-"}")
        if (left > 0) Text("Temporary unlock: about ${(left + 59999) / 60000} min left")
        Row {
            Button({ send("block", 0) }) { Text("Block now") }
            TextButton({ confirm = "unblock" to 0 }) { Text("Unblock") }
            TextButton({ refresh++ }) { Text("Refresh") }
        }
        Row { listOf(10, 20, 30, 60).forEach { m -> TextButton({ confirm = "unlock" to m }) { Text("$m min") } } }
        OutlinedTextField(minutes, { v -> minutes = v.filter { it.isDigit() }.take(3) }, label = { Text("Custom minutes (1-240)") })
        TextButton({ minutes.toIntOrNull()?.takeIf { it in 1..240 }?.let { confirm = "unlock" to it } }) { Text("Unlock custom") }
        log.forEach { Text("${it.getString("type")} ${it.getLong("minutes")?.takeIf { m -> m > 0 } ?: ""}: ${it.getString("status")}") }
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
