package com.deephousestudio.app.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.deephousestudio.app.audio.AudioRecorderManager
import com.deephousestudio.app.audio.KotlinAudioEngine
import com.deephousestudio.app.audio.RecordedAudioItem
import com.deephousestudio.app.model.DeepHousePreset
import com.deephousestudio.app.model.StudioProject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

data class StudioUiState(
    val activeProject: StudioProject? = null,
    val isPlaying: Boolean = false,
    val currentStep: Int = 0,
    val isRecordingMic: Boolean = false,
    val waveformLevels: List<Float> = List(32) { 0f },
    val recordings: List<RecordedAudioItem> = emptyList(),
    val playingRecordingPath: String? = null,
    val recorderMessage: String? = null
)

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private val recorderManager = AudioRecorderManager(application.applicationContext)
    private var stepJob: Job? = null

    init {
        KotlinAudioEngine.startEngine()
        refreshRecordings()
    }

    fun createProject(name: String, bpm: Int, preset: DeepHousePreset) {
        val cleanName = name.trim().ifEmpty { "آهنگ دیپ هاوس من" }
        val clampedBpm = bpm.coerceIn(70, 150)
        val project = StudioProject(
            id = UUID.randomUUID().toString(),
            name = cleanName,
            bpm = clampedBpm,
            preset = preset
        )

        stopPlayback()
        KotlinAudioEngine.setBpm(clampedBpm)
        KotlinAudioEngine.loadPreset(preset)

        _uiState.update {
            it.copy(
                activeProject = project,
                currentStep = 0
            )
        }
    }

    fun togglePlayStop() {
        if (_uiState.value.activeProject == null) return
        if (_uiState.value.isPlaying) {
            stopPlayback()
        } else {
            startPlayback()
        }
    }

    private fun startPlayback() {
        val bpm = _uiState.value.activeProject?.bpm ?: 122
        KotlinAudioEngine.setBpm(bpm)
        KotlinAudioEngine.setPlaying(true)
        _uiState.update { it.copy(isPlaying = true) }

        stepJob?.cancel()
        stepJob = viewModelScope.launch {
            while (isActive) {
                val step = KotlinAudioEngine.getCurrentStep()
                _uiState.update { it.copy(currentStep = step) }
                delay(25L)
            }
        }
    }

    private fun stopPlayback() {
        stepJob?.cancel()
        stepJob = null
        KotlinAudioEngine.setPlaying(false)
        _uiState.update { it.copy(isPlaying = false, currentStep = 0) }
    }

    fun updateActiveBpm(newBpm: Int) {
        val clamped = newBpm.coerceIn(70, 150)
        KotlinAudioEngine.setBpm(clamped)
        _uiState.update { state ->
            state.copy(activeProject = state.activeProject?.copy(bpm = clamped))
        }
    }

    fun previewInstrument(midiNote: Int, instrumentId: Int) {
        KotlinAudioEngine.triggerNote(midiNote, instrumentId, 0.85f)
    }

    fun previewChord(notes: List<Int>, instrumentId: Int) {
        notes.forEach { note ->
            KotlinAudioEngine.triggerNote(note, instrumentId, 0.55f)
        }
    }

    fun hasRecordPermission(): Boolean = recorderManager.hasRecordPermission()

    fun onMicPermissionDenied() {
        _uiState.update {
            it.copy(recorderMessage = "برای ضبط صدا، دسترسی میکروفون را در تنظیمات تایید کنید.")
        }
    }

    fun refreshRecordings() {
        val items = recorderManager.listRecordings()
        _uiState.update { it.copy(recordings = items) }
    }

    fun toggleMicRecording() {
        if (_uiState.value.isRecordingMic) {
            recorderManager.stopRecording()
            _uiState.update {
                it.copy(
                    isRecordingMic = false,
                    waveformLevels = List(32) { 0f },
                    recorderMessage = "فایل صوتی با فرمت WAV ذخیره شد."
                )
            }
            refreshRecordings()
        } else {
            recorderManager.stopPlayback()
            val prefix = _uiState.value.activeProject?.name ?: "idea"
            val started = recorderManager.startRecording(
                fileNamePrefix = prefix,
                onAmplitude = { amp ->
                    _uiState.update { state ->
                        val updated = (state.waveformLevels.drop(1) + amp)
                        state.copy(waveformLevels = updated)
                    }
                },
                onError = { err ->
                    _uiState.update {
                        it.copy(
                            isRecordingMic = false,
                            recorderMessage = err
                        )
                    }
                }
            )
            if (started) {
                _uiState.update {
                    it.copy(
                        isRecordingMic = true,
                        playingRecordingPath = null,
                        recorderMessage = null
                    )
                }
            }
        }
    }

    fun stopVoiceRecorderOnExit() {
        if (_uiState.value.isRecordingMic) {
            recorderManager.stopRecording()
            _uiState.update {
                it.copy(
                    isRecordingMic = false,
                    waveformLevels = List(32) { 0f }
                )
            }
            refreshRecordings()
        }
        if (_uiState.value.playingRecordingPath != null) {
            recorderManager.stopPlayback()
            _uiState.update { it.copy(playingRecordingPath = null) }
        }
    }

    fun togglePlayRecording(file: File) {
        if (_uiState.value.playingRecordingPath == file.absolutePath) {
            recorderManager.stopPlayback()
            _uiState.update { it.copy(playingRecordingPath = null) }
        } else {
            if (_uiState.value.isRecordingMic) return
            recorderManager.playFile(
                file = file,
                onComplete = {
                    _uiState.update { it.copy(playingRecordingPath = null) }
                },
                onError = { err ->
                    _uiState.update { it.copy(playingRecordingPath = null, recorderMessage = err) }
                }
            )
            _uiState.update { it.copy(playingRecordingPath = file.absolutePath) }
        }
    }

    fun renameRecording(file: File, newName: String) {
        val ok = recorderManager.renameRecording(file, newName)
        _uiState.update {
            it.copy(
                recorderMessage = if (ok) "نام فایل تغییر کرد." else "تغییر نام انجام نشد (نام تکراری یا نامعتبر)."
            )
        }
        refreshRecordings()
    }

    fun deleteRecording(file: File) {
        val ok = recorderManager.deleteRecording(file)
        _uiState.update {
            it.copy(
                playingRecordingPath = if (it.playingRecordingPath == file.absolutePath) null else it.playingRecordingPath,
                recorderMessage = if (ok) "فایل حذف شد." else "حذف فایل انجام نشد."
            )
        }
        refreshRecordings()
    }

    fun importAudioUri(uri: Uri) {
        val ok = recorderManager.importAudioFromUri(uri)
        _uiState.update {
            it.copy(
                recorderMessage = if (ok) "فایل صوتی از گوشی با موفقیت وارد شد." else "وارد کردن فایل صوتی ناموفق بود."
            )
        }
        refreshRecordings()
    }

    fun clearRecorderMessage() {
        _uiState.update { it.copy(recorderMessage = null) }
    }

    override fun onCleared() {
        stepJob?.cancel()
        KotlinAudioEngine.stopEngine()
        recorderManager.release()
        super.onCleared()
    }
}
