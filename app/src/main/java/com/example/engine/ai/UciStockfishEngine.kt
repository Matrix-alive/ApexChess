package com.example.engine.ai

import android.os.Build
import com.example.engine.BoardState
import com.example.engine.ChessRules
import com.example.engine.Move
import com.example.engine.PieceType
import com.example.engine.Square
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter

/**
 * Plug-and-play native UCI bridge for Stockfish 19 and OEX chess engines.
 *
 * Checks an explicitly selected OEX binary path first, then `nativeLibraryDir/libstockfish.so`.
 * Validates every FEN strictly before sending commands because Stockfish 19 terminates immediately
 * on malformed FEN/UCI input. Captures clear failure messages so Android 10+ W^X execution blocks
 * degrade gracefully to the built-in Kotlin engine without crashing.
 */
class UciStockfishEngine(
    private val nativeLibraryDir: String?,
    @Volatile private var customBinaryPath: String? = null,
    private val threads: Int = 2,
    private val hashMb: Int = 32,
) : AiEngine {

    private val mutex = Mutex()
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var reader: BufferedReader? = null
    private var runningBinaryPath: String? = null
    private var isInitialized = false

    @Volatile
    var lastError: String? = null
        private set

    fun setCustomBinaryPath(path: String?) {
        if (customBinaryPath != path) {
            customBinaryPath = path
            lastError = null
            shutdownInternal()
        }
    }

    fun getCustomBinaryPath(): String? = customBinaryPath

    fun findBinary(): File? {
        customBinaryPath?.takeIf { it.isNotBlank() }?.let { path ->
            val custom = File(path)
            if (custom.isFile && custom.canExecute()) return custom
        }
        nativeLibraryDir?.takeIf { it.isNotBlank() }?.let { dir ->
            val bundled = File(dir, STOCKFISH_BINARY_NAME)
            if (bundled.isFile && bundled.canExecute()) return bundled
        }
        return null
    }

    fun isAvailable(): Boolean = findBinary() != null

    override fun detectBackend(): AiEngineBackend =
        if (isAvailable()) AiEngineBackend.STOCKFISH_19 else AiEngineBackend.BUILTIN

    override suspend fun getBestMove(fen: String, botLevel: BotLevel): Move? =
        withContext(Dispatchers.IO) {
            if (!FenValidator.isValid(fen)) {
                lastError = "Invalid chess position (FEN rejected before UCI call)."
                return@withContext null
            }
            val binary = findBinary() ?: run {
                lastError = "Engine binary not found or not executable."
                return@withContext null
            }

            mutex.withLock {
                try {
                    if (!ensureStarted(binary)) {
                        if (lastError == null) {
                            lastError = "UCI engine did not respond to initialization."
                        }
                        return@withLock null
                    }
                    val w = writer ?: return@withLock null
                    val r = reader ?: return@withLock null

                    // Configure threads/hash/skill safely for mid-range phone memory
                    sendLine(w, "setoption name Threads value $threads")
                    sendLine(w, "setoption name Hash value $hashMb")
                    sendLine(w, "setoption name Skill Level value ${botLevel.uciSkillLevel.coerceIn(0, 20)}")
                    sendLine(w, "isready")
                    if (!awaitToken(r, "readyok", READY_TIMEOUT_MS)) {
                        lastError = "UCI engine timed out waiting for readyok."
                        shutdownInternal()
                        return@withLock null
                    }

                    sendLine(w, "position fen ${fen.trim()}")
                    sendLine(w, "go movetime ${botLevel.uciMoveTimeMs.coerceAtLeast(50)}")

                    val bestMoveUci = awaitBestMove(r, botLevel.uciMoveTimeMs + 2500L)
                        ?: run {
                            lastError = "UCI engine exited before returning bestmove."
                            shutdownInternal()
                            return@withLock null
                        }

                    lastError = null
                    val boardState = BoardState.fromFen(fen)
                    resolveUciToLegalMove(boardState, bestMoveUci)
                } catch (e: SecurityException) {
                    lastError = "Android security policy blocked external engine execution."
                    shutdownInternal()
                    null
                } catch (e: Exception) {
                    lastError = formatLaunchException(e)
                    shutdownInternal()
                    null
                }
            }
        }

    override fun shutdown() {
        shutdownInternal()
    }

    private suspend fun ensureStarted(binary: File): Boolean {
        if (isProcessAlive(process) && isInitialized && runningBinaryPath == binary.absolutePath) {
            return true
        }
        shutdownInternal()

        val started = ProcessBuilder(binary.absolutePath)
            .redirectErrorStream(true)
            .start()
        val w = BufferedWriter(OutputStreamWriter(started.outputStream))
        val r = BufferedReader(InputStreamReader(started.inputStream))

        process = started
        writer = w
        reader = r
        runningBinaryPath = binary.absolutePath

        sendLine(w, "uci")
        val uciOk = awaitToken(r, "uciok", UCI_INIT_TIMEOUT_MS)
        if (!uciOk) {
            lastError = "Selected binary did not reply with uciok."
            shutdownInternal()
            return false
        }
        isInitialized = true
        return true
    }

    private fun sendLine(w: BufferedWriter, command: String) {
        w.write(command)
        w.newLine()
        w.flush()
    }

    private suspend fun awaitToken(
        r: BufferedReader,
        token: String,
        timeoutMs: Long,
    ): Boolean = withTimeoutOrNull(timeoutMs) {
        while (true) {
            val line = r.readLine() ?: return@withTimeoutOrNull false
            if (line.trim() == token) return@withTimeoutOrNull true
        }
        false
    } ?: false

    private suspend fun awaitBestMove(
        r: BufferedReader,
        timeoutMs: Long,
    ): String? = withTimeoutOrNull(timeoutMs) {
        while (true) {
            val line = r.readLine() ?: return@withTimeoutOrNull null
            parseBestMove(line)?.let { return@withTimeoutOrNull it }
        }
        null
    }

    private fun shutdownInternal() {
        runCatching {
            writer?.let {
                it.write("quit")
                it.newLine()
                it.flush()
            }
        }
        runCatching { writer?.close() }
        runCatching { reader?.close() }
        runCatching { destroyProcess(process) }
        writer = null
        reader = null
        process = null
        runningBinaryPath = null
        isInitialized = false
    }

    private fun isProcessAlive(proc: Process?): Boolean {
        proc ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            proc.isAlive
        } else {
            try {
                proc.exitValue()
                false
            } catch (_: IllegalThreadStateException) {
                true
            }
        }
    }

    private fun destroyProcess(proc: Process?) {
        proc ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            proc.destroyForcibly()
        } else {
            proc.destroy()
        }
    }

    companion object {
        const val STOCKFISH_BINARY_NAME = "libstockfish.so"
        private const val UCI_INIT_TIMEOUT_MS = 4000L
        private const val READY_TIMEOUT_MS = 3000L

        internal fun formatLaunchException(e: Exception): String {
            val msg = e.message.orEmpty()
            return when {
                msg.contains("error=13", ignoreCase = true) ||
                    msg.contains("permission denied", ignoreCase = true) ||
                    msg.contains("EACCES", ignoreCase = true) ->
                    "Android blocked executing the copied engine binary."
                msg.contains("error=2", ignoreCase = true) ||
                    msg.contains("no such file", ignoreCase = true) ->
                    "Engine binary could not be found."
                msg.contains("exec format", ignoreCase = true) ->
                    "Engine binary architecture is incompatible with this phone."
                else -> "External engine failed to start."
            }
        }

        internal fun parseBestMove(uciLine: String): String? {
            val trimmed = uciLine.trim()
            if (!trimmed.startsWith("bestmove ")) return null
            val parts = trimmed.split(Regex("\\s+"))
            val token = parts.getOrNull(1) ?: return null
            if (token == "(none)" || token.length < 4 || token.length > 5) return null
            return token
        }

        internal fun resolveUciToLegalMove(state: BoardState, uci: String): Move? {
            if (uci.length < 4) return null
            val from = Square.fromAlgebraic(uci.substring(0, 2)) ?: return null
            val to = Square.fromAlgebraic(uci.substring(2, 4)) ?: return null
            val promo = uci.getOrNull(4)?.let { PieceType.fromFenChar(it) }
            val legal = ChessRules.generateLegalMoves(state, from)
            return legal.firstOrNull { it.to == to && it.promotion == promo }
        }
    }
}

/**
 * Orchestrates Stockfish 19 / selected OEX engine when available, with automatic
 * graceful fallback to the built-in pure Kotlin Alpha-Beta engine.
 */
class HybridAiEngine(
    val stockfishEngine: UciStockfishEngine,
    private val fallbackEngine: AlphaBetaAiEngine = AlphaBetaAiEngine(),
) : AiEngine {

    @Volatile
    private var preferExternal: Boolean = stockfishEngine.isAvailable()

    @Volatile
    private var activeExternalName: String? = null

    @Volatile
    var onFallback: ((String) -> Unit)? = null

    fun useBuiltInEngine() {
        preferExternal = false
        activeExternalName = null
        stockfishEngine.setCustomBinaryPath(null)
    }

    fun useExternalBinary(name: String, binaryPath: String) {
        activeExternalName = name
        preferExternal = true
        stockfishEngine.setCustomBinaryPath(binaryPath)
    }

    override fun detectBackend(): AiEngineBackend =
        if (preferExternal && stockfishEngine.isAvailable()) {
            AiEngineBackend.STOCKFISH_19
        } else {
            AiEngineBackend.BUILTIN
        }

    override suspend fun getBestMove(fen: String, botLevel: BotLevel): Move? {
        if (preferExternal && stockfishEngine.isAvailable()) {
            val stockfishMove = stockfishEngine.getBestMove(fen, botLevel)
            if (stockfishMove != null) return stockfishMove

            // External engine failed: fall back cleanly & notify UI once
            val failedName = activeExternalName ?: "External UCI engine"
            val detail = stockfishEngine.lastError ?: "Execution failed."
            useBuiltInEngine()
            onFallback?.invoke("$failedName couldn't run: $detail Switched to Built-in Engine.")
        }
        return fallbackEngine.getBestMove(fen, botLevel)
    }

    override fun shutdown() {
        stockfishEngine.shutdown()
        fallbackEngine.shutdown()
    }
}
