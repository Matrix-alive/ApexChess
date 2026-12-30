package com.example.engine.ai

import com.example.engine.BoardState
import com.example.engine.Move
import com.example.engine.PieceColor
import com.example.engine.PieceType

enum class BotTier {
    NOVICE,
    CLUB,
    TACTICIAN,
    MASTER,
    STOCKFISH_BOSS,
}

enum class SideChoice {
    WHITE,
    RANDOM,
    BLACK,
}

enum class AiEngineBackend {
    BUILTIN,
    STOCKFISH_19,
}

sealed interface GameMode {
    data object LocalTwoPlayer : GameMode
    data class VsAi(
        val bot: BotLevel,
        val playerColor: PieceColor,
    ) : GameMode
}

data class BotLevel(
    val id: String,
    val name: String,
    val tierLabel: String,
    val eloLabel: String,
    val description: String,
    val tier: BotTier,
    val searchDepth: Int,
    /** Random evaluation jitter in centipawns to create varied, natural play. */
    val evalNoiseCp: Int,
    /** Probability (0f..1f) of playing a suboptimal move for lower tiers. */
    val blunderChance: Float,
    /** Minimum visible thinking delay (ms) so lower bots feel calm and natural. */
    val minThinkDelayMs: Long,
    /** UCI Stockfish movetime budget (ms). */
    val uciMoveTimeMs: Int,
    /** UCI Stockfish Skill Level (0..20). */
    val uciSkillLevel: Int,
    /** Optional safety cap on built-in engine search time (ms). */
    val maxSearchTimeMs: Long,
) {
    companion object {
        val NOVICE = BotLevel(
            id = "novice",
            name = "Pip",
            tierLabel = "Novice",
            eloLabel = "~600",
            description = "Makes frequent casual mistakes and hangs pieces.",
            tier = BotTier.NOVICE,
            searchDepth = 1,
            evalNoiseCp = 320,
            blunderChance = 0.42f,
            minThinkDelayMs = 460L,
            uciMoveTimeMs = 300,
            uciSkillLevel = 1,
            maxSearchTimeMs = 250L,
        )

        val CLUB_PLAYER = BotLevel(
            id = "club",
            name = "Clara",
            tierLabel = "Club Player",
            eloLabel = "~1100",
            description = "Knows basic tactics with occasional blunders.",
            tier = BotTier.CLUB,
            searchDepth = 2,
            evalNoiseCp = 125,
            blunderChance = 0.16f,
            minThinkDelayMs = 400L,
            uciMoveTimeMs = 500,
            uciSkillLevel = 5,
            maxSearchTimeMs = 450L,
        )

        val TACTICIAN = BotLevel(
            id = "tactician",
            name = "Viktor",
            tierLabel = "Tactician",
            eloLabel = "~1600",
            description = "Solid development and sharp tactical awareness.",
            tier = BotTier.TACTICIAN,
            searchDepth = 3,
            evalNoiseCp = 38,
            blunderChance = 0.03f,
            minThinkDelayMs = 340L,
            uciMoveTimeMs = 750,
            uciSkillLevel = 10,
            maxSearchTimeMs = 950L,
        )

        val MASTER = BotLevel(
            id = "master",
            name = "Elena",
            tierLabel = "Master",
            eloLabel = "~2200",
            description = "Deep positional play and very few errors.",
            tier = BotTier.MASTER,
            searchDepth = 4,
            evalNoiseCp = 8,
            blunderChance = 0.0f,
            minThinkDelayMs = 200L,
            uciMoveTimeMs = 1000,
            uciSkillLevel = 15,
            maxSearchTimeMs = 1800L,
        )

        val STOCKFISH_BOSS = BotLevel(
            id = "stockfish_boss",
            name = "Stockfish Boss",
            tierLabel = "Grandmaster",
            eloLabel = "3500+",
            description = "Powered by Stockfish 19 (UCI) when installed.",
            tier = BotTier.STOCKFISH_BOSS,
            searchDepth = 4,
            evalNoiseCp = 0,
            blunderChance = 0.0f,
            minThinkDelayMs = 120L,
            uciMoveTimeMs = 1400,
            uciSkillLevel = 20,
            maxSearchTimeMs = 2200L,
        )

        val ALL: List<BotLevel> = listOf(
            NOVICE,
            CLUB_PLAYER,
            TACTICIAN,
            MASTER,
            STOCKFISH_BOSS,
        )
    }
}

/**
 * Decoupled AI Engine contract.
 * Implementations must run heavy computation on a background dispatcher (Dispatchers.Default / IO).
 */
interface AiEngine {
    suspend fun getBestMove(fen: String, botLevel: BotLevel): Move?
    fun detectBackend(): AiEngineBackend
    fun shutdown() {}
}

/**
 * Strict FEN validator run before sending any position to Stockfish 19 UCI,
 * because Stockfish exits immediately on malformed FEN strings.
 */
object FenValidator {
    private val VALID_PIECE_CHARS = setOf('p', 'n', 'b', 'r', 'q', 'k', 'P', 'N', 'B', 'R', 'Q', 'K')
    private val VALID_CASTLING_REGEX = Regex("^(?:-|[KQkq]{1,4})$")
    private val VALID_EP_REGEX = Regex("^(?:-|[a-h][36])$")

    fun isValid(fen: String): Boolean {
        if (fen.isBlank()) return false
        val parts = fen.trim().split(Regex("\\s+"))
        if (parts.size < 4 || parts.size > 6) return false

        // 1. Piece placement
        val ranks = parts[0].split('/')
        if (ranks.size != 8) return false
        var whiteKings = 0
        var blackKings = 0

        for (rank in ranks) {
            if (rank.isEmpty()) return false
            var squares = 0
            for (ch in rank) {
                when {
                    ch in '1'..'8' -> squares += ch.digitToInt()
                    ch in VALID_PIECE_CHARS -> {
                        if (ch == 'K') whiteKings++
                        if (ch == 'k') blackKings++
                        squares++
                    }
                    else -> return false
                }
            }
            if (squares != 8) return false
        }
        if (whiteKings != 1 || blackKings != 1) return false

        // 2. Active color
        if (parts[1] != "w" && parts[1] != "b") return false

        // 3. Castling rights (no duplicates)
        val castling = parts[2]
        if (!VALID_CASTLING_REGEX.matches(castling)) return false
        if (castling != "-" && castling.toSet().size != castling.length) return false

        // 4. En passant square
        val ep = parts[3]
        if (!VALID_EP_REGEX.matches(ep)) return false
        if (ep != "-") {
            val expectedRank = if (parts[1] == "w") '6' else '3'
            if (ep[1] != expectedRank) return false
        }

        // 5. Optional halfmove clock & fullmove number
        if (parts.size >= 5) {
            val halfMove = parts[4].toIntOrNull() ?: return false
            if (halfMove < 0) return false
        }
        if (parts.size == 6) {
            val fullMove = parts[5].toIntOrNull() ?: return false
            if (fullMove < 1) return false
        }

        return runCatching {
            BoardState.fromFen(fen)
        }.isSuccess
    }
}
