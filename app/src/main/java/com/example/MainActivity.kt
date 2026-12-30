package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.audio.ChessSoundManager
import com.example.engine.ai.AlphaBetaAiEngine
import com.example.engine.ai.HybridAiEngine
import com.example.engine.ai.OexEngineManager
import com.example.engine.ai.UciStockfishEngine
import com.example.ui.screens.BotPickerScreen
import com.example.ui.screens.GameScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.state.AppScreen
import com.example.ui.state.GameViewModel
import com.example.ui.theme.ChessTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val appContext = applicationContext
        val nativeLibDir = appContext.applicationInfo.nativeLibraryDir
        setContent {
            ChessTheme {
                val vmFactory = remember(nativeLibDir) {
                    GameViewModel.Factory(
                        aiEngine = HybridAiEngine(
                            stockfishEngine = UciStockfishEngine(nativeLibraryDir = nativeLibDir),
                            fallbackEngine = AlphaBetaAiEngine(),
                        ),
                        soundManager = ChessSoundManager(appContext),
                        oexEngineManager = OexEngineManager(appContext),
                    )
                }
                val viewModel: GameViewModel = viewModel(factory = vmFactory)
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()

                Crossfade(
                    targetState = uiState.screen,
                    animationSpec = tween(220),
                    label = "screen_transition",
                ) { screen ->
                    when (screen) {
                        AppScreen.HOME -> {
                            HomeScreen(
                                onPlayVsAi = viewModel::openBotPicker,
                                onPlayLocalTwoPlayer = viewModel::startLocalTwoPlayer,
                            )
                        }

                        AppScreen.BOT_PICKER -> {
                            BackHandler {
                                viewModel.navigateHome()
                            }
                            BotPickerScreen(
                                selectedBot = uiState.selectedBot,
                                selectedSide = uiState.selectedSide,
                                engineBackend = uiState.engineBackend,
                                availableEngines = uiState.availableEngines,
                                selectedEngine = uiState.selectedEngine,
                                isScanningEngines = uiState.isScanningEngines,
                                isEnginePickerOpen = uiState.isEnginePickerOpen,
                                engineNotice = uiState.engineNotice,
                                oexDebugStatus = uiState.oexDebugStatus,
                                onSelectBot = viewModel::selectBot,
                                onSelectSide = viewModel::selectSide,
                                onOpenEnginePicker = viewModel::openEnginePickerSheet,
                                onCloseEnginePicker = viewModel::closeEnginePickerSheet,
                                onRefreshEngines = { viewModel.refreshOexEngines(restoreSelection = false) },
                                onSelectEngine = viewModel::selectEngine,
                                onDismissEngineNotice = viewModel::dismissEngineNotice,
                                onStartMatch = viewModel::startVsAiMatch,
                                onBack = viewModel::navigateHome,
                            )
                        }

                        AppScreen.GAME -> {
                            BackHandler {
                                viewModel.navigateHome()
                            }
                            GameScreen(
                                uiState = uiState,
                                onBackHome = viewModel::navigateHome,
                                onSquareTapped = viewModel::onSquareTapped,
                                onPieceDragStart = viewModel::onPieceDragStart,
                                onPieceDragEnd = viewModel::onPieceDragEnd,
                                onFlipBoard = viewModel::flipBoard,
                                onUndo = viewModel::undoMove,
                                onRequestNewGame = viewModel::requestNewGame,
                                onConfirmNewGame = viewModel::confirmNewGame,
                                onRequestDraw = viewModel::requestDraw,
                                onConfirmDraw = viewModel::confirmDraw,
                                onRequestResign = viewModel::requestResign,
                                onConfirmResign = viewModel::confirmResign,
                                onOpenHistory = viewModel::openMoveHistory,
                                onDismissDialog = viewModel::dismissDialog,
                                onConfirmPromotion = viewModel::confirmPromotion,
                                onCancelPromotion = viewModel::cancelPromotion,
                                onRematch = viewModel::rematch,
                                onDismissGameOver = viewModel::dismissGameOverDialog,
                                onToggleSound = viewModel::toggleSound,
                                onAnimationFinished = viewModel::onAnimationFinished,
                                onConsumeHaptic = viewModel::consumeHaptic,
                                onDismissEngineNotice = viewModel::dismissEngineNotice,
                            )
                        }
                    }
                }
            }
        }
    }
}
