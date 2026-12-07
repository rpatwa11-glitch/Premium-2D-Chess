
package com.woodenchess.game.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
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
import com.woodenchess.game.chess.*

private val Background = Color(0xFF21150F)
private val Panel = Color(0xFF38251A)
private val Gold = Color(0xFFD8AE68)
private val Cream = Color(0xFFF5E8D0)

@Composable
fun GameScreen(
    mode: GameMode,
    difficulty: Difficulty,
    timeMinutes: Int,
    onExit: () -> Unit
) {
    var position by remember {
        mutableStateOf(ChessEngine.initialPosition())
    }

    var selected by remember {
        mutableStateOf<Pair<Int, Int>?>(null)
    }

    var history by remember {
        mutableStateOf(listOf(position))
    }

    var status by remember {
        mutableStateOf(ChessEngine.status(position))
    }

    val legalMoves = remember(position, selected) {
        selected?.let {
            ChessEngine.legalMovesFrom(position, it.first, it.second)
        } ?: emptyList()
    }

    fun playMove(move: ChessMove) {
        val next = ChessEngine.makeMove(position, move) ?: return
        position = next
        history = history + next
        selected = null
        status = ChessEngine.status(next)
    }

    fun resetGame() {
        val fresh = ChessEngine.initialPosition()
        position = fresh
        history = listOf(fresh)
        selected = null
        status = ChessEngine.status(fresh)
    }

    fun undoMove() {
        if (history.size <= 1) return

        val removeCount = if (
            mode == GameMode.COMPUTER_VS_PLAYER &&
            history.size >= 3
        ) 2 else 1

        val newSize = (history.size - removeCount).coerceAtLeast(1)
        history = history.take(newSize)
        position = history.last()
        selected = null
        status = ChessEngine.status(position)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF4B3020),
                        Background,
                        Color(0xFF160F0B)
                    )
                )
            )
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(onClick = onExit) {
                Text("← BACK", color = Gold)
            }

            Text(
                "WOODEN CHESS",
                color = Gold,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )

            TextButton(onClick = { resetGame() }) {
                Text("RESTART", color = Gold)
            }
        }

        Spacer(Modifier.height(12.dp))

        PlayerPanel(
            name = "BLACK",
            subtitle = if (mode == GameMode.COMPUTER_VS_PLAYER) {
                "Computer • $difficulty"
            } else {
                "Player 2"
            },
            active = position.turn == PieceColor.BLACK &&
                status != PositionStatus.CHECKMATE &&
                status != PositionStatus.STALEMATE &&
                status != PositionStatus.DRAW
        )

        Spacer(Modifier.height(12.dp))

        ChessBoard(
            board = position.board,
            selectedSquare = selected,
            legalMoves = legalMoves,
            onSquareClick = { row, col ->
                if (
                    status == PositionStatus.CHECKMATE ||
                    status == PositionStatus.STALEMATE ||
                    status == PositionStatus.DRAW
                ) return@ChessBoard

                val current = position.board[row * 8 + col]

                val matchingMove = legalMoves.firstOrNull {
                    it.toRow == row && it.toCol == col
                }

                if (matchingMove != null) {
                    playMove(matchingMove)
                } else if (
                    current != null &&
                    current.color == position.turn
                ) {
                    selected = row to col
                } else {
                    selected = null
                }
            },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(12.dp))

        PlayerPanel(
            name = "WHITE",
            subtitle = "Player 1",
            active = position.turn == PieceColor.WHITE &&
                status != PositionStatus.CHECKMATE &&
                status != PositionStatus.STALEMATE &&
                status != PositionStatus.DRAW
        )

        Spacer(Modifier.height(12.dp))

        Text(
            text = when (status) {
                PositionStatus.ACTIVE -> "${position.turn} TO MOVE"
                PositionStatus.CHECK -> "${position.turn} IS IN CHECK!"
                PositionStatus.CHECKMATE ->
                    "CHECKMATE • ${position.turn.opposite()} WINS"
                PositionStatus.STALEMATE -> "STALEMATE • DRAW"
                PositionStatus.DRAW -> "DRAW"
            },
            color = Gold,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp
        )

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = { undoMove() },
                modifier = Modifier.weight(1f)
            ) {
                Text("UNDO", color = Cream)
            }

            Button(
                onClick = { resetGame() },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Gold,
                    contentColor = Background
                )
            ) {
                Text("NEW GAME")
            }
        }

        Spacer(Modifier.height(8.dp))

        Text(
            "Move ${position.fullmoveNumber}",
            color = Color.LightGray,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun PlayerPanel(
    name: String,
    subtitle: String,
    active: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (active) Color(0xFF654326) else Panel,
                RoundedCornerShape(12.dp)
            )
            .padding(14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(
                name,
                color = Gold,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )

            Text(
                subtitle,
                color = Cream,
                fontSize = 12.sp
            )
        }

        Text(
            if (active) "● YOUR TURN" else "WAITING",
            color = if (active) Gold else Color.Gray,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
