package com.example

import com.example.engine.BoardState
import com.example.engine.ChessRules
import com.example.engine.GameEngine
import com.example.engine.GameResult
import com.example.engine.PieceColor
import com.example.engine.PieceType
import com.example.engine.Square
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChessRulesTest {

    private fun sq(coord: String): Square = Square.fromAlgebraic(coord)!!

    @Test
    fun initialPositionHas20LegalMoves() {
        val state = BoardState.initial()
        val moves = ChessRules.generateAllLegalMoves(state)
        assertEquals(20, moves.size)
        assertFalse(ChessRules.isInCheck(state, PieceColor.WHITE))
        assertEquals(BoardState.STARTING_FEN, state.toFen())
    }

    @Test
    fun foolsMateProducesCheckmateAndHashSan() {
        val engine = GameEngine()
        assertTrue(engine.makeMove(sq("f2"), sq("f3")))
        assertTrue(engine.makeMove(sq("e7"), sq("e5")))
        assertTrue(engine.makeMove(sq("g2"), sq("g4")))
        assertTrue(engine.makeMove(sq("d8"), sq("h4")))

        assertEquals(GameResult.Checkmate(PieceColor.BLACK), engine.result)
        assertEquals("Qh4#", engine.history.last().san)
    }

    @Test
    fun scholarsMateProducesCheckmate() {
        val engine = GameEngine()
        assertTrue(engine.makeUciMove("e2e4"))
        assertTrue(engine.makeUciMove("e7e5"))
        assertTrue(engine.makeUciMove("d1h5"))
        assertTrue(engine.makeUciMove("b8c6"))
        assertTrue(engine.makeUciMove("f1c4"))
        assertTrue(engine.makeUciMove("g8f6"))
        assertTrue(engine.makeUciMove("h5f7"))

        assertEquals(GameResult.Checkmate(PieceColor.WHITE), engine.result)
        assertEquals("Qxf7#", engine.history.last().san)
    }

    @Test
    fun stalemateDetectedCorrectly() {
        // Black king trapped on a8 by white queen on c7 and king on b6
        val fen = "k7/2Q5/1K6/8/8/8/8/8 b - - 0 1"
        val engine = GameEngine(BoardState.fromFen(fen))
        assertEquals(GameResult.Stalemate, engine.result)
    }

    @Test
    fun castlingKingSideAndQueenSideChecksLegality() {
        val fen = "r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1"
        val engine = GameEngine(BoardState.fromFen(fen))
        val targets = engine.legalTargetsFrom(sq("e1"))
        assertTrue(sq("g1") in targets)
        assertTrue(sq("c1") in targets)

        assertTrue(engine.makeMove(sq("e1"), sq("g1")))
        assertEquals("O-O", engine.history.last().san)
        assertEquals(PieceType.KING, engine.boardState.pieceAt(sq("g1"))?.type)
        assertEquals(PieceType.ROOK, engine.boardState.pieceAt(sq("f1"))?.type)
        assertFalse(engine.boardState.castlingRights.whiteKingSide)
        assertFalse(engine.boardState.castlingRights.whiteQueenSide)

        // Attack through f8 blocks black kingside castling
        val blockedFen = "r3k2r/5R2/8/8/8/8/8/4K3 b kq - 0 1"
        val blockedEngine = GameEngine(BoardState.fromFen(blockedFen))
        val blackTargets = blockedEngine.legalTargetsFrom(sq("e8"))
        assertFalse(sq("g8") in blackTargets)
        assertTrue(sq("c8") in blackTargets)
    }

    @Test
    fun enPassantCaptureRemovesPassedPawnAndSetsSan() {
        val engine = GameEngine()
        assertTrue(engine.makeUciMove("e2e4"))
        assertTrue(engine.makeUciMove("a7a6"))
        assertTrue(engine.makeUciMove("e4e5"))
        assertTrue(engine.makeUciMove("d7d5"))
        assertEquals(sq("d6"), engine.boardState.enPassantTarget)

        assertTrue(engine.makeMove(sq("e5"), sq("d6")))
        assertEquals("exd6", engine.history.last().san)
        assertNull(engine.boardState.pieceAt(sq("d5")))
        assertEquals(PieceType.PAWN, engine.boardState.pieceAt(sq("d6"))?.type)
    }

    @Test
    fun enPassantForbiddenWhenItExposesKingHorizontally() {
        // White king e5, white pawn d5, black pawn c5 (just moved c7-c5), black rook a5
        val fen = "4k3/8/8/r2PK3/8/8/8/8 w - c6 0 1"
        val engine = GameEngine(BoardState.fromFen(fen))
        val targets = engine.legalTargetsFrom(sq("d5"))
        assertFalse(sq("c6") in targets)
    }

    @Test
    fun pawnPromotionSupportsAllChoicesAndUndo() {
        val fen = "4k3/P7/8/8/8/8/8/4K3 w - - 0 1"
        val engine = GameEngine(BoardState.fromFen(fen))
        assertTrue(engine.isPromotionMove(sq("a7"), sq("a8")))
        assertTrue(engine.makeMove(sq("a7"), sq("a8"), PieceType.KNIGHT))
        assertEquals("a8=N", engine.history.last().san)
        assertEquals(PieceType.KNIGHT, engine.boardState.pieceAt(sq("a8"))?.type)

        assertTrue(engine.undoLastMove())
        assertEquals(PieceType.PAWN, engine.boardState.pieceAt(sq("a7"))?.type)
        assertNull(engine.boardState.pieceAt(sq("a8")))
    }

    @Test
    fun threefoldRepetitionTriggersDraw() {
        val engine = GameEngine()
        // Repeat starting position 3 times via knight shuffles
        engine.makeUciMove("g1f3")
        engine.makeUciMove("g8f6")
        engine.makeUciMove("f3g1")
        engine.makeUciMove("f6g8") // 2nd occurrence

        engine.makeUciMove("g1f3")
        engine.makeUciMove("g8f6")
        engine.makeUciMove("f3g1")
        engine.makeUciMove("f6g8") // 3rd occurrence

        assertEquals(GameResult.DrawThreefold, engine.result)

        // Undo brings game back to Ongoing
        assertTrue(engine.undoLastMove())
        assertEquals(GameResult.Ongoing, engine.result)
    }

    @Test
    fun fiftyMoveRuleTriggersDraw() {
        val fen = "4k3/8/8/8/8/8/8/4K2R w - - 99 50"
        val engine = GameEngine(BoardState.fromFen(fen))
        assertEquals(GameResult.Ongoing, engine.result)
        assertTrue(engine.makeUciMove("h1h2"))
        assertEquals(GameResult.DrawFiftyMove, engine.result)
    }

    @Test
    fun insufficientMaterialChecks() {
        assertTrue(ChessRules.isInsufficientMaterial(BoardState.fromFen("4k3/8/8/8/8/8/8/4K3 w - - 0 1")))
        assertTrue(ChessRules.isInsufficientMaterial(BoardState.fromFen("4k3/8/8/8/8/8/8/4KB2 w - - 0 1")))
        assertTrue(ChessRules.isInsufficientMaterial(BoardState.fromFen("4k3/8/8/8/8/8/8/4KN2 w - - 0 1")))
        // Same color bishops: c1 (dark) and f8 (dark)? c1 is col2+row7=9(dark), f8 is col5+row0=5(dark)
        assertTrue(ChessRules.isInsufficientMaterial(BoardState.fromFen("4kb2/8/8/8/8/8/8/2B1K3 w - - 0 1")))
        // Opposite color bishops: c1 (dark) and e7 (light)? Wait c8 is col2+row0=2(light)
        assertFalse(ChessRules.isInsufficientMaterial(BoardState.fromFen("2b1k3/8/8/8/8/8/8/2B1K3 w - - 0 1")))
    }

    @Test
    fun disambiguatesTwoKnightsMovingToSameSquare() {
        val fen = "4k3/8/8/8/8/1N3N2/8/4K3 w - - 0 1"
        val engine = GameEngine(BoardState.fromFen(fen))
        assertTrue(engine.makeMove(sq("b3"), sq("d2")))
        assertEquals("Nbd2", engine.history.last().san)
    }

    @Test
    fun resignAndDrawAgreementEndGame() {
        val engine1 = GameEngine()
        engine1.resign(PieceColor.WHITE)
        assertEquals(GameResult.Resignation(PieceColor.BLACK), engine1.result)

        val engine2 = GameEngine()
        engine2.agreeDraw()
        assertEquals(GameResult.DrawAgreement, engine2.result)
        assertNotNull(engine2.boardState)
    }

    @Test
    fun gameViewModelInitializesAndPlaysMoves() {
        val vm = com.example.ui.state.GameViewModel()
        assertEquals(com.example.ui.state.AppScreen.HOME, vm.uiState.value.screen)
        vm.startLocalTwoPlayer()
        assertEquals(com.example.ui.state.AppScreen.GAME, vm.uiState.value.screen)
        vm.onSquareTapped(sq("e2"))
        assertEquals(sq("e2"), vm.uiState.value.selectedSquare)
        assertTrue(sq("e4") in vm.uiState.value.legalTargets)
        vm.onSquareTapped(sq("e4"))
        assertEquals(1, vm.uiState.value.history.size)
        assertEquals("e4", vm.uiState.value.history.last().san)
        vm.undoMove()
        assertEquals(0, vm.uiState.value.history.size)
    }
}
