
package com.woodenchess.game.chess

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChessAITest {

    @Test
    fun easyDifficultyReturnsLegalMove() {
        val position = ChessEngine.initialPosition()

        val move = ChessAI.chooseMove(
            position,
            Difficulty.EASY
        )

        assertNotNull(move)
        assertTrue(
            ChessEngine.legalMoves(position).contains(move)
        )
    }

    @Test
    fun mediumDifficultyReturnsLegalMove() {
        val position = ChessEngine.initialPosition()

        val move = ChessAI.chooseMove(
            position,
            Difficulty.MEDIUM
        )

        assertNotNull(move)
        assertTrue(
            ChessEngine.legalMoves(position).contains(move)
        )
    }

    @Test
    fun hardDifficultyReturnsLegalMove() {
        val position = ChessEngine.initialPosition()

        val move = ChessAI.chooseMove(
            position,
            Difficulty.HARD
        )

        assertNotNull(move)
        assertTrue(
            ChessEngine.legalMoves(position).contains(move)
        )
    }

    @Test
    fun aiReturnsNullWhenPositionIsCheckmate() {
        val board = MutableList<ChessPiece?>(64) { null }

        board[0] = ChessPiece(
            PieceType.KING,
            PieceColor.BLACK
        )

        board[9] = ChessPiece(
            PieceType.QUEEN,
            PieceColor.WHITE
        )

        board[18] = ChessPiece(
            PieceType.KING,
            PieceColor.WHITE
        )

        val position = ChessPosition(
            board = board,
            turn = PieceColor.BLACK,
            castling = CastlingRights(
                false, false, false, false
            )
        )

        assertTrue(
            ChessEngine.legalMoves(position).isEmpty()
        )

        assertNull(
            ChessAI.chooseMove(position, Difficulty.MEDIUM)
        )
    }
}
