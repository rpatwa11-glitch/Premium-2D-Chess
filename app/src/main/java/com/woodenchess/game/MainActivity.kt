
package com.woodenchess.game

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.woodenchess.game.ui.GameScreen

private val WoodDark = Color(0xFF21140E)
private val WoodMedium = Color(0xFF4A2C1B)
private val Gold = Color(0xFFD6AD62)
private val Cream = Color(0xFFF1E2C5)
private val Muted = Color(0xFFB9A58A)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Gold,
                    background = WoodDark,
                    surface = WoodMedium,
                    onPrimary = WoodDark,
                    onBackground = Cream,
                    onSurface = Cream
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

    var showGame by remember {
        mutableStateOf(false)
    }

    if (showGame) {
        GameScreen(
            mode = selectedMode,
            difficulty = selectedDifficulty,
            timeMinutes = selectedTime,
            onExit = { showGame = false }
        )
    } else {
        HomeScreen(
            selectedMode = selectedMode,
            onModeSelected = { selectedMode = it },
            selectedDifficulty = selectedDifficulty,
            onDifficultySelected = { selectedDifficulty = it },
            selectedTime = selectedTime,
            onTimeSelected = { selectedTime = it },
            onPlay = { showGame = true }
        )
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
                        Color(0xFF160D08),
                        WoodDark,
                        Color(0xFF382014)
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
                fontSize = 64.sp,
                color = Gold
            )

            Text(
                text = "WOODEN CHESS",
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                color = Cream,
                letterSpacing = 3.sp
            )

            Text(
                text = "THE ART OF STRATEGY",
                fontSize = 11.sp,
                color = Gold,
                letterSpacing = 4.sp
            )

            Spacer(modifier = Modifier.height(34.dp))

            Text(
                text = "SELECT GAME MODE",
                color = Gold,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(12.dp))

            SelectionCard(
                title = "Computer vs Player",
                subtitle = "Challenge the chess engine",
                selected = selectedMode == GameMode.COMPUTER_VS_PLAYER,
                onClick = {
                    onModeSelected(GameMode.COMPUTER_VS_PLAYER)
                }
            )

            Spacer(modifier = Modifier.height(10.dp))

            SelectionCard(
                title = "Player vs Player",
                subtitle = "Play with a friend on one device",
                selected = selectedMode == GameMode.PLAYER_VS_PLAYER,
                onClick = {
                    onModeSelected(GameMode.PLAYER_VS_PLAYER)
                }
            )

            if (selectedMode == GameMode.COMPUTER_VS_PLAYER) {
                Spacer(modifier = Modifier.height(22.dp))

                Text(
                    text = "AI DIFFICULTY",
                    color = Gold,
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
                            onClick = {
                                onDifficultySelected(difficulty)
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            Text(
                text = "TIME CONTROL",
                color = Gold,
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

            Spacer(modifier = Modifier.height(30.dp))

            Button(
                onClick = onPlay,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Gold,
                    contentColor = WoodDark
                )
            ) {
                Text(
                    text = "PLAY GAME  ♟",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = "A timeless game. A beautiful experience.",
                color = Muted,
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
                if (selected) Color(0xFF5B3923)
                else Color(0xFF302016),
                RoundedCornerShape(12.dp)
            )
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) Gold else Color(0xFF63452F),
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(16.dp)
    ) {
        Text(
            text = title,
            color = Cream,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = subtitle,
            color = Muted,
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
                if (selected) Gold else Color(0xFF302016),
                RoundedCornerShape(9.dp)
            )
            .border(
                1.dp,
                if (selected) Gold else Color(0xFF63452F),
                RoundedCornerShape(9.dp)
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (selected) WoodDark else Cream,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
