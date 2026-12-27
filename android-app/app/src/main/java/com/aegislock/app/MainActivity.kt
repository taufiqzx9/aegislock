package com.aegislock.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aegislock.app.network.AegisApiClient
import com.aegislock.app.security.PairingStore
import com.aegislock.app.security.SirenManager
import com.aegislock.app.service.FakeShutdownOverlayService
import com.aegislock.app.service.LocationTrackingService
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            var onboarded by remember { mutableStateOf(PairingStore.isOnboarded(this)) }

            if (!onboarded) {
                PairingConsentScreen(
                    defaultUrl = PairingStore.getApiBase(this),
                    onComplete = { url, code, pin ->
                        PairingStore.savePairing(this, url, code, pin)
                        startProtectionService()
                        onboarded = true
                    }
                )
            } else {
                LaunchedEffect(Unit) { startProtectionService() }
                AegisDashboard(
                    apiUrl = PairingStore.getApiBase(this),
                    onResetPairing = {
                        PairingStore.reset(this)
                        onboarded = false
                    },
                    onTestFakeShutdown = {
                        startService(Intent(this, FakeShutdownOverlayService::class.java))
                    },
                    onTriggerSiren = { active ->
                        if (active) SirenManager.startSiren(this) else SirenManager.stopSiren(this)
                    }
                )
            }
        }
    }

    private fun startProtectionService() {
        AegisApiClient.configure(
            PairingStore.getApiBase(this),
            PairingStore.getDeviceId(this)
        )
        val svcIntent = Intent(this, LocationTrackingService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(svcIntent)
        else startService(svcIntent)
    }
}

@Composable
private fun PairingConsentScreen(
    defaultUrl: String,
    onComplete: (String, String, String) -> Unit,
) {
    var serverUrl by remember { mutableStateOf(defaultUrl) }
    var pairCode by remember { mutableStateOf("AEGIS-DEMO-01") }
    var ownerPin by remember { mutableStateOf("1234") }
    var consentChecked by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070B14))
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Welcome to AegisLock", color = Color(0xFFEEF2FF), fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
        Text(
            "Connect your own phone to your free Command Center URL and set a private Owner PIN.",
            color = Color(0xFF94A3B8),
            fontSize = 13.sp
        )

        OutlinedTextField(
            value = serverUrl,
            onValueChange = { serverUrl = it },
            label = { Text("Command Center API URL") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = pairCode,
            onValueChange = { pairCode = it },
            label = { Text("Pairing Code (from web dashboard)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = ownerPin,
            onValueChange = { if (it.length <= 6) ownerPin = it },
            label = { Text("Owner Security PIN (min 4 digits)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Surface(
            color = Color(0xFF11192D),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(checked = consentChecked, onCheckedChange = { consentChecked = it })
                Spacer(Modifier.width(8.dp))
                Text(
                    "I own this device and consent to anti-theft location tracking, lock-screen alerts, and emergency siren control.",
                    color = Color(0xFFCBD5E1),
                    fontSize = 12.sp
                )
            }
        }

        Spacer(Modifier.weight(1f))

        Button(
            onClick = { onComplete(serverUrl, pairCode, ownerPin) },
            enabled = consentChecked && ownerPin.length >= 4 && serverUrl.isNotBlank(),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) {
            Text("Pair & Arm AegisLock", color = Color(0xFF022C22), fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
    }
}

@Composable
private fun AegisDashboard(
    apiUrl: String,
    onResetPairing: () -> Unit,
    onTestFakeShutdown: () -> Unit,
    onTriggerSiren: (Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var shieldArmed by remember { mutableStateOf(true) }
    var blockPower by remember { mutableStateOf(true) }
    var blockQuickSettings by remember { mutableStateOf(true) }
    var survivalMode by remember { mutableStateOf(false) }
    var sirenActive by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070B14))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("AegisLock Shield", color = Color(0xFFEEF2FF), fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                Text(apiUrl, color = Color(0xFF6EE7B7), fontSize = 11.sp)
            }
            TextButton(onClick = onResetPairing) {
                Text("Re-Pair", color = Color(0xFF94A3B8))
            }
        }

        Surface(
            color = Color(0xFF11192D),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        if (shieldArmed) "PROTECTION ARMED" else "PAUSED",
                        color = if (shieldArmed) Color(0xFF6EE7B7) else Color(0xFFFCA5A5),
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Text("Connected to AegisLock Command API", color = Color(0xFF94A3B8), fontSize = 12.sp)
                }
                Switch(checked = shieldArmed, onCheckedChange = { shieldArmed = it })
            }
        }

        ShieldToggleCard("Intercept Power Menu (Fake Off)", blockPower) {
            blockPower = it
        }
        ShieldToggleCard("Block Quick Settings on Lock Screen", blockQuickSettings) {
            blockQuickSettings = it
        }
        ShieldToggleCard("Battery Survival Mode", survivalMode) {
            survivalMode = it
            scope.launch {
                AegisApiClient.sendCommand(if (it) "SURVIVAL_MODE_ON" else "SURVIVAL_MODE_OFF")
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    sirenActive = !sirenActive
                    onTriggerSiren(sirenActive)
                    scope.launch { AegisApiClient.sendCommand(if (sirenActive) "SIREN_ON" else "SIREN_OFF") }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(if (sirenActive) "Stop Siren" else "Test Siren")
            }

            Button(
                onClick = {
                    onTestFakeShutdown()
                    scope.launch { AegisApiClient.sendCommand("FAKE_SHUTDOWN_ON") }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD97706)),
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Fake Shutdown")
            }
        }
    }
}

@Composable
private fun ShieldToggleCard(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Surface(
        color = Color(0xFF11192D),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, color = Color(0xFFE2E8F0), fontSize = 14.sp, modifier = Modifier.weight(1f))
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }
}
