package com.example.ui.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.audio.ChessSoundEvent
import com.example.audio.ChessSoundManager
import com.example.engine.BoardState
import com.example.engine.GameEngine
import com.example.engine.GameResult
import com.example.engine.MaterialSummary
import com.example.engine.Move
import com.example.engine.MoveRecord
import com.example.engine.Piece
import com.example.engine.PieceColor
import com.example.engine.PieceType
import com.example.engine.Square
import com.example.engine.ai.AiEngine
import com.example.engine.ai.AiEngineBackend
import com.example.engine.ai.AlphaBetaAiEngine
import com.example.engine.ai.BotLevel
import com.example.engine.ai.DiscoveredEngine
import com.example.engine.ai.GameMode
import com.example.engine.ai.HybridAiEngine
import com.example.engine.ai.OexEngineManager
import com.example.engine.ai.SideChoice
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.random.Random

enum class AppScreen {
    HOME,
    BOT_PICKER,
    GAME,
}

enum class GameDialog {
    NONE,
    RESIGN_CONFIRM,
    DRAW_CONFIRM,
    NEW_GAME_CONFIRM,
    MOVE_HISTORY,
}

data class PendingPromotion(
    val from: Square,
    val to: Square,
    val color: PieceColor,
    val viaDrag: Boolean = false,
)

data class AnimatedPieceMove(
    val piece: Piece,
    val from: Square,
    val to: Square,
)

data class MoveAnimationSpec(
    val id: Long,
    val pieces: List<AnimatedPieceMove>,
    val capturedPiece: Piece? = null,
    val capturedSquare: Square? = null,
    val soundEvent: ChessSoundEvent,
    val isCapture: Boolean = false,
    val isCheck: Boolean = false,
)

data class HapticPulseEvent(
    val id: Long,
    val firm: Boolean,
)

data class ChessUiState(
    val screen: AppScreen = AppScreen.HOME,
    val gameMode: GameMode = GameMode.LocalTwoPlayer,
    val selectedBot: BotLevel = BotLevel.CLUB_PLAYER,
    val selectedSide: SideChoice = SideChoice.WHITE,
    val engineBackend: AiEngineBackend = AiEngineBackend.BUILTIN,
    val availableEngines: List<DiscoveredEngine> = listOf(DiscoveredEngine.BUILT_IN),
    val selectedEngine: DiscoveredEngine = DiscoveredEngine.BUILT_IN,
    val isScanningEngines: Boolean = false,
    val isEnginePickerOpen: Boolean = false,
    val engineNotice: String? = null,
    val oexDebugStatus: String? = null,
    val boardState: BoardState = BoardState.initial(),
    val selectedSquare: Square? = null,
    val legalTargets: Set<Square> = emptySet(),
    val lastMove: Move? = null,
    val checkedKingSquare: Square? = null,
    val isInCheck: Boolean = false,
    val history: List<MoveRecord> = emptyList(),
    val material: MaterialSummary = MaterialSummary(emptyList(), emptyList(), 0),
    val result: GameResult = GameResult.Ongoing,
    val isBoardFlipped: Boolean = false,
    val canUndo: Boolean = false,
    val isAiThinking: Boolean = false,
    val isSoundEnabled: Boolean = true,
    val activeAnimation: MoveAnimationSpec? = null,
    val pendingHaptic: HapticPulseEvent? = null,
    val pendingPromotion: PendingPromotion? = null,
    val activeDialog: GameDialog = GameDialog.NONE,
    val gameOverDismissed: Boolean = false,
) {
    val isAiTurn: Boolean
        get() = gameMode is GameMode.VsAi &&
            !result.isGameOver &&
            boardState.activeColor != gameMode.playerColor
}

class GameViewModel(
    private val aiEngine: AiEngine = AlphaBetaAiEngine(),
    private val soundManager: ChessSoundManager = ChessSoundManager(),
    private val oexEngineManager: OexEngineManager = OexEngineManager(context = null),
    private val random: Random = Random.Default,
) : ViewModel() {

    private val engine = GameEngine()
    private var aiJob: Job? = null
    private var scanJob: Job? = null
    private var nextEventId = 1L

    private val _uiState = MutableStateFlow(
        snapshot(
            screen = AppScreen.HOME,
            gameMode = GameMode.LocalTwoPlayer,
            selectedBot = BotLevel.CLUB_PLAYER,
            selectedSide = SideChoice.WHITE,
            isBoardFlipped = false,
            isAiThinking = false,
            activeAnimation = null,
            prevState = null,
        )
    )
    val uiState: StateFlow<ChessUiState> = _uiState.asStateFlow()

    init {
        (aiEngine as? HybridAiEngine)?.onFallback = { reason ->
            fallbackToBuiltIn(reason)
        }
    }

    fun toggleSound() {
        val enabled = soundManager.toggleSound()
        _uiState.update { it.copy(isSoundEnabled = enabled) }
    }

    fun openBotPicker() {
        cancelAiJob()
        _uiState.update {
            it.copy(
                screen = AppScreen.BOT_PICKER,
                engineBackend = aiEngine.detectBackend(),
                isAiThinking = false,
                activeAnimation = null,
            )
        }
        refreshOexEngines(restoreSelection = true)
    }

    fun openEnginePickerSheet() {
        _uiState.update { it.copy(isEnginePickerOpen = true) }
        refreshOexEngines(restoreSelection = false)
    }

    fun closeEnginePickerSheet() {
        _uiState.update { it.copy(isEnginePickerOpen = false) }
    }

    fun dismissEngineNotice() {
        _uiState.update { it.copy(engineNotice = null) }
    }

    fun refreshOexEngines(restoreSelection: Boolean = false) {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _uiState.update { it.copy(isScanningEngines = true) }
            val scanResult = oexEngineManager.discoverEnginesWithDebug()
            val discovered = scanResult.engines
            val debugStatus = scanResult.debugSummary
            val savedId = oexEngineManager.loadSelectedEngineId()
            val currentSelectedId = if (restoreSelection) savedId else _uiState.value.selectedEngine.id
            val matched = discovered.firstOrNull { it.id == currentSelectedId }

            if (matched != null && !matched.isBuiltIn && restoreSelection) {
                _uiState.update { it.copy(oexDebugStatus = debugStatus) }
                applyEngineSelection(matched, discovered, closeSheet = false)
            } else {
                _uiState.update {
                    it.copy(
                        availableEngines = discovered,
                        selectedEngine = matched ?: DiscoveredEngine.BUILT_IN,
                        engineBackend = if (matched?.isBuiltIn == false) {
                            aiEngine.detectBackend()
                        } else {
                            AiEngineBackend.BUILTIN
                        },
                        isScanningEngines = false,
                        oexDebugStatus = debugStatus,
                    )
                }
            }
        }
    }

    fun selectEngine(engine: DiscoveredEngine) {
        val list = _uiState.value.availableEngines
        if (engine.isBuiltIn) {
            oexEngineManager.saveSelectedEngineId(DiscoveredEngine.BUILTIN_ID)
            (aiEngine as? HybridAiEngine)?.useBuiltInEngine()
            _uiState.update {
                it.copy(
                    selectedEngine = DiscoveredEngine.BUILT_IN,
                    engineBackend = AiEngineBackend.BUILTIN,
                    isEnginePickerOpen = false,
                    engineNotice = null,
                )
            }
            return
        }

        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _uiState.update { it.copy(isScanningEngines = true) }
            applyEngineSelection(engine, list, closeSheet = true)
        }
    }

    private suspend fun applyEngineSelection(
        selected: DiscoveredEngine,
        discovered: List<DiscoveredEngine>,
        closeSheet: Boolean,
    ) {
        val hybrid = aiEngine as? HybridAiEngine
        if (hybrid == null) {
            fallbackToBuiltIn("External OEX engines are unavailable in this configuration.")
            return
        }

        val resolved = oexEngineManager.resolveExecutable(selected)
        resolved.onSuccess { binaryFile ->
            hybrid.useExternalBinary(selected.name, binaryFile.absolutePath)
            oexEngineManager.saveSelectedEngineId(selected.id)
            _uiState.update {
                it.copy(
                    availableEngines = discovered,
                    selectedEngine = selected,
                    engineBackend = AiEngineBackend.STOCKFISH_19,
                    isScanningEngines = false,
                    isEnginePickerOpen = if (closeSheet) false else it.isEnginePickerOpen,
                    engineNotice = null,
                )
            }
        }.onFailure { error ->
            oexEngineManager.saveSelectedEngineId(DiscoveredEngine.BUILTIN_ID)
            hybrid.useBuiltInEngine()
            val detail = error.message ?: "Android blocked external binary access."
            _uiState.update {
                it.copy(
                    availableEngines = discovered,
                    selectedEngine = DiscoveredEngine.BUILT_IN,
                    engineBackend = AiEngineBackend.BUILTIN,
                    isScanningEngines = false,
                    isEnginePickerOpen = if (closeSheet) false else it.isEnginePickerOpen,
                    engineNotice = "${selected.name} couldn't start: $detail Using Built-in Engine.",
                )
            }
        }
    }

    private fun fallbackToBuiltIn(reason: String) {
        oexEngineManager.saveSelectedEngineId(DiscoveredEngine.BUILTIN_ID)
        _uiState.update {
            it.copy(
                selectedEngine = DiscoveredEngine.BUILT_IN,
                engineBackend = AiEngineBackend.BUILTIN,
                engineNotice = reason,
            )
        }
    }

    fun selectBot(bot: BotLevel) {
        _uiState.update { it.copy(selectedBot = bot) }
    }

    fun selectSide(side: SideChoice) {
        _uiState.update { it.copy(selectedSide = side) }
    }

    fun startVsAiMatch() {
        cancelAiJob()
        val state = _uiState.value
        val playerColor = when (state.selectedSide) {
            SideChoice.WHITE -> PieceColor.WHITE
            SideChoice.BLACK -> PieceColor.BLACK
            SideChoice.RANDOM -> if (random.nextBoolean()) PieceColor.WHITE else PieceColor.BLACK
        }
        val mode = GameMode.VsAi(bot = state.selectedBot, playerColor = playerColor)
        engine.newGame()
        _uiState.value = snapshot(
            screen = AppScreen.GAME,
            gameMode = mode,
            selectedBot = state.selectedBot,
            selectedSide = state.selectedSide,
            isBoardFlipped = playerColor == PieceColor.BLACK,
            isAiThinking = false,
            activeAnimation = null,
        )
        scheduleAiMoveIfNeeded()
    }

    fun startLocalTwoPlayer() {
        cancelAiJob()
        val state = _uiState.value
        engine.newGame()
        _uiState.value = snapshot(
            screen = AppScreen.GAME,
            gameMode = GameMode.LocalTwoPlayer,
            selectedBot = state.selectedBot,
            selectedSide = state.selectedSide,
            isBoardFlipped = false,
            isAiThinking = false,
            activeAnimation = null,
        )
    }

    fun navigateHome() {
        cancelAiJob()
        _uiState.update {
            it.copy(
                screen = AppScreen.HOME,
                selectedSquare = null,
                legalTargets = emptySet(),
                pendingPromotion = null,
                activeDialog = GameDialog.NONE,
                isAiThinking = false,
                activeAnimation = null,
            )
        }
    }

    fun onSquareTapped(square: Square) {
        val state = _uiState.value
        if (state.result.isGameOver ||
            state.pendingPromotion != null ||
            state.isAiTurn ||
            state.isAiThinking ||
            state.activeAnimation != null
        ) {
            return
        }

        val currentSelected = state.selectedSquare
        val tappedPiece = state.boardState.pieceAt(square)

        if (currentSelected == null) {
            if (tappedPiece?.color == state.boardState.activeColor) {
                selectSquare(square)
            }
            return
        }

        if (currentSelected == square) {
            clearSelection()
            return
        }

        if (square in state.legalTargets) {
            attemptMove(currentSelected, square, viaDrag = false)
            return
        }

        if (tappedPiece?.color == state.boardState.activeColor) {
            selectSquare(square)
        } else {
            clearSelection()
        }
    }

    fun onPieceDragStart(square: Square): Boolean {
        val state = _uiState.value
        if (state.result.isGameOver ||
            state.pendingPromotion != null ||
            state.isAiTurn ||
            state.isAiThinking ||
            state.activeAnimation != null
        ) {
            return false
        }
        val piece = state.boardState.pieceAt(square) ?: return false
        if (piece.color != state.boardState.activeColor) return false
        selectSquare(square)
        return true
    }

    fun onPieceDragEnd(from: Square, to: Square?) {
        val state = _uiState.value
        if (state.result.isGameOver ||
            state.pendingPromotion != null ||
            state.isAiTurn ||
            state.isAiThinking ||
            state.activeAnimation != null
        ) {
            return
        }
        if (to == null || from == to) {
            return
        }
        if (to in engine.legalTargetsFrom(from)) {
            attemptMove(from, to, viaDrag = true)
        } else {
            clearSelection()
        }
    }

    fun confirmPromotion(pieceType: PieceType) {
        val pending = _uiState.value.pendingPromotion ?: return
        val moved = engine.makeMove(pending.from, pending.to, pieceType)
        if (moved) {
            val record = engine.history.last()
            handleMoveCommitted(record.move, animate = !pending.viaDrag)
            scheduleAiMoveIfNeeded()
        } else {
            cancelPromotion()
        }
    }

    fun cancelPromotion() {
        _uiState.update {
            it.copy(
                pendingPromotion = null,
                selectedSquare = null,
                legalTargets = emptySet(),
            )
        }
    }

    fun onAnimationFinished(animationId: Long) {
        val anim = _uiState.value.activeAnimation ?: return
        if (anim.id != animationId) return
        soundManager.play(anim.soundEvent)
        _uiState.update {
            it.copy(
                activeAnimation = null,
                pendingHaptic = HapticPulseEvent(
                    id = nextEventId++,
                    firm = anim.isCapture || anim.isCheck,
                ),
            )
        }
    }

    fun consumeHaptic() {
        _uiState.update { it.copy(pendingHaptic = null) }
    }

    fun flipBoard() {
        _uiState.update { it.copy(isBoardFlipped = !it.isBoardFlipped) }
    }

    fun undoMove() {
        val state = _uiState.value
        val mode = state.gameMode
        val lastRecordBeforeUndo = engine.history.lastOrNull()

        if (mode is GameMode.VsAi) {
            val wasThinking = state.isAiThinking
            cancelAiJob()

            val undoneMove = when {
                wasThinking -> {
                    val rec = engine.history.lastOrNull()
                    if (engine.undoLastMove()) rec?.move else null
                }
                engine.boardState.activeColor != mode.playerColor -> {
                    val rec = engine.history.lastOrNull()
                    if (engine.undoLastMove()) rec?.move else null
                }
                engine.history.size >= 2 -> {
                    // Undo AI reply first, then animate player's last move sliding back
                    val aiReply = engine.history.lastOrNull()
                    val first = engine.undoLastMove()
                    val playerMove = engine.history.lastOrNull()
                    val second = engine.undoLastMove()
                    if (first || second) (playerMove?.move ?: aiReply?.move) else null
                }
                else -> null
            }
            if (undoneMove == null) return
            val anim = buildUndoAnimation(undoneMove)
            refreshState(isAiThinking = false, activeAnimation = anim)
            return
        }

        if (!engine.undoLastMove()) return
        val anim = lastRecordBeforeUndo?.move?.let(::buildUndoAnimation)
        refreshState(isAiThinking = false, activeAnimation = anim)
    }

    fun requestNewGame() {
        if (_uiState.value.history.isEmpty() || _uiState.value.result.isGameOver) {
            confirmNewGame()
        } else {
            _uiState.update { it.copy(activeDialog = GameDialog.NEW_GAME_CONFIRM) }
        }
    }

    fun confirmNewGame() {
        cancelAiJob()
        engine.newGame()
        refreshState(isAiThinking = false, activeAnimation = null)
        scheduleAiMoveIfNeeded()
    }

    fun rematch() {
        cancelAiJob()
        val state = _uiState.value
        engine.newGame()
        when (val mode = state.gameMode) {
            is GameMode.LocalTwoPlayer -> {
                _uiState.value = snapshot(
                    screen = AppScreen.GAME,
                    gameMode = mode,
                    selectedBot = state.selectedBot,
                    selectedSide = state.selectedSide,
                    isBoardFlipped = !state.isBoardFlipped,
                    isAiThinking = false,
                    activeAnimation = null,
                )
            }
            is GameMode.VsAi -> {
                val nextColor = if (state.selectedSide == SideChoice.RANDOM) {
                    if (random.nextBoolean()) PieceColor.WHITE else PieceColor.BLACK
                } else {
                    mode.playerColor.opposite()
                }
                val nextMode = mode.copy(playerColor = nextColor)
                _uiState.value = snapshot(
                    screen = AppScreen.GAME,
                    gameMode = nextMode,
                    selectedBot = state.selectedBot,
                    selectedSide = state.selectedSide,
                    isBoardFlipped = nextColor == PieceColor.BLACK,
                    isAiThinking = false,
                    activeAnimation = null,
                )
                scheduleAiMoveIfNeeded()
            }
        }
    }

    fun requestResign() {
        if (_uiState.value.result.isGameOver) return
        _uiState.update { it.copy(activeDialog = GameDialog.RESIGN_CONFIRM) }
    }

    fun confirmResign() {
        cancelAiJob()
        val mode = _uiState.value.gameMode
        val resigningColor = if (mode is GameMode.VsAi) {
            mode.playerColor
        } else {
            engine.boardState.activeColor
        }
        engine.resign(resigningColor)
        soundManager.play(ChessSoundEvent.GAME_OVER)
        refreshState(isAiThinking = false, activeAnimation = null)
    }

    fun requestDraw() {
        if (_uiState.value.result.isGameOver) return
        _uiState.update { it.copy(activeDialog = GameDialog.DRAW_CONFIRM) }
    }

    fun confirmDraw() {
        cancelAiJob()
        engine.agreeDraw()
        soundManager.play(ChessSoundEvent.GAME_OVER)
        refreshState(isAiThinking = false, activeAnimation = null)
    }

    fun openMoveHistory() {
        _uiState.update { it.copy(activeDialog = GameDialog.MOVE_HISTORY) }
    }

    fun dismissDialog() {
        _uiState.update { it.copy(activeDialog = GameDialog.NONE) }
    }

    fun dismissGameOverDialog() {
        _uiState.update { it.copy(gameOverDismissed = true) }
    }

    private fun attemptMove(from: Square, to: Square, viaDrag: Boolean) {
        if (engine.isPromotionMove(from, to)) {
            _uiState.update {
                it.copy(
                    pendingPromotion = PendingPromotion(
                        from = from,
                        to = to,
                        color = it.boardState.activeColor,
                        viaDrag = viaDrag,
                    )
                )
            }
            return
        }

        val moved = engine.makeMove(from, to)
        if (moved) {
            val record = engine.history.last()
            handleMoveCommitted(record.move, animate = !viaDrag)
            scheduleAiMoveIfNeeded()
        }
    }

    private fun handleMoveCommitted(move: Move, animate: Boolean) {
        val soundEvent = resolveSoundEvent(move)
        val isCheck = engine.isInCheck

        if (animate) {
            val anim = buildForwardAnimation(move, soundEvent, isCheck)
            refreshState(isAiThinking = false, activeAnimation = anim)
        } else {
            // Drag-and-drop already moved the piece visually under the finger: play sound & haptic immediately
            soundManager.play(soundEvent)
            val prev = _uiState.value
            _uiState.value = snapshot(
                screen = prev.screen,
                gameMode = prev.gameMode,
                selectedBot = prev.selectedBot,
                selectedSide = prev.selectedSide,
                isBoardFlipped = prev.isBoardFlipped,
                isAiThinking = false,
                activeAnimation = null,
            ).copy(
                pendingHaptic = HapticPulseEvent(
                    id = nextEventId++,
                    firm = move.isCapture || isCheck,
                )
            )
        }
    }

    private fun buildForwardAnimation(
        move: Move,
        soundEvent: ChessSoundEvent,
        isCheck: Boolean,
    ): MoveAnimationSpec {
        val animatedPieces = mutableListOf(
            AnimatedPieceMove(piece = move.piece, from = move.from, to = move.to)
        )

        if (move.isCastleKingSide) {
            val row = move.from.row
            animatedPieces.add(
                AnimatedPieceMove(
                    piece = Piece(PieceType.ROOK, move.piece.color),
                    from = Square(row, 7),
                    to = Square(row, 5),
                )
            )
        } else if (move.isCastleQueenSide) {
            val row = move.from.row
            animatedPieces.add(
                AnimatedPieceMove(
                    piece = Piece(PieceType.ROOK, move.piece.color),
                    from = Square(row, 0),
                    to = Square(row, 3),
                )
            )
        }

        val capturedSquare = when {
            move.isEnPassant -> Square(move.from.row, move.to.col)
            move.capturedPiece != null -> move.to
            else -> null
        }

        return MoveAnimationSpec(
            id = nextEventId++,
            pieces = animatedPieces,
            capturedPiece = move.capturedPiece,
            capturedSquare = capturedSquare,
            soundEvent = soundEvent,
            isCapture = move.isCapture,
            isCheck = isCheck,
        )
    }

    private fun buildUndoAnimation(move: Move): MoveAnimationSpec {
        val animatedPieces = mutableListOf(
            AnimatedPieceMove(piece = move.piece, from = move.to, to = move.from)
        )

        if (move.isCastleKingSide) {
            val row = move.from.row
            animatedPieces.add(
                AnimatedPieceMove(
                    piece = Piece(PieceType.ROOK, move.piece.color),
                    from = Square(row, 5),
                    to = Square(row, 7),
                )
            )
        } else if (move.isCastleQueenSide) {
            val row = move.from.row
            animatedPieces.add(
                AnimatedPieceMove(
                    piece = Piece(PieceType.ROOK, move.piece.color),
                    from = Square(row, 3),
                    to = Square(row, 0),
                )
            )
        }

        return MoveAnimationSpec(
            id = nextEventId++,
            pieces = animatedPieces,
            capturedPiece = null,
            capturedSquare = null,
            soundEvent = ChessSoundEvent.MOVE,
            isCapture = false,
            isCheck = false,
        )
    }

    private fun resolveSoundEvent(move: Move): ChessSoundEvent = when {
        engine.result.isGameOver -> ChessSoundEvent.GAME_OVER
        engine.isInCheck -> ChessSoundEvent.CHECK
        move.promotion != null -> ChessSoundEvent.PROMOTION
        move.isCastle -> ChessSoundEvent.CASTLE
        move.isCapture -> ChessSoundEvent.CAPTURE
        else -> ChessSoundEvent.MOVE
    }

    private fun scheduleAiMoveIfNeeded() {
        val state = _uiState.value
        val mode = state.gameMode as? GameMode.VsAi ?: return
        if (engine.result.isGameOver || engine.boardState.activeColor == mode.playerColor) return

        val fenAtStart = engine.boardState.toFen()
        val bot = mode.bot

        cancelAiJob()
        _uiState.update { it.copy(isAiThinking = true, selectedSquare = null, legalTargets = emptySet()) }

        aiJob = viewModelScope.launch {
            val startedAt = System.currentTimeMillis()
            val bestMove = aiEngine.getBestMove(fenAtStart, bot)
            val elapsed = System.currentTimeMillis() - startedAt
            val remainingDelay = bot.minThinkDelayMs - elapsed
            if (remainingDelay > 0L) {
                delay(remainingDelay)
            }

            // Ensure position wasn't changed by Undo / New Game / Home while thinking
            if (engine.result.isGameOver || engine.boardState.toFen() != fenAtStart) {
                _uiState.update { it.copy(isAiThinking = false) }
                return@launch
            }

            if (bestMove != null && engine.makeMove(bestMove.from, bestMove.to, bestMove.promotion)) {
                val record = engine.history.last()
                handleMoveCommitted(record.move, animate = true)
            } else {
                refreshState(isAiThinking = false, activeAnimation = null)
            }
        }
    }

    private fun cancelAiJob() {
        aiJob?.cancel()
        aiJob = null
    }

    private fun selectSquare(square: Square) {
        _uiState.update {
            it.copy(
                selectedSquare = square,
                legalTargets = engine.legalTargetsFrom(square),
            )
        }
    }

    private fun clearSelection() {
        _uiState.update {
            it.copy(
                selectedSquare = null,
                legalTargets = emptySet(),
            )
        }
    }

    private fun refreshState(
        isAiThinking: Boolean = false,
        activeAnimation: MoveAnimationSpec? = null,
    ) {
        val prev = _uiState.value
        _uiState.value = snapshot(
            screen = prev.screen,
            gameMode = prev.gameMode,
            selectedBot = prev.selectedBot,
            selectedSide = prev.selectedSide,
            isBoardFlipped = prev.isBoardFlipped,
            isAiThinking = isAiThinking,
            activeAnimation = activeAnimation,
        )
    }

    private fun computeCanUndo(gameMode: GameMode, isAiThinking: Boolean): Boolean =
        when (gameMode) {
            is GameMode.LocalTwoPlayer -> engine.canUndo
            is GameMode.VsAi -> when {
                isAiThinking && engine.canUndo -> true
                engine.boardState.activeColor != gameMode.playerColor && engine.canUndo -> true
                else -> engine.history.size >= 2
            }
        }

    private fun snapshot(
        screen: AppScreen,
        gameMode: GameMode,
        selectedBot: BotLevel,
        selectedSide: SideChoice,
        isBoardFlipped: Boolean,
        isAiThinking: Boolean,
        activeAnimation: MoveAnimationSpec?,
        prevState: ChessUiState? = _uiState.value,
    ): ChessUiState = ChessUiState(
        screen = screen,
        gameMode = gameMode,
        selectedBot = selectedBot,
        selectedSide = selectedSide,
        engineBackend = aiEngine.detectBackend(),
        availableEngines = prevState?.availableEngines ?: listOf(DiscoveredEngine.BUILT_IN),
        selectedEngine = prevState?.selectedEngine ?: DiscoveredEngine.BUILT_IN,
        isScanningEngines = prevState?.isScanningEngines ?: false,
        isEnginePickerOpen = prevState?.isEnginePickerOpen ?: false,
        engineNotice = prevState?.engineNotice,
        oexDebugStatus = prevState?.oexDebugStatus,
        boardState = engine.boardState,
        selectedSquare = null,
        legalTargets = emptySet(),
        lastMove = engine.lastMove,
        checkedKingSquare = engine.checkedKingSquare,
        isInCheck = engine.isInCheck,
        history = engine.history,
        material = engine.material,
        result = engine.result,
        isBoardFlipped = isBoardFlipped,
        canUndo = computeCanUndo(gameMode, isAiThinking),
        isAiThinking = isAiThinking,
        isSoundEnabled = soundManager.isSoundEnabled,
        activeAnimation = activeAnimation,
        pendingHaptic = null,
        pendingPromotion = null,
        activeDialog = GameDialog.NONE,
        gameOverDismissed = false,
    )

    override fun onCleared() {
        cancelAiJob()
        scanJob?.cancel()
        aiEngine.shutdown()
        soundManager.release()
        super.onCleared()
    }

    class Factory(
        private val aiEngine: AiEngine,
        private val soundManager: ChessSoundManager,
        private val oexEngineManager: OexEngineManager,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(GameViewModel::class.java)) {
                return GameViewModel(
                    aiEngine = aiEngine,
                    soundManager = soundManager,
                    oexEngineManager = oexEngineManager,
                ) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
