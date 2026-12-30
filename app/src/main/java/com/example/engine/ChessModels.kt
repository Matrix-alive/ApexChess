package com.example.engine

/**
 * Pure Kotlin chess domain models.
 * Zero Android/UI dependencies so an AI/UCI engine or online client can plug in directly.
 */
enum class PieceColor {
    WHITE,
    BLACK;

    fun opposite(): PieceColor = if (this == WHITE) BLACK else WHITE
}

enum class PieceType(
    val materialValue: Int,
    val sanLetter: String,
    val fenChar: Char,
) {
    PAWN(1, "", 'p'),
    KNIGHT(3, "N", 'n'),
    BISHOP(3, "B", 'b'),
    ROOK(5, "R", 'r'),
    QUEEN(9, "Q", 'q'),
    KING(0, "K", 'k');

    companion object {
        val PROMOTION_CHOICES = listOf(QUEEN, ROOK, BISHOP, KNIGHT)

        fun fromFenChar(char: Char): PieceType? = when (char.lowercaseChar()) {
            'p' -> PAWN
            'n' -> KNIGHT
            'b' -> BISHOP
            'r' -> ROOK
            'q' -> QUEEN
            'k' -> KING
            else -> null
        }
    }
}

data class Piece(
    val type: PieceType,
    val color: PieceColor,
) {
    val fenChar: Char
        get() = if (color == PieceColor.WHITE) type.fenChar.uppercaseChar() else type.fenChar

    companion object {
        fun fromFenChar(char: Char): Piece? {
            val type = PieceType.fromFenChar(char) ?: return null
            val color = if (char.isUpperCase()) PieceColor.WHITE else PieceColor.BLACK
            return Piece(type, color)
        }
    }
}

/**
 * Zero-indexed board square.
 * [row] 0 = rank 8 (top), [row] 7 = rank 1 (bottom).
 * [col] 0 = file a (left), [col] 7 = file h (right).
 */
data class Square(
    val row: Int,
    val col: Int,
) {
    val isValid: Boolean get() = row in 0..7 && col in 0..7
    val isLight: Boolean get() = (row + col) % 2 == 0
    val fileChar: Char get() = ('a' + col)
    val rankChar: Char get() = ('8' - row)

    fun toAlgebraic(): String = "$fileChar$rankChar"

    override fun toString(): String = toAlgebraic()

    companion object {
        fun fromAlgebraic(coord: String): Square? {
            if (coord.length != 2) return null
            val col = coord[0] - 'a'
            val row = '8' - coord[1]
            val square = Square(row, col)
            return if (square.isValid) square else null
        }
    }
}

data class CastlingRights(
    val whiteKingSide: Boolean = true,
    val whiteQueenSide: Boolean = true,
    val blackKingSide: Boolean = true,
    val blackQueenSide: Boolean = true,
) {
    fun toFen(): String {
        val sb = StringBuilder()
        if (whiteKingSide) sb.append('K')
        if (whiteQueenSide) sb.append('Q')
        if (blackKingSide) sb.append('k')
        if (blackQueenSide) sb.append('q')
        return if (sb.isEmpty()) "-" else sb.toString()
    }

    companion object {
        val NONE = CastlingRights(false, false, false, false)

        fun fromFen(fen: String): CastlingRights = CastlingRights(
            whiteKingSide = 'K' in fen,
            whiteQueenSide = 'Q' in fen,
            blackKingSide = 'k' in fen,
            blackQueenSide = 'q' in fen,
        )
    }
}

data class Move(
    val from: Square,
    val to: Square,
    val piece: Piece,
    val capturedPiece: Piece? = null,
    val promotion: PieceType? = null,
    val isEnPassant: Boolean = false,
    val isCastleKingSide: Boolean = false,
    val isCastleQueenSide: Boolean = false,
) {
    val isCapture: Boolean get() = capturedPiece != null || isEnPassant
    val isCastle: Boolean get() = isCastleKingSide || isCastleQueenSide

    /** Standard UCI notation (e.g. "e2e4", "e7e8q") ready for future Stockfish integration. */
    fun toUci(): String = buildString {
        append(from.toAlgebraic())
        append(to.toAlgebraic())
        promotion?.let { append(it.fenChar) }
    }
}

data class MoveRecord(
    val beforeState: BoardState,
    val move: Move,
    val san: String,
    val moveNumber: Int,
    val movedColor: PieceColor,
)

data class MaterialSummary(
    /** Pieces captured BY White (i.e. Black pieces lost), sorted Queen -> Pawn. */
    val capturedByWhite: List<PieceType>,
    /** Pieces captured BY Black (i.e. White pieces lost), sorted Queen -> Pawn. */
    val capturedByBlack: List<PieceType>,
    /** Positive means White leads, negative means Black leads. */
    val advantage: Int,
)

sealed interface GameResult {
    data object Ongoing : GameResult
    data class Checkmate(val winner: PieceColor) : GameResult
    data object Stalemate : GameResult
    data object DrawThreefold : GameResult
    data object DrawFiftyMove : GameResult
    data object DrawInsufficientMaterial : GameResult
    data class Resignation(val winner: PieceColor) : GameResult
    data object DrawAgreement : GameResult

    val isGameOver: Boolean get() = this !is Ongoing
}

/**
 * Immutable snapshot of a chess position.
 * Uses a flat 64-element list (`row * 8 + col`) for cache-friendly, allocation-light lookups.
 */
data class BoardState(
    val squares: List<Piece?>,
    val activeColor: PieceColor = PieceColor.WHITE,
    val castlingRights: CastlingRights = CastlingRights(),
    val enPassantTarget: Square? = null,
    val halfMoveClock: Int = 0,
    val fullMoveNumber: Int = 1,
) {
    init {
        require(squares.size == 64) { "Board must contain exactly 64 squares" }
    }

    fun pieceAt(row: Int, col: Int): Piece? {
        if (row !in 0..7 || col !in 0..7) return null
        return squares[row * 8 + col]
    }

    fun pieceAt(square: Square): Piece? = pieceAt(square.row, square.col)

    /**
     * Canonical position key for threefold repetition detection:
     * piece placement + active color + castling rights + en passant target.
     */
    fun toPositionKey(): String = buildString(96) {
        append(boardPlacementFen())
        append(' ')
        append(if (activeColor == PieceColor.WHITE) 'w' else 'b')
        append(' ')
        append(castlingRights.toFen())
        append(' ')
        append(enPassantTarget?.toAlgebraic() ?: "-")
    }

    fun toFen(): String = "${toPositionKey()} $halfMoveClock $fullMoveNumber"

    private fun boardPlacementFen(): String = buildString(72) {
        for (row in 0..7) {
            var empty = 0
            for (col in 0..7) {
                val piece = squares[row * 8 + col]
                if (piece == null) {
                    empty++
                } else {
                    if (empty > 0) {
                        append(empty)
                        empty = 0
                    }
                    append(piece.fenChar)
                }
            }
            if (empty > 0) append(empty)
            if (row < 7) append('/')
        }
    }

    companion object {
        const val STARTING_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

        fun initial(): BoardState = fromFen(STARTING_FEN)

        fun fromFen(fen: String): BoardState {
            val parts = fen.trim().split(Regex("\\s+"))
            require(parts.size >= 4) { "Invalid FEN: $fen" }

            val ranks = parts[0].split('/')
            require(ranks.size == 8) { "Invalid FEN rank count: $fen" }

            val board = MutableList<Piece?>(64) { null }
            for (row in 0..7) {
                var col = 0
                for (ch in ranks[row]) {
                    if (ch.isDigit()) {
                        col += ch.digitToInt()
                    } else {
                        val piece = Piece.fromFenChar(ch)
                            ?: throw IllegalArgumentException("Invalid FEN piece '$ch' in $fen")
                        require(col in 0..7) { "FEN rank overflow in $fen" }
                        board[row * 8 + col] = piece
                        col++
                    }
                }
                require(col == 8) { "FEN rank $row has $col files in $fen" }
            }

            val activeColor = when (parts[1]) {
                "w" -> PieceColor.WHITE
                "b" -> PieceColor.BLACK
                else -> throw IllegalArgumentException("Invalid active color in $fen")
            }
            val castling = CastlingRights.fromFen(parts[2])
            val enPassant = if (parts[3] == "-") null else Square.fromAlgebraic(parts[3])
            val halfMove = parts.getOrNull(4)?.toIntOrNull() ?: 0
            val fullMove = parts.getOrNull(5)?.toIntOrNull() ?: 1

            return BoardState(
                squares = board,
                activeColor = activeColor,
                castlingRights = castling,
                enPassantTarget = enPassant,
                halfMoveClock = halfMove,
                fullMoveNumber = fullMove,
            )
        }
    }
}
