
package com.woodenchess.game.ui

import androidx.compose.foundation.background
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
import com.woodenchess.game.chess.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    val scope = rememberCoroutineScope()

    var position by remember {
        mutableStateOf(ChessEngine.initialPosition())
    }

    var selected by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    var history by remember {
        mutableStateOf(listOf(position))
    }

    var status by remember {
        mutableStateOf(ChessEngine.status(position))
    }

    var isThinking by remember { mutableStateOf(false) }
    var aiJob by remember { mutableStateOf<Job?>(null) }

    var pendingPromotion by remember {
        mutableStateOf<List<ChessMove>>(emptyList())
    }

    var clockState by remember(timeMinutes) {
        mutableStateOf(
            ClockState(
                whiteMillis = timeMinutes * 60_000L,
                blackMillis = timeMinutes * 60_000L,
                activeColor = PieceColor.WHITE,
                isRunning = false
            )
        )
    }

    var clockHistory by remember(timeMinutes) {
        mutableStateOf(
            listOf(
                ClockState(
                    whiteMillis = timeMinutes * 60_000L,
                    blackMillis = timeMinutes * 60_000L,
                    activeColor = PieceColor.WHITE,
                    isRunning = true
                )
            )
        )
    }

    val clock = remember(timeMinutes) {
        ChessClock(
            initialMinutes = timeMinutes,
            scope = scope,
            onTick = { clockState = it },
            onTimeout = { }
        )
    }

    DisposableEffect(clock) {
        clock.start(PieceColor.WHITE)

        onDispose {
            aiJob?.cancel()
            clock.dispose()
        }
    }

    val gameOver = status == PositionStatus.CHECKMATE ||
        status == PositionStatus.STALEMATE ||
        status == PositionStatus.DRAW ||
        clockState.timedOutColor != null

    val claimDrawAvailable =
        !gameOver &&
        !isThinking &&
        pendingPromotion.isEmpty() &&
        !(
            mode == GameMode.COMPUTER_VS_PLAYER &&
                position.turn == PieceColor.BLACK
            ) &&
        ChessEngine.canClaimDraw(position)

    val legalMoves = remember(position, selected) {
        selected?.let {
            ChessEngine.legalMovesFrom(
                position,
                it.first,
                it.second
            )
        } ?: emptyList()
    }

    fun applyMove(move: ChessMove): ChessPosition? {
        val next = ChessEngine.makeMove(position, move) ?: return null

        position = next
        history = history + next
        selected = null
        status = ChessEngine.status(next)

        clock.switchTurn()

        if (
            status == PositionStatus.CHECKMATE ||
            status == PositionStatus.STALEMATE ||
            status == PositionStatus.DRAW
        ) {
            clock.pause()
        }

        clockHistory = clockHistory + clock.currentState()

        return next
    }

    fun claimDraw() {
        if (!claimDrawAvailable) return

        status = PositionStatus.DRAW
        selected = null
        pendingPromotion = emptyList()
        aiJob?.cancel()
        isThinking = false
        clock.pause()
    }

    fun startComputerMove(afterHumanMove: ChessPosition) {
        if (mode != GameMode.COMPUTER_VS_PLAYER) return
        if (afterHumanMove.turn != PieceColor.BLACK) return

        isThinking = true

        aiJob?.cancel()
        aiJob = scope.launch {
            val move = withContext(Dispatchers.Default) {
                ChessAI.chooseMove(afterHumanMove, difficulty)
            }

            if (
                position == afterHumanMove &&
                clock.currentState().timedOutColor == null &&
                move != null
            ) {
                applyMove(move)
            }

            isThinking = false
        }
    }

    fun handleSquareClick(row: Int, col: Int) {
        if (gameOver || isThinking || pendingPromotion.isNotEmpty()) return

        if (
            mode == GameMode.COMPUTER_VS_PLAYER &&
            position.turn == PieceColor.BLACK
        ) return

        val current = position.board[row * 8 + col]

        val matchingMoves = legalMoves.filter {
            it.toRow == row && it.toCol == col
        }

        if (matchingMoves.isNotEmpty()) {
            if (matchingMoves.any { it.promotion != null }) {
                pendingPromotion = matchingMoves.filter {
                    it.promotion != null
                }
            } else {
                val next = applyMove(matchingMoves.first())
                if (next != null) {
                    startComputerMove(next)
                }
            }
        } else if (
            current != null &&
            current.color == position.turn
        ) {
            selected = row to col
        } else {
            selected = null
        }
    }

    fun resetGame() {
        aiJob?.cancel()
        isThinking = false
        pendingPromotion = emptyList()

        val fresh = ChessEngine.initialPosition()

        position = fresh
        history = listOf(fresh)
        selected = null
        status = ChessEngine.status(fresh)

        clock.reset(timeMinutes)
        clock.start(PieceColor.WHITE)

        clockHistory = listOf(clock.currentState())
    }

    fun undoMove() {
        if (history.size <= 1 || gameOver) return

        aiJob?.cancel()
        isThinking = false
        pendingPromotion = emptyList()

        val removeCount = if (
            mode == GameMode.COMPUTER_VS_PLAYER &&
            history.size >= 3
        ) 2 else 1

        val newSize = (history.size - removeCount).coerceAtLeast(1)

        history = history.take(newSize)
        position = history.last()

        clockHistory = clockHistory.take(newSize)
        clock.restore(clockHistory.last())

        selected = null
        status = ChessEngine.status(position)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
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
            TextButton(
                onClick = onExit,
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
            ) {
                Text(
                    "← BACK",
                    color = Gold,
                    fontSize = 12.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }

            Text(
                "WOODEN CHESS",
                color = Gold,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )

            TextButton(
                onClick = { resetGame() },
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
            ) {
                Text(
                    "RESET",
                    color = Gold,
                    fontSize = 12.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        PlayerPanel(
            name = if (mode == GameMode.COMPUTER_VS_PLAYER) {
                "BLACK • COMPUTER"
            } else {
                "BLACK • PLAYER 2"
            },
            subtitle = if (mode == GameMode.COMPUTER_VS_PLAYER) {
                "Difficulty: $difficulty"
            } else {
                "Local multiplayer"
            },
            time = formatTime(clockState.blackMillis),
            active = clockState.activeColor == PieceColor.BLACK &&
                clockState.isRunning
        )

        Spacer(Modifier.height(12.dp))

        ChessBoard(
            board = position.board,
            selectedSquare = selected,
            legalMoves = legalMoves,
            onSquareClick = { row, col ->
                handleSquareClick(row, col)
            },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(12.dp))

        PlayerPanel(
            name = "WHITE • PLAYER 1",
            subtitle = "Your side",
            time = formatTime(clockState.whiteMillis),
            active = clockState.activeColor == PieceColor.WHITE &&
                clockState.isRunning
        )

        Spacer(Modifier.height(12.dp))

        Text(
            text = when {
                clockState.timedOutColor != null ->
                    "${clockState.timedOutColor} TIME OUT"

                status == PositionStatus.CHECKMATE ->
                    "CHECKMATE • ${position.turn.opposite()} WINS"

                status == PositionStatus.STALEMATE ->
                    "STALEMATE • DRAW"

                status == PositionStatus.DRAW ->
                    "DRAW"

                isThinking -> "COMPUTER IS THINKING..."

                status == PositionStatus.CHECK ->
                    "${position.turn} IS IN CHECK!"

                else -> "${position.turn} TO MOVE"
            },
            color = Gold,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp
        )

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = { undoMove() },
                enabled = history.size > 1 && !gameOver,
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

        Button(
            onClick = { claimDraw() },
            enabled = claimDrawAvailable,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = Gold,
                contentColor = Background,
                disabledContainerColor = Panel,
                disabledContentColor = Color.Gray
            )
        ) {
            Text(
                "CLAIM DRAW",
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(Modifier.height(8.dp))

        Text(
            "Claim available after 50 moves without pawn move/capture " +
                "or threefold repetition.",
            color = Color.LightGray,
            fontSize = 10.sp
        )

        Spacer(Modifier.height(8.dp))

        Text(
            "Move ${position.fullmoveNumber}",
            color = Color.LightGray,
            fontSize = 12.sp
        )
    }

    if (pendingPromotion.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = {
                pendingPromotion = emptyList()
            },
            containerColor = Panel,
            title = {
                Text(
                    "PROMOTE YOUR PAWN",
                    color = Gold,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    "Choose the piece you want your pawn to become.",
                    color = Cream
                )
            },
            confirmButton = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    pendingPromotion.forEach { move ->
                        TextButton(
                            onClick = {
                                val next = applyMove(move)
                                pendingPromotion = emptyList()

                                if (next != null) {
                                    startComputerMove(next)
                                }
                            }
                        ) {
                            Text(
                                when (move.promotion) {
                                    PieceType.QUEEN -> "QUEEN"
                                    PieceType.ROOK -> "ROOK"
                                    PieceType.BISHOP -> "BISHOP"
                                    PieceType.KNIGHT -> "KNIGHT"
                                    else -> "?"
                                },
                                color = Gold,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        )
    }
}

@Composable
private fun PlayerPanel(
    name: String,
    subtitle: String,
    time: String,
    active: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (active) Color(0xFF654326) else Panel,
                RoundedCornerShape(12.dp)
            )
            .padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(
                name,
                color = Gold,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )

            Text(
                subtitle,
                color = Cream,
                fontSize = 11.sp
            )
        }

        Text(
            time,
            color = if (active) Gold else Cream,
            fontWeight = FontWeight.Bold,
            fontSize = 21.sp
        )
    }
}

private fun formatTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60

    return "%02d:%02d".format(minutes, seconds)
}
