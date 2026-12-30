package com.example.engine

import kotlin.math.abs

/**
 * Stateless chess rules engine: legal move generation, attack detection,
 * castling, en passant, promotion, SAN notation, material tally, and draw detection.
 */
object ChessRules {

    private val KNIGHT_DELTAS = arrayOf(
        -2 to -1, -2 to 1, -1 to -2, -1 to 2,
        1 to -2, 1 to 2, 2 to -1, 2 to 1,
    )

    private val KING_DELTAS = arrayOf(
        -1 to -1, -1 to 0, -1 to 1,
        0 to -1,           0 to 1,
        1 to -1,  1 to 0,  1 to 1,
    )

    private val ROOK_DIRS = arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
    private val BISHOP_DIRS = arrayOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)
    private val QUEEN_DIRS = ROOK_DIRS + BISHOP_DIRS

    private val STARTING_COUNTS = mapOf(
        PieceType.PAWN to 8,
        PieceType.KNIGHT to 2,
        PieceType.BISHOP to 2,
        PieceType.ROOK to 2,
        PieceType.QUEEN to 1,
    )

    private val DISPLAY_ORDER = listOf(
        PieceType.QUEEN,
        PieceType.ROOK,
        PieceType.BISHOP,
        PieceType.KNIGHT,
        PieceType.PAWN,
    )

    fun findKing(state: BoardState, color: PieceColor): Square? {
        for (i in 0 until 64) {
            val piece = state.squares[i]
            if (piece?.type == PieceType.KING && piece.color == color) {
                return Square(i / 8, i % 8)
            }
        }
        return null
    }

    fun isInCheck(state: BoardState, color: PieceColor): Boolean {
        val kingSquare = findKing(state, color) ?: return false
        return isSquareAttacked(state, kingSquare, color.opposite())
    }

    fun isSquareAttacked(state: BoardState, target: Square, byColor: PieceColor): Boolean {
        // Pawn attacks: a pawn of `byColor` sitting on a diagonal behind `target`
        val pawnRow = if (byColor == PieceColor.WHITE) target.row + 1 else target.row - 1
        for (dc in intArrayOf(-1, 1)) {
            val pawn = state.pieceAt(pawnRow, target.col + dc)
            if (pawn?.color == byColor && pawn.type == PieceType.PAWN) return true
        }

        // Knight attacks
        for ((dr, dc) in KNIGHT_DELTAS) {
            val piece = state.pieceAt(target.row + dr, target.col + dc)
            if (piece?.color == byColor && piece.type == PieceType.KNIGHT) return true
        }

        // King attacks
        for ((dr, dc) in KING_DELTAS) {
            val piece = state.pieceAt(target.row + dr, target.col + dc)
            if (piece?.color == byColor && piece.type == PieceType.KING) return true
        }

        // Orthogonal sliding attacks (Rook, Queen)
        for ((dr, dc) in ROOK_DIRS) {
            var r = target.row + dr
            var c = target.col + dc
            while (r in 0..7 && c in 0..7) {
                val piece = state.pieceAt(r, c)
                if (piece != null) {
                    if (piece.color == byColor &&
                        (piece.type == PieceType.ROOK || piece.type == PieceType.QUEEN)
                    ) {
                        return true
                    }
                    break
                }
                r += dr
                c += dc
            }
        }

        // Diagonal sliding attacks (Bishop, Queen)
        for ((dr, dc) in BISHOP_DIRS) {
            var r = target.row + dr
            var c = target.col + dc
            while (r in 0..7 && c in 0..7) {
                val piece = state.pieceAt(r, c)
                if (piece != null) {
                    if (piece.color == byColor &&
                        (piece.type == PieceType.BISHOP || piece.type == PieceType.QUEEN)
                    ) {
                        return true
                    }
                    break
                }
                r += dr
                c += dc
            }
        }

        return false
    }

    fun generateAllLegalMoves(state: BoardState): List<Move> {
        val result = mutableListOf<Move>()
        for (i in 0 until 64) {
            val piece = state.squares[i]
            if (piece?.color == state.activeColor) {
                result.addAll(generateLegalMoves(state, Square(i / 8, i % 8)))
            }
        }
        return result
    }

    fun generateLegalMoves(state: BoardState, from: Square): List<Move> {
        val piece = state.pieceAt(from) ?: return emptyList()
        if (piece.color != state.activeColor) return emptyList()

        val pseudoMoves = generatePseudoLegalMoves(state, from, piece)
        return pseudoMoves.filter { move ->
            val next = applyMoveToState(state, move)
            !isInCheck(next, piece.color)
        }
    }

    private fun generatePseudoLegalMoves(
        state: BoardState,
        from: Square,
        piece: Piece,
    ): List<Move> = when (piece.type) {
        PieceType.PAWN -> generatePawnMoves(state, from, piece)
        PieceType.KNIGHT -> generateStepMoves(state, from, piece, KNIGHT_DELTAS)
        PieceType.BISHOP -> generateSlidingMoves(state, from, piece, BISHOP_DIRS)
        PieceType.ROOK -> generateSlidingMoves(state, from, piece, ROOK_DIRS)
        PieceType.QUEEN -> generateSlidingMoves(state, from, piece, QUEEN_DIRS)
        PieceType.KING -> generateKingMoves(state, from, piece)
    }

    private fun generatePawnMoves(state: BoardState, from: Square, piece: Piece): List<Move> {
        val moves = mutableListOf<Move>()
        val dir = if (piece.color == PieceColor.WHITE) -1 else 1
        val startRow = if (piece.color == PieceColor.WHITE) 6 else 1
        val promotionRow = if (piece.color == PieceColor.WHITE) 0 else 7

        // Single step forward
        val oneStepRow = from.row + dir
        if (oneStepRow in 0..7 && state.pieceAt(oneStepRow, from.col) == null) {
            val target = Square(oneStepRow, from.col)
            if (oneStepRow == promotionRow) {
                PieceType.PROMOTION_CHOICES.forEach { promo ->
                    moves.add(Move(from, target, piece, promotion = promo))
                }
            } else {
                moves.add(Move(from, target, piece))
                // Double step from starting rank
                val twoStepRow = from.row + dir * 2
                if (from.row == startRow && state.pieceAt(twoStepRow, from.col) == null) {
                    moves.add(Move(from, Square(twoStepRow, from.col), piece))
                }
            }
        }

        // Captures and En Passant
        for (dc in intArrayOf(-1, 1)) {
            val targetCol = from.col + dc
            if (oneStepRow !in 0..7 || targetCol !in 0..7) continue
            val target = Square(oneStepRow, targetCol)
            val occupant = state.pieceAt(target)

            if (occupant != null && occupant.color != piece.color) {
                if (oneStepRow == promotionRow) {
                    PieceType.PROMOTION_CHOICES.forEach { promo ->
                        moves.add(Move(from, target, piece, capturedPiece = occupant, promotion = promo))
                    }
                } else {
                    moves.add(Move(from, target, piece, capturedPiece = occupant))
                }
            } else if (state.enPassantTarget == target) {
                val capturedPawn = state.pieceAt(from.row, targetCol)
                if (capturedPawn?.type == PieceType.PAWN && capturedPawn.color != piece.color) {
                    moves.add(
                        Move(
                            from = from,
                            to = target,
                            piece = piece,
                            capturedPiece = capturedPawn,
                            isEnPassant = true,
                        )
                    )
                }
            }
        }

        return moves
    }

    private fun generateStepMoves(
        state: BoardState,
        from: Square,
        piece: Piece,
        deltas: Array<Pair<Int, Int>>,
    ): List<Move> {
        val moves = mutableListOf<Move>()
        for ((dr, dc) in deltas) {
            val r = from.row + dr
            val c = from.col + dc
            if (r !in 0..7 || c !in 0..7) continue
            val occupant = state.pieceAt(r, c)
            if (occupant == null || occupant.color != piece.color) {
                moves.add(Move(from, Square(r, c), piece, capturedPiece = occupant))
            }
        }
        return moves
    }

    private fun generateSlidingMoves(
        state: BoardState,
        from: Square,
        piece: Piece,
        dirs: Array<Pair<Int, Int>>,
    ): List<Move> {
        val moves = mutableListOf<Move>()
        for ((dr, dc) in dirs) {
            var r = from.row + dr
            var c = from.col + dc
            while (r in 0..7 && c in 0..7) {
                val occupant = state.pieceAt(r, c)
                if (occupant == null) {
                    moves.add(Move(from, Square(r, c), piece))
                } else {
                    if (occupant.color != piece.color) {
                        moves.add(Move(from, Square(r, c), piece, capturedPiece = occupant))
                    }
                    break
                }
                r += dr
                c += dc
            }
        }
        return moves
    }

    private fun generateKingMoves(state: BoardState, from: Square, piece: Piece): List<Move> {
        val moves = generateStepMoves(state, from, piece, KING_DELTAS).toMutableList()
        val enemy = piece.color.opposite()
        val homeRow = if (piece.color == PieceColor.WHITE) 7 else 0

        if (from.row == homeRow && from.col == 4 && !isSquareAttacked(state, from, enemy)) {
            val canKingSide = if (piece.color == PieceColor.WHITE) {
                state.castlingRights.whiteKingSide
            } else {
                state.castlingRights.blackKingSide
            }
            val canQueenSide = if (piece.color == PieceColor.WHITE) {
                state.castlingRights.whiteQueenSide
            } else {
                state.castlingRights.blackQueenSide
            }

            if (canKingSide) {
                val fSquare = Square(homeRow, 5)
                val gSquare = Square(homeRow, 6)
                val rook = state.pieceAt(homeRow, 7)
                if (rook?.type == PieceType.ROOK && rook.color == piece.color &&
                    state.pieceAt(fSquare) == null &&
                    state.pieceAt(gSquare) == null &&
                    !isSquareAttacked(state, fSquare, enemy) &&
                    !isSquareAttacked(state, gSquare, enemy)
                ) {
                    moves.add(Move(from, gSquare, piece, isCastleKingSide = true))
                }
            }

            if (canQueenSide) {
                val dSquare = Square(homeRow, 3)
                val cSquare = Square(homeRow, 2)
                val bSquare = Square(homeRow, 1)
                val rook = state.pieceAt(homeRow, 0)
                if (rook?.type == PieceType.ROOK && rook.color == piece.color &&
                    state.pieceAt(dSquare) == null &&
                    state.pieceAt(cSquare) == null &&
                    state.pieceAt(bSquare) == null &&
                    !isSquareAttacked(state, dSquare, enemy) &&
                    !isSquareAttacked(state, cSquare, enemy)
                ) {
                    moves.add(Move(from, cSquare, piece, isCastleQueenSide = true))
                }
            }
        }

        return moves
    }

    fun applyMoveToState(state: BoardState, move: Move): BoardState {
        val board = state.squares.toMutableList()
        val fromIdx = move.from.row * 8 + move.from.col
        val toIdx = move.to.row * 8 + move.to.col

        board[fromIdx] = null

        if (move.isEnPassant) {
            // Captured pawn sits on the same row as the moving pawn and destination column
            board[move.from.row * 8 + move.to.col] = null
        }

        if (move.isCastleKingSide) {
            val row = move.from.row
            board[row * 8 + 5] = board[row * 8 + 7]
            board[row * 8 + 7] = null
        } else if (move.isCastleQueenSide) {
            val row = move.from.row
            board[row * 8 + 3] = board[row * 8 + 0]
            board[row * 8 + 0] = null
        }

        val placedPiece = if (move.promotion != null) {
            Piece(move.promotion, move.piece.color)
        } else {
            move.piece
        }
        board[toIdx] = placedPiece

        // Update castling rights
        var wK = state.castlingRights.whiteKingSide
        var wQ = state.castlingRights.whiteQueenSide
        var bK = state.castlingRights.blackKingSide
        var bQ = state.castlingRights.blackQueenSide

        when {
            move.piece.type == PieceType.KING && move.piece.color == PieceColor.WHITE -> {
                wK = false; wQ = false
            }
            move.piece.type == PieceType.KING && move.piece.color == PieceColor.BLACK -> {
                bK = false; bQ = false
            }
        }
        if (move.from == Square(7, 0) || move.to == Square(7, 0)) wQ = false
        if (move.from == Square(7, 7) || move.to == Square(7, 7)) wK = false
        if (move.from == Square(0, 0) || move.to == Square(0, 0)) bQ = false
        if (move.from == Square(0, 7) || move.to == Square(0, 7)) bK = false

        // Update en passant square (only set after a 2-square pawn push)
        val nextEnPassant = if (
            move.piece.type == PieceType.PAWN && abs(move.to.row - move.from.row) == 2
        ) {
            Square((move.from.row + move.to.row) / 2, move.from.col)
        } else {
            null
        }

        val nextHalfMove = if (move.piece.type == PieceType.PAWN || move.isCapture) {
            0
        } else {
            state.halfMoveClock + 1
        }
        val nextFullMove = if (state.activeColor == PieceColor.BLACK) {
            state.fullMoveNumber + 1
        } else {
            state.fullMoveNumber
        }

        return BoardState(
            squares = board,
            activeColor = state.activeColor.opposite(),
            castlingRights = CastlingRights(wK, wQ, bK, bQ),
            enPassantTarget = nextEnPassant,
            halfMoveClock = nextHalfMove,
            fullMoveNumber = nextFullMove,
        )
    }

    /**
     * Generates Standard Algebraic Notation (e.g., e4, Nf3, exd5, Rad1, O-O, e8=Q+, Qh5#).
     */
    fun formatSan(
        beforeState: BoardState,
        move: Move,
        afterState: BoardState,
        legalMovesBefore: List<Move>,
    ): String {
        val sb = StringBuilder()

        when {
            move.isCastleKingSide -> sb.append("O-O")
            move.isCastleQueenSide -> sb.append("O-O-O")
            move.piece.type == PieceType.PAWN -> {
                if (move.isCapture) {
                    sb.append(move.from.fileChar)
                    sb.append('x')
                }
                sb.append(move.to.toAlgebraic())
                move.promotion?.let {
                    sb.append('=')
                    sb.append(it.sanLetter)
                }
            }
            else -> {
                sb.append(move.piece.type.sanLetter)
                val ambiguities = legalMovesBefore.filter { other ->
                    other.from != move.from &&
                        other.to == move.to &&
                        other.piece.type == move.piece.type
                }
                if (ambiguities.isNotEmpty()) {
                    val sameFile = ambiguities.any { it.from.col == move.from.col }
                    val sameRank = ambiguities.any { it.from.row == move.from.row }
                    if (!sameFile) {
                        sb.append(move.from.fileChar)
                    } else if (!sameRank) {
                        sb.append(move.from.rankChar)
                    } else {
                        sb.append(move.from.toAlgebraic())
                    }
                }
                if (move.isCapture) sb.append('x')
                sb.append(move.to.toAlgebraic())
            }
        }

        val opponentInCheck = isInCheck(afterState, afterState.activeColor)
        if (opponentInCheck) {
            val hasEscape = generateAllLegalMoves(afterState).isNotEmpty()
            sb.append(if (hasEscape) '+' else '#')
        }

        return sb.toString()
    }

    fun isInsufficientMaterial(state: BoardState): Boolean {
        val whitePieces = mutableListOf<Pair<PieceType, Square>>()
        val blackPieces = mutableListOf<Pair<PieceType, Square>>()

        for (i in 0 until 64) {
            val p = state.squares[i] ?: continue
            if (p.type == PieceType.KING) continue
            val pair = p.type to Square(i / 8, i % 8)
            if (p.color == PieceColor.WHITE) whitePieces.add(pair) else blackPieces.add(pair)
        }

        val wCount = whitePieces.size
        val bCount = blackPieces.size

        // K vs K
        if (wCount == 0 && bCount == 0) return true

        // K + minor vs K
        if (wCount == 1 && bCount == 0) {
            val type = whitePieces[0].first
            if (type == PieceType.BISHOP || type == PieceType.KNIGHT) return true
        }
        if (bCount == 1 && wCount == 0) {
            val type = blackPieces[0].first
            if (type == PieceType.BISHOP || type == PieceType.KNIGHT) return true
        }

        // K + B vs K + B on same-colored squares
        if (wCount == 1 && bCount == 1 &&
            whitePieces[0].first == PieceType.BISHOP &&
            blackPieces[0].first == PieceType.BISHOP
        ) {
            return whitePieces[0].second.isLight == blackPieces[0].second.isLight
        }

        return false
    }

    fun evaluateTerminalStatus(
        state: BoardState,
        positionCounts: Map<String, Int>,
    ): GameResult {
        val legalMoves = generateAllLegalMoves(state)
        if (legalMoves.isEmpty()) {
            return if (isInCheck(state, state.activeColor)) {
                GameResult.Checkmate(winner = state.activeColor.opposite())
            } else {
                GameResult.Stalemate
            }
        }
        if (isInsufficientMaterial(state)) return GameResult.DrawInsufficientMaterial
        if (state.halfMoveClock >= 100) return GameResult.DrawFiftyMove
        val currentKey = state.toPositionKey()
        if ((positionCounts[currentKey] ?: 0) >= 3) return GameResult.DrawThreefold
        return GameResult.Ongoing
    }

    /**
     * Computes captured pieces and net material score from the board itself
     * (handles pawn promotions accurately).
     */
    fun computeMaterial(state: BoardState): MaterialSummary {
        val whiteCounts = mutableMapOf<PieceType, Int>()
        val blackCounts = mutableMapOf<PieceType, Int>()

        for (piece in state.squares) {
            if (piece == null || piece.type == PieceType.KING) continue
            val map = if (piece.color == PieceColor.WHITE) whiteCounts else blackCounts
            map[piece.type] = (map[piece.type] ?: 0) + 1
        }

        val capturedByWhite = mutableListOf<PieceType>()
        val capturedByBlack = mutableListOf<PieceType>()
        var whiteScore = 0
        var blackScore = 0

        for (type in DISPLAY_ORDER) {
            val w = whiteCounts[type] ?: 0
            val b = blackCounts[type] ?: 0
            whiteScore += w * type.materialValue
            blackScore += b * type.materialValue

            val startCount = STARTING_COUNTS[type] ?: 0
            val blackMissing = (startCount - b).coerceAtLeast(0)
            val whiteMissing = (startCount - w).coerceAtLeast(0)
            repeat(blackMissing) { capturedByWhite.add(type) }
            repeat(whiteMissing) { capturedByBlack.add(type) }
        }

        return MaterialSummary(
            capturedByWhite = capturedByWhite,
            capturedByBlack = capturedByBlack,
            advantage = whiteScore - blackScore,
        )
    }
}
