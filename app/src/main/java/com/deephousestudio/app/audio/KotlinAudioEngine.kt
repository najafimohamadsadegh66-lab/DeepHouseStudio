
package com.deephousestudio.app.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Process
import com.deephousestudio.app.model.DeepHousePreset
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

object KotlinAudioEngine {

    const val INST_KICK = 0
    const val INST_CLAP = 1
    const val INST_SNARE = 2
    const val INST_HIHAT = 3
    const val INST_BASS = 4
    const val INST_EPIANO = 5
    const val INST_PAD = 6
    const val INST_SYNTH = 7

    private const val SAMPLE_RATE = 44100
    private const val FRAMES_PER_BUFFER = 512
    private const val STEPS = 16
    private const val MAX_VOICES = 20
    private const val TWO_PI = (2.0 * PI).toFloat()

    private class Voice {
        var active = false
        var instrumentId = INST_EPIANO
        var frequency = 220f
        var phase = 0f
        var phase2 = 0f
        var ageSeconds = 0f
        var durationSeconds = 0.4f
        var velocity = 0.8f
        var filterState = 0f
        var pan = 0f
        var noiseSeed = 123456789
    }

    private data class NoteCommand(
        val midiNote: Int,
        val instrumentId: Int,
        val velocity: Float
    )

    @Volatile private var isEngineRunning = false
    @Volatile private var isPlaying = false
    @Volatile private var bpm = 122
    @Volatile private var currentStep = 0
    @Volatile private var pendingPresetIndex = -1

    private var audioThread: Thread? = null
    private val previewQueue = ConcurrentLinkedQueue<NoteCommand>()
    private val voices = Array(MAX_VOICES) { Voice() }

    private val kickPattern = BooleanArray(STEPS)
    private val clapPattern = BooleanArray(STEPS)
    private val snarePattern = BooleanArray(STEPS)
    private val hatPattern = BooleanArray(STEPS)
    private val bassNotes = IntArray(STEPS) { -1 }
    private val chordNotes = Array(STEPS) { IntArray(4) { -1 } }
    private var chordInstrument = INST_EPIANO
    private var stepSampleCounter = 0.0

    @Synchronized
    fun startEngine() {
        if (isEngineRunning) return
        applyPresetPattern(0)
        isEngineRunning = true

        audioThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            runAudioLoop()
        }, "DeepHouseKotlinAudio").apply {
            start()
        }
    }

    @Synchronized
    fun stopEngine() {
        isPlaying = false
        isEngineRunning = false
        audioThread?.join(400)
        audioThread = null
    }

    fun setPlaying(playing: Boolean) {
        if (playing && !isPlaying) {
            currentStep = 0
            stepSampleCounter = 0.0
            triggerStep(0)
        }
        isPlaying = playing
    }

    fun setBpm(newBpm: Int) {
        bpm = newBpm.coerceIn(70, 150)
    }

    fun getCurrentStep(): Int = currentStep

    fun loadPreset(preset: DeepHousePreset) {
        pendingPresetIndex = preset.ordinal
    }

    fun triggerNote(midiNote: Int, instrumentId: Int, velocity: Float = 0.85f) {
        previewQueue.offer(NoteCommand(midiNote, instrumentId, velocity.coerceIn(0f, 1f)))
    }

    private fun runAudioLoop() {
        val minBytes = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val bufferBytes = maxOf(minBytes, FRAMES_PER_BUFFER * 4)

        val builder = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }

        val track = builder.build()
        val pcmBuffer = ShortArray(FRAMES_PER_BUFFER * 2)
        val dt = 1f / SAMPLE_RATE.toFloat()

        try {
            track.play()
            while (isEngineRunning) {
                val presetIdx = pendingPresetIndex
                if (presetIdx >= 0) {
                    pendingPresetIndex = -1
                    applyPresetPattern(presetIdx)
                }

                processPreviewQueue()

                val playingNow = isPlaying
                val samplesPerStep = (SAMPLE_RATE.toDouble() * 60.0) / (bpm.toDouble() * 4.0)

                for (frame in 0 until FRAMES_PER_BUFFER) {
                    if (playingNow) {
                        stepSampleCounter += 1.0
                        if (stepSampleCounter >= samplesPerStep) {
                            stepSampleCounter -= samplesPerStep
                            val next = (currentStep + 1) % STEPS
                            currentStep = next
                            triggerStep(next)
                        }
                    }

                    var mixL = 0f
                    var mixR = 0f

                    for (v in voices) {
                        if (!v.active) continue
                        val sample = renderVoiceSample(v, dt)
                        val gainL = 0.5f * (1f - v.pan)
                        val gainR = 0.5f * (1f + v.pan)
                        mixL += sample * gainL
                        mixR += sample * gainR
                    }

                    val outL = tanh(mixL * 0.75f)
                    val outR = tanh(mixR * 0.75f)
                    pcmBuffer[frame * 2] = (outL * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                    pcmBuffer[frame * 2 + 1] = (outR * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                }

                track.write(pcmBuffer, 0, pcmBuffer.size, AudioTrack.WRITE_BLOCKING)
            }
        } catch (_: Throwable) {
        } finally {
            try {
                track.pause()
                track.flush()
                track.stop()
            } catch (_: Throwable) {
            }
            track.release()
        }
    }

    private fun processPreviewQueue() {
        while (true) {
            val cmd = previewQueue.poll() ?: break
            val dur = when (cmd.instrumentId) {
                INST_KICK, INST_CLAP, INST_HIHAT, INST_SNARE -> 0.32f
                INST_PAD -> 1.35f
                else -> 0.65f
            }
            spawnVoice(cmd.midiNote, cmd.instrumentId, cmd.velocity, dur, 0f)
        }
    }

    private fun applyPresetPattern(presetIndex: Int) {
        for (s in 0 until STEPS) {
            kickPattern[s] = false
            clapPattern[s] = false
            snarePattern[s] = false
            hatPattern[s] = false
            bassNotes[s] = -1
            for (c in 0 until 4) {
                chordNotes[s][c] = -1
            }
        }

        kickPattern[0] = true; kickPattern[4] = true; kickPattern[8] = true; kickPattern[12] = true
        clapPattern[4] = true; clapPattern[12] = true
        hatPattern[2] = true; hatPattern[6] = true; hatPattern[10] = true; hatPattern[14] = true

        when (presetIndex) {
            1 -> {
                chordInstrument = INST_EPIANO
                hatPattern[15] = true
                bassNotes[0] = 33; bassNotes[6] = 36; bassNotes[8] = 29; bassNotes[14] = 31
                setChord(0, 57, 60, 64, 67)
                setChord(6, 57, 60, 64, -1)
                setChord(8, 53, 57, 60, 64)
                setChord(14, 55, 59, 62, -1)
            }
            2 -> {
                chordInstrument = INST_PAD
                snarePattern[12] = true
                bassNotes[0] = 33; bassNotes[8] = 29
                setChord(0, 57, 60, 64, 67)
                setChord(8, 53, 57, 60, 64)
            }
            3 -> {
                chordInstrument = INST_SYNTH
                hatPattern[3] = true; hatPattern[11] = true
                snarePattern[15] = true
                bassNotes[0] = 33; bassNotes[3] = 33; bassNotes[6] = 36
                bassNotes[8] = 31; bassNotes[10] = 33; bassNotes[14] = 29
                setChord(0, 57, 60, 64, 67)
                setChord(6, 57, 60, 64, -1)
                setChord(12, 55, 59, 62, -1)
            }
            else -> {
                chordInstrument = INST_EPIANO
                hatPattern[3] = true; hatPattern[11] = true
                bassNotes[0] = 33; bassNotes[3] = 33; bassNotes[6] = 31
                bassNotes[8] = 29; bassNotes[11] = 29; bassNotes[14] = 28
                setChord(0, 57, 60, 64, 67)
                setChord(10, 53, 57, 60, 64)
            }
        }
    }

    private fun setChord(step: Int, n0: Int, n1: Int, n2: Int, n3: Int) {
        chordNotes[step][0] = n0
        chordNotes[step][1] = n1
        chordNotes[step][2] = n2
        chordNotes[step][3] = n3
    }

    private fun triggerStep(step: Int) {
        if (kickPattern[step]) spawnVoice(36, INST_KICK, 0.95f, 0.34f, 0f)
        if (clapPattern[step]) spawnVoice(60, INST_CLAP, 0.65f, 0.22f, 0.08f)
        if (snarePattern[step]) spawnVoice(60, INST_SNARE, 0.55f, 0.20f, -0.08f)
        if (hatPattern[step]) {
            val vel = if (step % 4 == 2) 0.55f else 0.28f
            spawnVoice(72, INST_HIHAT, vel, 0.11f, -0.15f)
        }
        val bass = bassNotes[step]
        if (bass >= 0) spawnVoice(bass, INST_BASS, 0.85f, 0.36f, 0f)

        for (c in 0 until 4) {
            val note = chordNotes[step][c]
            if (note >= 0) {
                val dur = if (chordInstrument == INST_PAD) 1.25f else 0.55f
                val pan = if (c % 2 == 0) -0.22f else 0.22f
                spawnVoice(note, chordInstrument, 0.52f, dur, pan)
            }
        }
    }

    private fun spawnVoice(
        midiNote: Int,
        instrumentId: Int,
        velocity: Float,
        durationSec: Float,
        pan: Float
    ) {
        var target: Voice? = null
        var oldestAge = -1f
        for (v in voices) {
            if (!v.active) {
                target = v
                break
            }
            if (v.ageSeconds > oldestAge) {
                oldestAge = v.ageSeconds
                target = v
            }
        }
        val v = target ?: return
        v.active = true
        v.instrumentId = instrumentId
        v.frequency = 440f * 2f.pow((midiNote - 69) / 12f)
        v.phase = 0f
        v.phase2 = 0f
        v.ageSeconds = 0f
        v.durationSeconds = durationSec
        v.velocity = velocity
        v.filterState = 0f
        v.pan = pan.coerceIn(-1f, 1f)
        v.noiseSeed = midiNote * 7919 + instrumentId * 104729 + 31337
    }

    private fun renderVoiceSample(v: Voice, dt: Float): Float {
        v.ageSeconds += dt
        if (v.ageSeconds >= v.durationSeconds) {
            v.active = false
            return 0f
        }
        val t = v.ageSeconds
        val normT = t / v.durationSeconds

        return when (v.instrumentId) {
            INST_KICK -> {
                val freq = 48f + 105f * exp(-t * 36f)
                v.phase += TWO_PI * freq * dt
                if (v.phase > TWO_PI) v.phase -= TWO_PI
                val env = exp(-t * 9.5f) * (1f - normT * normT)
                val click = exp(-t * 140f) * 0.25f
                (sin(v.phase) + click) * env * v.velocity
            }
            INST_CLAP -> {
                val n = nextNoise(v)
                v.filterState += 0.35f * (n - v.filterState)
                val burst = if (t < 0.03f) 0.6f + 0.4f * sin(t * 420f) else 1f
                val env = exp(-t * 16f) * burst
                (n - v.filterState * 0.6f) * env * v.velocity * 0.85f
            }
            INST_SNARE -> {
                val n = nextNoise(v)
                v.phase += TWO_PI * 185f * dt
                if (v.phase > TWO_PI) v.phase -= TWO_PI
                val body = sin(v.phase) * exp(-t * 22f) * 0.45f
                val crisp = n * exp(-t * 18f) * 0.55f
                (body + crisp) * v.velocity
            }
            INST_HIHAT -> {
                val n = nextNoise(v)
                val hp = n - v.filterState
                v.filterState = n * 0.72f
                val env = exp(-t * 38f)
                hp * env * v.velocity * 0.6f
            }
            INST_BASS -> {
                v.phase += v.frequency * dt
                if (v.phase >= 1f) v.phase -= 1f
                val saw = 2f * v.phase - 1f
                val sub = sin(TWO_PI * v.phase)
                val raw = 0.65f * sub + 0.35f * saw
                val cutoff = 0.14f + 0.35f * exp(-t * 11f)
                v.filterState += cutoff * (raw - v.filterState)
                val attack = min(1f, t / 0.008f)
                val env = attack * exp(-t * 5.2f) * (1f - normT)
                v.filterState * env * v.velocity * 1.15f
            }
            INST_PAD -> {
                v.phase += TWO_PI * v.frequency * dt
                v.phase2 += TWO_PI * (v.frequency * 1.006f) * dt
                if (v.phase > TWO_PI) v.phase -= TWO_PI
                if (v.phase2 > TWO_PI) v.phase2 -= TWO_PI
                val wave = 0.55f * sin(v.phase) + 0.45f * sin(v.phase2)
                val attack = min(1f, t / 0.25f)
                val release = min(1f, (v.durationSeconds - t) / 0.3f)
                wave * attack * release * v.velocity * 0.65f
            }
            INST_SYNTH -> {
                v.phase += v.frequency * dt
                v.phase2 += (v.frequency * 0.995f) * dt
                if (v.phase >= 1f) v.phase -= 1f
                if (v.phase2 >= 1f) v.phase2 -= 1f
                val raw = 0.5f * ((2f * v.phase - 1f) + (2f * v.phase2 - 1f))
                val cutoff = 0.18f + 0.3f * exp(-t * 9f)
                v.filterState += cutoff * (raw - v.filterState)
                val attack = min(1f, t / 0.012f)
                val env = attack * exp(-t * 4.5f) * (1f - normT)
                v.filterState * env * v.velocity * 0.7f
            }
            else -> {
                v.phase += TWO_PI * v.frequency * dt
                v.phase2 += TWO_PI * (v.frequency * 2f) * dt
                if (v.phase > TWO_PI) v.phase -= TWO_PI
                if (v.phase2 > TWO_PI) v.phase2 -= TWO_PI
                val modIndex = 0.65f * exp(-t * 8f)
                val sample = sin(v.phase + modIndex * sin(v.phase2))
                val attack = min(1f, t / 0.008f)
                val env = attack * exp(-t * 3.8f) * (1f - normT * 0.5f)
                sample * env * v.velocity * 0.75f
            }
        }
    }

    private fun nextNoise(v: Voice): Float {
        v.noiseSeed = v.noiseSeed * 1664525 + 1013904223
        val bits = (v.noiseSeed ushr 8) and 0xFFFFFF
        return (bits.toFloat() / 8388608f) - 1f
    }
}
