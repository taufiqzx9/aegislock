package com.aegislock.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.aegislock.app.network.AegisApiClient
import com.aegislock.app.security.PairingStore
import com.aegislock.app.security.SirenManager
import com.aegislock.app.service.FakeShutdownOverlayService
import com.aegislock.app.service.LocationTrackingService
import kotlinx.coroutines.launch

private val AegisDarkColors = darkColorScheme(
    primary = Color(0xFF10B981),
    onPrimary = Color(0xFF022C22),
    background = Color(0xFF070B14),
    surface = Color(0xFF11192D),
    onBackground = Color(0xFFEEF2FF),
    onSurface = Color(0xFFEEF2FF),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Ensure API client always has saved server URL on startup
        AegisApiClient.configure(PairingStore.getApiBase(this), PairingStore.getDeviceId(this))

        setContent {
            MaterialTheme(colorScheme = AegisDarkColors) {
                var onboarded by remember { mutableStateOf(PairingStore.isOnboarded(this)) }
                var statusMsg by remember { mutableStateOf("Tap buttons to test live on this phone") }

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) {
                    // Start background protection safely even if some permissions are denied
                    startProtectionServiceSafely()
                }

                if (!onboarded) {
                    PairingConsentScreen(
                        defaultUrl = PairingStore.getApiBase(this),
                        onComplete = { url, code, pin ->
                            PairingStore.savePairing(this, url, code, pin)
                            AegisApiClient.configure(
                                PairingStore.getApiBase(this),
                                PairingStore.getDeviceId(this)
                            )
                            val perms = mutableListOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                perms.add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            val allGranted = perms.all {
                                ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
                            }
                            onboarded = true
                            if (allGranted) startProtectionServiceSafely()
                            else permissionLauncher.launch(perms.toTypedArray())
                        }
                    )
                } else {
                    LaunchedEffect(Unit) {
                        startProtectionServiceSafely()
                    }
                    AegisDashboard(
                        apiUrl = PairingStore.getApiBase(this),
                        statusMsg = statusMsg,
                        onStatus = { statusMsg = it },
                        onResetPairing = {
                            SirenManager.stopSiren(this)
                            runCatching { stopService(Intent(this, LocationTrackingService::class.java)) }
                            PairingStore.reset(this)
                            onboarded = false
                        },
                        onTestFakeShutdown = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                                statusMsg = "Enable 'Display over other apps' permission for Fake Shutdown"
                                runCatching {
                                    startActivity(
                                        Intent(
                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:$packageName")
                                        )
                                    )
                                }
                            } else {
                                runCatching {
                                    startService(Intent(this, FakeShutdownOverlayService::class.java))
                                    statusMsg = "Fake Shutdown active (tap black screen to exit)"
                                }.onFailure { statusMsg = "Overlay failed: ${it.message}" }
                            }
                        },
                        onTriggerSiren = { active ->
                            if (active) {
                                val err = SirenManager.startSiren(this)
                                statusMsg = if (err == null) "Siren PLAYING on this phone (100% alarm volume)" else "Siren warning: $err"
                            } else {
                                SirenManager.stopSiren(this)
                                statusMsg = "Siren stopped"
                            }
                        },
                        onRequestPermissions = {
                            val perms = mutableListOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                perms.add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            permissionLauncher.launch(perms.toTypedArray())
                        }
                    )
                }
            }
        }
    }

    private fun startProtectionServiceSafely() {
        runCatching {
            val svcIntent = Intent(this, LocationTrackingService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(this, svcIntent)
            } else {
                startService(svcIntent)
            }
        }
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
            .verticalScroll(rememberScrollState())
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(Modifier.height(12.dp))
        Text("Welcome to AegisLock", color = Color(0xFFEEF2FF), fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
        Text(
            "Connect your own Android phone to your live Command Center URL and set a private Owner PIN.",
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
            label = { Text("Pairing Code (optional for demo)") },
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
            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = consentChecked, onCheckedChange = { consentChecked = it })
                Spacer(Modifier.width(8.dp))
                Text(
                    "I own this device and consent to anti-theft location tracking, lock-screen alerts, and emergency siren control.",
                    color = Color(0xFFCBD5E1),
                    fontSize = 12.sp
                )
            }
        }

        Spacer(Modifier.height(12.dp))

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
    statusMsg: String,
    onStatus: (String) -> Unit,
    onResetPairing: () -> Unit,
    onTestFakeShutdown: () -> Unit,
    onTriggerSiren: (Boolean) -> Unit,
    onRequestPermissions: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var shieldArmed by remember { mutableStateOf(true) }
    var blockPower by remember { mutableStateOf(true) }
    var blockQuickSettings by remember { mutableStateOf(true) }
    var survivalMode by remember { mutableStateOf(false) }
    var sirenActive by remember { mutableStateOf(false) }
    var connectionLabel by remember { mutableStateOf("Connecting...") }

    // Live health check so user immediately sees real connection status
    LaunchedEffect(apiUrl) {
        val state = AegisApiClient.fetchDeviceState()
        connectionLabel = if (state != null) "CONNECTED LIVE ✓" else "WAITING / SLEEPING (tap Sync)"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070B14))
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("AegisLock Shield", color = Color(0xFFEEF2FF), fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
                Text(connectionLabel, color = Color(0xFF6EE7B7), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text(apiUrl, color = Color(0xFF64748B), fontSize = 10.sp)
            }
            TextButton(onClick = onResetPairing) {
                Text("Re-Pair", color = Color(0xFF94A3B8))
            }
        }

        Surface(color = Color(0xFF172554), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
            Text(statusMsg, color = Color(0xFFBFDBFE), fontSize = 12.sp, modifier = Modifier.padding(11.dp))
        }

        Surface(color = Color(0xFF11192D), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(14.dp),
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
                    Text("Syncs with PC/Web Command Center", color = Color(0xFF94A3B8), fontSize = 12.sp)
                }
                Switch(checked = shieldArmed, onCheckedChange = { shieldArmed = it })
            }
        }

        ShieldToggleCard("Intercept Power Menu (Fake Off)", blockPower) { blockPower = it }
        ShieldToggleCard("Block Quick Settings on Lock Screen", blockQuickSettings) { blockQuickSettings = it }
        ShieldToggleCard("Battery Survival Mode", survivalMode) {
            survivalMode = it
            scope.launch {
                val res = AegisApiClient.sendCommand(if (it) "SURVIVAL_MODE_ON" else "SURVIVAL_MODE_OFF")
                onStatus(if (res != null) "Survival Mode synced to dashboard" else "Saved locally (server waking)")
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onRequestPermissions, modifier = Modifier.weight(1f)) {
                Text("Grant GPS", fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        val st = AegisApiClient.fetchDeviceState()
                        connectionLabel = if (st != null) "CONNECTED LIVE ✓" else "OFFLINE / WAKING"
                        onStatus(if (st != null) "Synced with Render server!" else "Server waking up, try again in 20s")
                    }
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("Sync Now", fontSize = 12.sp)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    sirenActive = !sirenActive
                    onTriggerSiren(sirenActive)
                    scope.launch { AegisApiClient.sendCommand(if (sirenActive) "SIREN_ON" else "SIREN_OFF") }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                modifier = Modifier.weight(1f).height(50.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(if (sirenActive) "Stop Siren" else "Test Siren", color = Color.White, fontWeight = FontWeight.Bold)
            }

            Button(
                onClick = {
                    onTestFakeShutdown()
                    scope.launch { AegisApiClient.sendCommand("FAKE_SHUTDOWN_ON") }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD97706)),
                modifier = Modifier.weight(1f).height(50.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Fake Off", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ShieldToggleCard(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Surface(color = Color(0xFF11192D), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, color = Color(0xFFE2E8F0), fontSize = 13.5.sp, modifier = Modifier.weight(1f))
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }
}
