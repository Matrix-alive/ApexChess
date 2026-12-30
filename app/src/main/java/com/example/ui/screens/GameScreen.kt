package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Handshake
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.engine.Piece
import com.example.engine.PieceColor
import com.example.engine.PieceType
import com.example.engine.Square
import com.example.engine.ai.GameMode
import com.example.ui.components.ChessBoard
import com.example.ui.pieces.ChessPieceIcon
import com.example.ui.state.ChessUiState
import com.example.ui.state.GameDialog
import com.example.ui.theme.BlackPieceFill
import com.example.ui.theme.BlackPieceStroke
import com.example.ui.theme.BrassAccent
import com.example.ui.theme.WhitePieceFill
import com.example.ui.theme.WhitePieceStroke

@Composable
fun GameScreen(
    uiState: ChessUiState,
    onBackHome: () -> Unit,
    onSquareTapped: (Square) -> Unit,
    onPieceDragStart: (Square) -> Boolean,
    onPieceDragEnd: (Square, Square?) -> Unit,
    onFlipBoard: () -> Unit,
    onUndo: () -> Unit,
    onRequestNewGame: () -> Unit,
    onConfirmNewGame: () -> Unit,
    onRequestDraw: () -> Unit,
    onConfirmDraw: () -> Unit,
    onRequestResign: () -> Unit,
    onConfirmResign: () -> Unit,
    onOpenHistory: () -> Unit,
    onDismissDialog: () -> Unit,
    onConfirmPromotion: (PieceType) -> Unit,
    onCancelPromotion: () -> Unit,
    onRematch: () -> Unit,
    onDismissGameOver: () -> Unit,
    onToggleSound: () -> Unit,
    onAnimationFinished: (Long) -> Unit,
    onConsumeHaptic: () -> Unit,
    onDismissEngineNotice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(uiState.pendingHaptic?.id) {
        val pulse = uiState.pendingHaptic ?: return@LaunchedEffect
        haptic.performHapticFeedback(
            if (pulse.firm) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove
        )
        onConsumeHaptic()
    }
    val topColor = if (uiState.isBoardFlipped) PieceColor.WHITE else PieceColor.BLACK
    val bottomColor = topColor.opposite()

    val activeColor = uiState.boardState.activeColor
    val vsAiMode = uiState.gameMode as? GameMode.VsAi
    val topIsAi = vsAiMode != null && topColor != vsAiMode.playerColor
    val bottomIsAi = vsAiMode != null && bottomColor != vsAiMode.playerColor

    val headerTitle = if (vsAiMode != null) {
        "vs ${vsAiMode.bot.name} (${vsAiMode.bot.eloLabel})"
    } else {
        stringResource(R.string.mode_local_2p)
    }

    val lastMoveSan = uiState.history.lastOrNull()?.let { record ->
        val prefix = if (record.movedColor == PieceColor.WHITE) {
            "${record.moveNumber}."
        } else {
            "${record.moveNumber}..."
        }
        "$prefix ${record.san}"
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        modifier = modifier.fillMaxSize(),
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .statusBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Minimal Top App Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBackHome,
                    modifier = Modifier.testTag("back_home_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = headerTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (lastMoveSan != null) {
                        Text(
                            text = "Last: $lastMoveSan",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Sound mute/unmute toggle (>=48dp touch target)
                IconButton(
                    onClick = onToggleSound,
                    modifier = Modifier.testTag("sound_toggle_button"),
                ) {
                    Icon(
                        imageVector = if (uiState.isSoundEnabled) {
                            Icons.AutoMirrored.Rounded.VolumeUp
                        } else {
                            Icons.AutoMirrored.Rounded.VolumeOff
                        },
                        contentDescription = stringResource(
                            if (uiState.isSoundEnabled) R.string.action_sound_on
                            else R.string.action_sound_off
                        ),
                        tint = if (uiState.isSoundEnabled) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.error.copy(alpha = 0.85f)
                        },
                    )
                }

                // Move history chip button
                Surface(
                    onClick = onOpenHistory,
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .testTag("history_button"),
                ) {
                    Row(
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = stringResource(R.string.action_moves),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = if (uiState.history.isEmpty()) {
                                stringResource(R.string.action_moves)
                            } else {
                                "${(uiState.history.size + 1) / 2}"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            // Center Play Area (Top Player Bar + Board + Bottom Player Bar)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                uiState.engineNotice?.let { notice ->
                    EngineNoticeBanner(
                        message = notice,
                        onDismiss = onDismissEngineNotice,
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                }

                PlayerBar(
                    color = topColor,
                    displayName = when {
                        topIsAi -> vsAiMode.bot.name
                        vsAiMode != null -> "${stringResource(R.string.label_you)} (${
                            stringResource(
                                if (topColor == PieceColor.WHITE) R.string.player_white
                                else R.string.player_black
                            )
                        })"
                        else -> stringResource(
                            if (topColor == PieceColor.WHITE) R.string.player_white
                            else R.string.player_black
                        )
                    },
                    badgeText = if (topIsAi) vsAiMode.bot.eloLabel else null,
                    isActive = !uiState.result.isGameOver && activeColor == topColor,
                    isThinking = topIsAi && uiState.isAiThinking,
                    isInCheck = !uiState.result.isGameOver &&
                        uiState.isInCheck &&
                        activeColor == topColor,
                    capturedPieces = if (topColor == PieceColor.WHITE) {
                        uiState.material.capturedByWhite
                    } else {
                        uiState.material.capturedByBlack
                    },
                    materialAdvantage = if (topColor == PieceColor.WHITE) {
                        uiState.material.advantage.coerceAtLeast(0)
                    } else {
                        (-uiState.material.advantage).coerceAtLeast(0)
                    },
                    modifier = Modifier.testTag("player_bar_top"),
                )

                Spacer(modifier = Modifier.height(10.dp))

                ChessBoard(
                    boardState = uiState.boardState,
                    selectedSquare = uiState.selectedSquare,
                    legalTargets = uiState.legalTargets,
                    lastMove = uiState.lastMove,
                    checkedKingSquare = uiState.checkedKingSquare,
                    isFlipped = uiState.isBoardFlipped,
                    isInteractionEnabled = !uiState.result.isGameOver &&
                        !uiState.isAiTurn &&
                        !uiState.isAiThinking &&
                        uiState.activeAnimation == null,
                    activeAnimation = uiState.activeAnimation,
                    onAnimationFinished = onAnimationFinished,
                    onSquareTapped = onSquareTapped,
                    onPieceDragStart = onPieceDragStart,
                    onPieceDragEnd = onPieceDragEnd,
                )

                Spacer(modifier = Modifier.height(10.dp))

                PlayerBar(
                    color = bottomColor,
                    displayName = when {
                        bottomIsAi -> vsAiMode.bot.name
                        vsAiMode != null -> "${stringResource(R.string.label_you)} (${
                            stringResource(
                                if (bottomColor == PieceColor.WHITE) R.string.player_white
                                else R.string.player_black
                            )
                        })"
                        else -> stringResource(
                            if (bottomColor == PieceColor.WHITE) R.string.player_white
                            else R.string.player_black
                        )
                    },
                    badgeText = if (bottomIsAi) vsAiMode.bot.eloLabel else null,
                    isActive = !uiState.result.isGameOver && activeColor == bottomColor,
                    isThinking = bottomIsAi && uiState.isAiThinking,
                    isInCheck = !uiState.result.isGameOver &&
                        uiState.isInCheck &&
                        activeColor == bottomColor,
                    capturedPieces = if (bottomColor == PieceColor.WHITE) {
                        uiState.material.capturedByWhite
                    } else {
                        uiState.material.capturedByBlack
                    },
                    materialAdvantage = if (bottomColor == PieceColor.WHITE) {
                        uiState.material.advantage.coerceAtLeast(0)
                    } else {
                        (-uiState.material.advantage).coerceAtLeast(0)
                    },
                    modifier = Modifier.testTag("player_bar_bottom"),
                )
            }

            // Bottom In-Game Toolbar
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 6.dp, vertical = 6.dp)
                        .widthIn(max = 600.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ToolbarAction(
                        icon = Icons.Rounded.Add,
                        label = stringResource(R.string.action_new_game),
                        enabled = true,
                        onClick = onRequestNewGame,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("new_game_button"),
                    )
                    ToolbarAction(
                        icon = Icons.Rounded.SwapVert,
                        label = stringResource(R.string.action_flip),
                        enabled = true,
                        onClick = onFlipBoard,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("flip_board_button"),
                    )
                    ToolbarAction(
                        icon = Icons.AutoMirrored.Rounded.Undo,
                        label = stringResource(R.string.action_undo),
                        enabled = uiState.canUndo,
                        onClick = onUndo,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("undo_button"),
                    )
                    ToolbarAction(
                        icon = Icons.Rounded.Handshake,
                        label = stringResource(R.string.action_draw),
                        enabled = !uiState.result.isGameOver,
                        onClick = onRequestDraw,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("draw_button"),
                    )
                    ToolbarAction(
                        icon = Icons.Rounded.Flag,
                        label = stringResource(R.string.action_resign),
                        enabled = !uiState.result.isGameOver,
                        isDestructive = true,
                        onClick = onRequestResign,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("resign_button"),
                    )
                }
            }
        }
    }

    // Promotion Picker Modal
    uiState.pendingPromotion?.let { pending ->
        PromotionDialog(
            color = pending.color,
            onSelect = onConfirmPromotion,
            onDismiss = onCancelPromotion,
        )
    }

    // Confirmation & History Dialogs
    when (uiState.activeDialog) {
        GameDialog.RESIGN_CONFIRM -> {
            val resigningColor = vsAiMode?.playerColor ?: activeColor
            val resigningName = if (resigningColor == PieceColor.WHITE) {
                stringResource(R.string.player_white)
            } else {
                stringResource(R.string.player_black)
            }
            val winnerName = if (vsAiMode != null) {
                vsAiMode.bot.name
            } else if (resigningColor == PieceColor.WHITE) {
                stringResource(R.string.player_black)
            } else {
                stringResource(R.string.player_white)
            }
            ConfirmActionDialog(
                title = stringResource(R.string.dialog_resign_title),
                message = stringResource(R.string.dialog_resign_message, resigningName, winnerName),
                confirmText = stringResource(R.string.action_resign),
                isDestructive = true,
                onConfirm = onConfirmResign,
                onDismiss = onDismissDialog,
            )
        }

        GameDialog.DRAW_CONFIRM -> ConfirmActionDialog(
            title = stringResource(R.string.dialog_draw_title),
            message = stringResource(R.string.dialog_draw_message),
            confirmText = stringResource(R.string.action_agree_draw),
            isDestructive = false,
            onConfirm = onConfirmDraw,
            onDismiss = onDismissDialog,
        )

        GameDialog.NEW_GAME_CONFIRM -> ConfirmActionDialog(
            title = stringResource(R.string.dialog_new_game_title),
            message = stringResource(R.string.dialog_new_game_message),
            confirmText = stringResource(R.string.action_new_game),
            isDestructive = false,
            onConfirm = onConfirmNewGame,
            onDismiss = onDismissDialog,
        )

        GameDialog.MOVE_HISTORY -> MoveHistorySheet(
            history = uiState.history,
            onDismiss = onDismissDialog,
        )

        GameDialog.NONE -> Unit
    }

    // Game Over Modal
    if (uiState.result.isGameOver && !uiState.gameOverDismissed) {
        GameOverDialog(
            result = uiState.result,
            moveCount = (uiState.history.size + 1) / 2,
            onRematch = onRematch,
            onHome = onBackHome,
            onDismiss = onDismissGameOver,
        )
    }
}

@Composable
private fun PlayerBar(
    color: PieceColor,
    displayName: String,
    badgeText: String?,
    isActive: Boolean,
    isThinking: Boolean,
    isInCheck: Boolean,
    capturedPieces: List<PieceType>,
    materialAdvantage: Int,
    modifier: Modifier = Modifier,
) {
    val borderColor = when {
        isInCheck -> MaterialTheme.colorScheme.error.copy(alpha = 0.85f)
        isActive || isThinking -> MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    val containerColor = when {
        isInCheck -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
        isActive || isThinking -> MaterialTheme.colorScheme.surfaceVariant
        else -> MaterialTheme.colorScheme.surface
    }

    val capturedColor = color.opposite()

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Piece color swatch indicator
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (color == PieceColor.WHITE) WhitePieceFill else BlackPieceFill
                    )
                    .border(
                        width = 1.dp,
                        color = if (color == PieceColor.WHITE) WhitePieceStroke.copy(alpha = 0.25f)
                        else BlackPieceStroke,
                        shape = RoundedCornerShape(10.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                ChessPieceIcon(
                    piece = Piece(PieceType.KING, color),
                    modifier = Modifier.size(24.dp),
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    if (badgeText != null) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }

                    if (isInCheck) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.error,
                        ) {
                            Text(
                                text = stringResource(R.string.status_in_check).uppercase(),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                color = MaterialTheme.colorScheme.onError,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    } else if (isThinking) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.testTag("ai_thinking_indicator"),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(11.dp),
                                strokeWidth = 1.6.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = stringResource(R.string.status_thinking),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    } else if (isActive) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                            Text(
                                text = stringResource(R.string.status_to_move),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(3.dp))

                // Captured pieces tray + material advantage (+1, +3, etc.)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(18.dp)
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    capturedPieces.forEach { pieceType ->
                        ChessPieceIcon(
                            piece = Piece(pieceType, capturedColor),
                            modifier = Modifier
                                .size(16.dp)
                                .padding(end = 1.dp),
                        )
                    }
                    if (materialAdvantage > 0) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "+$materialAdvantage",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                            ),
                            color = BrassAccent,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolbarAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    isDestructive: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        isDestructive -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface
    }

    Box(
        modifier = modifier
            .height(56.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.55f),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(21.dp),
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                ),
                color = if (isDestructive && enabled) {
                    MaterialTheme.colorScheme.error
                } else {
                    Color.Unspecified.takeIf { !enabled } ?: MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
            )
        }
    }
}
