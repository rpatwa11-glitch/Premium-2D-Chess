
package com.woodenchess.game.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.woodenchess.game.chess.ChessMove
import com.woodenchess.game.chess.ChessPiece
import com.woodenchess.game.chess.PieceColor
import com.woodenchess.game.chess.PieceType

private val BoardDark = Color(0xFF3D4A41)
private val BoardLight = Color(0xFF728174)
private val Ivory = Color(0xFFECEDE3)
private val DarkPiece = Color(0xFF202A24)
private val Selected = Color(0x886E9271)
private val LegalDot = Color(0x99505E54)
private val LastMoveGreen = Color(0xAA65966A)

@Composable
fun ChessBoard(
    board: List<ChessPiece?>,
    selectedSquare: Pair<Int, Int>?,
    legalMoves: List<ChessMove>,
    onSquareClick: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
    lastMove: ChessMove? = null,
    orientation: PieceColor = PieceColor.WHITE
) {
    val legalTargets = legalMoves.map {
        it.toRow to it.toCol
    }.toSet()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF66776B),
                        Color(0xFF47584D),
                        Color(0xFF2E3B34)
                    )
                )
            )
            .padding(9.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cell = size.width / 8f

                for (row in 0 until 8) {
                    for (col in 0 until 8) {
                        val boardRow = if (orientation == PieceColor.WHITE) row else 7 - row
                        val boardCol = if (orientation == PieceColor.WHITE) col else 7 - col
                        val light = (row + col) % 2 == 0

                        drawRect(
                            color = if (light) BoardLight else BoardDark,
                            topLeft = Offset(col * cell, row * cell),
                            size = Size(cell, cell)
                        )

                        if (light) {
                            for (line in 1..3) {
                                val y = row * cell + cell * line / 4f
                                drawLine(
                                    color = Color(0x183D5142),
                                    start = Offset(col * cell + 3f, y),
                                    end = Offset((col + 1) * cell - 3f, y),
                                    strokeWidth = 1f
                                )
                            }
                        }

                        if (selectedSquare == (boardRow to boardCol)) {
                            drawRect(
                                color = Selected,
                                topLeft = Offset(col * cell, row * cell),
                                size = Size(cell, cell)
                            )
                        }

                        if (lastMove?.let {
                                it.toRow == boardRow && it.toCol == boardCol
                            } == true) {
                            drawRect(
                                color = LastMoveGreen,
                                topLeft = Offset(col * cell, row * cell),
                                size = Size(cell, cell)
                            )
                        }

                        if ((boardRow to boardCol) in legalTargets) {
                            drawCircle(
                                color = LegalDot,
                                radius = cell * 0.13f,
                                center = Offset(
                                    col * cell + cell / 2f,
                                    row * cell + cell / 2f
                                )
                            )
                        }
                    }
                }
            }

            Column(modifier = Modifier.fillMaxSize()) {
                for (row in 0 until 8) {
                    Row(modifier = Modifier.weight(1f)) {
                        for (col in 0 until 8) {
                            val boardRow = if (orientation == PieceColor.WHITE) row else 7 - row
                            val boardCol = if (orientation == PieceColor.WHITE) col else 7 - col
                            val piece = board[boardRow * 8 + boardCol]

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clickable {
                                        onSquareClick(boardRow, boardCol)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (piece != null) {
                                    ChessPieceView(piece)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChessPieceView(piece: ChessPiece) {
    val symbol = when (piece.type) {
        PieceType.KING -> "♚"
        PieceType.QUEEN -> "♛"
        PieceType.ROOK -> "♜"
        PieceType.BISHOP -> "♝"
        PieceType.KNIGHT -> "♞"
        PieceType.PAWN -> "♟"
    }

    val foreground = if (piece.color == PieceColor.WHITE) Ivory else DarkPiece
    val outline = if (piece.color == PieceColor.WHITE) {
        Color(0xFF26352D)
    } else {
        Color(0xFFB8C7B8)
    }

    Box(contentAlignment = Alignment.Center) {
        Text(
            text = symbol,
            fontSize = 49.sp,
            fontWeight = FontWeight.Bold,
            color = outline,
            textAlign = TextAlign.Center,
            lineHeight = 50.sp
        )
        Text(
            text = symbol,
            fontSize = 45.sp,
            fontWeight = FontWeight.Bold,
            color = foreground,
            textAlign = TextAlign.Center,
            lineHeight = 47.sp
        )
    }
}
