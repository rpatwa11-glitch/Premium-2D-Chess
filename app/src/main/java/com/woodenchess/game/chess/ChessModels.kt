
package com.woodenchess.game.chess

enum class PieceColor {
    WHITE,
    BLACK;

    fun opposite(): PieceColor =
        if (this == WHITE) BLACK else WHITE
}

enum class PieceType {
    KING,
    QUEEN,
    ROOK,
    BISHOP,
    KNIGHT,
    PAWN
}

data class ChessPiece(
    val type: PieceType,
    val color: PieceColor
)

data class ChessMove(
    val fromRow: Int,
    val fromCol: Int,
    val toRow: Int,
    val toCol: Int,
    val promotion: PieceType? = null
)

enum class GameMode {
    COMPUTER_VS_PLAYER,
    PLAYER_VS_PLAYER,
    WIFI_MULTIPLAYER
}

enum class Difficulty {
    EASY,
    MEDIUM,
    HARD
}

enum class GameResult {
    ACTIVE,
    WHITE_WINS,
    BLACK_WINS,
    DRAW
}

data class ChessGameState(
    val board: List<ChessPiece?>,
    val currentTurn: PieceColor = PieceColor.WHITE,
    val whiteTimeMillis: Long = 300_000L,
    val blackTimeMillis: Long = 300_000L,
    val mode: GameMode = GameMode.COMPUTER_VS_PLAYER,
    val difficulty: Difficulty = Difficulty.MEDIUM,
    val result: GameResult = GameResult.ACTIVE,
    val selectedSquare: Int? = null,
    val legalMoves: List<ChessMove> = emptyList(),
    val moveHistory: List<ChessMove> = emptyList(),
    val isCheck: Boolean = false
)

object ChessConstants {
    const val BOARD_SIZE = 8

    const val DEFAULT_TIME_MINUTES = 5

    val TIME_CONTROLS = listOf(5, 10, 15)

    fun initialTime(minutes: Int): Long =
        minutes * 60_000L
}
