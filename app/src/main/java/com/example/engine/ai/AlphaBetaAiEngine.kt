package com.example.engine.ai

import com.example.engine.BoardState
import com.example.engine.ChessRules
import com.example.engine.Move
import com.example.engine.PieceColor
import com.example.engine.PieceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Pure Kotlin Minimax + Alpha-Beta AI engine with quiescence search,
 * move ordering (captures/promotions/checks), and tapered Piece-Square Tables (PST).
 *
 * Tuned to run smoothly on mid-range phones (e.g., OPPO A9 4GB-8GB RAM) on Dispatchers.Default.
 */
class AlphaBetaAiEngine(
    private val random: Random = Random.Default,
) : AiEngine {

    override fun detectBackend(): AiEngineBackend = AiEngineBackend.BUILTIN

    override suspend fun getBestMove(fen: String, botLevel: BotLevel): Move? =
        withContext(Dispatchers.Default) {
            if (!FenValidator.isValid(fen)) return@withContext null
            val state = BoardState.fromFen(fen)
            val legalMoves = ChessRules.generateAllLegalMoves(state)
            if (legalMoves.isEmpty()) return@withContext null
            if (legalMoves.size == 1) return@withContext legalMoves[0]

            val deadlineMs = System.currentTimeMillis() + botLevel.maxSearchTimeMs
            val ordered = orderMoves(state, legalMoves)
            val isMaximizing = state.activeColor == PieceColor.WHITE

            // Iterative deepening up to target depth for graceful time-bounding on mid-range CPUs
            var scoredMoves: List<Pair<Move, Int>> = emptyList()
            for (depth in 1..botLevel.searchDepth) {
                currentCoroutineContext().ensureActive()
                if (depth > 1 && System.currentTimeMillis() >= deadlineMs) break

                val currentScores = mutableListOf<Pair<Move, Int>>()
                var aborted = false

                val candidates = if (scoredMoves.isEmpty()) {
                    ordered
                } else {
                    if (isMaximizing) scoredMoves.sortedByDescending { it.second }.map { it.first }
                    else scoredMoves.sortedBy { it.second }.map { it.first }
                }

                for (move in candidates) {
                    if (depth > 1 && System.currentTimeMillis() >= deadlineMs) {
                        aborted = true
                        break
                    }
                    val next = ChessRules.applyMoveToState(state, move)
                    // Full window at root ensures every candidate gets its true score
                    // (fail-low moves would otherwise return alpha and tie with the best move).
                    val score = alphaBeta(
                        state = next,
                        depth = depth - 1,
                        alphaInit = -INF,
                        betaInit = INF,
                        maximizing = !isMaximizing,
                        deadlineMs = deadlineMs,
                        ply = 1,
                    )
                    currentScores.add(move to score)
                }

                if (!aborted && currentScores.isNotEmpty()) {
                    scoredMoves = currentScores
                } else if (scoredMoves.isEmpty() && currentScores.isNotEmpty()) {
                    scoredMoves = currentScores
                }
            }

            if (scoredMoves.isEmpty()) return@withContext ordered.firstOrNull()

            chooseMoveForBot(scoredMoves, isMaximizing, botLevel)
        }

    private suspend fun alphaBeta(
        state: BoardState,
        depth: Int,
        alphaInit: Int,
        betaInit: Int,
        maximizing: Boolean,
        deadlineMs: Long,
        ply: Int,
    ): Int {
        nodeCounter++
        if ((nodeCounter and 0x3FF) == 0) {
            currentCoroutineContext().ensureActive()
            if (System.currentTimeMillis() >= deadlineMs) {
                return evaluate(state)
            }
        }

        if (depth <= 0) {
            return quiescence(
                state = state,
                alphaInit = alphaInit,
                betaInit = betaInit,
                maximizing = maximizing,
                qDepth = MAX_QUIESCENCE_DEPTH,
            )
        }

        val legalMoves = ChessRules.generateAllLegalMoves(state)
        if (legalMoves.isEmpty()) {
            return if (ChessRules.isInCheck(state, state.activeColor)) {
                if (maximizing) -(MATE_SCORE - ply) else (MATE_SCORE - ply)
            } else {
                0 // Stalemate
            }
        }
        if (state.halfMoveClock >= 100 || ChessRules.isInsufficientMaterial(state)) {
            return 0
        }

        val ordered = orderMoves(state, legalMoves)
        var alpha = alphaInit
        var beta = betaInit

        if (maximizing) {
            var best = -INF
            for (move in ordered) {
                val next = ChessRules.applyMoveToState(state, move)
                val score = alphaBeta(next, depth - 1, alpha, beta, false, deadlineMs, ply + 1)
                if (score > best) best = score
                if (best > alpha) alpha = best
                if (beta <= alpha) break
            }
            return best
        } else {
            var best = INF
            for (move in ordered) {
                val next = ChessRules.applyMoveToState(state, move)
                val score = alphaBeta(next, depth - 1, alpha, beta, true, deadlineMs, ply + 1)
                if (score < best) best = score
                if (best < beta) beta = best
                if (beta <= alpha) break
            }
            return best
        }
    }

    private fun quiescence(
        state: BoardState,
        alphaInit: Int,
        betaInit: Int,
        maximizing: Boolean,
        qDepth: Int,
    ): Int {
        val standPat = evaluate(state)
        if (qDepth <= 0) return standPat

        var alpha = alphaInit
        var beta = betaInit

        if (maximizing) {
            if (standPat >= beta) return beta
            if (standPat > alpha) alpha = standPat
        } else {
            if (standPat <= alpha) return alpha
            if (standPat < beta) beta = standPat
        }

        val tacticalMoves = ChessRules.generateAllLegalMoves(state)
            .filter { it.isCapture || it.promotion != null }
        if (tacticalMoves.isEmpty()) return standPat

        val ordered = tacticalMoves.sortedByDescending { moveOrderScore(it) }

        if (maximizing) {
            var best = standPat
            for (move in ordered) {
                val next = ChessRules.applyMoveToState(state, move)
                val score = quiescence(next, alpha, beta, false, qDepth - 1)
                if (score > best) best = score
                if (best > alpha) alpha = best
                if (beta <= alpha) break
            }
            return best
        } else {
            var best = standPat
            for (move in ordered) {
                val next = ChessRules.applyMoveToState(state, move)
                val score = quiescence(next, alpha, beta, true, qDepth - 1)
                if (score < best) best = score
                if (best < beta) beta = best
                if (beta <= alpha) break
            }
            return best
        }
    }

    private fun chooseMoveForBot(
        scoredMoves: List<Pair<Move, Int>>,
        isMaximizing: Boolean,
        bot: BotLevel,
    ): Move {
        val sorted = if (isMaximizing) {
            scoredMoves.sortedByDescending { it.second }
        } else {
            scoredMoves.sortedBy { it.second }
        }

        // Always take an immediate forced checkmate if found
        val topScore = sorted.first().second
        val isForcedMate = (isMaximizing && topScore > MATE_SCORE - 50) ||
            (!isMaximizing && topScore < -(MATE_SCORE - 50))
        if (isForcedMate) {
            return sorted.first().first
        }

        // Intentional blunder chance for lower tiers
        if (bot.blunderChance > 0f && sorted.size > 2 && random.nextFloat() < bot.blunderChance) {
            val poolStart = (sorted.size / 4).coerceAtLeast(1)
            val poolEnd = (sorted.size * 3 / 4).coerceAtLeast(poolStart + 1).coerceAtMost(sorted.size)
            val idx = random.nextInt(poolStart, poolEnd)
            return sorted[idx].first
        }

        if (bot.evalNoiseCp <= 0) {
            return sorted.first().first
        }

        // Add subtle evaluation noise so games don't repeat identically every time
        val jittered = sorted.map { (move, score) ->
            val noise = random.nextInt(-bot.evalNoiseCp, bot.evalNoiseCp + 1)
            move to (score + noise)
        }
        return if (isMaximizing) {
            jittered.maxBy { it.second }.first
        } else {
            jittered.minBy { it.second }.first
        }
    }

    private fun orderMoves(state: BoardState, moves: List<Move>): List<Move> {
        // Quick heuristic sorting avoids allocating extra board copies except for MVV-LVA/center/promo
        return moves.sortedByDescending { move ->
            var score = moveOrderScore(move)
            if (move.isCastle) score += 60
            // Slight bonus for central squares (d4/d5/e4/e5)
            val centerDist = kotlin.math.abs(move.to.row - 3.5) + kotlin.math.abs(move.to.col - 3.5)
            score += ((4.0 - centerDist) * 4).toInt()
            // Bonus for moving piece out of back rank
            val backRank = if (state.activeColor == PieceColor.WHITE) 7 else 0
            if (move.from.row == backRank && move.piece.type != PieceType.KING && move.piece.type != PieceType.ROOK) {
                score += 18
            }
            score
        }
    }

    private fun moveOrderScore(move: Move): Int {
        var score = 0
        val captured = move.capturedPiece
        if (captured != null) {
            // MVV-LVA: prioritize capturing high-value pieces with low-value pieces
            score += 1000 + pieceBaseValue(captured.type) * 10 - pieceBaseValue(move.piece.type)
        } else if (move.isEnPassant) {
            score += 1000 + PAWN_VALUE * 9
        }
        move.promotion?.let {
            score += 900 + pieceBaseValue(it)
        }
        return score
    }

    /**
     * Static position evaluation in centipawns (positive = good for White, negative = good for Black).
     */
    internal fun evaluate(state: BoardState): Int {
        var score = 0
        var nonPawnMaterial = 0
        var whiteBishops = 0
        var blackBishops = 0

        for (i in 0 until 64) {
            val piece = state.squares[i] ?: continue
            val row = i / 8
            val col = i % 8
            // PST arrays are indexed from White's perspective (row 0 = rank 8)
            val tableIdx = if (piece.color == PieceColor.WHITE) {
                row * 8 + col
            } else {
                (7 - row) * 8 + col
            }

            if (piece.type != PieceType.PAWN && piece.type != PieceType.KING) {
                nonPawnMaterial += pieceBaseValue(piece.type)
            }
            if (piece.type == PieceType.BISHOP) {
                if (piece.color == PieceColor.WHITE) whiteBishops++ else blackBishops++
            }

            val base = pieceBaseValue(piece.type)
            val pst = when (piece.type) {
                PieceType.PAWN -> PST_PAWN[tableIdx]
                PieceType.KNIGHT -> PST_KNIGHT[tableIdx]
                PieceType.BISHOP -> PST_BISHOP[tableIdx]
                PieceType.ROOK -> PST_ROOK[tableIdx]
                PieceType.QUEEN -> PST_QUEEN[tableIdx]
                PieceType.KING -> 0 // Evaluated below with endgame blend
            }

            if (piece.color == PieceColor.WHITE) {
                score += base + pst
            } else {
                score -= base + pst
            }
        }

        // Blended king PST (opening/middlegame safety -> endgame centralization)
        val endgameWeight = (1f - (nonPawnMaterial / 5200f)).coerceIn(0f, 1f)
        for (i in 0 until 64) {
            val piece = state.squares[i] ?: continue
            if (piece.type != PieceType.KING) continue
            val row = i / 8
            val col = i % 8
            val tableIdx = if (piece.color == PieceColor.WHITE) row * 8 + col else (7 - row) * 8 + col
            val kingValue = ((1f - endgameWeight) * PST_KING_MID[tableIdx] +
                endgameWeight * PST_KING_END[tableIdx]).toInt()
            if (piece.color == PieceColor.WHITE) score += kingValue else score -= kingValue
        }

        // Bishop pair bonus
        if (whiteBishops >= 2) score += 32
        if (blackBishops >= 2) score -= 32

        return score
    }

    private fun pieceBaseValue(type: PieceType): Int = when (type) {
        PieceType.PAWN -> PAWN_VALUE
        PieceType.KNIGHT -> 320
        PieceType.BISHOP -> 335
        PieceType.ROOK -> 500
        PieceType.QUEEN -> 900
        PieceType.KING -> 20000
    }

    private var nodeCounter = 0

    companion object {
        private const val PAWN_VALUE = 100
        private const val MATE_SCORE = 100_000
        private const val INF = 1_000_000
        private const val MAX_QUIESCENCE_DEPTH = 4

        // Standard PeSTO-inspired Piece-Square Tables (White's perspective, index 0 = a8)
        private val PST_PAWN = intArrayOf(
            0,   0,   0,   0,   0,   0,   0,   0,
            50,  50,  50,  50,  50,  50,  50,  50,
            10,  10,  20,  32,  32,  20,  10,  10,
            5,   5,   12,  27,  27,  12,  5,   5,
            0,   0,   0,   24,  24,  0,   0,   0,
            5,   -5,  -10, 0,   0,   -10, -5,  5,
            5,   10,  10,  -22, -22, 10,  10,  5,
            0,   0,   0,   0,   0,   0,   0,   0,
        )

        private val PST_KNIGHT = intArrayOf(
            -50, -40, -30, -30, -30, -30, -40, -50,
            -40, -20, 0,   0,   0,   0,   -20, -40,
            -30, 0,   12,  16,  16,  12,  0,   -30,
            -30, 5,   16,  22,  22,  16,  5,   -30,
            -30, 0,   16,  22,  22,  16,  0,   -30,
            -30, 5,   12,  16,  16,  12,  5,   -30,
            -40, -20, 0,   5,   5,   0,   -20, -40,
            -50, -40, -30, -30, -30, -30, -40, -50,
        )

        private val PST_BISHOP = intArrayOf(
            -20, -10, -10, -10, -10, -10, -10, -20,
            -10, 0,   0,   0,   0,   0,   0,   -10,
            -10, 0,   8,   12,  12,  8,   0,   -10,
            -10, 6,   6,   12,  12,  6,   6,   -10,
            -10, 0,   12,  12,  12,  12,  0,   -10,
            -10, 10,  10,  10,  10,  10,  10,  -10,
            -10, 6,   0,   0,   0,   0,   6,   -10,
            -20, -10, -10, -10, -10, -10, -10, -20,
        )

        private val PST_ROOK = intArrayOf(
            0,  0,  0,  0,  0,  0,  0,  0,
            8,  12, 12, 12, 12, 12, 12, 8,
            -5, 0,  0,  0,  0,  0,  0,  -5,
            -5, 0,  0,  0,  0,  0,  0,  -5,
            -5, 0,  0,  0,  0,  0,  0,  -5,
            -5, 0,  0,  0,  0,  0,  0,  -5,
            -5, 0,  0,  0,  0,  0,  0,  -5,
            0,  0,  0,  6,  6,  0,  0,  0,
        )

        private val PST_QUEEN = intArrayOf(
            -20, -10, -10, -5, -5, -10, -10, -20,
            -10, 0,   0,   0,  0,  0,   0,   -10,
            -10, 0,   6,   6,  6,  6,   0,   -10,
            -5,  0,   6,   6,  6,  6,   0,   -5,
            0,   0,   6,   6,  6,  6,   0,   -5,
            -10, 5,   5,   5,  5,  5,   0,   -10,
            -10, 0,   5,   0,  0,  0,   0,   -10,
            -20, -10, -10, -5, -5, -10, -10, -20,
        )

        private val PST_KING_MID = intArrayOf(
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -20, -30, -30, -40, -40, -30, -30, -20,
            -10, -20, -20, -20, -20, -20, -20, -10,
            20,  20,  0,   0,   0,   0,   20,  20,
            22,  32,  10,  0,   0,   10,  32,  22,
        )

        private val PST_KING_END = intArrayOf(
            -50, -40, -30, -20, -20, -30, -40, -50,
            -30, -20, -10, 0,   0,   -10, -20, -30,
            -30, -10, 20,  30,  30,  20,  -10, -30,
            -30, -10, 30,  40,  40,  30,  -10, -30,
            -30, -10, 30,  40,  40,  30,  -10, -30,
            -30, -10, 20,  30,  30,  20,  -10, -30,
            -30, -30, 0,   0,   0,   0,   -30, -30,
            -50, -30, -30, -30, -30, -30, -30, -50,
        )
    }
}
