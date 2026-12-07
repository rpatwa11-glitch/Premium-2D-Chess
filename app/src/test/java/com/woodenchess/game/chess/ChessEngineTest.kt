
package com.woodenchess.game.chess

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    private fun findMove(
        position: ChessPosition,
        fromRow: Int,
        fromCol: Int,
        toRow: Int,
        toCol: Int,
        promotion: PieceType? = null
    ): ChessMove {
        return ChessEngine.legalMoves(position).first {
            it.fromRow == fromRow &&
            it.fromCol == fromCol &&
            it.toRow == toRow &&
            it.toCol == toCol &&
            it.promotion == promotion
        }
    }

    private fun play(
        position: ChessPosition,
        fromRow: Int,
        fromCol: Int,
        toRow: Int,
        toCol: Int,
        promotion: PieceType? = null
    ): ChessPosition {
        val move = findMove(
            position, fromRow, fromCol,
            toRow, toCol, promotion
        )
        return ChessEngine.makeMove(position, move)!!
    }

    @Test
    fun initialPositionHasTwentyLegalMoves() {
        val position = ChessEngine.initialPosition()

        assertEquals(20, ChessEngine.legalMoves(position).size)
    }

    @Test
    fun whitePawnCanMoveTwoSquaresInitially() {
        val position = ChessEngine.initialPosition()

        val next = play(position, 6, 4, 4, 4)

        assertEquals(
            EnPassantTarget(5, 4),
            next.enPassant
        )
        assertEquals(PieceColor.BLACK, next.turn)
    }

    @Test
    fun illegalMoveIsRejected() {
        val position = ChessEngine.initialPosition()

        val illegalMove = ChessMove(6, 4, 3, 4)

        assertNull(
            ChessEngine.makeMove(position, illegalMove)
        )
    }

    @Test
    fun whiteCanCastleKingSide() {
        val board = emptyBoard()

        put(board, 7, 4, PieceType.KING, PieceColor.WHITE)
        put(board, 7, 7, PieceType.ROOK, PieceColor.WHITE)
        put(board, 0, 4, PieceType.KING, PieceColor.BLACK)

        val position = ChessPosition(
            board = board,
            turn = PieceColor.WHITE,
            castling = CastlingRights(
                whiteKingSide = true,
                whiteQueenSide = false,
                blackKingSide = false,
                blackQueenSide = false
            )
        )

        val next = play(position, 7, 4, 7, 6)

        assertEquals(
            ChessPiece(PieceType.KING, PieceColor.WHITE),
            next.board[7 * 8 + 6]
        )
        assertEquals(
            ChessPiece(PieceType.ROOK, PieceColor.WHITE),
            next.board[7 * 8 + 5]
        )
        assertFalse(next.castling.whiteKingSide)
    }

    @Test
    fun enPassantCaptureWorks() {
        val board = emptyBoard()

        put(board, 7, 0, PieceType.KING, PieceColor.WHITE)
        put(board, 0, 7, PieceType.KING, PieceColor.BLACK)
        put(board, 3, 4, PieceType.PAWN, PieceColor.WHITE)
        put(board, 3, 3, PieceType.PAWN, PieceColor.BLACK)

        val position = ChessPosition(
            board = board,
            turn = PieceColor.WHITE,
            castling = CastlingRights(
                false, false, false, false
            ),
            enPassant = EnPassantTarget(2, 3)
        )

        val next = play(position, 3, 4, 2, 3)

        assertEquals(
            ChessPiece(PieceType.PAWN, PieceColor.WHITE),
            next.board[2 * 8 + 3]
        )
        assertNull(next.board[3 * 8 + 3])
    }

    @Test
    fun pawnPromotionOffersFourChoices() {
        val board = emptyBoard()

        put(board, 7, 7, PieceType.KING, PieceColor.WHITE)
        put(board, 0, 7, PieceType.KING, PieceColor.BLACK)
        put(board, 1, 0, PieceType.PAWN, PieceColor.WHITE)

        val position = ChessPosition(
            board = board,
            turn = PieceColor.WHITE,
            castling = CastlingRights(false, false, false, false)
        )

        val promotions = ChessEngine.legalMoves(position).filter {
            it.fromRow == 1 &&
            it.fromCol == 0 &&
            it.toRow == 0 &&
            it.toCol == 0
        }

        assertEquals(4, promotions.size)

        val choices = promotions.map { it.promotion }.toSet()

        assertTrue(choices.contains(PieceType.QUEEN))
        assertTrue(choices.contains(PieceType.ROOK))
        assertTrue(choices.contains(PieceType.BISHOP))
        assertTrue(choices.contains(PieceType.KNIGHT))
    }

    @Test
    fun knightHasCorrectInitialMoves() {
        val position = ChessEngine.initialPosition()

        val moves = ChessEngine.legalMovesFrom(position, 7, 6)

        assertEquals(2, moves.size)
    }

    @Test
    fun threefoldRepetitionCanBeClaimed() {
        var position = ChessEngine.initialPosition()

        repeat(2) {
            position = play(position, 7, 6, 5, 5)
            position = play(position, 0, 6, 2, 5)
            position = play(position, 5, 5, 7, 6)
            position = play(position, 2, 5, 0, 6)
        }

        assertTrue(ChessEngine.canClaimDraw(position))
        assertEquals(
            PositionStatus.ACTIVE,
            ChessEngine.status(position)
        )
    }

    @Test
    fun fivefoldRepetitionIsAutomaticDraw() {
        var position = ChessEngine.initialPosition()

        repeat(4) {
            position = play(position, 7, 6, 5, 5)
            position = play(position, 0, 6, 2, 5)
            position = play(position, 5, 5, 7, 6)
            position = play(position, 2, 5, 0, 6)
        }

        assertEquals(
            PositionStatus.DRAW,
            ChessEngine.status(position)
        )
    }

    @Test
    fun fiftyMoveRuleCanBeClaimed() {
        val board = emptyBoard()

        put(board, 7, 4, PieceType.KING, PieceColor.WHITE)
        put(board, 0, 4, PieceType.KING, PieceColor.BLACK)
        put(board, 5, 2, PieceType.KNIGHT, PieceColor.WHITE)
        put(board, 2, 5, PieceType.KNIGHT, PieceColor.BLACK)

        val position = ChessPosition(
            board = board,
            turn = PieceColor.WHITE,
            castling = CastlingRights(false, false, false, false),
            halfmoveClock = 100
        )

        assertTrue(ChessEngine.canClaimDraw(position))
        assertEquals(
            PositionStatus.ACTIVE,
            ChessEngine.status(position)
        )
    }

    @Test
    fun seventyFiveMoveRuleIsAutomaticDraw() {
        val board = emptyBoard()

        put(board, 7, 4, PieceType.KING, PieceColor.WHITE)
        put(board, 0, 4, PieceType.KING, PieceColor.BLACK)
        put(board, 5, 2, PieceType.KNIGHT, PieceColor.WHITE)
        put(board, 2, 5, PieceType.KNIGHT, PieceColor.BLACK)

        val position = ChessPosition(
            board = board,
            turn = PieceColor.WHITE,
            castling = CastlingRights(false, false, false, false),
            halfmoveClock = 150
        )

        assertEquals(
            PositionStatus.DRAW,
            ChessEngine.status(position)
        )
    }

    @Test
    fun kingsOnlyIsInsufficientMaterial() {
        val board = emptyBoard()

        put(board, 7, 4, PieceType.KING, PieceColor.WHITE)
        put(board, 0, 4, PieceType.KING, PieceColor.BLACK)

        val position = ChessPosition(
            board = board,
            castling = CastlingRights(false, false, false, false)
        )

        assertEquals(
            PositionStatus.DRAW,
            ChessEngine.status(position)
        )
    }

    @Test
    fun twoKnightsAgainstBareKingIsInsufficientMaterial() {
        val board = emptyBoard()

        put(board, 7, 4, PieceType.KING, PieceColor.WHITE)
        put(board, 0, 4, PieceType.KING, PieceColor.BLACK)
        put(board, 5, 2, PieceType.KNIGHT, PieceColor.WHITE)
        put(board, 6, 6, PieceType.KNIGHT, PieceColor.WHITE)

        val position = ChessPosition(
            board = board,
            turn = PieceColor.WHITE,
            castling = CastlingRights(false, false, false, false)
        )

        assertEquals(
            PositionStatus.DRAW,
            ChessEngine.status(position)
        )
    }
}
