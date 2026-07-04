package com.example

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI

// ==========================================
// DSP Helper Classes
// ==========================================

class DelayLine(val maxDelaySamples: Int) {
    private val buffer = FloatArray(maxDelaySamples)
    private var writeIndex = 0
    
    fun write(sample: Float) {
        buffer[writeIndex] = sample
        writeIndex = (writeIndex + 1) % maxDelaySamples
    }
    
    fun read(delaySamples: Int): Float {
        val readIndex = (writeIndex - delaySamples + maxDelaySamples) % maxDelaySamples
        return buffer[readIndex]
    }
}

class CombFilter(delaySamples: Int, val feedback: Float) {
    private val delayLine = DelayLine(delaySamples + 1)
    private val delay = delaySamples
    
    fun process(input: Float): Float {
        val delaySample = delayLine.read(delay)
        val output = input + feedback * delaySample
        delayLine.write(output)
        return delaySample
    }
}

class AllpassFilter(delaySamples: Int, val feedback: Float) {
    private val delayLine = DelayLine(delaySamples + 1)
    private val delay = delaySamples
    
    fun process(input: Float): Float {
        val delaySample = delayLine.read(delay)
        val output = input + feedback * delaySample
        val outSample = -feedback * output + delaySample
        delayLine.write(output)
        return outSample
    }
}

class SchroederReverb(sampleRate: Int, roomSize: Float) {
    private val baseCombDelays = doubleArrayOf(29.7, 37.1, 41.1, 43.7)
    private val baseAllpassDelays = doubleArrayOf(5.0, 1.7)
    
    private val combFilters: List<CombFilter>
    private val allpassFilters: List<AllpassFilter>
    
    init {
        // Map roomSize (0.0 to 1.0) to feedback range (0.5 to 0.94)
        val feedbackFactor = 0.5f + 0.44f * roomSize.coerceIn(0f, 1f)
        
        combFilters = baseCombDelays.map { ms ->
            val samples = (ms * sampleRate / 1000.0).toInt().coerceAtLeast(1)
            CombFilter(samples, feedbackFactor)
        }
        
        allpassFilters = baseAllpassDelays.map { ms ->
            val samples = (ms * sampleRate / 1000.0).toInt().coerceAtLeast(1)
            AllpassFilter(samples, 0.5f)
        }
    }
    
    fun process(input: Float): Float {
        var combOut = 0.0f
        for (comb in combFilters) {
            combOut += comb.process(input)
        }
        combOut *= 0.25f // Average parallel comb outputs
        
        var out = combOut
        for (allpass in allpassFilters) {
            out = allpass.process(out)
        }
        return out
    }
}

class Spatial3DPanner(val sampleRate: Int) {
    private val delayLine = DelayLine(512)
    
    fun process(monoInput: Float, stereoWidth: Float, outChannels: FloatArray) {
        delayLine.write(monoInput)
        
        // Haas delay of ~1.2ms (approx 53 samples at 44.1kHz) scaled by stereoWidth
        val delaySamples = (53 * stereoWidth.coerceIn(0.5f, 3.0f)).toInt().coerceIn(5, 200)
        val delayedSample = delayLine.read(delaySamples)
        
        // Mid-Side processing
        val mid = monoInput
        val side = (monoInput - delayedSample) * 0.5f * stereoWidth
        
        outChannels[0] = mid + side // Left
        outChannels[1] = mid - side // Right
    }
}

// ==========================================
// Main Audio Processor
// ==========================================

object AudioProcessor {
    private const val TAG = "AudioProcessor"
    
    fun processAudio(
        context: Context,
        inputUri: Uri,
        outputFile: File,
        roomSize: Float,
        reverbMix: Float,
        stereoWidth: Float,
        onProgress: (Float) -> Unit
    ): File {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, inputUri, null)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to set data source for extractor", e)
            throw e
        }
        
        var audioTrackIndex = -1
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
            if (mime.startsWith("audio/")) {
                audioTrackIndex = i
                break
            }
        }
        
        if (audioTrackIndex == -1) {
            extractor.release()
            throw IllegalArgumentException("No audio track found in selected file.")
        }
        
        extractor.selectTrack(audioTrackIndex)
        val inputFormat = extractor.getTrackFormat(audioTrackIndex)
        
        val sampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
            inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        } else {
            44100
        }
        
        val channelCount = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
            inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        } else {
            1
        }
        
        val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
            inputFormat.getLong(MediaFormat.KEY_DURATION)
        } else {
            1L
        }
        
        val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: ""
        val decoder = MediaCodec.createDecoderByType(mime)
        decoder.configure(inputFormat, null, null, 0)
        decoder.start()
        
        // Setup outputs
        outputFile.parentFile?.mkdirs()
        if (outputFile.exists()) {
            outputFile.delete()
        }
        
        val outputStream = DataOutputStream(FileOutputStream(outputFile))
        // Write initial placeholder WAV header
        writeWavHeader(outputStream, sampleRate, 2, 0)
        var totalBytesWritten = 0
        
        // Initialize DSP
        val reverb = SchroederReverb(sampleRate, roomSize)
        val spatialPanner = Spatial3DPanner(sampleRate)
        val outChannels = FloatArray(2)
        
        // Buffers
        val bufferInfo = MediaCodec.BufferInfo()
        var isExtractorEOS = false
        var isDecoderEOS = false
        val timeoutUs = 10000L // 10ms
        
        try {
            while (!isDecoderEOS) {
                // 1. Feed input buffer to MediaCodec
                if (!isExtractorEOS) {
                    val inputBufferIndex = decoder.dequeueInputBuffer(timeoutUs)
                    if (inputBufferIndex >= 0) {
                        val inputBuffer = decoder.getInputBuffer(inputBufferIndex)
                        if (inputBuffer != null) {
                            val sampleSize = extractor.readSampleData(inputBuffer, 0)
                            if (sampleSize < 0) {
                                decoder.queueInputBuffer(
                                    inputBufferIndex,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                isExtractorEOS = true
                            } else {
                                val presentationTimeUs = extractor.sampleTime
                                decoder.queueInputBuffer(
                                    inputBufferIndex,
                                    0,
                                    sampleSize,
                                    presentationTimeUs,
                                    0
                                )
                                extractor.advance()
                                
                                // Update progress based on presentation time
                                if (durationUs > 0) {
                                    val progress = presentationTimeUs.toFloat() / durationUs.toFloat()
                                    onProgress(progress.coerceIn(0f, 0.95f)) // reserve 1.0f for completion
                                }
                            }
                        }
                    }
                }
                
                // 2. Dequeue processed PCM from MediaCodec
                val outputBufferIndex = decoder.dequeueOutputBuffer(bufferInfo, timeoutUs)
                if (outputBufferIndex >= 0) {
                    val outputBuffer = decoder.getOutputBuffer(outputBufferIndex)
                    if (outputBuffer != null) {
                        outputBuffer.order(ByteOrder.LITTLE_ENDIAN)
                        val shortBuffer = outputBuffer.asShortBuffer()
                        val shortCount = shortBuffer.remaining()
                        val shorts = ShortArray(shortCount)
                        shortBuffer.get(shorts)
                        
                        // Downmix to mono and process DSP
                        if (channelCount == 1) {
                            for (i in shorts.indices) {
                                val monoSample = shorts[i].toFloat() / 32768.0f
                                val reverbOut = reverb.process(monoSample)
                                val wetDryMix = monoSample * (1f - reverbMix) + reverbOut * reverbMix
                                
                                spatialPanner.process(wetDryMix, stereoWidth, outChannels)
                                
                                val outL = (outChannels[0] * 32767f).coerceIn(-32768f, 32767f).toInt().toShort()
                                val outR = (outChannels[1] * 32767f).coerceIn(-32768f, 32767f).toInt().toShort()
                                
                                outputStream.writeShort(java.lang.Short.reverseBytes(outL).toInt())
                                outputStream.writeShort(java.lang.Short.reverseBytes(outR).toInt())
                                totalBytesWritten += 4
                            }
                        } else {
                            val frames = shortCount / channelCount
                            for (i in 0 until frames) {
                                var sum = 0f
                                for (c in 0 until channelCount) {
                                    val sampleIndex = i * channelCount + c
                                    if (sampleIndex < shorts.size) {
                                        sum += shorts[sampleIndex].toFloat() / 32768.0f
                                    }
                                }
                                val monoSample = sum / channelCount
                                val reverbOut = reverb.process(monoSample)
                                val wetDryMix = monoSample * (1f - reverbMix) + reverbOut * reverbMix
                                
                                spatialPanner.process(wetDryMix, stereoWidth, outChannels)
                                
                                val outL = (outChannels[0] * 32767f).coerceIn(-32768f, 32767f).toInt().toShort()
                                val outR = (outChannels[1] * 32767f).coerceIn(-32768f, 32767f).toInt().toShort()
                                
                                outputStream.writeShort(java.lang.Short.reverseBytes(outL).toInt())
                                outputStream.writeShort(java.lang.Short.reverseBytes(outR).toInt())
                                totalBytesWritten += 4
                            }
                        }
                    }
                    decoder.releaseOutputBuffer(outputBufferIndex, false)
                    
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        isDecoderEOS = true
                    }
                } else if (outputBufferIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    // Decoder output format changed, standard response
                }
            }
        } finally {
            decoder.stop()
            decoder.release()
            extractor.release()
            outputStream.close()
        }
        
        // Patch WAV Header sizes
        patchWavHeader(outputFile, totalBytesWritten)
        onProgress(1.0f)
        
        return outputFile
    }
    
    fun convertWavToMp3(wavFile: File, mp3File: File, sampleRate: Int = 44100, channels: Int = 2) {
        val mime = "audio/mpeg" // MP3 Mime Type
        var encoder: MediaCodec? = null
        val bufferInfo = MediaCodec.BufferInfo()
        val bitRate = 192000 // 192 kbps
        
        try {
            val format = MediaFormat.createAudioFormat(mime, sampleRate, channels)
            format.setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            
            // Try to use MP3 encoder, fallback to AAC if unavailable
            encoder = try {
                MediaCodec.createEncoderByType(mime)
            } catch (e: Exception) {
                Log.w(TAG, "MP3 encoder not found, falling back to AAC", e)
                MediaFormat.createAudioFormat("audio/mp4a-latm", sampleRate, channels).apply {
                    setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                    setInteger(MediaFormat.KEY_AAC_PROFILE, android.media.MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                }
                MediaCodec.createEncoderByType("audio/mp4a-latm")
            }
            
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            
            val wavInput = RandomAccessFile(wavFile, "r")
            wavInput.seek(44) // Skip the 44-byte WAV header to extract raw PCM
            
            val mp3Output = FileOutputStream(mp3File)
            val pcmBuffer = ByteArray(8192)
            var isEOS = false
            val timeoutUs = 10000L
            
            while (!isEOS) {
                val inputBufferIndex = encoder.dequeueInputBuffer(timeoutUs)
                if (inputBufferIndex >= 0) {
                    val inputBuffer = encoder.getInputBuffer(inputBufferIndex)
                    if (inputBuffer != null) {
                        inputBuffer.clear()
                        val bytesRead = wavInput.read(pcmBuffer)
                        if (bytesRead <= 0) {
                            encoder.queueInputBuffer(inputBufferIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        } else {
                            inputBuffer.put(pcmBuffer, 0, bytesRead)
                            encoder.queueInputBuffer(inputBufferIndex, 0, bytesRead, 0L, 0)
                        }
                    }
                }
                
                var outputBufferIndex = encoder.dequeueOutputBuffer(bufferInfo, timeoutUs)
                while (outputBufferIndex >= 0) {
                    val outputBuffer = encoder.getOutputBuffer(outputBufferIndex)
                    if (outputBuffer != null) {
                        val outData = ByteArray(bufferInfo.size)
                        outputBuffer.get(outData)
                        mp3Output.write(outData)
                    }
                    encoder.releaseOutputBuffer(outputBufferIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        isEOS = true
                        break
                    }
                    outputBufferIndex = encoder.dequeueOutputBuffer(bufferInfo, timeoutUs)
                }
            }
            
            wavInput.close()
            mp3Output.close()
        } finally {
            encoder?.stop()
            encoder?.release()
        }
    }
    
    private fun writeWavHeader(dos: DataOutputStream, sampleRate: Int, channels: Int, dataSize: Int) {
        dos.writeBytes("RIFF")
        dos.writeInt(Integer.reverseBytes(36 + dataSize))
        dos.writeBytes("WAVE")
        
        dos.writeBytes("fmt ")
        dos.writeInt(Integer.reverseBytes(16)) // Chunk size
        dos.writeShort(java.lang.Short.reverseBytes(1.toShort()).toInt()) // AudioFormat (1 = PCM)
        dos.writeShort(java.lang.Short.reverseBytes(channels.toShort()).toInt()) // Channels (2 = Stereo)
        dos.writeInt(Integer.reverseBytes(sampleRate))
        dos.writeInt(Integer.reverseBytes(sampleRate * channels * 2)) // ByteRate
        dos.writeShort(java.lang.Short.reverseBytes((channels * 2).toShort()).toInt()) // BlockAlign
        dos.writeShort(java.lang.Short.reverseBytes(16.toShort()).toInt()) // Bits per sample
        
        dos.writeBytes("data")
        dos.writeInt(Integer.reverseBytes(dataSize))
    }
    
    private fun patchWavHeader(file: File, dataSize: Int) {
        val fileSize = 36 + dataSize
        RandomAccessFile(file, "rw").use { raf ->
            // Patch RIFF size (offset 4)
            raf.seek(4)
            val sizeBuf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(fileSize)
            raf.write(sizeBuf.array())
            
            // Patch data size (offset 40)
            raf.seek(40)
            val dataSizeBuf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(dataSize)
            raf.write(dataSizeBuf.array())
        }
    }
}
