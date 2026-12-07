
package com.woodenchess.game.chess

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChessEngineTest {

    private fun emptyBoard(): MutableList<ChessPiece?> =
        MutableList(64) { null }

    private fun put(
        board: MutableList<ChessPiece?>,
        row: Int,
        col: Int,
        type: PieceType,
        color: PieceColor
    ) {
        board[row * 8 + col] = ChessPiece(type, color)
    }

    private fun customPosition(
        board: List<ChessPiece?>,
        turn: PieceColor = PieceColor.WHITE,
        castling: CastlingRights = CastlingRights(
            false, false, false, false
        ),
        enPassant: EnPassantTarget? = null,
        halfmoveClock: Int = 0
    ): ChessPosition {
        return ChessPosition(
            board = board,
            turn = turn,
            castling = castling,
            enPassant = enPassant,
            halfmoveClock = halfmoveClock
        )
    }

    @Test
    fun initialPositionHasTwentyLegalMoves() {
        val position = ChessEngine.initialPosition()
        assertEquals(20, ChessEngine.legalMoves(position).size)
    }

    @Test
    fun whitePawnCanMoveTwoSquaresInitially() {
        val position = ChessEngine.initialPosition()
        val move = ChessMove(6, 4, 4, 4)
        val next = ChessEngine.makeMove(position, move)

        assertNotNull(next)
        assertEquals(PieceColor.BLACK, next!!.turn)
        assertEquals(EnPassantTarget(5, 4), next.enPassant)
    }

    @Test
    fun illegalMoveIsRejected() {
        val position = ChessEngine.initialPosition()
        val illegalMove = ChessMove(6, 4, 3, 4)

        assertNull(ChessEngine.makeMove(position, illegalMove))
    }

    @Test
    fun kingsideCastlingIsAvailableWhenPathIsClear() {
        val board = emptyBoard()

        put(board, 7, 4, PieceType.KING, PieceColor.WHITE)
        put(board, 7, 7, PieceType.ROOK, PieceColor.WHITE)
        put(board, 0, 4, PieceType.KING, PieceColor.BLACK)

        val position = customPosition(
            board = board,
            castling = CastlingRights(whiteKingSide = true)
        )

        val castleMove = ChessMove(7, 4, 7, 6)

        assertTrue(ChessEngine.legalMoves(position).contains(castleMove))
    }

    @Test
    fun enPassantCaptureIsAvailable() {
        val board = emptyBoard()

        put(board, 7, 4, PieceType.KING, PieceColor.WHITE)
        put(board, 0, 4, PieceType.KING, PieceColor.BLACK)
        put(board, 3, 4, PieceType.PAWN, PieceColor.WHITE)
        put(board, 3, 3, PieceType.PAWN, PieceColor.BLACK)

        val position = customPosition(
            board = board,
            enPassant = EnPassantTarget(2, 3)
        )

        val move = ChessMove(3, 4, 2, 3)

        assertTrue(ChessEngine.legalMoves(position).contains(move))

        val next = ChessEngine.makeMove(position, move)

        assertNotNull(next)
        assertNull(next!!.board[3 * 8 + 3])
        assertEquals(
            ChessPiece(PieceType.PAWN, PieceColor.WHITE),
            next.board[2 * 8 + 3]
        )
    }

    @Test
    fun pawnPromotionOffersFourPieceChoices() {
        val board = emptyBoard()

        put(board, 7, 4, PieceType.KING, PieceColor.WHITE)
        put(board, 0, 4, PieceType.KING, PieceColor.BLACK)
        put(board, 1, 0, PieceType.PAWN, PieceColor.WHITE)

        val position = customPosition(board)

        val promotionMoves = ChessEngine.legalMoves(position).filter {
            it.fromRow == 1 &&
                it.fromCol == 0 &&
                it.toRow == 0 &&
                it.toCol == 0
        }

        assertEquals(4, promotionMoves.size)

        val knightPromotion = promotionMoves.first {
            it.promotion == PieceType.KNIGHT
        }

        val next = ChessEngine.makeMove(position, knightPromotion)

        assertNotNull(next)
        assertEquals(
            ChessPiece(PieceType.KNIGHT, PieceColor.WHITE),
            next!!.board[0]
        )
    }

    @Test
    fun knightMovesAreLegalFromInitialPosition() {
        val position = ChessEngine.initialPosition()

        val knightMoves = ChessEngine.legalMovesFrom(position, 7, 1)

        assertEquals(2, knightMoves.size)
        assertTrue(knightMoves.contains(ChessMove(7, 1, 5, 0)))
        assertTrue(knightMoves.contains(ChessMove(7, 1, 5, 2)))
    }

    private fun repeatKnightCycle(
        cycles: Int
    ): ChessPosition {
        var position = ChessEngine.initialPosition()

        val cycle = listOf(
            ChessMove(7, 6, 5, 5),
            ChessMove(0, 6, 2, 5),
            ChessMove(5, 5, 7, 6),
            ChessMove(2, 5, 0, 6)
        )

        repeat(cycles) {
            for (move in cycle) {
                position = ChessEngine.makeMove(position, move)
                    ?: throw AssertionError("Expected legal move: $move")
            }
        }

        return position
    }

    @Test
    fun threefoldRepetitionAllowsDrawClaimButDoesNotEndAutomatically() {
        val position = repeatKnightCycle(2)

        assertTrue(ChessEngine.canClaimDraw(position))
        assertEquals(PositionStatus.ACTIVE, ChessEngine.status(position))
    }

    @Test
    fun fivefoldRepetitionAutomaticallyEndsGame() {
        val position = repeatKnightCycle(4)

        assertEquals(PositionStatus.DRAW, ChessEngine.status(position))
    }

    @Test
    fun fiftyMoveRuleAllowsDrawClaimButDoesNotEndAutomatically() {
        val board = emptyBoard()

        put(board, 7, 4, PieceType.KING, PieceColor.WHITE)
        put(board, 0, 4, PieceType.KING, PieceColor.BLACK)
        put(board, 6, 0, PieceType.ROOK, PieceColor.WHITE)

        val position = customPosition(
            board = board,
            halfmoveClock = 100
        )

        assertTrue(ChessEngine.canClaimDraw(position))
        assertEquals(PositionStatus.ACTIVE, ChessEngine.status(position))
    }

    @Test
    fun seventyFiveMoveRuleAutomaticallyEndsGame() {
        val board = emptyBoard()

        put(board, 7, 4, PieceType.KING, PieceColor.WHITE)
        put(board, 0, 4, PieceType.KING, PieceColor.BLACK)
        put(board, 6, 0, PieceType.ROOK, PieceColor.WHITE)

        val position = customPosition(
            board = board,
            halfmoveClock = 150
        )

        assertEquals(PositionStatus.DRAW, ChessEngine.status(position))
    }

    @Test
    fun kingsOnlyPositionIsInsufficientMaterial() {
        val board = emptyBoard()

        put(board, 7, 4, PieceType.KING, PieceColor.WHITE)
        put(board, 0, 4, PieceType.KING, PieceColor.BLACK)

        val position = customPosition(board)

        assertEquals(PositionStatus.DRAW, ChessEngine.status(position))
    }
}
