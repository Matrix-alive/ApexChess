package com.example.ui.pieces

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import com.example.engine.Piece
import com.example.engine.PieceColor
import com.example.engine.PieceType
import com.example.ui.theme.BlackPieceDetail
import com.example.ui.theme.BlackPieceFill
import com.example.ui.theme.BlackPieceStroke
import com.example.ui.theme.WhitePieceFill
import com.example.ui.theme.WhitePieceStroke

private fun parse(d: String): Path = PathParser().parsePathString(d).toPath()

/**
 * Cached Staunton vector paths in a normalized 45x45 coordinate space.
 * Pre-parsed once so board rendering and dragging allocate zero path objects per frame.
 */
private object PiecePaths {
    // Pawn
    val pawnBody by lazy {
        parse(
            "M22.5,9 C20.29,9 18.5,10.79 18.5,13 C18.5,13.89 18.79,14.71 19.28,15.38 " +
                "C17.33,16.5 16,18.59 16,21 C16,23.03 16.94,24.84 18.41,26.03 " +
                "C15.41,27.09 11,31.58 11,39.5 L34,39.5 C34,31.58 29.59,27.09 26.59,26.03 " +
                "C28.06,24.84 29,23.03 29,21 C29,18.59 27.67,16.5 25.72,15.38 " +
                "C26.21,14.71 26.5,13.89 26.5,13 C26.5,10.79 24.71,9 22.5,9 Z"
        )
    }

    // Rook
    val rookBase by lazy { parse("M9,39 L36,39 L36,36 L9,36 L9,39 Z") }
    val rookLowerPlinth by lazy { parse("M12,36 L12,32 L33,32 L33,36 L12,36 Z") }
    val rookTurret by lazy {
        parse("M11,14 L11,9 L15,9 L15,11 L20,11 L20,9 L25,9 L25,11 L30,11 L30,9 L34,9 L34,14 Z")
    }
    val rookNeck by lazy { parse("M34,14 L31,17 L14,17 L11,14 Z") }
    val rookShaft by lazy { parse("M31,17 L31,29.5 L14,29.5 L14,17 Z") }
    val rookCollar by lazy { parse("M31,29.5 L32.5,32 L12.5,32 L14,29.5 Z") }
    val rookLines by lazy { parse("M11,14 L34,14 M14,17 L31,17 M14,29.5 L31,29.5 M12,32 L33,32") }

    // Knight
    val knightBody by lazy {
        parse(
            "M22,10 C32.5,11 38.5,18 38,39 L15,39 C15,30 25,32.5 23,18 Z"
        )
    }
    val knightHead by lazy {
        parse(
            "M24,18 C24.38,20.91 18.45,25.37 16,27 C13,29 13.18,31.34 11,31 " +
                "C9.958,30.06 12.41,27.96 11,28 C10,28 11.19,29.23 10,30 " +
                "C9,30 5.997,31 6,26 C6,24 12,14 12,14 C12,14 13.89,12.1 14,10.5 " +
                "C13.27,9.506 13.5,8.5 13.5,7.5 C14.5,6.5 16.5,10 16.5,10 L18.5,10 " +
                "C18.5,10 19.28,8.008 21,7 C22,7 22,10 22,10"
        )
    }
    val knightManeAccent by lazy {
        parse(
            "M24.55,10.4 L24.1,11.85 L24.6,12 C27.75,13 30.25,14.49 32.5,18.75 " +
                "C34.75,23.01 35.75,29.06 35.25,39 L35.2,39.5 L37.45,39.5 L37.5,39 " +
                "C38,28.94 36.62,22.15 34.25,17.66 C31.88,13.17 28.46,11.02 25.06,10.5 " +
                "L24.55,10.4 Z"
        )
    }
    val knightNostril by lazy {
        parse("M9.5,25.5 A0.5,0.5 0 1,1 8.5,25.5 A0.5,0.5 0 1,1 9.5,25.5 Z")
    }
    val knightEye by lazy {
        parse("M14.933,15.75 A0.5,1.5 30 1,1 14.067,15.25 A0.5,1.5 30 1,1 14.933,15.75 Z")
    }

    // Bishop
    val bishopBaseRibbon by lazy {
        parse(
            "M9,36 C12.39,35.03 19.11,36.43 22.5,34 C25.89,36.43 32.61,35.03 36,36 " +
                "C36,36 37.65,36.54 39,38 C38.32,38.97 37.35,38.99 36,38.5 " +
                "C32.61,37.53 25.89,38.96 22.5,37.5 C19.11,38.96 12.39,37.53 9,38.5 " +
                "C7.646,38.99 6.677,38.97 6,38 C7.354,36.06 9,36 9,36 Z"
        )
    }
    val bishopCollar by lazy {
        parse("M15,32 C17.5,34.5 27.5,34.5 30,32 C30.5,30.5 30,30 30,30 C30,27.5 27.5,26 27.5,26 C33,24.5 33.5,14.5 22.5,10.5 C11.5,14.5 12,24.5 17.5,26 C17.5,26 15,27.5 15,30 C15,30 14.5,30.5 15,32 Z")
    }
    val bishopFinial by lazy {
        parse("M25,8 A2.5,2.5 0 1,1 20,8 A2.5,2.5 0 1,1 25,8 Z")
    }
    val bishopDetails by lazy {
        parse("M17.5,26 L27.5,26 M15,30 L30,30 M22.5,15.5 L22.5,20.5 M20,18 L25,18")
    }

    // Queen
    val queenBody by lazy {
        parse(
            "M9,26 C17.5,24.5 30,24.5 36,26 L38.5,13.5 L31,25 L30.7,10.9 L25.5,24.5 " +
                "L22.5,10 L19.5,24.5 L14.3,10.9 L14,25 L6.5,13.5 L9,26 Z"
        )
    }
    val queenBase by lazy {
        parse(
            "M9,26 C9,28 10.5,28 11.5,30 C12.5,31.5 12.5,31 12,33.5 " +
                "C10.5,34.5 10.5,36 10.5,36 C9,37.5 11,38.5 11,38.5 " +
                "C17.5,39.5 27.5,39.5 34,38.5 C34,38.5 35.5,37.5 34,36 " +
                "C34,36 34.5,34.5 33,33.5 C32.5,31 32.5,31.5 33.5,30 " +
                "C34.5,28 36,28 36,26 C27.5,24.5 17.5,24.5 9,26 Z"
        )
    }
    val queenDetails by lazy {
        parse(
            "M11.5,30 C15,29 30,29 33.5,30 M12,33.5 C18,32.5 27,32.5 33,33.5 " +
                "M10.5,36 C17,35 28,35 34,36"
        )
    }
    val queenCrownTips = listOf(
        Offset(6f, 12f),
        Offset(14f, 9f),
        Offset(22.5f, 8f),
        Offset(31f, 9f),
        Offset(39f, 12f),
    )

    // King
    val kingCross by lazy {
        parse("M22.5,11.63 L22.5,6 M20,8 L25,8")
    }
    val kingCrown by lazy {
        parse(
            "M22.5,25 C22.5,25 27,17.5 25.5,14.5 C25.5,14.5 24.5,12 22.5,12 " +
                "C20.5,12 19.5,14.5 19.5,14.5 C18,17.5 22.5,25 22.5,25"
        )
    }
    val kingBody by lazy {
        parse(
            "M11.5,37 C17,40.5 27,40.5 32.5,37 L32.5,30 C32.5,30 41.5,25.5 38.5,19.5 " +
                "C34.5,13 25,16 22.5,23.5 L22.5,27 L22.5,23.5 C19,16 9.5,13 6.5,19.5 " +
                "C3.5,25.5 11.5,29.5 11.5,29.5 L11.5,37 Z"
        )
    }
    val kingDetails by lazy {
        parse(
            "M11.5,30 C17,27 27,27 32.5,30 " +
                "M11.5,33.5 C17,30.5 27,30.5 32.5,33.5 " +
                "M11.5,37 C17,34 27,34 32.5,37"
        )
    }
}

@Composable
fun ChessPieceIcon(
    piece: Piece,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        drawChessPiece(piece)
    }
}

fun DrawScope.drawChessPiece(piece: Piece) {
    val canvasMin = size.minDimension
    val scaleFactor = canvasMin / 45f
    val offsetX = (size.width - 45f * scaleFactor) / 2f
    val offsetY = (size.height - 45f * scaleFactor) / 2f

    translate(left = offsetX, top = offsetY) {
        scale(scale = scaleFactor, pivot = Offset.Zero) {
            drawChessPieceIn45Box(this, piece)
        }
    }
}

fun drawChessPieceIn45Box(scope: DrawScope, piece: Piece) = with(scope) {
    val isWhite = piece.color == PieceColor.WHITE
    val fill = if (isWhite) WhitePieceFill else BlackPieceFill
    val strokeColor = if (isWhite) WhitePieceStroke else BlackPieceStroke
    val detailColor = if (isWhite) WhitePieceStroke else BlackPieceDetail

    val strokeStyle = Stroke(
        width = 1.55f,
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
    )
    val detailStroke = Stroke(
        width = 1.35f,
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
    )

    when (piece.type) {
        PieceType.PAWN -> {
            drawPath(PiecePaths.pawnBody, color = fill)
            drawPath(PiecePaths.pawnBody, color = strokeColor, style = strokeStyle)
            if (!isWhite) {
                drawLine(
                    color = detailColor.copy(alpha = 0.7f),
                    start = Offset(17.5f, 25.5f),
                    end = Offset(27.5f, 25.5f),
                    strokeWidth = 1.1f,
                    cap = StrokeCap.Round,
                )
            }
        }

        PieceType.ROOK -> {
            drawPath(PiecePaths.rookBase, color = fill)
            drawPath(PiecePaths.rookLowerPlinth, color = fill)
            drawPath(PiecePaths.rookTurret, color = fill)
            drawPath(PiecePaths.rookNeck, color = fill)
            drawPath(PiecePaths.rookShaft, color = fill)
            drawPath(PiecePaths.rookCollar, color = fill)

            drawPath(PiecePaths.rookBase, color = strokeColor, style = strokeStyle)
            drawPath(PiecePaths.rookLowerPlinth, color = strokeColor, style = strokeStyle)
            drawPath(PiecePaths.rookTurret, color = strokeColor, style = strokeStyle)
            drawPath(PiecePaths.rookNeck, color = strokeColor, style = strokeStyle)
            drawPath(PiecePaths.rookShaft, color = strokeColor, style = strokeStyle)
            drawPath(PiecePaths.rookCollar, color = strokeColor, style = strokeStyle)
            drawPath(PiecePaths.rookLines, color = detailColor, style = detailStroke)
        }

        PieceType.KNIGHT -> {
            drawPath(PiecePaths.knightBody, color = fill)
            drawPath(PiecePaths.knightHead, color = fill)
            drawPath(PiecePaths.knightBody, color = strokeColor, style = strokeStyle)
            drawPath(PiecePaths.knightHead, color = strokeColor, style = strokeStyle)

            drawPath(PiecePaths.knightNostril, color = detailColor)
            drawPath(PiecePaths.knightEye, color = detailColor)
            if (!isWhite) {
                drawPath(
                    PiecePaths.knightManeAccent,
                    color = BlackPieceDetail.copy(alpha = 0.85f),
                )
            }
        }

        PieceType.BISHOP -> {
            drawPath(PiecePaths.bishopBaseRibbon, color = fill)
            drawPath(PiecePaths.bishopCollar, color = fill)
            drawPath(PiecePaths.bishopFinial, color = fill)

            drawPath(PiecePaths.bishopBaseRibbon, color = strokeColor, style = strokeStyle)
            drawPath(PiecePaths.bishopCollar, color = strokeColor, style = strokeStyle)
            drawPath(PiecePaths.bishopFinial, color = strokeColor, style = strokeStyle)
            drawPath(PiecePaths.bishopDetails, color = detailColor, style = detailStroke)
        }

        PieceType.QUEEN -> {
            for (tip in PiecePaths.queenCrownTips) {
                drawCircle(color = fill, radius = 2.0f, center = tip)
                drawCircle(color = strokeColor, radius = 2.0f, center = tip, style = strokeStyle)
            }
            drawPath(PiecePaths.queenBody, color = fill)
            drawPath(PiecePaths.queenBase, color = fill)
            drawPath(PiecePaths.queenBody, color = strokeColor, style = strokeStyle)
            drawPath(PiecePaths.queenBase, color = strokeColor, style = strokeStyle)
            drawPath(PiecePaths.queenDetails, color = detailColor, style = detailStroke)
        }

        PieceType.KING -> {
            drawPath(PiecePaths.kingCross, color = strokeColor, style = strokeStyle)
            if (!isWhite) {
                drawPath(
                    PiecePaths.kingCross,
                    color = detailColor,
                    style = Stroke(width = 1.2f, cap = StrokeCap.Round),
                )
            }
            drawPath(PiecePaths.kingCrown, color = fill)
            drawPath(PiecePaths.kingCrown, color = strokeColor, style = strokeStyle)
            drawPath(PiecePaths.kingBody, color = fill)
            drawPath(PiecePaths.kingBody, color = strokeColor, style = strokeStyle)
            drawPath(PiecePaths.kingDetails, color = detailColor, style = detailStroke)
        }
    }
}
