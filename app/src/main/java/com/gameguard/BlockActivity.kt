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
import androidx.compose.ui.text.style.TextAlign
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
                    Text("This app is currently unavailable.", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    Text("Please return to your other activities.", textAlign = TextAlign.Center, modifier = Modifier.padding(16.dp))
                    Button(onClick = ::home) { Text("Return") }
                }
            }
        }
    }
}
