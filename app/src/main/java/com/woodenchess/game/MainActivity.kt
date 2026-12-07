package com.woodenchess.game

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.woodenchess.game.chess.Difficulty
import com.woodenchess.game.chess.GameMode
import com.woodenchess.game.network.WifiChessSession
import com.woodenchess.game.ui.GameScreen
import com.woodenchess.game.ui.WifiLobby

private val AppBackground = Color(0xFF1D2521)
private val AppPanel = Color(0xFF303D35)
private val Sage = Color(0xFFA9B9A0)
private val SoftText = Color(0xFFE2E6DC)
private val MutedText = Color(0xFFB7C0B4)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Sage,
                    secondary = Color(0xFF91A58F),
                    background = AppBackground,
                    surface = AppPanel,
                    onPrimary = AppBackground,
                    onBackground = SoftText,
                    onSurface = SoftText
                )
            ) {
                WoodenChessApp()
            }
        }
    }
}

@Composable
fun WoodenChessApp() {
    var selectedMode by remember {
        mutableStateOf(GameMode.COMPUTER_VS_PLAYER)
    }
    var selectedDifficulty by remember {
        mutableStateOf(Difficulty.MEDIUM)
    }
    var selectedTime by remember {
        mutableIntStateOf(10)
    }
    var showGame by remember { mutableStateOf(false) }
    var showWifiLobby by remember { mutableStateOf(false) }
    var wifiSession by remember { mutableStateOf<WifiChessSession?>(null) }

    when {
        showGame -> {
            GameScreen(
                mode = selectedMode,
                difficulty = selectedDifficulty,
                timeMinutes = selectedTime,
                wifiSession = wifiSession,
                onExit = {
                    if (wifiSession != null) {
                        wifiSession?.close()
                        wifiSession = null
                        showGame = false
                        showWifiLobby = true
                    } else {
                        showGame = false
                    }
                }
            )
        }

        showWifiLobby -> {
            WifiLobby(
                onConnected = { connectedSession ->
                    wifiSession = connectedSession
                    showWifiLobby = false
                    showGame = true
                },
                onBack = {
                    showWifiLobby = false
                }
            )
        }

        else -> {
            HomeScreen(
                selectedMode = selectedMode,
                onModeSelected = { selectedMode = it },
                selectedDifficulty = selectedDifficulty,
                onDifficultySelected = { selectedDifficulty = it },
                selectedTime = selectedTime,
                onTimeSelected = { selectedTime = it },
                onPlay = {
                    if (selectedMode == GameMode.WIFI_MULTIPLAYER) {
                        showWifiLobby = true
                    } else {
                        showGame = true
                    }
                }
            )
        }
    }
}

@Composable
fun HomeScreen(
    selectedMode: GameMode,
    onModeSelected: (GameMode) -> Unit,
    selectedDifficulty: Difficulty,
    onDifficultySelected: (Difficulty) -> Unit,
    selectedTime: Int,
    onTimeSelected: (Int) -> Unit,
    onPlay: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF17201C),
                        AppBackground,
                        Color(0xFF29362E)
                    )
                )
            )
            .padding(22.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = "♔",
                fontSize = 60.sp,
                color = Sage
            )

            Text(
                text = "WOODEN CHESS",
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold,
                color = SoftText,
                letterSpacing = 2.sp
            )

            Text(
                text = "A CALM SPACE FOR STRATEGY",
                fontSize = 11.sp,
                color = MutedText,
                letterSpacing = 2.sp
            )

            Spacer(modifier = Modifier.height(30.dp))

            Text(
                text = "SELECT GAME MODE",
                color = Sage,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(12.dp))

            SelectionCard(
                title = "Computer vs Player",
                subtitle = "Challenge the chess engine",
                selected = selectedMode == GameMode.COMPUTER_VS_PLAYER,
                onClick = { onModeSelected(GameMode.COMPUTER_VS_PLAYER) }
            )

            Spacer(modifier = Modifier.height(10.dp))

            SelectionCard(
                title = "Player vs Player",
                subtitle = "Two players on one phone",
                selected = selectedMode == GameMode.PLAYER_VS_PLAYER,
                onClick = { onModeSelected(GameMode.PLAYER_VS_PLAYER) }
            )

            Spacer(modifier = Modifier.height(10.dp))

            SelectionCard(
                title = "Wi-Fi Multiplayer",
                subtitle = "Play on two phones over the same Wi-Fi",
                selected = selectedMode == GameMode.WIFI_MULTIPLAYER,
                onClick = { onModeSelected(GameMode.WIFI_MULTIPLAYER) }
            )

            if (selectedMode == GameMode.COMPUTER_VS_PLAYER) {
                Spacer(modifier = Modifier.height(22.dp))

                Text(
                    text = "AI DIFFICULTY",
                    color = Sage,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Difficulty.values().forEach { difficulty ->
                        SmallOption(
                            text = difficulty.name,
                            selected = selectedDifficulty == difficulty,
                            modifier = Modifier.weight(1f),
                            onClick = { onDifficultySelected(difficulty) }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            Text(
                text = "TIME CONTROL",
                color = Sage,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                listOf(5, 10, 15).forEach { minutes ->
                    SmallOption(
                        text = "$minutes MIN",
                        selected = selectedTime == minutes,
                        modifier = Modifier.weight(1f),
                        onClick = { onTimeSelected(minutes) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(26.dp))

            Button(
                onClick = onPlay,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Sage,
                    contentColor = AppBackground
                )
            ) {
                Text(
                    text = if (selectedMode == GameMode.WIFI_MULTIPLAYER) {
                        "CONTINUE  ↗"
                    } else {
                        "PLAY GAME  ♟"
                    },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = "Soft colours. Clear moves. Better focus.",
                color = MutedText,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
fun SelectionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (selected) Color(0xFF3B4A40) else AppPanel,
                RoundedCornerShape(12.dp)
            )
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) Sage else Color(0xFF536158),
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(16.dp)
    ) {
        Text(
            text = title,
            color = SoftText,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = subtitle,
            color = MutedText,
            fontSize = 12.sp
        )
    }
}

@Composable
fun SmallOption(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(44.dp)
            .background(
                if (selected) Sage else AppPanel,
                RoundedCornerShape(9.dp)
            )
            .border(
                1.dp,
                if (selected) Sage else Color(0xFF536158),
                RoundedCornerShape(9.dp)
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (selected) AppBackground else SoftText,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
