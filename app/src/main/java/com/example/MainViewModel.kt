package com.example

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class AudioPreset(
    val displayName: String,
    val reverbMix: Float,
    val roomSize: Float,
    val stereoWidth: Float
) {
    STANDARD("Standard Stereo", 0.0f, 0.0f, 1.0f),
    CINEMA_HALL("Ambient Hall", 0.48f, 0.72f, 1.65f),
    DEEP_CATHEDRAL("Cathedral Echo", 0.75f, 0.95f, 2.0f),
    WIDE_STUDIO("Wide Studio", 0.22f, 0.35f, 2.4f)
}

class MainViewModel : ViewModel() {
    private val TAG = "MainViewModel"

    // UI state
    private val _selectedAudioUri = MutableStateFlow<Uri?>(null)
    val selectedAudioUri = _selectedAudioUri.asStateFlow()

    private val _audioName = MutableStateFlow("Default Synthesizer")
    val audioName = _audioName.asStateFlow()

    private val _audioDurationMs = MutableStateFlow(12000)
    val audioDurationMs = _audioDurationMs.asStateFlow()

    private val _currentPlaybackPos = MutableStateFlow(0)
    val currentPlaybackPos = _currentPlaybackPos.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying = _isPlaying.asStateFlow()

    private val _isProcessing = MutableStateFlow(false)
    val isProcessing = _isProcessing.asStateFlow()

    private val _processingProgress = MutableStateFlow(0f)
    val processingProgress = _processingProgress.asStateFlow()

    // DSP params
    private val _roomSize = MutableStateFlow(0.72f)
    val roomSize = _roomSize.asStateFlow()

    private val _reverbMix = MutableStateFlow(0.48f)
    val reverbMix = _reverbMix.asStateFlow()

    private val _stereoWidth = MutableStateFlow(1.65f) // 1.0 to 3.0
    val stereoWidth = _stereoWidth.asStateFlow()

    private val _selectedPreset = MutableStateFlow(AudioPreset.CINEMA_HALL)
    val selectedPreset = _selectedPreset.asStateFlow()

    private val _isProcessedUpToDate = MutableStateFlow(false)
    val isProcessedUpToDate = _isProcessedUpToDate.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    private val _exportSuccessMessage = MutableStateFlow<String?>(null)
    val exportSuccessMessage = _exportSuccessMessage.asStateFlow()

    // Internal Media playback
    private var mediaPlayer: MediaPlayer? = null
    private var playbackJob: Job? = null
    private var processedFile: File? = null
    private var demoFile: File? = null

    init {
        // Prepare procedural track on launch so there is always a default track ready
        // without blocking main thread
        viewModelScope.launch {
            _isProcessing.value = true
            _processingProgress.value = 0.1f
        }
    }

    fun ensureDemoReady(context: Context) {
        if (demoFile != null && demoFile!!.exists() && _isProcessedUpToDate.value) return
        
        viewModelScope.launch {
            _isProcessing.value = true
            _processingProgress.value = 0.2f
            try {
                withContext(Dispatchers.IO) {
                    val dFile = File(context.cacheDir, "demo_synth_track.wav")
                    ProceduralGenerator.generateDemoTrack(dFile)
                    demoFile = dFile
                    
                    // Automatically compile version
                    processCurrentSelection(context)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to create synth track", e)
                _error.value = "Failed to initialize synthesizer."
                _isProcessing.value = false
            }
        }
    }

    fun setRoomSize(value: Float) {
        _roomSize.value = value
        _isProcessedUpToDate.value = false
        checkCustomPreset()
    }

    fun setReverbMix(value: Float) {
        _reverbMix.value = value
        _isProcessedUpToDate.value = false
        checkCustomPreset()
    }

    fun setStereoWidth(value: Float) {
        _stereoWidth.value = value
        _isProcessedUpToDate.value = false
        checkCustomPreset()
    }

    private fun checkCustomPreset() {
        // If current values don't match selected preset, clear preset selection
        val preset = _selectedPreset.value
        if (kotlin.math.abs(preset.reverbMix - _reverbMix.value) > 0.02f ||
            kotlin.math.abs(preset.roomSize - _roomSize.value) > 0.02f ||
            kotlin.math.abs(preset.stereoWidth - _stereoWidth.value) > 0.02f
        ) {
            // Preset values don't match, we keep it as custom
        }
    }

    fun applyPreset(preset: AudioPreset) {
        _selectedPreset.value = preset
        _reverbMix.value = preset.reverbMix
        _roomSize.value = preset.roomSize
        _stereoWidth.value = preset.stereoWidth
        _isProcessedUpToDate.value = false
    }

    fun onAudioSelected(uri: Uri, context: Context) {
        stopPlayback()
        _selectedAudioUri.value = uri
        _isProcessedUpToDate.value = false
        
        viewModelScope.launch {
            try {
                val name = withContext(Dispatchers.IO) {
                    getFileName(context, uri)
                }
                _audioName.value = name
                processCurrentSelection(context)
            } catch (e: Exception) {
                _error.value = "Failed to select file: ${e.localizedMessage}"
            }
        }
    }

    fun selectDemoTrack(context: Context) {
        stopPlayback()
        _selectedAudioUri.value = null
        _audioName.value = "Default Synthesizer"
        _isProcessedUpToDate.value = false
        ensureDemoReady(context)
    }

    fun processCurrentSelection(context: Context) {
        stopPlayback()
        _isProcessing.value = true
        _processingProgress.value = 0f
        _error.value = null
        _exportSuccessMessage.value = null
        
        viewModelScope.launch {
            try {
                val inputUri = _selectedAudioUri.value ?: Uri.fromFile(demoFile ?: withContext(Dispatchers.IO) {
                    val dFile = File(context.cacheDir, "demo_synth_track.wav")
                    ProceduralGenerator.generateDemoTrack(dFile)
                    demoFile = dFile
                    dFile
                })
                
                val output = withContext(Dispatchers.IO) {
                    val pFile = File(context.cacheDir, "processed_3d_sound.wav")
                    AudioProcessor.processAudio(
                        context = context,
                        inputUri = inputUri,
                        outputFile = pFile,
                        roomSize = _roomSize.value,
                        reverbMix = _reverbMix.value,
                        stereoWidth = _stereoWidth.value,
                        onProgress = { progress ->
                            _processingProgress.value = progress
                        }
                    )
                    pFile
                }
                
                processedFile = output
                _isProcessedUpToDate.value = true
                _isProcessing.value = false
                
                // Initialize media player with new processed file
                withContext(Dispatchers.Main) {
                    setupMediaPlayer(output)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Processing failed", e)
                _error.value = "Synthesis failed: ${e.localizedMessage ?: "Invalid or unsupported audio format"}"
                _isProcessing.value = false
            }
        }
    }

    private fun setupMediaPlayer(file: File) {
        try {
            mediaPlayer?.release()
            mediaPlayer = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                prepare()
                _audioDurationMs.value = duration
                _currentPlaybackPos.value = 0
                setOnCompletionListener {
                    _isPlaying.value = false
                    _currentPlaybackPos.value = 0
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "MediaPlayer setup failed", e)
            _error.value = "Failed to load synthesized audio for playback."
        }
    }

    fun playPause() {
        val player = mediaPlayer ?: return
        if (_isPlaying.value) {
            player.pause()
            _isPlaying.value = false
            playbackJob?.cancel()
        } else {
            player.start()
            _isPlaying.value = true
            startPlaybackTracker()
        }
    }

    fun seekTo(positionMs: Float) {
        mediaPlayer?.let { player ->
            player.seekTo(positionMs.toInt())
            _currentPlaybackPos.value = positionMs.toInt()
        }
    }

    fun stopPlayback() {
        mediaPlayer?.let { player ->
            if (player.isPlaying) {
                player.stop()
            }
            player.seekTo(0)
        }
        _isPlaying.value = false
        _currentPlaybackPos.value = 0
        playbackJob?.cancel()
    }

    private fun startPlaybackTracker() {
        playbackJob?.cancel()
        playbackJob = viewModelScope.launch {
            while (true) {
                mediaPlayer?.let { player ->
                    if (player.isPlaying) {
                        _currentPlaybackPos.value = player.currentPosition
                    }
                }
                delay(30)
            }
        }
    }

    fun dismissError() {
        _error.value = null
    }

    fun dismissExportSuccess() {
        _exportSuccessMessage.value = null
    }

    fun exportToDeviceMusic(context: Context) {
        val file = processedFile ?: return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val nameWithoutExt = _audioName.value.substringBeforeLast(".")
                    val cleanName = "${nameWithoutExt}_tuned_${System.currentTimeMillis() / 1000}.mp3"
                    
                    // Encode WAV file to MP3 format first
                    val tempMp3File = File(context.cacheDir, "temp_export.mp3")
                    AudioProcessor.convertWavToMp3(file, tempMp3File)
                    
                    val values = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, cleanName)
                        put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "audio/mpeg")
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                            put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_MUSIC + "/GAudio")
                            put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
                        }
                    }
                    val resolver = context.contentResolver
                    val collection = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        android.provider.MediaStore.Audio.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    } else {
                        android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                    }
                    val uri = resolver.insert(collection, values)
                    if (uri != null) {
                        resolver.openOutputStream(uri)?.use { out ->
                            tempMp3File.inputStream().use { input ->
                                input.copyTo(out)
                            }
                        }
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                            values.clear()
                            values.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0)
                            resolver.update(uri, values, null, null)
                        }
                        tempMp3File.delete()
                        "Successfully exported MP3: $cleanName to Music/GAudio folder"
                    } else {
                        null
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Export to music directory failed", e)
                    null
                }
            }
            if (result != null) {
                _exportSuccessMessage.value = result
            } else {
                _error.value = "Export failed. Please check permissions."
            }
        }
    }

    private fun getFileName(context: Context, uri: Uri): String {
        var result = "Imported Sound"
        if (uri.scheme == "content") {
            val cursor = context.contentResolver.query(uri, null, null, null, null)
            cursor?.use {
                if (it.moveToFirst()) {
                    val index = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (index != -1) {
                        result = it.getString(index)
                    }
                }
            }
        } else if (uri.scheme == "file") {
            result = File(uri.path ?: "").name
        }
        return result
    }

    override fun onCleared() {
        super.onCleared()
        mediaPlayer?.release()
        playbackJob?.cancel()
    }
}
