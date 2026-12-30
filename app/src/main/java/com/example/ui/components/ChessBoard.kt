package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.BoardState
import com.example.engine.Move
import com.example.engine.Piece
import com.example.engine.PieceType
import com.example.engine.Square
import com.example.ui.pieces.drawChessPieceIn45Box
import com.example.ui.state.MoveAnimationSpec
import com.example.ui.theme.BoardDarkSquare
import com.example.ui.theme.BoardFrame
import com.example.ui.theme.BoardFrameBorder
import com.example.ui.theme.BoardLightSquare
import com.example.ui.theme.HighlightCaptureRing
import com.example.ui.theme.HighlightCheckCenter
import com.example.ui.theme.HighlightCheckEdge
import com.example.ui.theme.HighlightLastMoveDark
import com.example.ui.theme.HighlightLastMoveLight
import com.example.ui.theme.HighlightLegalDot
import com.example.ui.theme.HighlightSelectedDark
import com.example.ui.theme.HighlightSelectedLight
import kotlin.math.floor

private val SlideEasing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)
private const val SLIDE_DURATION_MS = 195

/**
 * High-performance single-Canvas 8x8 chessboard supporting:
 * - Smooth 60fps piece slide animations (normal, captures, castling King+Rook simultaneously, undo)
 * - Captured piece staying visible underneath until the moving piece lands
 * - Tap-to-select/move and lag-free drag-and-drop
 * - Subtle haptics on selection
 */
@Composable
fun ChessBoard(
    boardState: BoardState,
    selectedSquare: Square?,
    legalTargets: Set<Square>,
    lastMove: Move?,
    checkedKingSquare: Square?,
    isFlipped: Boolean,
    isInteractionEnabled: Boolean = true,
    activeAnimation: MoveAnimationSpec? = null,
    onAnimationFinished: (Long) -> Unit = {},
    onSquareTapped: (Square) -> Unit,
    onPieceDragStart: (Square) -> Boolean,
    onPieceDragEnd: (from: Square, to: Square?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentFlipped by rememberUpdatedState(isFlipped)
    val currentEnabled by rememberUpdatedState(isInteractionEnabled)
    val currentOnTap by rememberUpdatedState(onSquareTapped)
    val currentOnDragStart by rememberUpdatedState(onPieceDragStart)
    val currentOnDragEnd by rememberUpdatedState(onPieceDragEnd)
    val currentOnAnimFinished by rememberUpdatedState(onAnimationFinished)

    val haptic = LocalHapticFeedback.current

    var draggingSquare by remember { mutableStateOf<Square?>(null) }
    var draggingPiece by remember { mutableStateOf<Piece?>(null) }
    var dragOffset by remember { mutableStateOf<Offset?>(null) }
    var hoveredSquare by remember { mutableStateOf<Square?>(null) }

    val animProgress = remember { Animatable(1f) }
    LaunchedEffect(activeAnimation?.id) {
        val anim = activeAnimation ?: return@LaunchedEffect
        animProgress.snapTo(0f)
        animProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = SLIDE_DURATION_MS,
                easing = SlideEasing,
            ),
        )
        currentOnAnimFinished(anim.id)
    }

    val density = LocalDensity.current
    val coordPaint = remember(density) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = with(density) { 10.sp.toPx() }
            typeface = android.graphics.Typeface.create(
                android.graphics.Typeface.MONOSPACE,
                android.graphics.Typeface.BOLD,
            )
        }
    }

    val animatingDestinations = remember(activeAnimation) {
        activeAnimation?.pieces?.map { it.to }?.toSet() ?: emptySet()
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(14.dp))
            .background(BoardFrame)
            .border(1.5.dp, BoardFrameBorder, RoundedCornerShape(14.dp))
            .padding(5.dp)
            .semantics { contentDescription = "Chess board" }
            .testTag("chess_board"),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(9.dp)),
        ) {
            val boardSizePx = with(density) { maxWidth.toPx() }
            val squareSizePx = boardSizePx / 8f

            fun offsetToSquare(offset: Offset): Square? {
                if (squareSizePx <= 0f) return null
                val visualCol = floor(offset.x / squareSizePx).toInt()
                val visualRow = floor(offset.y / squareSizePx).toInt()
                if (visualRow !in 0..7 || visualCol !in 0..7) return null
                val boardRow = if (currentFlipped) 7 - visualRow else visualRow
                val boardCol = if (currentFlipped) 7 - visualCol else visualCol
                return Square(boardRow, boardCol)
            }

            val activeBoardState by rememberUpdatedState(boardState)
            val currentSelected by rememberUpdatedState(selectedSquare)

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(squareSizePx) {
                        detectTapGestures { tapOffset ->
                            if (!currentEnabled) return@detectTapGestures
                            val sq = offsetToSquare(tapOffset) ?: return@detectTapGestures
                            val piece = activeBoardState.pieceAt(sq)
                            val wasSelecting = piece != null &&
                                piece.color == activeBoardState.activeColor &&
                                currentSelected != sq
                            currentOnTap(sq)
                            if (wasSelecting) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    }
                    .pointerInput(squareSizePx) {
                        detectDragGestures(
                            onDragStart = { startOffset ->
                                if (!currentEnabled) return@detectDragGestures
                                val square = offsetToSquare(startOffset) ?: return@detectDragGestures
                                val piece = activeBoardState.pieceAt(square) ?: return@detectDragGestures
                                if (currentOnDragStart(square)) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    draggingSquare = square
                                    draggingPiece = piece
                                    dragOffset = startOffset
                                    hoveredSquare = square
                                }
                            },
                            onDrag = { change, _ ->
                                if (draggingSquare != null) {
                                    change.consume()
                                    dragOffset = change.position
                                    hoveredSquare = offsetToSquare(change.position)
                                }
                            },
                            onDragEnd = {
                                val from = draggingSquare
                                val to = hoveredSquare
                                draggingSquare = null
                                draggingPiece = null
                                dragOffset = null
                                hoveredSquare = null
                                if (from != null) {
                                    currentOnDragEnd(from, to)
                                }
                            },
                            onDragCancel = {
                                draggingSquare = null
                                draggingPiece = null
                                dragOffset = null
                                hoveredSquare = null
                            },
                        )
                    },
            ) {
                val cell = size.width / 8f
                val coordInset = cell * 0.1f

                // 1. Draw squares, last-move, selected, and check highlights
                for (visualRow in 0..7) {
                    for (visualCol in 0..7) {
                        val boardRow = if (isFlipped) 7 - visualRow else visualRow
                        val boardCol = if (isFlipped) 7 - visualCol else visualCol
                        val square = Square(boardRow, boardCol)
                        val isLight = square.isLight
                        val topLeft = Offset(visualCol * cell, visualRow * cell)
                        val cellSize = Size(cell, cell)

                        val isSelected = square == selectedSquare
                        val isLastMove = square == lastMove?.from || square == lastMove?.to
                        val squareColor = when {
                            isSelected && isLight -> HighlightSelectedLight
                            isSelected -> HighlightSelectedDark
                            isLastMove && isLight -> HighlightLastMoveLight
                            isLastMove -> HighlightLastMoveDark
                            isLight -> BoardLightSquare
                            else -> BoardDarkSquare
                        }
                        drawRect(color = squareColor, topLeft = topLeft, size = cellSize)

                        // Crimson radial glow when this square holds a king in check
                        if (square == checkedKingSquare) {
                            val center = Offset(topLeft.x + cell / 2f, topLeft.y + cell / 2f)
                            drawRect(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        HighlightCheckCenter.copy(alpha = 0.92f),
                                        HighlightCheckCenter.copy(alpha = 0.45f),
                                        HighlightCheckEdge,
                                    ),
                                    center = center,
                                    radius = cell * 0.62f,
                                ),
                                topLeft = topLeft,
                                size = cellSize,
                            )
                        }

                        // Highlight drop destination when dragging over a legal square
                        if (draggingSquare != null && square == hoveredSquare && square in legalTargets) {
                            drawRect(
                                color = Color.White.copy(alpha = 0.35f),
                                topLeft = topLeft,
                                size = cellSize,
                                style = Stroke(width = cell * 0.08f),
                            )
                        }

                        // 2. Corner coordinate labels (rank on left file, file on bottom rank)
                        val coordColor = if (isLight) BoardDarkSquare else BoardLightSquare
                        if (visualCol == 0) {
                            coordPaint.color = coordColor.copy(alpha = 0.9f).toArgb()
                            coordPaint.textAlign = android.graphics.Paint.Align.LEFT
                            drawContext.canvas.nativeCanvas.drawText(
                                square.rankChar.toString(),
                                topLeft.x + coordInset,
                                topLeft.y + coordPaint.textSize + coordInset * 0.5f,
                                coordPaint,
                            )
                        }
                        if (visualRow == 7) {
                            coordPaint.color = coordColor.copy(alpha = 0.9f).toArgb()
                            coordPaint.textAlign = android.graphics.Paint.Align.RIGHT
                            drawContext.canvas.nativeCanvas.drawText(
                                square.fileChar.toString(),
                                topLeft.x + cell - coordInset,
                                topLeft.y + cell - coordInset * 0.7f,
                                coordPaint,
                            )
                        }
                    }
                }

                // 3. Draw stationary pieces (hiding dragged piece & animating destination squares)
                val pieceInset = cell * 0.05f
                val pieceDrawSize = cell - pieceInset * 2f
                val anim = activeAnimation
                val progress = animProgress.value

                for (visualRow in 0..7) {
                    for (visualCol in 0..7) {
                        val boardRow = if (isFlipped) 7 - visualRow else visualRow
                        val boardCol = if (isFlipped) 7 - visualCol else visualCol
                        val square = Square(boardRow, boardCol)
                        if (square == draggingSquare) continue
                        if (anim != null && square in animatingDestinations) continue

                        val piece = boardState.pieceAt(square) ?: continue
                        translate(
                            left = visualCol * cell + pieceInset,
                            top = visualRow * cell + pieceInset,
                        ) {
                            drawScopedPiece(piece, pieceDrawSize)
                        }
                    }
                }

                // 3b. Draw captured piece underneath during slide animation
                if (anim != null && anim.capturedPiece != null && anim.capturedSquare != null) {
                    val vRow = if (isFlipped) 7 - anim.capturedSquare.row else anim.capturedSquare.row
                    val vCol = if (isFlipped) 7 - anim.capturedSquare.col else anim.capturedSquare.col
                    translate(
                        left = vCol * cell + pieceInset,
                        top = vRow * cell + pieceInset,
                    ) {
                        drawScopedPiece(anim.capturedPiece, pieceDrawSize)
                    }
                }

                // 4. Draw legal move dots & capture rings
                for (target in legalTargets) {
                    val visualRow = if (isFlipped) 7 - target.row else target.row
                    val visualCol = if (isFlipped) 7 - target.col else target.col
                    val center = Offset(
                        visualCol * cell + cell / 2f,
                        visualRow * cell + cell / 2f,
                    )
                    val isEnPassantCapture = boardState.enPassantTarget == target &&
                        selectedSquare != null &&
                        boardState.pieceAt(selectedSquare)?.type == PieceType.PAWN
                    val isCapture = boardState.pieceAt(target) != null || isEnPassantCapture

                    if (isCapture) {
                        drawCircle(
                            color = HighlightCaptureRing,
                            radius = cell * 0.43f,
                            center = center,
                            style = Stroke(width = cell * 0.085f),
                        )
                    } else {
                        drawCircle(
                            color = HighlightLegalDot,
                            radius = cell * 0.145f,
                            center = center,
                        )
                    }
                }

                // 5. Draw animated sliding pieces on overlay layer above everything else
                if (anim != null) {
                    for (item in anim.pieces) {
                        val fromVisualRow = if (isFlipped) 7 - item.from.row else item.from.row
                        val fromVisualCol = if (isFlipped) 7 - item.from.col else item.from.col
                        val toVisualRow = if (isFlipped) 7 - item.to.row else item.to.row
                        val toVisualCol = if (isFlipped) 7 - item.to.col else item.to.col

                        val curCol = fromVisualCol + (toVisualCol - fromVisualCol) * progress
                        val curRow = fromVisualRow + (toVisualRow - fromVisualRow) * progress

                        translate(
                            left = curCol * cell + pieceInset,
                            top = curRow * cell + pieceInset,
                        ) {
                            drawScopedPiece(item.piece, pieceDrawSize)
                        }
                    }
                }

                // 6. Draw dragged piece lifted slightly above finger touch
                val activeDragPiece = draggingPiece
                val activeDragOffset = dragOffset
                if (activeDragPiece != null && activeDragOffset != null) {
                    val liftedSize = cell * 1.18f
                    translate(
                        left = activeDragOffset.x - liftedSize / 2f,
                        top = activeDragOffset.y - liftedSize * 0.62f,
                    ) {
                        drawScopedPiece(activeDragPiece, liftedSize)
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawScopedPiece(
    piece: Piece,
    targetSizePx: Float,
) {
    val scaleFactor = targetSizePx / 45f
    scale(scale = scaleFactor, pivot = Offset.Zero) {
        drawChessPieceIn45Box(this, piece)
    }
}
