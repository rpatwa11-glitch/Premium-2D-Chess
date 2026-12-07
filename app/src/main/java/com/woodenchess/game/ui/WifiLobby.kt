package com.woodenchess.game.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.woodenchess.game.BuildConfig
import com.woodenchess.game.network.WifiChessSession
import com.woodenchess.game.network.WifiHost
import com.woodenchess.game.network.WifiRole
import com.woodenchess.game.network.WifiSessionState
import com.woodenchess.game.network.WifiStatus

private val LobbyBackground = Color(0xFF1D2521)
private val LobbyPanelColor = Color(0xFF303D35)
private val LobbyAccent = Color(0xFFA9B9A0)
private val LobbyText = Color(0xFFE2E6DC)
private val LobbyMuted = Color(0xFFB7C0B4)

@Composable
fun WifiLobby(
    onConnected: (WifiChessSession) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var session by remember { mutableStateOf<WifiChessSession?>(null) }
    var pendingRole by remember { mutableStateOf<WifiRole?>(null) }
    var permissionMessage by remember { mutableStateOf("") }
    val transferred = remember { mutableStateOf(false) }

    val connectionState by (
        session?.state?.collectAsState()
            ?: remember { mutableStateOf(WifiSessionState()) }
        )

    fun createSession(role: WifiRole) {
        transferred.value = false
        val newSession = WifiChessSession(role, context)
        session = newSession
        if (role == WifiRole.HOST) {
            newSession.startHosting()
        } else {
            newSession.startDiscovery()
        }
        permissionMessage = ""
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val role = pendingRole
        pendingRole = null
        if (
            role != null &&
            result.values.all { it } &&
            nearbyPermissions().all {
                context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
            }
        ) {
            createSession(role)
        } else {
            permissionMessage =
                "Nearby permission was not granted. Allow Bluetooth and Nearby devices so the two phones can find each other."
        }
    }

    fun requestSession(role: WifiRole) {
        if (session != null) return

        val missing = nearbyPermissions().filter {
            context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }

        if (missing.isEmpty()) {
            createSession(role)
        } else {
            pendingRole = role
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    DisposableEffect(session) {
        val currentSession = session
        onDispose {
            if (!transferred.value) currentSession?.close()
        }
    }

    LaunchedEffect(connectionState.status, session) {
        val activeSession = session
        if (
            connectionState.status == WifiStatus.CONNECTED &&
            activeSession != null
        ) {
            transferred.value = true
            onConnected(activeSession)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LobbyBackground)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) {
                Text("← BACK", color = LobbyAccent)
            }
        }

        Spacer(Modifier.height(18.dp))

        Text(
            "NEARBY MULTIPLAYER",
            color = LobbyAccent,
            fontSize = 23.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(Modifier.height(8.dp))

        Text(
            "No IP address, PIN, hotspot setup or manual Connect button.",
            color = LobbyMuted,
            fontSize = 13.sp
        )

        Spacer(Modifier.height(8.dp))

        Text(
            "Turn ON Bluetooth and Wi-Fi on both phones. Internet is not required. Wooden Chess will discover the other phone automatically.",
            color = LobbyAccent,
            fontSize = 12.sp
        )

        Spacer(Modifier.height(6.dp))

        Text(
            "Both phones must have the same app version: ${BuildConfig.VERSION_NAME}.",
            color = LobbyAccent,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(Modifier.height(20.dp))

        LobbySection {
            Text(
                "HOST A GAME",
                color = LobbyAccent,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp
            )

            Spacer(Modifier.height(8.dp))

            Text(
                "Choose this on the phone that will play White. Keep Wooden Chess open while the other phone searches.",
                color = LobbyText,
                fontSize = 13.sp
            )

            Spacer(Modifier.height(14.dp))

            Button(
                onClick = { requestSession(WifiRole.HOST) },
                enabled = session == null,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LobbyAccent,
                    contentColor = LobbyBackground
                )
            ) {
                Text("MAKE THIS PHONE THE HOST", fontWeight = FontWeight.Bold)
            }

            if (
                connectionState.status == WifiStatus.STARTING ||
                connectionState.status == WifiStatus.HOSTING
            ) {
                Spacer(Modifier.height(12.dp))
                Text(
                    if (connectionState.status == WifiStatus.HOSTING) {
                        "HOST READY • DISCOVERABLE"
                    } else {
                        "STARTING NEARBY HOST..."
                    },
                    color = LobbyAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    connectionState.message,
                    color = LobbyText,
                    fontSize = 12.sp
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        LobbySection {
            Text(
                "FIND A GAME",
                color = LobbyAccent,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp
            )

            Spacer(Modifier.height(8.dp))

            Text(
                "Choose this on the phone that will play Black. The app searches and connects when the host is found.",
                color = LobbyText,
                fontSize = 13.sp
            )

            Spacer(Modifier.height(14.dp))

            Button(
                onClick = { requestSession(WifiRole.GUEST) },
                enabled = session == null,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LobbyAccent,
                    contentColor = LobbyBackground
                )
            ) {
                Text("SEARCH FOR NEARBY GAMES", fontWeight = FontWeight.Bold)
            }

            if (connectionState.status == WifiStatus.DISCOVERING) {
                Spacer(Modifier.height(12.dp))
                Text(
                    connectionState.message,
                    color = LobbyAccent,
                    fontSize = 12.sp
                )
            }

            if (connectionState.status == WifiStatus.CONNECTING) {
                Spacer(Modifier.height(12.dp))
                Text(
                    connectionState.message,
                    color = LobbyAccent,
                    fontSize = 12.sp
                )
                connectionState.hosts.forEach { host ->
                    Spacer(Modifier.height(8.dp))
                    HostCard(host)
                }
            }
        }

        if (permissionMessage.isNotBlank()) {
            Spacer(Modifier.height(14.dp))
            Text(
                permissionMessage,
                color = Color(0xFFD29B91),
                fontSize = 12.sp
            )
        }

        if (connectionState.status == WifiStatus.ERROR) {
            Spacer(Modifier.height(14.dp))
            Text(
                connectionState.message,
                color = Color(0xFFD29B91),
                fontSize = 13.sp
            )

            TextButton(
                onClick = {
                    session?.close()
                    session = null
                    transferred.value = false
                }
            ) {
                Text("TRY AGAIN", color = LobbyAccent)
            }
        }

        Spacer(Modifier.height(18.dp))

        Text(
            "Host plays White. Connected player plays Black. Nearby Connections handles the wireless transport.",
            color = LobbyMuted,
            fontSize = 11.sp
        )
    }
}

private fun nearbyPermissions(): List<String> {
    val permissions = mutableListOf<String>()

    if (Build.VERSION.SDK_INT <= 28) {
        permissions += Manifest.permission.ACCESS_COARSE_LOCATION
    } else if (Build.VERSION.SDK_INT <= 31) {
        permissions += Manifest.permission.ACCESS_FINE_LOCATION
    }

    if (Build.VERSION.SDK_INT >= 31) {
        permissions += Manifest.permission.BLUETOOTH_ADVERTISE
        permissions += Manifest.permission.BLUETOOTH_CONNECT
        permissions += Manifest.permission.BLUETOOTH_SCAN
    }

    if (Build.VERSION.SDK_INT >= 32) {
        permissions += Manifest.permission.NEARBY_WIFI_DEVICES
    }

    return permissions.distinct()
}

@Composable
private fun HostCard(host: WifiHost) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF3B4A40), RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Text(
            host.serviceName,
            color = LobbyText,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp
        )

        Spacer(Modifier.height(3.dp))

        Text(
            "Nearby phone • connecting automatically",
            color = LobbyMuted,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun LobbySection(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(LobbyPanelColor, RoundedCornerShape(16.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.Center
    ) {
        content()
    }
}
