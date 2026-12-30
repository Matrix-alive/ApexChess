package com.example

import com.example.engine.BoardState
import com.example.engine.ChessRules
import com.example.engine.PieceColor
import com.example.engine.PieceType
import com.example.engine.Square
import com.example.engine.ai.AiEngine
import com.example.engine.ai.AiEngineBackend
import com.example.engine.ai.AlphaBetaAiEngine
import com.example.engine.ai.BotLevel
import com.example.engine.ai.FenValidator
import com.example.engine.ai.HybridAiEngine
import com.example.engine.ai.SideChoice
import com.example.engine.ai.UciStockfishEngine
import com.example.ui.state.GameViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
class AiEngineTest {

    private fun sq(coord: String): Square = Square.fromAlgebraic(coord)!!

    @Test
    fun fenValidatorAcceptsValidPositions() {
        assertTrue(FenValidator.isValid(BoardState.STARTING_FEN))
        assertTrue(FenValidator.isValid("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1"))
        assertTrue(FenValidator.isValid("rnbqkbnr/pppp1ppp/8/4pP2/8/8/PPPPP1PP/RNBQKBNR w KQkq e6 0 2"))
        assertTrue(FenValidator.isValid("4k3/8/8/8/8/8/8/4K3 b - - 12 40"))
    }

    @Test
    fun fenValidatorRejectsMalformedPositions() {
        assertFalse(FenValidator.isValid(""))
        assertFalse(FenValidator.isValid("not a fen string"))
        // Missing black king
        assertFalse(FenValidator.isValid("8/8/8/8/8/8/8/4K3 w - - 0 1"))
        // Two white kings
        assertFalse(FenValidator.isValid("4k3/8/8/8/8/8/4K3/4K3 w - - 0 1"))
        // Rank sum != 8
        assertFalse(FenValidator.isValid("rnbqkbnr/pppppppp/7/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"))
        // Duplicate castling rights
        assertFalse(FenValidator.isValid("r3k2r/8/8/8/8/8/8/R3K2R w KK - 0 1"))
        // Wrong en passant rank for active color
        assertFalse(FenValidator.isValid("rnbqkbnr/pppp1ppp/8/4pP2/8/8/PPPPP1PP/RNBQKBNR w KQkq e3 0 2"))
        // Negative halfmove clock
        assertFalse(FenValidator.isValid("4k3/8/8/8/8/8/8/4K3 w - - -1 1"))
    }

    @Test
    fun alphaBetaFindsMateInOne() = runTest {
        val engine = AlphaBetaAiEngine(random = Random(42))
        // White to move: Qh5xf7# is mate-in-1
        val fen = "r1bqkb1r/pppp1ppp/2n2n2/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR w KQkq - 4 4"
        val move = engine.getBestMove(fen, BotLevel.TACTICIAN)
        assertNotNull(move)
        assertEquals("h5f7", move!!.toUci())
    }

    @Test
    fun alphaBetaCapturesHangingQueen() = runTest {
        val engine = AlphaBetaAiEngine(random = Random(7))
        // Truly undefended black queen on e7 with black king on a8
        val undefendedFen = "k7/4q3/8/8/8/8/5PPP/4R1K1 w - - 0 1"
        val move = engine.getBestMove(undefendedFen, BotLevel.MASTER)
        assertNotNull(move)
        assertEquals("e1e7", move!!.toUci())

        // Pinned queen on e7 defended by king on e8: both Rxe7+ and Kf1 (defending rook & keeping pin) win cleanly
        val pinnedFen = "4k3/4q3/8/8/8/8/5PPP/4R1K1 w - - 0 1"
        val pinnedMove = engine.getBestMove(pinnedFen, BotLevel.MASTER)
        assertNotNull(pinnedMove)
        assertTrue(
            "Expected winning move e1e7 or g1f1, got ${pinnedMove!!.toUci()}",
            pinnedMove.toUci() == "e1e7" || pinnedMove.toUci() == "g1f1",
        )
    }

    @Test
    fun alphaBetaReturnsLegalMoveForAllBotLevels() = runTest {
        val engine = AlphaBetaAiEngine(random = Random(123))
        val state = BoardState.initial()
        val legalUcis = ChessRules.generateAllLegalMoves(state).map { it.toUci() }.toSet()

        for (bot in BotLevel.ALL) {
            val move = engine.getBestMove(BoardState.STARTING_FEN, bot)
            assertNotNull("Expected move for ${bot.name}", move)
            assertTrue("Move ${move!!.toUci()} not legal for ${bot.name}", move.toUci() in legalUcis)
        }
    }

    @Test
    fun alphaBetaHandlesCheckmateAndInvalidFenGracefully() = runTest {
        val engine = AlphaBetaAiEngine()
        val checkmateFen = "rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3"
        assertNull(engine.getBestMove(checkmateFen, BotLevel.MASTER))
        assertNull(engine.getBestMove("invalid fen", BotLevel.MASTER))
    }

    @Test
    fun stockfishBridgeFallsBackCleanlyWhenBinaryMissing() = runTest {
        val sf = UciStockfishEngine(nativeLibraryDir = "/nonexistent/path/to/libs")
        assertFalse(sf.isAvailable())
        assertEquals(AiEngineBackend.BUILTIN, sf.detectBackend())
        assertNull(sf.getBestMove(BoardState.STARTING_FEN, BotLevel.STOCKFISH_BOSS))

        val hybrid = HybridAiEngine(sf, AlphaBetaAiEngine(random = Random(9)))
        assertEquals(AiEngineBackend.BUILTIN, hybrid.detectBackend())
        val fallbackMove = hybrid.getBestMove(BoardState.STARTING_FEN, BotLevel.STOCKFISH_BOSS)
        assertNotNull(fallbackMove)
    }

    @Test
    fun stockfishParsesBestMoveAndPromotion() {
        assertEquals("e2e4", UciStockfishEngine.parseBestMove("bestmove e2e4 ponder e7e5"))
        assertEquals("a7a8q", UciStockfishEngine.parseBestMove("bestmove a7a8q"))
        assertNull(UciStockfishEngine.parseBestMove("bestmove (none)"))
        assertNull(UciStockfishEngine.parseBestMove("info depth 18 score cp 42"))

        val promoState = BoardState.fromFen("4k3/P7/8/8/8/8/8/4K3 w - - 0 1")
        val resolved = UciStockfishEngine.resolveUciToLegalMove(promoState, "a7a8q")
        assertNotNull(resolved)
        assertEquals(PieceType.QUEEN, resolved!!.promotion)
    }

    @Test
    fun viewModelVsAiAutoFlipsBlocksAiTurnAndUndoesPair() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(testDispatcher)
        try {
            val fakeEngine = object : AiEngine {
                override fun detectBackend(): AiEngineBackend = AiEngineBackend.BUILTIN
                override suspend fun getBestMove(fen: String, botLevel: BotLevel) =
                    ChessRules.generateAllLegalMoves(BoardState.fromFen(fen)).firstOrNull()
            }
            val vm = GameViewModel(aiEngine = fakeEngine)

            // Choose Black -> auto-flips and AI makes opening move as White
            vm.selectBot(BotLevel.NOVICE.copy(minThinkDelayMs = 0L))
            vm.selectSide(SideChoice.BLACK)
            vm.startVsAiMatch()
            assertTrue(vm.uiState.value.isBoardFlipped)
            assertTrue(vm.uiState.value.isAiTurn)

            // User cannot move while it's AI's turn
            vm.onSquareTapped(sq("e2"))
            assertNull(vm.uiState.value.selectedSquare)

            advanceUntilIdle()
            assertEquals(1, vm.uiState.value.history.size)
            assertEquals(PieceColor.BLACK, vm.uiState.value.boardState.activeColor)
            assertFalse(vm.uiState.value.isAiTurn)

            // Taps are ignored during the ~195ms slide animation so state never desyncs
            val aiAnim = vm.uiState.value.activeAnimation
            assertNotNull(aiAnim)
            vm.onSquareTapped(sq("e7"))
            assertNull(vm.uiState.value.selectedSquare)

            // Finish animation -> clears animation and unlocks input
            vm.onAnimationFinished(aiAnim!!.id)
            assertNull(vm.uiState.value.activeAnimation)
            assertNotNull(vm.uiState.value.pendingHaptic)
            vm.consumeHaptic()

            // Black plays e7-e5 -> finish slide -> AI replies -> finish slide -> 3 plies total
            vm.onSquareTapped(sq("e7"))
            vm.onSquareTapped(sq("e5"))
            vm.uiState.value.activeAnimation?.let { vm.onAnimationFinished(it.id) }
            advanceUntilIdle()
            vm.uiState.value.activeAnimation?.let { vm.onAnimationFinished(it.id) }
            assertEquals(3, vm.uiState.value.history.size)
            assertEquals(PieceColor.BLACK, vm.uiState.value.boardState.activeColor)

            // Undo removes AI reply + player's last move together -> back to 1 ply, Black's turn
            vm.undoMove()
            assertEquals(1, vm.uiState.value.history.size)
            assertEquals(PieceColor.BLACK, vm.uiState.value.boardState.activeColor)
            assertFalse(vm.uiState.value.isAiThinking)
            assertNotNull(vm.uiState.value.activeAnimation)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun soundToggleAndSlideAnimationsWorkForCastlingAndCaptures() {
        val vm = GameViewModel()
        assertTrue(vm.uiState.value.isSoundEnabled)
        vm.toggleSound()
        assertFalse(vm.uiState.value.isSoundEnabled)
        vm.toggleSound()
        assertTrue(vm.uiState.value.isSoundEnabled)

        vm.startLocalTwoPlayer()
        // Setup quick kingside castle for White: 1. e4 e5 2. Nf3 Nc6 3. Bc4 Nf6 4. O-O
        val movePairs = listOf(
            "e2" to "e4", "e7" to "e5",
            "g1" to "f3", "b8" to "c6",
            "f1" to "c4", "g8" to "f6",
        )
        for ((from, to) in movePairs) {
            vm.onSquareTapped(sq(from))
            vm.onSquareTapped(sq(to))
            vm.uiState.value.activeAnimation?.let { vm.onAnimationFinished(it.id) }
        }

        // Castle kingside: both King and Rook animate simultaneously
        vm.onSquareTapped(sq("e1"))
        vm.onSquareTapped(sq("g1"))
        val castleAnim = vm.uiState.value.activeAnimation
        assertNotNull(castleAnim)
        assertEquals(2, castleAnim!!.pieces.size)
        assertEquals(com.example.audio.ChessSoundEvent.CASTLE, castleAnim.soundEvent)
        vm.onAnimationFinished(castleAnim.id)

        // Capture test: Black Nxe4 keeps captured White pawn visible underneath during slide
        vm.onSquareTapped(sq("f6"))
        vm.onSquareTapped(sq("e4"))
        val captureAnim = vm.uiState.value.activeAnimation
        assertNotNull(captureAnim)
        assertTrue(captureAnim!!.isCapture)
        assertEquals(sq("e4"), captureAnim.capturedSquare)
        assertNotNull(captureAnim.capturedPiece)
        assertEquals(com.example.audio.ChessSoundEvent.CAPTURE, captureAnim.soundEvent)
        vm.onAnimationFinished(captureAnim.id)
        assertTrue(vm.uiState.value.pendingHaptic!!.firm)
    }
}
