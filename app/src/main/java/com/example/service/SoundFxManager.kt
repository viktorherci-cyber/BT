package com.example.service

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.sin

/**
 * Lightweight PCM sound-effects synthesizer for crisp, non-blocking UI & report audio cues.
 * Runs off the main thread and releases tracks only after playback ends to avoid timeouts.
 */
class SoundFxManager {

    private val executor = Executors.newSingleThreadExecutor()

    fun playNewReport() = playNotes(
        listOf(
            Note(587.33, 95, 0.28),
            Note(880.0, 140, 0.34)
        )
    )

    fun playAccept() = playNotes(
        listOf(
            Note(659.25, 70, 0.28),
            Note(987.77, 110, 0.30)
        )
    )

    fun playSkip() = playNotes(
        listOf(
            Note(392.0, 75, 0.22),
            Note(293.66, 95, 0.20)
        )
    )

    fun playCommand() = playNotes(
        listOf(
            Note(740.0, 55, 0.24),
            Note(1108.73, 65, 0.18)
        )
    )

    fun playSuccess() = playNotes(
        listOf(
            Note(523.25, 65, 0.24),
            Note(659.25, 65, 0.26),
            Note(783.99, 120, 0.28)
        )
    )

    fun playError() = playNotes(
        listOf(
            Note(220.0, 90, 0.26),
            Note(185.0, 110, 0.22)
        )
    )

    private data class Note(
        val freqHz: Double,
        val durationMs: Int,
        val volume: Double
    )

    private fun playNotes(notes: List<Note>) {
        executor.execute {
            runCatching {
                val sampleRate = 22050
                val totalSamples = notes.sumOf { (sampleRate * it.durationMs) / 1000 }
                if (totalSamples <= 0) return@runCatching

                val pcm = ShortArray(totalSamples)
                var offset = 0
                for (note in notes) {
                    val count = (sampleRate * note.durationMs) / 1000
                    val fadeSamples = (count / 6).coerceAtLeast(1)
                    for (i in 0 until count) {
                        val env = when {
                            i < fadeSamples -> i.toDouble() / fadeSamples
                            i > count - fadeSamples -> (count - i).toDouble() / fadeSamples
                            else -> 1.0
                        }
                        val angle = 2.0 * PI * i * note.freqHz / sampleRate
                        val sample = sin(angle) * note.volume * env * Short.MAX_VALUE
                        pcm[offset + i] = sample.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                    }
                    offset += count
                }

                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(pcm, 0, pcm.size)
                track.play()
                val sleepMs = notes.sumOf { it.durationMs.toLong() } + 80L
                Thread.sleep(sleepMs)
                track.stop()
                track.release()
            }
        }
    }
}
