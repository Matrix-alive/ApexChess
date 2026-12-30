package com.example

import com.example.engine.BoardState
import com.example.engine.ai.AiEngineBackend
import com.example.engine.ai.AlphaBetaAiEngine
import com.example.engine.ai.BotLevel
import com.example.engine.ai.DiscoveredEngine
import com.example.engine.ai.HybridAiEngine
import com.example.engine.ai.OexEngineManager
import com.example.engine.ai.OexScanResult
import com.example.engine.ai.UciStockfishEngine
import com.example.ui.state.GameViewModel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.xmlpull.v1.XmlPullParserFactory
import java.io.IOException
import java.io.StringReader
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
class OexEngineTest {

    @Test
    fun parsesStandardOexEngineListXmlWithAbiFiltering() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <enginelist>
                <engine
                    name="Stockfish 19"
                    filename="stockfish_19_arm64"
                    target="arm64-v8a"
                    authority="org.stockfish.oex.provider"
                    license="GPLv3" />
                <engine
                    name="Stockfish 19 x86"
                    filename="stockfish_19_x86"
                    target="x86"
                    authority="org.stockfish.oex.provider" />
                <engine
                    name="Universal Engine"
                    filename="universal_bin" />
            </enginelist>
        """.trimIndent()

        val factory = XmlPullParserFactory.newInstance()
        val parser = factory.newPullParser()
        parser.setInput(StringReader(xml))

        val engines = OexEngineManager.parseEngineListXml(
            parser = parser,
            packageName = "org.stockfish.oex",
            defaultAuthority = "org.stockfish.oex.default",
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
            sourceNativeLibDir = null,
        )

        assertEquals(2, engines.size)
        val sf = engines[0]
        assertEquals("Stockfish 19", sf.name)
        assertEquals("org.stockfish.oex:stockfish_19_arm64", sf.id)
        assertEquals("org.stockfish.oex.provider", sf.authority)
        assertEquals("content://org.stockfish.oex.provider/stockfish_19_arm64", sf.contentUriString)
        assertEquals("Stockfish 19 (OEX)", sf.badgeText)
        assertFalse(sf.isBuiltIn)

        val universal = engines[1]
        assertEquals("Universal Engine", universal.name)
        assertEquals("org.stockfish.oex.default", universal.authority)
    }

    @Test
    fun abiCompatibilityMatchesCommonAndroidTargets() {
        assertTrue(OexEngineManager.isAbiCompatible(null, listOf("arm64-v8a")))
        assertTrue(OexEngineManager.isAbiCompatible("all", listOf("arm64-v8a")))
        assertTrue(OexEngineManager.isAbiCompatible("universal", listOf("arm64-v8a")))
        assertTrue(OexEngineManager.isAbiCompatible("arm64-v8a|armeabi-v7a", listOf("armeabi-v7a")))
        assertTrue(OexEngineManager.isAbiCompatible("arm64-v8a", listOf("arm64-v8a")))
        assertTrue(OexEngineManager.isAbiCompatible("arm64", listOf("arm64-v8a")))
        assertTrue(OexEngineManager.isAbiCompatible("armv7", listOf("armeabi-v7a")))
        assertFalse(OexEngineManager.isAbiCompatible("x86_64", listOf("arm64-v8a", "armeabi-v7a")))
    }

    @Test
    fun parsesRootAuthorityAndFileAttributeFallback() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <enginelist authority="com.stockfish141.oex">
                <engine
                    name="Stockfish 19"
                    file="sf19_arm64"
                    target="arm64-v8a|armeabi-v7a" />
            </enginelist>
        """.trimIndent()

        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(StringReader(xml))

        val engines = OexEngineManager.parseEngineListXml(
            parser = parser,
            packageName = "com.stockfish141",
            defaultAuthority = null,
            supportedAbis = listOf("arm64-v8a"),
            sourceNativeLibDir = null,
        )

        assertEquals(1, engines.size)
        assertEquals("com.stockfish141.oex", engines[0].authority)
        assertEquals("sf19_arm64", engines[0].fileName)
        assertEquals("content://com.stockfish141.oex/sf19_arm64", engines[0].contentUriString)
    }

    @Test
    fun scanResultDebugSummaryFormatsPackagesAndErrors() {
        val empty = OexScanResult(
            engines = listOf(DiscoveredEngine.BUILT_IN),
            matchedPackageCount = 0,
        )
        assertEquals("OEX scan: 0 pkgs matched", empty.debugSummary)

        val withError = OexScanResult(
            engines = listOf(DiscoveredEngine.BUILT_IN),
            matchedPackageCount = 1,
            matchedPackages = listOf("com.stockfish141"),
            errors = listOf("com.stockfish141: enginelist.xml metadata missing"),
        )
        assertEquals(
            "OEX scan: 1 pkg matched (com.stockfish141) · com.stockfish141: enginelist.xml metadata missing",
            withError.debugSummary,
        )
    }

    @Test
    fun botLevelsMapToExpectedUciSkillLevelsAndMovetimes() {
        assertEquals(1, BotLevel.NOVICE.uciSkillLevel)
        assertEquals(300, BotLevel.NOVICE.uciMoveTimeMs)
        assertEquals(5, BotLevel.CLUB_PLAYER.uciSkillLevel)
        assertEquals(500, BotLevel.CLUB_PLAYER.uciMoveTimeMs)
        assertEquals(10, BotLevel.TACTICIAN.uciSkillLevel)
        assertEquals(750, BotLevel.TACTICIAN.uciMoveTimeMs)
        assertEquals(15, BotLevel.MASTER.uciSkillLevel)
        assertEquals(1000, BotLevel.MASTER.uciMoveTimeMs)
        assertEquals(20, BotLevel.STOCKFISH_BOSS.uciSkillLevel)
        assertEquals(1400, BotLevel.STOCKFISH_BOSS.uciMoveTimeMs)
    }

    @Test
    fun launchExceptionsTranslateToReadableFallbackReasons() {
        assertTrue(
            UciStockfishEngine.formatLaunchException(IOException("error=13, Permission denied"))
                .contains("blocked", ignoreCase = true)
        )
        assertTrue(
            UciStockfishEngine.formatLaunchException(IOException("Exec format error"))
                .contains("architecture", ignoreCase = true)
        )
    }

    @Test
    fun hybridEngineAndViewModelInitializeAndFallbackCleanly() = runTest {
        val sf = UciStockfishEngine(nativeLibraryDir = "/nonexistent")
        val hybrid = HybridAiEngine(sf, AlphaBetaAiEngine(random = Random(11)))
        assertEquals(AiEngineBackend.BUILTIN, hybrid.detectBackend())
        assertNotNull(hybrid.getBestMove(BoardState.STARTING_FEN, BotLevel.NOVICE))

        // Verify ViewModel initializes cleanly without null pointer exceptions in constructor
        val vm = GameViewModel(
            aiEngine = hybrid,
            oexEngineManager = OexEngineManager(context = null),
        )
        assertEquals(DiscoveredEngine.BUILTIN_ID, vm.uiState.value.selectedEngine.id)
        assertEquals("Built-in Engine", vm.uiState.value.selectedEngine.badgeText)
        assertEquals(1, vm.uiState.value.availableEngines.size)
        vm.openEnginePickerSheet()
        assertTrue(vm.uiState.value.isEnginePickerOpen)
        vm.closeEnginePickerSheet()
        assertFalse(vm.uiState.value.isEnginePickerOpen)
    }
}
