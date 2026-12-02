package com.example.phraseecho.domain.manager

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 138 - Task 1: Audio Recording Manager
 * 
 * Responsibilities:
 * - Record audio using MediaRecorder API
 * - Save to cache directory as temporary files
 * - Automatic cleanup of old recordings
 * 
 * Audio Format:
 * - Container: MPEG-4 (.m4a)
 * - Codec: AAC
 * - Sample Rate: 16000Hz (Whisper optimized)
 * - Bit Rate: 128kbps
 * 
 * File Naming: recording_{timestamp}.m4a
 * Location: context.cacheDir/recordings/
 */
@Singleton
class AudioRecorderManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "AudioRecorderManager"
        private const val RECORDINGS_DIR = "recordings"
        private const val SAMPLE_RATE = 16000
        private const val BIT_RATE = 128000
        private const val MAX_AGE_HOURS = 24
    }
    
    // Thread-safe recording state
    @Volatile
    private var isRecordingFlag = false
    
    private var mediaRecorder: MediaRecorder? = null
    private var currentRecordingFile: File? = null
    
    // Temporary recordings directory
    private val recordingsDir: File
        get() = File(context.cacheDir, RECORDINGS_DIR).apply {
            if (!exists()) {
                mkdirs()
            }
        }
    
    /** Creates a MediaRecorder instance (Android 12+ compatible). */
    private fun createMediaRecorder(): MediaRecorder {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
    }
    
    /**
     * Starts audio recording.
     * @return Output [File], or null if already recording or initialization failed.
     */
    fun startRecording(): File? {
        try {
            // Ignore if already recording
            if (isRecordingFlag) {
                Log.w(TAG, "Already recording, ignoring start request")
                return null
            }
            
            // Prune stale recordings before starting so stop remains fast
            cleanupOldRecordings()
            
            // Create output file
            val timestamp = System.currentTimeMillis()
            val file = File(recordingsDir, "recording_$timestamp.m4a")
            
            // Configure and start MediaRecorder
            val recorder = createMediaRecorder()
            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(SAMPLE_RATE)
                setAudioEncodingBitRate(BIT_RATE)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            
            // Update active recording state
            mediaRecorder = recorder
            currentRecordingFile = file
            isRecordingFlag = true
            
            Log.d(TAG, "Recording started: ${file.name}")
            return file
            
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start recording", e)
            // Clean up on error
            try {
                mediaRecorder?.release()
            } catch (releaseException: Exception) {
                Log.e(TAG, "Failed to release MediaRecorder after error", releaseException)
            }
            mediaRecorder = null
            currentRecordingFile = null
            isRecordingFlag = false
            return null
        }
    }
    
    /**
     * Stops audio recording and returns the recorded file, or null on failure.
     */
    fun stopRecording(): File? {
        try {
            // Ignore if not currently recording
            if (!isRecordingFlag) {
                Log.w(TAG, "Not recording, ignoring stop request")
                return null
            }
            
            // Stop and release MediaRecorder
            mediaRecorder?.apply {
                try {
                    stop()
                    // Brief pause for I/O buffer flush to avoid truncating trailing audio
                    Thread.sleep(100)
                } catch (e: Exception) {
                    Log.e(TAG, "Error stopping MediaRecorder", e)
                }
                release()
            }
            
            // Retain file reference before resetting state
            val recordedFile = currentRecordingFile
            
            // Reset state
            mediaRecorder = null
            currentRecordingFile = null
            isRecordingFlag = false
            
            if (recordedFile != null && recordedFile.exists()) {
                Log.d(TAG, "Recording stopped: ${recordedFile.name}, size: ${recordedFile.length()} bytes")
                return recordedFile
            } else {
                Log.w(TAG, "Recording file not found after stop")
                return null
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Failed to stop recording", e)
            // Ensure recorder is released on error
            try {
                mediaRecorder?.release()
            } catch (releaseException: Exception) {
                Log.e(TAG, "Failed to release MediaRecorder after error", releaseException)
            }
            mediaRecorder = null
            currentRecordingFile = null
            isRecordingFlag = false
            return null
        }
    }
    
    /** Deletes the specified recording file; returns true on success. */
    fun deleteFile(file: File): Boolean {
        return try {
            val result = file.delete()
            if (result) {
                Log.d(TAG, "Deleted file: ${file.name}")
            } else {
                Log.w(TAG, "Failed to delete file: ${file.name}")
            }
            result
        } catch (e: Exception) {
            Log.e(TAG, "Error deleting file: ${file.name}", e)
            false
        }
    }
    
    /** Deletes cached recordings older than 24 hours; returns the count deleted. */
    fun cleanupOldRecordings(): Int {
        return try {
            val now = System.currentTimeMillis()
            val maxAge = MAX_AGE_HOURS * 60 * 60 * 1000L // 24 hours in milliseconds
            
            val files = recordingsDir.listFiles() ?: return 0
            
            var deletedCount = 0
            files.forEach { file ->
                val age = now - file.lastModified()
                if (age > maxAge) {
                    if (file.delete()) {
                        deletedCount++
                        Log.d(TAG, "Cleaned up old recording: ${file.name}")
                    }
                }
            }
            
            if (deletedCount > 0) {
                Log.d(TAG, "AudioRecorder: Cleaned up $deletedCount old recordings")
            }
            
            deletedCount
            
        } catch (e: Exception) {
            Log.e(TAG, "Error cleaning up old recordings", e)
            0
        }
    }
}


