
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

private val WoodDark = Color(0xFF432719)
private val WoodLight = Color(0xFFAE7B4B)
private val Ivory = Color(0xFFFFEFD0)
private val Selected = Color(0x8873B76B)
private val LegalDot = Color(0x99513C27)

@Composable
fun ChessBoard(
    board: List<ChessPiece?>,
    selectedSquare: Pair<Int, Int>?,
    legalMoves: List<ChessMove>,
    onSquareClick: (Int, Int) -> Unit,
    modifier: Modifier = Modifier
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
                        Color(0xFF9A6A3E),
                        Color(0xFF5A351F),
                        Color(0xFF321D13)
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
                        val light = (row + col) % 2 == 0

                        drawRect(
                            color = if (light) WoodLight else WoodDark,
                            topLeft = Offset(col * cell, row * cell),
                            size = Size(cell, cell)
                        )

                        if (light) {
                            for (line in 1..3) {
                                val y = row * cell + cell * line / 4f
                                drawLine(
                                    color = Color(0x18804D25),
                                    start = Offset(col * cell + 3f, y),
                                    end = Offset((col + 1) * cell - 3f, y),
                                    strokeWidth = 1f
                                )
                            }
                        }

                        if (selectedSquare == (row to col)) {
                            drawRect(
                                color = Selected,
                                topLeft = Offset(col * cell, row * cell),
                                size = Size(cell, cell)
                            )
                        }

                        if ((row to col) in legalTargets) {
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
                            val piece = board[row * 8 + col]

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clickable {
                                        onSquareClick(row, col)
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

    Text(
        text = symbol,
        fontSize = 46.sp,
        fontWeight = FontWeight.Bold,
        color = if (piece.color == PieceColor.WHITE) {
            Ivory
        } else {
            Color(0xFF1D120C)
        },
        modifier = Modifier.fillMaxSize(),
        textAlign = TextAlign.Center,
        lineHeight = 48.sp
    )
}
