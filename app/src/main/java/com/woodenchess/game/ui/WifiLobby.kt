package com.woodenchess.game.ui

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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.woodenchess.game.network.WifiChessSession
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
    var hostIp by remember { mutableStateOf("") }
    var roomPin by remember { mutableStateOf("") }
    val transferred = remember { mutableStateOf(false) }

    val connectionState by (
        session?.state?.collectAsState()
            ?: remember { mutableStateOf(WifiSessionState()) }
        )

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
            "WI-FI MULTIPLAYER",
            color = LobbyAccent,
            fontSize = 23.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(Modifier.height(8.dp))

        Text(
            "Both phones must be connected to the same Wi-Fi network or one phone's hotspot.",
            color = LobbyMuted,
            fontSize = 13.sp
        )

        Spacer(Modifier.height(8.dp))

        Text(
            "Turn off VPN on both phones. Avoid guest Wi-Fi or router settings called AP Isolation / Client Isolation.",
            color = LobbyAccent,
            fontSize = 11.sp
        )

        Spacer(Modifier.height(24.dp))

        LobbySection {
            Text(
                "HOST A GAME",
                color = LobbyAccent,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp
            )

            Spacer(Modifier.height(8.dp))

            Text(
                "Create a room on this phone. Share the IP address and 6-digit PIN with the other player.",
                color = LobbyText,
                fontSize = 13.sp
            )

            Spacer(Modifier.height(14.dp))

            Button(
                onClick = {
                    val newSession = WifiChessSession(WifiRole.HOST, context)
                    session = newSession
                    newSession.startHosting()
                },
                enabled = session == null,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LobbyAccent,
                    contentColor = LobbyBackground
                )
            ) {
                Text("CREATE WI-FI ROOM", fontWeight = FontWeight.Bold)
            }

            if (connectionState.status == WifiStatus.HOSTING) {
                Spacer(Modifier.height(12.dp))
                Text("HOST IP ADDRESS", color = LobbyMuted, fontSize = 11.sp)
                Text(
                    connectionState.localIp,
                    color = LobbyText,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))
                Text("ROOM PIN", color = LobbyMuted, fontSize = 11.sp)
                Text(
                    connectionState.pin,
                    color = LobbyAccent,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 5.sp
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        LobbySection {
            Text(
                "JOIN A GAME",
                color = LobbyAccent,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp
            )

            Spacer(Modifier.height(8.dp))

            Text(
                "Enter the host phone's IP address and room PIN.",
                color = LobbyText,
                fontSize = 13.sp
            )

            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = hostIp,
                onValueChange = { hostIp = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Host IP address") },
                placeholder = { Text("Example: 192.168.1.5") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = LobbyText,
                    unfocusedTextColor = LobbyText,
                    focusedBorderColor = LobbyAccent,
                    unfocusedBorderColor = LobbyMuted,
                    focusedLabelColor = LobbyAccent,
                    unfocusedLabelColor = LobbyMuted,
                    cursorColor = LobbyAccent
                )
            )

            Spacer(Modifier.height(8.dp))

            OutlinedTextField(
                value = roomPin,
                onValueChange = { value ->
                    roomPin = value.filter { it.isDigit() }.take(6)
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("6-digit room PIN") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = LobbyText,
                    unfocusedTextColor = LobbyText,
                    focusedBorderColor = LobbyAccent,
                    unfocusedBorderColor = LobbyMuted,
                    focusedLabelColor = LobbyAccent,
                    unfocusedLabelColor = LobbyMuted,
                    cursorColor = LobbyAccent
                )
            )

            Spacer(Modifier.height(12.dp))

            Button(
                onClick = {
                    val newSession = WifiChessSession(WifiRole.GUEST, context)
                    session = newSession
                    newSession.connectToHost(hostIp, roomPin)
                },
                enabled = session == null && hostIp.isNotBlank() && roomPin.length == 6,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LobbyAccent,
                    contentColor = LobbyBackground
                )
            ) {
                Text("CONNECT TO HOST", fontWeight = FontWeight.Bold)
            }
        }

        if (
            connectionState.status == WifiStatus.CONNECTING ||
            connectionState.status == WifiStatus.ERROR
        ) {
            Spacer(Modifier.height(14.dp))
            Text(
                connectionState.message,
                color = if (connectionState.status == WifiStatus.ERROR) {
                    Color(0xFFD29B91)
                } else {
                    LobbyAccent
                },
                fontSize = 13.sp
            )
        }

        if (session != null && connectionState.status == WifiStatus.ERROR) {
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

        Spacer(Modifier.height(16.dp))

        Text(
            "No cloud server is used; game moves travel only over the local Wi-Fi network.",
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
