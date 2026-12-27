package com.aegislock.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Displays the Owner's Lost Mode recovery banner directly over the lock screen,
 * with a single safe tap-to-call button for Good Samaritans.
 */
class LostModeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)

        val message = intent.getStringExtra(EXTRA_MESSAGE)
            ?: "This phone is protected by AegisLock. Please call the owner to return it."
        val contact = intent.getStringExtra(EXTRA_CONTACT) ?: "+91-98XXXXXX10"

        setContent {
            LostModeScreen(
                message = message,
                contact = contact,
                onCallOwner = {
                    startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$contact")))
                }
            )
        }
    }

    companion object {
        const val EXTRA_MESSAGE = "lost_message"
        const val EXTRA_CONTACT = "lost_contact"
    }
}

@Composable
private fun LostModeScreen(message: String, contact: String, onCallOwner: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070B14))
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("PROTECTED BY AEGISLOCK", color = Color(0xFF6EE7B7), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(14.dp))
        Text("This Device Is Locked", color = Color(0xFFEEF2FF), fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(16.dp))
        Surface(
            color = Color(0xFF1A2238),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = message,
                color = Color(0xFFFEF3C7),
                fontSize = 16.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(20.dp)
            )
        }
        Spacer(Modifier.height(22.dp))
        Button(
            onClick = onCallOwner,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) {
            Text("Call Owner ($contact)", color = Color(0xFF022C22), fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
    }
}
