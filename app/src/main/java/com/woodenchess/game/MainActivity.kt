
package com.woodenchess.game

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val WoodDark = Color(0xFF21150F)
private val WoodPanel = Color(0xFF382419)
private val WoodLight = Color(0xFFB9824C)
private val Gold = Color(0xFFE6B968)
private val Cream = Color(0xFFF5E5C8)
private val Muted = Color(0xFFC5AA88)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            WoodenChessApp()
        }
    }
}

@Composable
fun WoodenChessApp() {
    var selectedMode by remember { mutableStateOf("computer") }
    var selectedTime by remember { mutableIntStateOf(5) }

    val background = Brush.verticalGradient(
        listOf(
            Color(0xFF493020),
            WoodDark,
            Color(0xFF170F0B)
        )
    )

    MaterialTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(background)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(15.dp))

                Text(
                    text = "♔",
                    fontSize = 56.sp,
                    color = Gold
                )

                Text(
                    text = "WOODEN CHESS",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 3.sp,
                    color = Cream
                )

                Text(
                    text = "THE ART OF STRATEGY",
                    fontSize = 11.sp,
                    letterSpacing = 3.sp,
                    color = Gold
                )

                Spacer(modifier = Modifier.height(30.dp))

                SectionTitle("SELECT GAME MODE")

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ModeCard(
                        modifier = Modifier.weight(1f),
                        title = "COMPUTER",
                        subtitle = "VS PLAYER",
                        symbol = "♚",
                        selected = selectedMode == "computer",
                        onClick = { selectedMode = "computer" }
                    )

                    ModeCard(
                        modifier = Modifier.weight(1f),
                        title = "PLAYER",
                        subtitle = "VS PLAYER",
                        symbol = "♔",
                        selected = selectedMode == "local",
                        onClick = { selectedMode = "local" }
                    )
                }

                Spacer(modifier = Modifier.height(30.dp))

                SectionTitle("SELECT TIME CONTROL")

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    listOf(5, 10, 15).forEach { time ->
                        TimeCard(
                            modifier = Modifier.weight(1f),
                            minutes = time,
                            selected = selectedTime == time,
                            onClick = { selectedTime = time }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(30.dp))

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = WoodPanel.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(14.dp),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp, Gold.copy(alpha = 0.4f)
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "YOUR GAME",
                            color = Gold,
                            fontSize = 11.sp,
                            letterSpacing = 2.sp
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = if (selectedMode == "computer")
                                "Computer vs Player"
                            else "Player vs Player",
                            color = Cream,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold
                        )

                        Text(
                            text = "$selectedTime MINUTES PER PLAYER",
                            color = Muted,
                            fontSize = 12.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))

                Button(
                    onClick = {
                        // Game screen integration will be added later.
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Gold,
                        contentColor = WoodDark
                    )
                ) {
                    Text(
                        text = "▶   PLAY GAME",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 2.sp
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                Text(
                    text = "♜                         ♞                         ♜",
                    color = Gold.copy(alpha = 0.7f),
                    fontSize = 27.sp
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "CRAFTED FOR CHESS LOVERS",
                    color = Muted,
                    fontSize = 10.sp,
                    letterSpacing = 2.sp
                )

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
fun SectionTitle(title: String) {
    Text(
        text = title,
        color = Gold,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 2.sp
    )
}

@Composable
fun ModeCard(
    modifier: Modifier = Modifier,
    title: String,
    subtitle: String,
    symbol: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .height(145.dp)
            .background(
                WoodPanel,
                RoundedCornerShape(14.dp)
            )
            .border(
                1.5.dp,
                if (selected) Gold else Color(0xFF755039),
                RoundedCornerShape(14.dp)
            )
            .clickable { onClick() }
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = symbol,
            fontSize = 45.sp,
            color = if (selected) Gold else Cream
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = title,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = Cream
        )

        Text(
            text = subtitle,
            fontSize = 11.sp,
            color = Muted
        )

        if (selected) {
            Text(
                text = "✓ SELECTED",
                color = Gold,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun TimeCard(
    modifier: Modifier = Modifier,
    minutes: Int,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .height(85.dp)
            .background(
                if (selected) Color(0xFF624126) else WoodPanel,
                RoundedCornerShape(12.dp)
            )
            .border(
                1.5.dp,
                if (selected) Gold else Color(0xFF755039),
                RoundedCornerShape(12.dp)
            )
            .clickable { onClick() }
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "$minutes",
            color = if (selected) Gold else Cream,
            fontSize = 25.sp,
            fontWeight = FontWeight.Bold
        )

        Text(
            text = "MINUTES",
            color = Muted,
            fontSize = 9.sp,
            letterSpacing = 1.sp
        )
    }
}
