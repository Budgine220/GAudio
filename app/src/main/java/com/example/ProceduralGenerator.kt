package com.example

import java.io.File
import java.io.FileOutputStream
import java.io.DataOutputStream
import kotlin.math.sin
import kotlin.math.PI
import kotlin.math.exp

object ProceduralGenerator {
    fun generateDemoTrack(outputFile: File, sampleRate: Int = 44100): File {
        val durationSeconds = 12
        val totalSamples = sampleRate * durationSeconds
        
        // Ensure parent directory exists
        outputFile.parentFile?.mkdirs()
        if (outputFile.exists()) {
            outputFile.delete()
        }
        
        FileOutputStream(outputFile).use { fos ->
            DataOutputStream(fos).use { dos ->
                // Write WAV header (placeholder sizes)
                dos.writeBytes("RIFF")
                dos.writeInt(0) // patched later
                dos.writeBytes("WAVE")
                
                // "fmt " sub-chunk
                dos.writeBytes("fmt ")
                dos.writeInt(Integer.reverseBytes(16)) // Subchunk1Size
                dos.writeShort(java.lang.Short.reverseBytes(1.toShort()).toInt()) // AudioFormat (1 = PCM)
                dos.writeShort(java.lang.Short.reverseBytes(1.toShort()).toInt()) // NumChannels (1 = Mono)
                dos.writeInt(Integer.reverseBytes(sampleRate)) // SampleRate
                dos.writeInt(Integer.reverseBytes(sampleRate * 2)) // ByteRate = SampleRate * 1 * 2
                dos.writeShort(java.lang.Short.reverseBytes(2.toShort()).toInt()) // BlockAlign = 1 * 2
                dos.writeShort(java.lang.Short.reverseBytes(16.toShort()).toInt()) // BitsPerSample
                
                // "data" sub-chunk
                dos.writeBytes("data")
                dos.writeInt(0) // patched later
                
                var bytesWritten = 0
                
                // A beautiful melodic sequence in A minor pentatonic: A3, C4, D4, E4, G4, A4
                val scale = doubleArrayOf(220.00, 261.63, 293.66, 329.63, 392.00, 440.00)
                
                for (i in 0 until totalSamples) {
                    val t = i.toDouble() / sampleRate
                    
                    // 1. Warm ambient bass pulse (modulates between 55Hz and 65.4Hz)
                    val bassFreq = if ((t % 6.0) < 3.0) 55.0 else 65.41
                    val bassEnv = sin(PI * (t % 3.0) / 3.0) // smooth rise and fall
                    val bassWave = sin(2.0 * PI * bassFreq * t) * 0.45 * bassEnv
                    
                    // 2. Cascading pentatonic melody (changes note every 0.375 seconds)
                    val noteDuration = 0.375
                    val step = (t / noteDuration).toInt()
                    
                    // Generate a pseudo-random melody sequence based on the step
                    val melodySeq = intArrayOf(0, 2, 3, 5, 4, 3, 1, 2, 4, 5, 3, 2)
                    val noteIndex = melodySeq[step % melodySeq.size]
                    val synthFreq = scale[noteIndex % scale.size]
                    
                    val noteTime = t % noteDuration
                    val synthEnv = exp(-3.5 * noteTime) // realistic acoustic pluck decay
                    
                    // Rich additive synth wave (fundamental + 2nd + 3rd harmonics)
                    val synthWave = (
                        sin(2.0 * PI * synthFreq * t) +
                        0.4 * sin(4.0 * PI * synthFreq * t) +
                        0.15 * sin(6.0 * PI * synthFreq * t)
                    ) * 0.3 * synthEnv
                    
                    // 3. Periodic cinematic low-frequency impact rumble
                    val impactInterval = 3.0
                    val impactTime = t % impactInterval
                    val impactEnv = exp(-4.0 * impactTime)
                    val impactWave = sin(2.0 * PI * 45.0 * t) * 0.25 * impactEnv
                    
                    // Mix components
                    var mixed = bassWave + synthWave + impactWave
                    
                    // Prevent hard clipping
                    if (mixed > 1.0) mixed = 1.0
                    if (mixed < -1.0) mixed = -1.0
                    
                    // Convert float to 16-bit PCM little-endian
                    val shortVal = (mixed * 32767.0).toInt().toShort()
                    dos.writeShort(java.lang.Short.reverseBytes(shortVal).toInt())
                    bytesWritten += 2
                }
                
                // Patch sizes in header
                val fileSize = 36 + bytesWritten
                val fileChannel = fos.channel
                
                // Patch RIFF size (offset 4)
                fileChannel.position(4)
                val sizeBuffer = java.nio.ByteBuffer.allocate(4).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(fileSize)
                sizeBuffer.flip()
                fileChannel.write(sizeBuffer)
                
                // Patch data size (offset 40)
                fileChannel.position(40)
                val dataSizeBuffer = java.nio.ByteBuffer.allocate(4).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(bytesWritten)
                dataSizeBuffer.flip()
                fileChannel.write(dataSizeBuffer)
            }
        }
        return outputFile
    }
}
