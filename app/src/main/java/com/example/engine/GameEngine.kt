package com.example.engine

/**
 * Decoupled game session engine managing BoardState, move history stack,
 * undo, repetition tracking, and game-over states.
 *
 * Ready for future AI (Stockfish/UCI via BoardState.toFen() & Move.toUci())
 * or online multiplayer synchronization.
 */
class GameEngine(
    initialState: BoardState = BoardState.initial(),
) {
    var boardState: BoardState = initialState
        private set

    private val _history = mutableListOf<MoveRecord>()
    val history: List<MoveRecord> get() = _history.toList()

    private val positionCounts = mutableMapOf<String, Int>()

    var result: GameResult = GameResult.Ongoing
        private set

    val lastMove: Move? get() = _history.lastOrNull()?.move
    val isInCheck: Boolean get() = ChessRules.isInCheck(boardState, boardState.activeColor)
    val checkedKingSquare: Square?
        get() = if (isInCheck) ChessRules.findKing(boardState, boardState.activeColor) else null
    val canUndo: Boolean get() = _history.isNotEmpty()
    val material: MaterialSummary get() = ChessRules.computeMaterial(boardState)

    init {
        recordPosition(boardState)
        result = ChessRules.evaluateTerminalStatus(boardState, positionCounts)
    }

    fun newGame(initialState: BoardState = BoardState.initial()) {
        boardState = initialState
        _history.clear()
        positionCounts.clear()
        recordPosition(boardState)
        result = ChessRules.evaluateTerminalStatus(boardState, positionCounts)
    }

    fun legalMovesFrom(square: Square): List<Move> {
        if (result.isGameOver) return emptyList()
        return ChessRules.generateLegalMoves(boardState, square)
    }

    fun legalTargetsFrom(square: Square): Set<Square> =
        legalMovesFrom(square).map { it.to }.toSet()

    fun isPromotionMove(from: Square, to: Square): Boolean {
        val legal = legalMovesFrom(from)
        return legal.any { it.to == to && it.promotion != null }
    }

    /**
     * Attempts to play the move from [from] to [to].
     * Returns true if applied legally, false otherwise.
     */
    fun makeMove(from: Square, to: Square, promotion: PieceType? = null): Boolean {
        if (result.isGameOver) return false
        val allLegal = ChessRules.generateAllLegalMoves(boardState)
        val matchedMove = allLegal.firstOrNull { candidate ->
            candidate.from == from &&
                candidate.to == to &&
                candidate.promotion == promotion
        } ?: return false

        val before = boardState
        val after = ChessRules.applyMoveToState(before, matchedMove)
        val san = ChessRules.formatSan(before, matchedMove, after, allLegal)

        _history.add(
            MoveRecord(
                beforeState = before,
                move = matchedMove,
                san = san,
                moveNumber = before.fullMoveNumber,
                movedColor = before.activeColor,
            )
        )
        boardState = after
        recordPosition(after)
        result = ChessRules.evaluateTerminalStatus(after, positionCounts)
        return true
    }

    /**
     * Applies a UCI move string (e.g. "e2e4", "e7e8q") for future engine/network integration.
     */
    fun makeUciMove(uci: String): Boolean {
        if (uci.length < 4) return false
        val from = Square.fromAlgebraic(uci.substring(0, 2)) ?: return false
        val to = Square.fromAlgebraic(uci.substring(2, 4)) ?: return false
        val promo = uci.getOrNull(4)?.let { PieceType.fromFenChar(it) }
        return makeMove(from, to, promo)
    }

    fun undoLastMove(): Boolean {
        val last = _history.removeLastOrNull() ?: return false
        decrementPosition(boardState)
        boardState = last.beforeState
        result = ChessRules.evaluateTerminalStatus(boardState, positionCounts)
        return true
    }

    fun resign(color: PieceColor = boardState.activeColor) {
        if (result.isGameOver) return
        result = GameResult.Resignation(winner = color.opposite())
    }

    fun agreeDraw() {
        if (result.isGameOver) return
        result = GameResult.DrawAgreement
    }

    private fun recordPosition(state: BoardState) {
        val key = state.toPositionKey()
        positionCounts[key] = (positionCounts[key] ?: 0) + 1
    }

    private fun decrementPosition(state: BoardState) {
        val key = state.toPositionKey()
        val updated = (positionCounts[key] ?: 0) - 1
        if (updated <= 0) {
            positionCounts.remove(key)
        } else {
            positionCounts[key] = updated
        }
    }
}
