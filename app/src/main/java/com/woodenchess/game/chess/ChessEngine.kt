
package com.woodenchess.game.chess

data class CastlingRights(
    val whiteKingSide: Boolean = true,
    val whiteQueenSide: Boolean = true,
    val blackKingSide: Boolean = true,
    val blackQueenSide: Boolean = true
)

data class EnPassantTarget(val row: Int, val col: Int)

data class ChessPosition(
    val board: List<ChessPiece?>,
    val turn: PieceColor = PieceColor.WHITE,
    val castling: CastlingRights = CastlingRights(),
    val enPassant: EnPassantTarget? = null,
    val halfmoveClock: Int = 0,
    val fullmoveNumber: Int = 1,
    val repetitions: Map<String, Int> = emptyMap()
)

enum class PositionStatus {
    ACTIVE,
    CHECK,
    CHECKMATE,
    STALEMATE,
    DRAW
}

object ChessEngine {

    private const val SIZE = 8

    fun initialPosition(): ChessPosition {
        val board = MutableList<ChessPiece?>(64) { null }

        val backRank = listOf(
            PieceType.ROOK,
            PieceType.KNIGHT,
            PieceType.BISHOP,
            PieceType.QUEEN,
            PieceType.KING,
            PieceType.BISHOP,
            PieceType.KNIGHT,
            PieceType.ROOK
        )

        for (col in 0 until SIZE) {
            board[index(0, col)] = ChessPiece(backRank[col], PieceColor.BLACK)
            board[index(1, col)] = ChessPiece(PieceType.PAWN, PieceColor.BLACK)
            board[index(6, col)] = ChessPiece(PieceType.PAWN, PieceColor.WHITE)
            board[index(7, col)] = ChessPiece(backRank[col], PieceColor.WHITE)
        }

        val position = ChessPosition(board)
        val key = positionKey(position)

        return position.copy(repetitions = mapOf(key to 1))
    }

    fun legalMoves(position: ChessPosition): List<ChessMove> {
        return pseudoLegalMoves(position).filter { move ->
            val next = applyUnchecked(position, move)
            !isKingInCheck(next, position.turn)
        }
    }

    fun legalMovesFrom(
        position: ChessPosition,
        row: Int,
        col: Int
    ): List<ChessMove> {
        if (!inside(row, col)) return emptyList()

        val piece = position.board[index(row, col)] ?: return emptyList()
        if (piece.color != position.turn) return emptyList()

        return legalMoves(position).filter {
            it.fromRow == row && it.fromCol == col
        }
    }

    fun makeMove(
        position: ChessPosition,
        move: ChessMove
    ): ChessPosition? {
        if (move !in legalMoves(position)) return null
        return applyUnchecked(position, move)
    }

    fun isKingInCheck(
        position: ChessPosition,
        color: PieceColor
    ): Boolean {
        val kingIndex = position.board.indexOfFirst {
            it != null &&
                it.type == PieceType.KING &&
                it.color == color
        }

        if (kingIndex == -1) return true

        val kingRow = kingIndex / SIZE
        val kingCol = kingIndex % SIZE

        return isSquareAttacked(
            position,
            kingRow,
            kingCol,
            color.opposite()
        )
    }

    // Determines the current position status.
    // Automatic draws: 75-move rule, fivefold repetition,
    // and insufficient mating material.
    fun status(position: ChessPosition): PositionStatus {
        val moves = legalMoves(position)
        val inCheck = isKingInCheck(position, position.turn)

        if (moves.isEmpty()) {
            return if (inCheck) {
                PositionStatus.CHECKMATE
            } else {
                PositionStatus.STALEMATE
            }
        }

        val currentKey = positionKey(position)
        val repetitions = position.repetitions[currentKey] ?: 0

        if (
            position.halfmoveClock >= 150 ||
            repetitions >= 5 ||
            isInsufficientMaterial(position)
        ) {
            return PositionStatus.DRAW
        }

        return if (inCheck) {
            PositionStatus.CHECK
        } else {
            PositionStatus.ACTIVE
        }
    }

    // A player may claim a draw after 50 moves by each side
    // without a pawn move or capture, or by threefold repetition.
    fun canClaimDraw(position: ChessPosition): Boolean {
        val currentKey = positionKey(position)
        val repetitions = position.repetitions[currentKey] ?: 0

        return (
            position.halfmoveClock >= 100 &&
            position.halfmoveClock < 150
        ) || (
            repetitions >= 3 &&
            repetitions < 5
        )
    }

    private fun pseudoLegalMoves(
        position: ChessPosition
    ): List<ChessMove> {
        val moves = mutableListOf<ChessMove>()

        for (row in 0 until SIZE) {
            for (col in 0 until SIZE) {
                val piece = position.board[index(row, col)] ?: continue
                if (piece.color != position.turn) continue

                when (piece.type) {
                    PieceType.PAWN ->
                        addPawnMoves(position, row, col, piece, moves)

                    PieceType.KNIGHT ->
                        addKnightMoves(position, row, col, piece, moves)

                    PieceType.BISHOP ->
                        addSlidingMoves(
                            position, row, col, piece, moves,
                            listOf(
                                -1 to -1, -1 to 1,
                                1 to -1, 1 to 1
                            )
                        )

                    PieceType.ROOK ->
                        addSlidingMoves(
                            position, row, col, piece, moves,
                            listOf(
                                -1 to 0, 1 to 0,
                                0 to -1, 0 to 1
                            )
                        )

                    PieceType.QUEEN ->
                        addSlidingMoves(
                            position, row, col, piece, moves,
                            listOf(
                                -1 to -1, -1 to 1,
                                1 to -1, 1 to 1,
                                -1 to 0, 1 to 0,
                                0 to -1, 0 to 1
                            )
                        )

                    PieceType.KING ->
                        addKingMoves(position, row, col, piece, moves)
                }
            }
        }

        return moves
    }

    private fun addPawnMoves(
        position: ChessPosition,
        row: Int,
        col: Int,
        piece: ChessPiece,
        moves: MutableList<ChessMove>
    ) {
        val direction = if (piece.color == PieceColor.WHITE) -1 else 1
        val startRow = if (piece.color == PieceColor.WHITE) 6 else 1
        val promotionRow = if (piece.color == PieceColor.WHITE) 0 else 7

        val oneStep = row + direction

        if (
            inside(oneStep, col) &&
            position.board[index(oneStep, col)] == null
        ) {
            addPawnMoveOrPromotions(
                row, col, oneStep, col, promotionRow, moves
            )

            val twoStep = row + direction * 2
            if (
                row == startRow &&
                position.board[index(twoStep, col)] == null
            ) {
                moves.add(ChessMove(row, col, twoStep, col))
            }
        }

        for (dc in listOf(-1, 1)) {
            val targetRow = row + direction
            val targetCol = col + dc

            if (!inside(targetRow, targetCol)) continue

            val target = position.board[index(targetRow, targetCol)]

            if (
                target != null &&
                target.color != piece.color &&
                target.type != PieceType.KING
            ) {
                addPawnMoveOrPromotions(
                    row, col, targetRow, targetCol,
                    promotionRow, moves
                )
            }

            val ep = position.enPassant
            if (
                ep != null &&
                ep.row == targetRow &&
                ep.col == targetCol
            ) {
                val capturedPawnRow = if (
                    piece.color == PieceColor.WHITE
                ) targetRow + 1 else targetRow - 1

                val capturedPawn = if (inside(capturedPawnRow, targetCol)) {
                    position.board[index(capturedPawnRow, targetCol)]
                } else {
                    null
                }

                if (
                    capturedPawn == ChessPiece(
                        PieceType.PAWN,
                        piece.color.opposite()
                    )
                ) {
                    moves.add(
                        ChessMove(row, col, targetRow, targetCol)
                    )
                }
            }
        }
    }

    private fun addPawnMoveOrPromotions(
        fromRow: Int,
        fromCol: Int,
        toRow: Int,
        toCol: Int,
        promotionRow: Int,
        moves: MutableList<ChessMove>
    ) {
        if (toRow == promotionRow) {
            listOf(
                PieceType.QUEEN,
                PieceType.ROOK,
                PieceType.BISHOP,
                PieceType.KNIGHT
            ).forEach { type ->
                moves.add(
                    ChessMove(
                        fromRow, fromCol, toRow, toCol,
                        promotion = type
                    )
                )
            }
        } else {
            moves.add(ChessMove(fromRow, fromCol, toRow, toCol))
        }
    }

    private fun addKnightMoves(
        position: ChessPosition,
        row: Int,
        col: Int,
        piece: ChessPiece,
        moves: MutableList<ChessMove>
    ) {
        val offsets = listOf(
            -2 to -1, -2 to 1,
            -1 to -2, -1 to 2,
            1 to -2, 1 to 2,
            2 to -1, 2 to 1
        )

        for ((dr, dc) in offsets) {
            val r = row + dr
            val c = col + dc
            if (!inside(r, c)) continue

            val target = position.board[index(r, c)]
            if (
                target == null ||
                (target.color != piece.color &&
                    target.type != PieceType.KING)
            ) {
                moves.add(ChessMove(row, col, r, c))
            }
        }
    }

    private fun addSlidingMoves(
        position: ChessPosition,
        row: Int,
        col: Int,
        piece: ChessPiece,
        moves: MutableList<ChessMove>,
        directions: List<Pair<Int, Int>>
    ) {
        for ((dr, dc) in directions) {
            var r = row + dr
            var c = col + dc

            while (inside(r, c)) {
                val target = position.board[index(r, c)]

                if (target == null) {
                    moves.add(ChessMove(row, col, r, c))
                } else {
                    if (
                        target.color != piece.color &&
                        target.type != PieceType.KING
                    ) {
                        moves.add(ChessMove(row, col, r, c))
                    }
                    break
                }

                r += dr
                c += dc
            }
        }
    }

    private fun addKingMoves(
        position: ChessPosition,
        row: Int,
        col: Int,
        piece: ChessPiece,
        moves: MutableList<ChessMove>
    ) {
        for (dr in -1..1) {
            for (dc in -1..1) {
                if (dr == 0 && dc == 0) continue

                val r = row + dr
                val c = col + dc
                if (!inside(r, c)) continue

                val target = position.board[index(r, c)]
                if (
                    target == null ||
                    (target.color != piece.color &&
                        target.type != PieceType.KING)
                ) {
                    moves.add(ChessMove(row, col, r, c))
                }
            }
        }

        addCastlingMoves(position, row, col, piece, moves)
    }

    private fun addCastlingMoves(
        position: ChessPosition,
        row: Int,
        col: Int,
        piece: ChessPiece,
        moves: MutableList<ChessMove>
    ) {
        if (piece.type != PieceType.KING) return
        if (isKingInCheck(position, piece.color)) return

        val rights = position.castling
        val enemy = piece.color.opposite()
        val homeRow = if (piece.color == PieceColor.WHITE) 7 else 0

        if (row != homeRow || col != 4) return

        val kingSide = if (piece.color == PieceColor.WHITE) {
            rights.whiteKingSide
        } else {
            rights.blackKingSide
        }

        val queenSide = if (piece.color == PieceColor.WHITE) {
            rights.whiteQueenSide
        } else {
            rights.blackQueenSide
        }

        if (
            kingSide &&
            position.board[index(homeRow, 7)] ==
                ChessPiece(PieceType.ROOK, piece.color) &&
            position.board[index(homeRow, 5)] == null &&
            position.board[index(homeRow, 6)] == null &&
            !isSquareAttacked(position, homeRow, 5, enemy) &&
            !isSquareAttacked(position, homeRow, 6, enemy)
        ) {
            moves.add(ChessMove(homeRow, 4, homeRow, 6))
        }

        if (
            queenSide &&
            position.board[index(homeRow, 0)] ==
                ChessPiece(PieceType.ROOK, piece.color) &&
            position.board[index(homeRow, 1)] == null &&
            position.board[index(homeRow, 2)] == null &&
            position.board[index(homeRow, 3)] == null &&
            !isSquareAttacked(position, homeRow, 3, enemy) &&
            !isSquareAttacked(position, homeRow, 2, enemy)
        ) {
            moves.add(ChessMove(homeRow, 4, homeRow, 2))
        }
    }

    private fun isSquareAttacked(
        position: ChessPosition,
        row: Int,
        col: Int,
        byColor: PieceColor
    ): Boolean {
        val pawnDirection = if (byColor == PieceColor.WHITE) 1 else -1

        for (dc in listOf(-1, 1)) {
            val r = row + pawnDirection
            val c = col + dc
            if (inside(r, c)) {
                val p = position.board[index(r, c)]
                if (
                    p?.color == byColor &&
                    p.type == PieceType.PAWN
                ) return true
            }
        }

        val knightOffsets = listOf(
            -2 to -1, -2 to 1,
            -1 to -2, -1 to 2,
            1 to -2, 1 to 2,
            2 to -1, 2 to 1
        )

        for ((dr, dc) in knightOffsets) {
            val r = row + dr
            val c = col + dc
            if (inside(r, c)) {
                val p = position.board[index(r, c)]
                if (
                    p?.color == byColor &&
                    p.type == PieceType.KNIGHT
                ) return true
            }
        }

        val directions = listOf(
            -1 to -1, -1 to 1,
            1 to -1, 1 to 1,
            -1 to 0, 1 to 0,
            0 to -1, 0 to 1
        )

        for ((dr, dc) in directions) {
            var r = row + dr
            var c = col + dc
            var distance = 1

            while (inside(r, c)) {
                val p = position.board[index(r, c)]

                if (p != null) {
                    if (p.color == byColor) {
                        val diagonal = dr != 0 && dc != 0
                        val attacks = when (p.type) {
                            PieceType.QUEEN -> true
                            PieceType.ROOK -> !diagonal
                            PieceType.BISHOP -> diagonal
                            PieceType.KING -> distance == 1
                            else -> false
                        }
                        if (attacks) return true
                    }
                    break
                }

                r += dr
                c += dc
                distance++
            }
        }

        return false
    }

    private fun applyUnchecked(
        position: ChessPosition,
        move: ChessMove
    ): ChessPosition {
        val board = position.board.toMutableList()

        val from = index(move.fromRow, move.fromCol)
        val to = index(move.toRow, move.toCol)

        val movingPiece = board[from]!!
        val capturedPiece = board[to]

        val isEnPassant =
            movingPiece.type == PieceType.PAWN &&
            position.enPassant?.let {
                it.row == move.toRow && it.col == move.toCol
            } == true &&
            move.fromCol != move.toCol &&
            capturedPiece == null

        if (isEnPassant) {
            val capturedPawnRow =
                if (movingPiece.color == PieceColor.WHITE) {
                    move.toRow + 1
                } else {
                    move.toRow - 1
                }
            board[index(capturedPawnRow, move.toCol)] = null
        }

        board[from] = null

        val placedPiece = if (
            movingPiece.type == PieceType.PAWN &&
            (move.toRow == 0 || move.toRow == 7)
        ) {
            ChessPiece(
                move.promotion ?: PieceType.QUEEN,
                movingPiece.color
            )
        } else {
            movingPiece
        }

        board[to] = placedPiece

        if (
            movingPiece.type == PieceType.KING &&
            kotlin.math.abs(move.toCol - move.fromCol) == 2
        ) {
            val rookFromCol = if (move.toCol == 6) 7 else 0
            val rookToCol = if (move.toCol == 6) 5 else 3

            val rookFrom = index(move.fromRow, rookFromCol)
            val rookTo = index(move.fromRow, rookToCol)

            board[rookTo] = board[rookFrom]
            board[rookFrom] = null
        }

        var rights = position.castling

        if (movingPiece.type == PieceType.KING) {
            rights = if (movingPiece.color == PieceColor.WHITE) {
                rights.copy(
                    whiteKingSide = false,
                    whiteQueenSide = false
                )
            } else {
                rights.copy(
                    blackKingSide = false,
                    blackQueenSide = false
                )
            }
        }

        if (movingPiece.type == PieceType.ROOK) {
            rights = removeRookRight(
                rights, movingPiece.color,
                move.fromRow, move.fromCol
            )
        }

        if (capturedPiece?.type == PieceType.ROOK) {
            rights = removeRookRight(
                rights, capturedPiece.color,
                move.toRow, move.toCol
            )
        }

        val newEnPassant = if (
            movingPiece.type == PieceType.PAWN &&
            kotlin.math.abs(move.toRow - move.fromRow) == 2
        ) {
            EnPassantTarget(
                (move.fromRow + move.toRow) / 2,
                move.fromCol
            )
        } else {
            null
        }

        val resetHalfmove =
            movingPiece.type == PieceType.PAWN ||
            capturedPiece != null ||
            isEnPassant

        val nextTurn = position.turn.opposite()

        var next = ChessPosition(
            board = board,
            turn = nextTurn,
            castling = rights,
            enPassant = newEnPassant,
            halfmoveClock = if (resetHalfmove) {
                0
            } else {
                position.halfmoveClock + 1
            },
            fullmoveNumber = position.fullmoveNumber +
                if (position.turn == PieceColor.BLACK) 1 else 0,
            repetitions = position.repetitions
        )

        val key = positionKey(next)
        val updatedRepetitions = next.repetitions.toMutableMap()
        updatedRepetitions[key] = (updatedRepetitions[key] ?: 0) + 1

        next = next.copy(repetitions = updatedRepetitions)
        return next
    }

    private fun removeRookRight(
        rights: CastlingRights,
        color: PieceColor,
        row: Int,
        col: Int
    ): CastlingRights {
        return when {
            color == PieceColor.WHITE && row == 7 && col == 0 ->
                rights.copy(whiteQueenSide = false)

            color == PieceColor.WHITE && row == 7 && col == 7 ->
                rights.copy(whiteKingSide = false)

            color == PieceColor.BLACK && row == 0 && col == 0 ->
                rights.copy(blackQueenSide = false)

            color == PieceColor.BLACK && row == 0 && col == 7 ->
                rights.copy(blackKingSide = false)

            else -> rights
        }
    }

    private fun isInsufficientMaterial(
        position: ChessPosition
    ): Boolean {
        val pieces = position.board.filterNotNull()
        val nonKings = pieces.filter {
            it.type != PieceType.KING
        }

        if (nonKings.isEmpty()) return true

        if (
            nonKings.size == 1 &&
            (nonKings[0].type == PieceType.BISHOP ||
                nonKings[0].type == PieceType.KNIGHT)
        ) return true

        // King plus two knights cannot checkmate a lone king.
        if (
            nonKings.size == 2 &&
            nonKings.all { it.type == PieceType.KNIGHT } &&
            nonKings.all { it.color == nonKings.first().color }
        ) return true

        if (nonKings.all { it.type == PieceType.BISHOP }) {
            val bishopSquares = position.board.mapIndexedNotNull {
                    boardIndex, piece ->
                if (piece?.type == PieceType.BISHOP) {
                    (boardIndex / SIZE + boardIndex % SIZE) % 2
                } else {
                    null
                }
            }
            return bishopSquares.distinct().size <= 1
        }

        return false
    }

    private fun positionKey(position: ChessPosition): String {
        val boardKey = position.board.joinToString("") { piece ->
            if (piece == null) {
                "."
            } else {
                val symbol = when (piece.type) {
                    PieceType.KING -> "K"
                    PieceType.QUEEN -> "Q"
                    PieceType.ROOK -> "R"
                    PieceType.BISHOP -> "B"
                    PieceType.KNIGHT -> "N"
                    PieceType.PAWN -> "P"
                }

                if (piece.color == PieceColor.WHITE) {
                    symbol
                } else {
                    symbol.lowercase()
                }
            }
        }

        val rights = buildString {
            if (position.castling.whiteKingSide) append("K")
            if (position.castling.whiteQueenSide) append("Q")
            if (position.castling.blackKingSide) append("k")
            if (position.castling.blackQueenSide) append("q")
            if (isEmpty()) append("-")
        }

        val ep = position.enPassant?.takeIf {
            hasLegalEnPassantCapture(position, it)
        }?.let {
            "${it.row},${it.col}"
        } ?: "-"

        return "$boardKey|${position.turn}|$rights|$ep"
    }

    private fun hasLegalEnPassantCapture(
        position: ChessPosition,
        target: EnPassantTarget
    ): Boolean {
        val direction = if (position.turn == PieceColor.WHITE) -1 else 1
        val sourceRow = target.row - direction
        val capturedPawnRow = if (
            position.turn == PieceColor.WHITE
        ) target.row + 1 else target.row - 1

        if (!inside(sourceRow, target.col) ||
            !inside(capturedPawnRow, target.col)
        ) return false

        val capturedPawn = position.board[
            index(capturedPawnRow, target.col)
        ]

        if (capturedPawn != ChessPiece(
                PieceType.PAWN,
                position.turn.opposite()
            )
        ) return false

        for (sourceCol in listOf(target.col - 1, target.col + 1)) {
            if (!inside(sourceRow, sourceCol)) continue

            val pawn = position.board[index(sourceRow, sourceCol)]
            if (pawn != ChessPiece(PieceType.PAWN, position.turn)) {
                continue
            }

            val board = position.board.toMutableList()
            board[index(sourceRow, sourceCol)] = null
            board[index(capturedPawnRow, target.col)] = null
            board[index(target.row, target.col)] =
                ChessPiece(PieceType.PAWN, position.turn)

            val simulated = position.copy(
                board = board,
                turn = position.turn.opposite(),
                enPassant = null
            )

            if (!isKingInCheck(simulated, position.turn)) {
                return true
            }
        }

        return false
    }

    private fun inside(row: Int, col: Int): Boolean {
        return row in 0 until SIZE && col in 0 until SIZE
    }

    private fun index(row: Int, col: Int): Int {
        return row * SIZE + col
    }
}
