package com.gameguard

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*

class BlockActivity : ComponentActivity() {
    private fun home() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = home()
        })
        setContent {
            GuardTheme {
                Column(
                    Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFFE3EDFF), Color.White, Color(0xFFF1E8FF)))).padding(32.dp),
                    Arrangement.Center, Alignment.CenterHorizontally
                ) {
                    Text("🛡️ Game Guard", style = MaterialTheme.typography.titleLarge)
                    Text("🔒", fontSize = 80.sp, modifier = Modifier.padding(24.dp))
                    Text("This Game Is Blocked", style = MaterialTheme.typography.headlineMedium)
                    Text("Stay Focused on Your Goals")
                    Text(if (prefs().getBoolean("schedule", false)) "Blocked by your schedule" else "Blocked until you unblock it",
                        color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(16.dp))
                    Button(onClick = ::home) { Text("Return to Home") }
                }
            }
        }
    }
}
