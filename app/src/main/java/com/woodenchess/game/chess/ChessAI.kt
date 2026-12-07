
package com.woodenchess.game.chess

object ChessAI {

    private const val MATE_SCORE = 100000
    private const val INFINITY = 1000000
    private const val MAX_QUIESCENCE_PLY = 16

    private val pieceValues = mapOf(
        PieceType.PAWN to 100,
        PieceType.KNIGHT to 320,
        PieceType.BISHOP to 330,
        PieceType.ROOK to 500,
        PieceType.QUEEN to 900,
        PieceType.KING to 20000
    )

    fun chooseMove(
        position: ChessPosition,
        difficulty: Difficulty
    ): ChessMove? {
        val moves = ChessEngine.legalMoves(position)
        if (moves.isEmpty()) return null

        val depth = when (difficulty) {
            Difficulty.EASY -> 1
            Difficulty.MEDIUM -> 2
            Difficulty.HARD -> 3
        }

        var bestMove: ChessMove? = null
        var bestScore = -INFINITY
        var alpha = -INFINITY
        val beta = INFINITY

        val orderedMoves = orderMoves(position, moves)

        for (move in orderedMoves) {
            val next = ChessEngine.makeMove(position, move) ?: continue

            val score = -search(
                next,
                depth - 1,
                -beta,
                -alpha,
                1
            )

            if (score > bestScore) {
                bestScore = score
                bestMove = move
            }

            alpha = maxOf(alpha, score)
        }

        return bestMove ?: moves.first()
    }

    private fun search(
        position: ChessPosition,
        depth: Int,
        alphaValue: Int,
        betaValue: Int,
        ply: Int
    ): Int {
        val status = ChessEngine.status(position)

        when (status) {
            PositionStatus.CHECKMATE -> return -MATE_SCORE + ply
            PositionStatus.STALEMATE,
            PositionStatus.DRAW -> return 0
            else -> Unit
        }

        if (depth <= 0) {
            return quiescence(
                position,
                alphaValue,
                betaValue,
                ply
            )
        }

        var alpha = alphaValue
        val beta = betaValue
        var bestScore = -INFINITY

        val moves = orderMoves(
            position,
            ChessEngine.legalMoves(position)
        )

        for (move in moves) {
            val next = ChessEngine.makeMove(position, move) ?: continue

            val score = -search(
                next,
                depth - 1,
                -beta,
                -alpha,
                ply + 1
            )

            bestScore = maxOf(bestScore, score)
            alpha = maxOf(alpha, score)

            if (alpha >= beta) break
        }

        return bestScore
    }

    private fun quiescence(
        position: ChessPosition,
        alphaValue: Int,
        betaValue: Int,
        ply: Int
    ): Int {

        // Safety limit prevents excessive recursive searching.
        if (ply >= MAX_QUIESCENCE_PLY) {
            val inCheck = ChessEngine.isKingInCheck(
                position,
                position.turn
            )

            if (inCheck &&
                ChessEngine.legalMoves(position).isEmpty()
            ) {
                return -MATE_SCORE + ply
            }

            return evaluate(position)
        }

        val inCheck = ChessEngine.isKingInCheck(
            position,
            position.turn
        )

        if (inCheck) {
            val evasions = orderMoves(
                position,
                ChessEngine.legalMoves(position)
            )

            if (evasions.isEmpty()) {
                return -MATE_SCORE + ply
            }

            var alpha = alphaValue

            for (move in evasions) {
                val next = ChessEngine.makeMove(
                    position,
                    move
                ) ?: continue

                val score = -quiescence(
                    next,
                    -betaValue,
                    -alpha,
                    ply + 1
                )

                if (score >= betaValue) {
                    return betaValue
                }

                alpha = maxOf(alpha, score)
            }

            return alpha
        }

        val standPat = evaluate(position)

        if (standPat >= betaValue) {
            return betaValue
        }

        var alpha = maxOf(alphaValue, standPat)

        val captures = ChessEngine.legalMoves(position).filter {
            val target = position.board[
                it.toRow * 8 + it.toCol
            ]

            target != null ||
                it.promotion != null ||
                (
                    position.board[
                        it.fromRow * 8 + it.fromCol
                    ]?.type == PieceType.PAWN &&
                    it.fromCol != it.toCol
                )
        }

        for (move in orderMoves(position, captures)) {
            val next = ChessEngine.makeMove(
                position,
                move
            ) ?: continue

            val score = -quiescence(
                next,
                -betaValue,
                -alpha,
                ply + 1
            )

            if (score >= betaValue) {
                return betaValue
            }

            alpha = maxOf(alpha, score)
        }

        return alpha
    }

    private fun evaluate(position: ChessPosition): Int {
        var score = 0

        for (index in position.board.indices) {
            val piece = position.board[index] ?: continue

            val row = index / 8
            val col = index % 8

            val value = pieceValues[piece.type] ?: 0
            val positional = positionalBonus(
                piece,
                row,
                col
            )

            val total = value + positional

            score += if (piece.color == PieceColor.WHITE) {
                total
            } else {
                -total
            }
        }

        return if (position.turn == PieceColor.WHITE) {
            score
        } else {
            -score
        }
    }

    private fun positionalBonus(
        piece: ChessPiece,
        row: Int,
        col: Int
    ): Int {
        val advancement = if (
            piece.color == PieceColor.WHITE
        ) {
            6 - row
        } else {
            row - 1
        }

        val centerDistance =
            kotlin.math.abs(3.5 - row) +
            kotlin.math.abs(3.5 - col)

        val centerBonus = (7 - centerDistance).toInt()

        return when (piece.type) {
            PieceType.PAWN ->
                advancement * 8 + centerBonus * 2

            PieceType.KNIGHT ->
                centerBonus * 8

            PieceType.BISHOP ->
                centerBonus * 4

            PieceType.ROOK ->
                advancement * 2

            PieceType.QUEEN ->
                centerBonus * 2

            PieceType.KING ->
                -centerBonus * 3
        }
    }

    private fun orderMoves(
        position: ChessPosition,
        moves: List<ChessMove>
    ): List<ChessMove> {
        return moves.sortedByDescending { move ->

            val attacker = position.board[
                move.fromRow * 8 + move.fromCol
            ]

            val victim = position.board[
                move.toRow * 8 + move.toCol
            ]

            val captureScore =
                if (victim != null && attacker != null) {
                    (pieceValues[victim.type] ?: 0) * 10 -
                        (pieceValues[attacker.type] ?: 0)
                } else {
                    0
                }

            val promotionScore = move.promotion?.let {
                pieceValues[it] ?: 0
            } ?: 0

            captureScore + promotionScore
        }
    }
}
