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
import com.woodenchess.game.network.WifiChessSession
import com.woodenchess.game.network.WifiCommand
import com.woodenchess.game.network.WifiRole
import com.woodenchess.game.network.WifiSessionState
import com.woodenchess.game.network.WifiStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Background = Color(0xFF1D2521)
private val Panel = Color(0xFF303D35)
private val Sage = Color(0xFFA9B9A0)
private val Cream = Color(0xFFE2E6DC)
private val Muted = Color(0xFFB7C0B4)

@Composable
fun GameScreen(
    mode: GameMode,
    difficulty: Difficulty,
    timeMinutes: Int,
    wifiSession: WifiChessSession? = null,
    onExit: () -> Unit
) {
    val scope = rememberCoroutineScope()

    val localColor = when (wifiSession?.role) {
        WifiRole.HOST -> PieceColor.WHITE
        WifiRole.GUEST -> PieceColor.BLACK
        null -> PieceColor.WHITE
    }
    val topPlayerColor = if (mode == GameMode.WIFI_MULTIPLAYER) {
        localColor.opposite()
    } else {
        PieceColor.BLACK
    }
    val bottomPlayerColor = if (mode == GameMode.WIFI_MULTIPLAYER) {
        localColor
    } else {
        PieceColor.WHITE
    }

    val wifiState by (
        wifiSession?.state?.collectAsState()
            ?: remember { mutableStateOf(WifiSessionState()) }
        )

    var position by remember { mutableStateOf(ChessEngine.initialPosition()) }
    var selected by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var lastMove by remember { mutableStateOf<ChessMove?>(null) }
    var lastMoveHistory by remember { mutableStateOf(listOf<ChessMove?>(null)) }

    var history by remember { mutableStateOf(listOf(position)) }
    var status by remember { mutableStateOf(ChessEngine.status(position)) }
    var isThinking by remember { mutableStateOf(false) }
    var aiJob by remember { mutableStateOf<Job?>(null) }
    var pendingPromotion by remember { mutableStateOf<List<ChessMove>>(emptyList()) }
    var hasReceivedSync by remember {
        mutableStateOf(mode != GameMode.WIFI_MULTIPLAYER || localColor == PieceColor.WHITE)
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
        if (mode == GameMode.WIFI_MULTIPLAYER) {
            clock.pause()
        } else {
            clock.start(PieceColor.WHITE)
        }
        onDispose {
            aiJob?.cancel()
            clock.dispose()
        }
    }

    val gameOver =
        status == PositionStatus.CHECKMATE ||
        status == PositionStatus.STALEMATE ||
        status == PositionStatus.DRAW ||
        clockState.timedOutColor != null

    val isLocalTurn = when (mode) {
        GameMode.COMPUTER_VS_PLAYER ->
            position.turn == PieceColor.WHITE
        GameMode.PLAYER_VS_PLAYER -> true
        GameMode.WIFI_MULTIPLAYER ->
            position.turn == localColor &&
                wifiState.status == WifiStatus.CONNECTED &&
                (localColor == PieceColor.WHITE || hasReceivedSync)
    }

    val claimDrawAvailable =
        !gameOver &&
        !isThinking &&
        pendingPromotion.isEmpty() &&
        isLocalTurn &&
        ChessEngine.canClaimDraw(position)

    val legalMoves = remember(position, selected) {
        selected?.let {
            ChessEngine.legalMovesFrom(position, it.first, it.second)
        } ?: emptyList()
    }

    fun applyMove(
        move: ChessMove,
        sendToPeer: Boolean = true
    ): ChessPosition? {
        val next = ChessEngine.makeMove(position, move) ?: return null

        position = next
        history = history + next
        lastMove = move
        lastMoveHistory = lastMoveHistory + move
        selected = null
        status = ChessEngine.status(next)

        if (mode == GameMode.WIFI_MULTIPLAYER && sendToPeer) {
            wifiSession?.sendMove(move)
        }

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

    fun resetGame(notifyPeer: Boolean = true) {
        aiJob?.cancel()
        isThinking = false
        pendingPromotion = emptyList()

        if (mode == GameMode.WIFI_MULTIPLAYER && notifyPeer) {
            wifiSession?.sendRestart()
        }

        val fresh = ChessEngine.initialPosition()
        position = fresh
        history = listOf(fresh)
        selected = null
        lastMove = null
        lastMoveHistory = listOf(null)
        status = ChessEngine.status(fresh)

        clock.reset(timeMinutes)
        clock.start(PieceColor.WHITE)
        clockHistory = listOf(clock.currentState())
    }

    fun undoMove() {
        if (
            history.size <= 1 ||
            gameOver ||
            mode == GameMode.WIFI_MULTIPLAYER
        ) return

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

        lastMoveHistory = lastMoveHistory.take(newSize)
        lastMove = lastMoveHistory.lastOrNull()

        clockHistory = clockHistory.take(newSize)
        clock.restore(clockHistory.last())

        selected = null
        status = ChessEngine.status(position)
    }

    fun applyAuthoritativeSync(sync: WifiCommand.Sync) {
        var replayPosition = ChessEngine.initialPosition()
        val rebuiltHistory = mutableListOf(replayPosition)
        val acceptedMoves = mutableListOf<ChessMove>()

        for (incomingMove in sync.moves) {
            val legalMove = ChessEngine.legalMovesFrom(
                replayPosition,
                incomingMove.fromRow,
                incomingMove.fromCol
            ).firstOrNull { candidate ->
                candidate.toRow == incomingMove.toRow &&
                    candidate.toCol == incomingMove.toCol &&
                    candidate.promotion == incomingMove.promotion
            } ?: break

            replayPosition = ChessEngine.makeMove(replayPosition, legalMove) ?: break
            rebuiltHistory.add(replayPosition)
            acceptedMoves.add(legalMove)
        }

        position = replayPosition
        history = rebuiltHistory
        lastMoveHistory = listOf(null) + acceptedMoves
        lastMove = acceptedMoves.lastOrNull()
        selected = null
        pendingPromotion = emptyList()
        status = ChessEngine.status(replayPosition)
        hasReceivedSync = true

        clock.restore(
            ClockState(
                whiteMillis = sync.whiteMillis,
                blackMillis = sync.blackMillis,
                activeColor = sync.activeColor,
                isRunning = status != PositionStatus.CHECKMATE &&
                    status != PositionStatus.STALEMATE &&
                    status != PositionStatus.DRAW,
                timedOutColor = null
            )
        )
        clockHistory = listOf(clock.currentState())
    }

    fun claimDraw() {
        if (!claimDrawAvailable) return

        status = PositionStatus.DRAW
        selected = null
        pendingPromotion = emptyList()

        if (mode == GameMode.WIFI_MULTIPLAYER) {
            wifiSession?.sendDrawClaim()
        }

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
        if (
            gameOver ||
            isThinking ||
            pendingPromotion.isNotEmpty() ||
            !isLocalTurn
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
                if (next != null) startComputerMove(next)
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

    LaunchedEffect(wifiSession) {
        wifiSession?.incoming?.collect { command ->
            when (command) {
                is WifiCommand.Move -> {
                    if (
                        mode == GameMode.WIFI_MULTIPLAYER &&
                        position.turn != localColor &&
                        clock.currentState().timedOutColor == null
                    ) {
                        applyMove(command.move, sendToPeer = false)
                    }
                }

                WifiCommand.SyncRequest -> {
                    if (
                        mode == GameMode.WIFI_MULTIPLAYER &&
                        localColor == PieceColor.WHITE
                    ) {
                        val currentClock = clock.currentState()
                        wifiSession?.sendSync(
                            moves = lastMoveHistory.filterNotNull(),
                            whiteMillis = currentClock.whiteMillis,
                            blackMillis = currentClock.blackMillis,
                            activeColor = currentClock.activeColor ?: position.turn
                        )
                    }
                }

                is WifiCommand.Sync -> {
                    if (
                        mode == GameMode.WIFI_MULTIPLAYER &&
                        localColor == PieceColor.BLACK
                    ) {
                        applyAuthoritativeSync(command)
                    }
                }

                WifiCommand.Restart -> {
                    if (mode == GameMode.WIFI_MULTIPLAYER) {
                        resetGame(notifyPeer = false)
                    }
                }

                WifiCommand.DrawClaim -> {
                    if (
                        mode == GameMode.WIFI_MULTIPLAYER &&
                        status != PositionStatus.CHECKMATE &&
                        status != PositionStatus.STALEMATE
                    ) {
                        status = PositionStatus.DRAW
                        pendingPromotion = emptyList()
                        clock.pause()
                    }
                }
            }
        }
    }

    LaunchedEffect(wifiSession, wifiState.status) {
        if (mode != GameMode.WIFI_MULTIPLAYER) return@LaunchedEffect

        if (wifiState.status != WifiStatus.CONNECTED) {
            clock.pause()
            if (localColor == PieceColor.BLACK) {
                hasReceivedSync = false
            }
        } else if (localColor == PieceColor.WHITE) {
            val current = clock.currentState()
            if (current.activeColor == null) {
                clock.start(position.turn)
            } else {
                clock.resume()
            }
        } else {
            clock.pause()
            wifiSession?.sendSyncRequest()
        }
    }

    LaunchedEffect(wifiSession, wifiState.status, wifiState.hosts) {
        if (
            mode == GameMode.WIFI_MULTIPLAYER &&
            localColor == PieceColor.BLACK &&
            wifiState.status == WifiStatus.DISCOVERING &&
            wifiState.hosts.isNotEmpty()
        ) {
            wifiSession?.connectToHost(wifiState.hosts.first())
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF29362E),
                        Background,
                        Color(0xFF17201C)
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
                    color = Sage,
                    fontSize = 12.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }

            Text(
                "WOODEN CHESS",
                color = Sage,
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
                    color = Sage,
                    fontSize = 12.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        if (mode == GameMode.WIFI_MULTIPLAYER) {
            val connectionLabel = when (wifiState.status) {
                WifiStatus.CONNECTED -> "WI-FI CONNECTED • LOCAL NETWORK"
                WifiStatus.HOSTING -> "HOST READY • WAITING FOR OPPONENT"
                WifiStatus.DISCOVERING -> if (wifiState.hosts.isEmpty()) {
                    "SEARCHING FOR NEARBY HOST..."
                } else {
                    "HOST FOUND • READY TO RECONNECT"
                }
                WifiStatus.CONNECTING -> "CONNECTING TO OPPONENT..."
                WifiStatus.STARTING -> "STARTING WI-FI HOST..."
                WifiStatus.ERROR -> "WI-FI ERROR • CHECK CONNECTION"
                WifiStatus.IDLE -> "WI-FI NOT STARTED"
            }
            Text(
                connectionLabel,
                color = if (wifiState.status == WifiStatus.CONNECTED) Sage else Muted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
            if (wifiState.status != WifiStatus.CONNECTED) {
                Spacer(Modifier.height(4.dp))
                Text(
                    wifiState.message,
                    color = Muted,
                    fontSize = 10.sp
                )
            }
            Spacer(Modifier.height(8.dp))
        } else {
            Spacer(Modifier.height(10.dp))
        }

        PlayerPanel(
            name = when (mode) {
                GameMode.COMPUTER_VS_PLAYER -> "BLACK • COMPUTER"
                GameMode.PLAYER_VS_PLAYER -> "BLACK • PLAYER 2"
                GameMode.WIFI_MULTIPLAYER ->
                    "${topPlayerColor.name} • OPPONENT"
            },
            subtitle = when (mode) {
                GameMode.COMPUTER_VS_PLAYER -> "Difficulty: $difficulty"
                GameMode.PLAYER_VS_PLAYER -> "Local multiplayer"
                GameMode.WIFI_MULTIPLAYER -> "Wi-Fi opponent"
            },
            time = formatTime(
                if (topPlayerColor == PieceColor.WHITE) {
                    clockState.whiteMillis
                } else {
                    clockState.blackMillis
                }
            ),
            active = clockState.activeColor == topPlayerColor &&
                clockState.isRunning
        )

        Spacer(Modifier.height(12.dp))

        ChessBoard(
            board = position.board,
            selectedSquare = selected,
            legalMoves = legalMoves,
            onSquareClick = { row, col -> handleSquareClick(row, col) },
            modifier = Modifier.fillMaxWidth(),
            lastMove = lastMove,
            orientation = if (mode == GameMode.WIFI_MULTIPLAYER) {
                localColor
            } else {
                PieceColor.WHITE
            }
        )

        Spacer(Modifier.height(12.dp))

        PlayerPanel(
            name = when (mode) {
                GameMode.COMPUTER_VS_PLAYER -> "WHITE • YOU"
                GameMode.PLAYER_VS_PLAYER -> "WHITE • PLAYER 1"
                GameMode.WIFI_MULTIPLAYER ->
                    "${bottomPlayerColor.name} • YOU"
            },
            subtitle = when (mode) {
                GameMode.COMPUTER_VS_PLAYER -> "Your side"
                GameMode.PLAYER_VS_PLAYER -> "Local multiplayer"
                GameMode.WIFI_MULTIPLAYER -> "Your side • Wi-Fi"
            },
            time = formatTime(
                if (bottomPlayerColor == PieceColor.WHITE) {
                    clockState.whiteMillis
                } else {
                    clockState.blackMillis
                }
            ),
            active = clockState.activeColor == bottomPlayerColor &&
                clockState.isRunning
        )

        Spacer(Modifier.height(12.dp))

        Text(
            text = when {
                mode == GameMode.WIFI_MULTIPLAYER &&
                    wifiState.status == WifiStatus.HOSTING ->
                    "WAITING FOR OPPONENT TO RECONNECT"

                mode == GameMode.WIFI_MULTIPLAYER &&
                    wifiState.status == WifiStatus.DISCOVERING ->
                    "SEARCHING FOR OPPONENT"

                mode == GameMode.WIFI_MULTIPLAYER &&
                    wifiState.status == WifiStatus.CONNECTING ->
                    "RECONNECTING..."

                mode == GameMode.WIFI_MULTIPLAYER &&
                    wifiState.status != WifiStatus.CONNECTED ->
                    "WI-FI CONNECTION NEEDS ATTENTION"

                clockState.timedOutColor != null ->
                    "${clockState.timedOutColor} TIME OUT"

                status == PositionStatus.CHECKMATE ->
                    "CHECKMATE • ${position.turn.opposite()} WINS"

                status == PositionStatus.STALEMATE ->
                    "STALEMATE • DRAW"

                status == PositionStatus.DRAW ->
                    "DRAW"

                isThinking -> "COMPUTER IS THINKING..."

                mode == GameMode.WIFI_MULTIPLAYER &&
                    localColor == PieceColor.BLACK &&
                    !hasReceivedSync ->
                    "SYNCHRONISING GAME STATE..."

                status == PositionStatus.CHECK ->
                    "${position.turn} IS IN CHECK!"

                !isLocalTurn && mode == GameMode.WIFI_MULTIPLAYER ->
                    "OPPONENT'S TURN"

                else -> "${position.turn} TO MOVE"
            },
            color = Sage,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp
        )

        if (
            mode == GameMode.WIFI_MULTIPLAYER &&
            wifiState.status == WifiStatus.DISCOVERING &&
            wifiState.hosts.isNotEmpty()
        ) {
            Spacer(Modifier.height(8.dp))
            wifiState.hosts.forEach { host ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Panel, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(host.serviceName, color = Cream, fontWeight = FontWeight.Bold)
                        Text("Nearby host", color = Muted, fontSize = 10.sp)
                    }
                    Button(
                        onClick = { wifiSession?.connectToHost(host) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Sage,
                            contentColor = Background
                        )
                    ) {
                        Text("RECONNECT")
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
        }

        if (
            mode == GameMode.WIFI_MULTIPLAYER &&
            wifiState.status != WifiStatus.CONNECTED &&
            wifiState.status != WifiStatus.DISCOVERING &&
            wifiState.status != WifiStatus.HOSTING
        ) {
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onExit,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Sage,
                    contentColor = Background
                )
            ) {
                Text("BACK TO WI-FI LOBBY", fontWeight = FontWeight.Bold)
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = { undoMove() },
                enabled = history.size > 1 &&
                    !gameOver &&
                    mode != GameMode.WIFI_MULTIPLAYER,
                modifier = Modifier.weight(1f)
            ) {
                Text("UNDO", color = Cream)
            }

            Button(
                onClick = { resetGame() },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Sage,
                    contentColor = Background
                )
            ) {
                Text("NEW GAME", fontWeight = FontWeight.Bold)
            }
        }

        Spacer(Modifier.height(8.dp))

        Button(
            onClick = { claimDraw() },
            enabled = claimDrawAvailable,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = Sage,
                contentColor = Background,
                disabledContainerColor = Panel,
                disabledContentColor = Muted
            )
        ) {
            Text("CLAIM DRAW", fontWeight = FontWeight.Bold)
        }

        Spacer(Modifier.height(8.dp))

        Text(
            "Green square marks the destination of the latest move.",
            color = Muted,
            fontSize = 10.sp
        )

        Spacer(Modifier.height(5.dp))

        Text(
            "Draw claim: 50 moves without pawn move/capture or threefold repetition.",
            color = Muted,
            fontSize = 10.sp
        )

        Spacer(Modifier.height(8.dp))

        Text(
            "Move ${position.fullmoveNumber}",
            color = Muted,
            fontSize = 12.sp
        )
    }

    if (pendingPromotion.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { pendingPromotion = emptyList() },
            containerColor = Panel,
            title = {
                Text(
                    "PROMOTE YOUR PAWN",
                    color = Sage,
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
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    pendingPromotion.forEach { move ->
                        TextButton(
                            onClick = {
                                val next = applyMove(move)
                                pendingPromotion = emptyList()
                                if (next != null) startComputerMove(next)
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
                                color = Sage,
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
                if (active) Color(0xFF405246) else Panel,
                RoundedCornerShape(12.dp)
            )
            .padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(
                name,
                color = Sage,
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
            color = if (active) Sage else Cream,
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
