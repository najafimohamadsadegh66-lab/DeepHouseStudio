package com.deephousestudio.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.deephousestudio.app.audio.KotlinAudioEngine
import com.deephousestudio.app.ui.screens.HomeScreen
import com.deephousestudio.app.ui.screens.MainStudioScreen
import com.deephousestudio.app.ui.screens.NewProjectScreen
import com.deephousestudio.app.ui.screens.VoiceIdeaScreen
import com.deephousestudio.app.ui.viewmodel.StudioViewModel

@Composable
fun DeepHouseNavHost(
    studioViewModel: StudioViewModel = viewModel()
) {
    val navController = rememberNavController()
    val uiState by studioViewModel.uiState.collectAsState()

    NavHost(
        navController = navController,
        startDestination = Screen.Home.route
    ) {
        composable(Screen.Home.route) {
            HomeScreen(
                activeProject = uiState.activeProject,
                onNewProjectClick = {
                    navController.navigate(Screen.NewProject.route)
                },
                onContinueProjectClick = {
                    navController.navigate(Screen.MainStudio.route)
                },
                onVoiceIdeaClick = {
                    studioViewModel.refreshRecordings()
                    navController.navigate(Screen.VoiceIdeas.route)
                }
            )
        }

        composable(Screen.NewProject.route) {
            NewProjectScreen(
                onBackClick = {
                    navController.popBackStack()
                },
                onCreateProject = { name, bpm, preset ->
                    studioViewModel.createProject(name, bpm, preset)
                    navController.navigate(Screen.MainStudio.route) {
                        popUpTo(Screen.Home.route)
                    }
                }
            )
        }

        composable(Screen.MainStudio.route) {
            MainStudioScreen(
                project = uiState.activeProject,
                isPlaying = uiState.isPlaying,
                currentStep = uiState.currentStep,
                onBackToHome = {
                    navController.popBackStack(Screen.Home.route, inclusive = false)
                },
                onTogglePlayStop = {
                    studioViewModel.togglePlayStop()
                },
                onBpmChange = { newBpm ->
                    studioViewModel.updateActiveBpm(newBpm)
                },
                onTestKick = {
                    studioViewModel.previewInstrument(36, KotlinAudioEngine.INST_KICK)
                },
                onTestBass = {
                    studioViewModel.previewInstrument(33, KotlinAudioEngine.INST_BASS)
                },
                onTestChord = {
                    studioViewModel.previewChord(
                        notes = listOf(57, 60, 64, 67),
                        instrumentId = KotlinAudioEngine.INST_EPIANO
                    )
                }
            )
        }

        composable(Screen.VoiceIdeas.route) {
            VoiceIdeaScreen(
                isRecording = uiState.isRecordingMic,
                waveformLevels = uiState.waveformLevels,
                recordings = uiState.recordings,
                playingPath = uiState.playingRecordingPath,
                statusMessage = uiState.recorderMessage,
                hasRecordPermission = { studioViewModel.hasRecordPermission() },
                onPermissionDenied = { studioViewModel.onMicPermissionDenied() },
                onExitCleanup = { studioViewModel.stopVoiceRecorderOnExit() },
                onBackClick = {
                    navController.popBackStack()
                },
                onToggleRecord = {
                    studioViewModel.toggleMicRecording()
                },
                onTogglePlayFile = { file ->
                    studioViewModel.togglePlayRecording(file)
                },
                onRenameFile = { file, newName ->
                    studioViewModel.renameRecording(file, newName)
                },
                onDeleteFile = { file ->
                    studioViewModel.deleteRecording(file)
                },
                onImportAudioUri = { uri ->
                    studioViewModel.importAudioUri(uri)
                },
                onClearMessage = {
                    studioViewModel.clearRecorderMessage()
                }
            )
        }
    }
}
