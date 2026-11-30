
package com.deephousestudio.app.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

data class RecordedAudioItem(
    val file: File,
    val displayName: String,
    val durationSeconds: Long,
    val sizeKb: Long
)

class AudioRecorderManager(private val context: Context) {

    companion object {
        private const val SAMPLE_RATE = 44100
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
    }

    private val recordingsDir: File
        get() = File(context.filesDir, "recordings").apply {
            if (!exists()) mkdirs()
        }

    @Volatile
    private var isRecording = false
    private var recordingThread: Thread? = null
    private var activeOutputFile: File? = null
    private var mediaPlayer: MediaPlayer? = null

    fun hasRecordPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun startRecording(
        fileNamePrefix: String = "idea",
        onAmplitude: (Float) -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        if (isRecording) return false
        if (!hasRecordPermission()) {
            onError("مجوز میکروفون هنوز تایید نشده است.")
            return false
        }

        val minBufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        if (minBufferSize == AudioRecord.ERROR || minBufferSize == AudioRecord.ERROR_BAD_VALUE) {
            onError("پیکربندی ضبط صدا روی این دستگاه پشتیبانی نشد.")
            return false
        }

        val bufferSize = maxOf(minBufferSize * 2, 4096)
        val recorder: AudioRecord = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                bufferSize
            )
        } catch (e: SecurityException) {
            onError("دسترسی میکروفون مسدود است.")
            return false
        } catch (e: Throwable) {
            onError("خطا در راه‌اندازی میکروفون: ${e.message ?: "نامشخص"}")
            return false
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            onError("میکروفون آماده نشد. لطفاً دوباره امتحان کنید.")
            return false
        }

        val safePrefix = fileNamePrefix.replace(Regex("[^a-zA-Z0-9_\\-\\u0600-\\u06FF]"), "_").ifBlank { "idea" }
        val outputFile = File(recordingsDir, "${safePrefix}_${System.currentTimeMillis()}.wav")
        activeOutputFile = outputFile
        isRecording = true

        recordingThread = Thread({
            val shortBuffer = ShortArray(bufferSize / 2)
            val byteBuffer = ByteBuffer.allocate(shortBuffer.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            var totalDataBytes = 0L

            try {
                FileOutputStream(outputFile).use { fos ->
                    fos.write(ByteArray(44))
                    recorder.startRecording()

                    while (isRecording) {
                        val readCount = recorder.read(shortBuffer, 0, shortBuffer.size)
                        if (readCount > 0) {
                            byteBuffer.clear()
                            var maxAbs = 0
                            for (i in 0 until readCount) {
                                val sample = shortBuffer[i]
                                byteBuffer.putShort(sample)
                                val a = abs(sample.toInt())
                                if (a > maxAbs) maxAbs = a
                            }
                            fos.write(byteBuffer.array(), 0, readCount * 2)
                            totalDataBytes += readCount * 2L
                            onAmplitude((maxAbs / 32768f).coerceIn(0f, 1f))
                        }
                    }
                }
                writeWavHeader(outputFile, totalDataBytes)
            } catch (e: Throwable) {
                onError("خطا هنگام ضبط فایل صوتی: ${e.message ?: "نامشخص"}")
            } finally {
                try {
                    if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        recorder.stop()
                    }
                } catch (_: Throwable) {
                }
                recorder.release()
            }
        }, "DeepHouseMicRecorder").apply {
            start()
        }

        return true
    }

    fun stopRecording(): File? {
        if (!isRecording) return null
        isRecording = false
        recordingThread?.join(1000)
        recordingThread = null
        val finished = activeOutputFile
        activeOutputFile = null
        return finished
    }

    fun listRecordings(): List<RecordedAudioItem> {
        val files = recordingsDir.listFiles()?.filter { it.isFile && it.length() > 44 } ?: return emptyList()
        return files.sortedByDescending { it.lastModified() }.map { file ->
            RecordedAudioItem(
                file = file,
                displayName = file.nameWithoutExtension,
                durationSeconds = readDurationSeconds(file),
                sizeKb = (file.length() / 1024L).coerceAtLeast(1L)
            )
        }
    }

    fun renameRecording(file: File, newName: String): Boolean {
        val clean = newName.trim().replace(Regex("[/\\\\:*?\"<>|]"), "_")
        if (clean.isEmpty() || !file.exists()) return false
        val ext = file.extension.ifEmpty { "wav" }
        val target = File(recordingsDir, "$clean.$ext")
        if (target.exists()) return false
        return file.renameTo(target)
    }

    fun deleteRecording(file: File): Boolean {
        stopPlayback()
        return if (file.exists()) file.delete() else false
    }

    fun importAudioFromUri(uri: Uri): Boolean {
        return try {
            val originalName = queryDisplayName(uri) ?: "imported_${System.currentTimeMillis()}.wav"
            val cleanName = originalName.replace(Regex("[/\\\\:*?\"<>|]"), "_")
            val destFile = File(recordingsDir, "${System.currentTimeMillis()}_$cleanName")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                }
            } ?: return false
            destFile.exists() && destFile.length() > 0L
        } catch (_: Throwable) {
            false
        }
    }

    fun playFile(file: File, onComplete: () -> Unit, onError: (String) -> Unit) {
        stopPlayback()
        try {
            mediaPlayer = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    stopPlayback()
                    onComplete()
                }
                setOnErrorListener { _, _, _ ->
                    stopPlayback()
                    onError("پخش این فایل صوتی با خطا مواجه شد.")
                    true
                }
                prepare()
                start()
            }
        } catch (e: Throwable) {
            stopPlayback()
            onError("خطا در پخش فایل: ${e.message ?: "نامشخص"}")
        }
    }

    fun stopPlayback() {
        try {
            mediaPlayer?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.reset()
                mp.release()
            }
        } catch (_: Throwable) {
        }
        mediaPlayer = null
    }

    fun release() {
        stopRecording()
        stopPlayback()
    }

    private fun queryDisplayName(uri: Uri): String? {
        return context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    }

    private fun readDurationSeconds(file: File): Long {
        if (file.extension.equals("wav", ignoreCase = true) && file.length() > 44L) {
            return (file.length() - 44L) / (SAMPLE_RATE * 2L)
        }
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            ms / 1000L
        } catch (_: Throwable) {
            0L
        } finally {
            try {
                retriever.release()
            } catch (_: Throwable) {
            }
        }
    }

    private fun writeWavHeader(file: File, totalAudioBytes: Long) {
        val totalDataLen = totalAudioBytes + 36L
        val byteRate = SAMPLE_RATE * 2L
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen.toInt())
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1.toShort())
            putShort(1.toShort())
            putInt(SAMPLE_RATE)
            putInt(byteRate.toInt())
            putShort(2.toShort())
            putShort(16.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(totalAudioBytes.toInt())
        }.array()

        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0)
            raf.write(header)
        }
    }
}
