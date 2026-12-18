package com.slap.daw

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Small low-latency PCM output engine.
 *
 * The current prototype supports a metronome click and short note audition.
 * It is deliberately separate from Compose so the future sequencer can feed
 * the same mixer without tying DSP work to UI recomposition.
 */
data class MidiSequenceNote(
    val midiNote: Int,
    val step: Int,
    val velocity: Int = 100,
    val durationSteps: Int = 1
)

data class AudioEffectSetting(
    val name: String,
    val enabled: Boolean,
    val mix: Float
)

object AudioEngine {
    private const val SAMPLE_RATE = 48_000
    private const val CHANNELS = 2
    private const val FRAMES_PER_BLOCK = 256
    private const val TWO_PI = 2.0 * PI

    private data class Voice(
        val frequency: Double,
        var phase: Double = 0.0,
        var amplitude: Double = 0.0,
        var ageSamples: Int = 0,
        val durationSamples: Int,
        val velocityScale: Double = 1.0,
        var filterState: Double = 0.0
    ) {
        var releasing: Boolean = false
    }

    private val lock = Any()
    private val voices = linkedMapOf<Int, Voice>()

    @Volatile private var running = false
    @Volatile private var metronomeBpm = 0
    @Volatile private var beatsPerBar = 4
    @Volatile private var stepsPerBar = 16
    @Volatile private var metronomeRevision = 0
    @Volatile private var sequencerActive = false
    @Volatile private var sequenceRevision = 0
    @Volatile private var synthProgram = 0
    @Volatile private var synthCutoff = 0.62
    @Volatile private var synthResonance = 0.38
    @Volatile private var synthOutput = 0.74
    private var sequenceNotes: List<MidiSequenceNote> = emptyList()
    private var arrangementAudioClips: List<LoadedAudioClip> = emptyList()
    @Volatile private var arrangementRevision = 0
    private var effectSettings: List<AudioEffectSetting> = listOf(
        AudioEffectSetting("PARAMETRIC EQ", true, 0.65f),
        AudioEffectSetting("STUDIO COMPRESSOR", false, 0.42f),
        AudioEffectSetting("PLATE REVERB", false, 0.28f),
        AudioEffectSetting("TAPE SATURATION", false, 0.58f)
    )

    private var audioTrack: AudioTrack? = null
    private var renderThread: Thread? = null

    fun startMetronome(bpm: Int, meter: String) {
        metronomeBpm = bpm.coerceIn(40, 240)
        val meterParts = meter.split("/")
        val numerator = meterParts.getOrNull(0)?.toIntOrNull()?.coerceIn(1, 12) ?: 4
        val denominator = meterParts.getOrNull(1)?.toIntOrNull()?.coerceIn(2, 16) ?: 4
        beatsPerBar = (numerator * 4.0 / denominator).roundToInt().coerceIn(1, 12)
        stepsPerBar = (numerator * 16.0 / denominator).roundToInt().coerceIn(1, 16)
        metronomeRevision += 1
        ensureStarted()
    }

    fun stopMetronome() {
        metronomeBpm = 0
    }

    fun startSequencer(notes: List<MidiSequenceNote>, bpm: Int, meter: String) {
        synchronized(lock) {
            sequenceNotes = notes.filter { it.step in 0..15 && it.midiNote in 24..108 }
            metronomeBpm = bpm.coerceIn(40, 240)
            val meterParts = meter.split("/")
        val numerator = meterParts.getOrNull(0)?.toIntOrNull()?.coerceIn(1, 12) ?: 4
        val denominator = meterParts.getOrNull(1)?.toIntOrNull()?.coerceIn(2, 16) ?: 4
        beatsPerBar = (numerator * 4.0 / denominator).roundToInt().coerceIn(1, 12)
        stepsPerBar = (numerator * 16.0 / denominator).roundToInt().coerceIn(1, 16)
            sequencerActive = true
            sequenceRevision += 1
        }
        ensureStarted()
    }

    fun updateSequence(notes: List<MidiSequenceNote>) {
        synchronized(lock) {
            sequenceNotes = notes.filter { it.step in 0..15 && it.midiNote in 24..108 }
        }
    }

    fun setProgram(program: Int) {
        synthProgram = program.coerceIn(0, 3)
    }

    fun setParameter(parameter: Int, value: Float) {
        val normalized = value.coerceIn(0f, 1f).toDouble()
        when (parameter) {
            0 -> synthCutoff = normalized
            1 -> synthResonance = normalized
            2 -> synthOutput = normalized
        }
    }

    fun setEffects(settings: List<AudioEffectSetting>) {
        synchronized(lock) {
            effectSettings = settings.map { it.copy(mix = it.mix.coerceIn(0f, 1f)) }
        }
    }

    fun setAudioClips(clips: List<LoadedAudioClip>) {
        synchronized(lock) {
            arrangementAudioClips = clips.filter { it.frameCount > 0 }
            arrangementRevision += 1
        }
    }

    fun stopSequencer() {
        synchronized(lock) {
            sequencerActive = false
            sequenceNotes = emptyList()
            sequenceRevision += 1
        }
    }

    /**
     * Plays a short synthesized note for Piano Roll audition.
     * MIDI note range is clamped to a safe audible keyboard range.
     */
    fun auditionNote(midiNote: Int, durationMs: Int = 220) {
        val note = midiNote.coerceIn(24, 108)
        val frequency = 440.0 * 2.0.pow((note - 69) / 12.0)
        ensureStarted()
        synchronized(lock) {
            voices[note] = Voice(
                frequency = frequency,
                durationSamples = (SAMPLE_RATE * durationMs.coerceIn(80, 1200) / 1000.0).toInt()
            )
        }
    }

    fun stopAll() {
        val trackToRelease: AudioTrack?
        val threadToStop: Thread?
        synchronized(lock) {
            metronomeBpm = 0
            metronomeRevision += 1
            sequencerActive = false
            sequenceNotes = emptyList()
            sequenceRevision += 1
            arrangementAudioClips = emptyList()
            arrangementRevision += 1
            voices.clear()
            running = false
            trackToRelease = audioTrack
            threadToStop = renderThread
            audioTrack = null
            renderThread = null
        }
        try {
            trackToRelease?.pause()
            trackToRelease?.flush()
            trackToRelease?.stop()
        } catch (_: IllegalStateException) {
        }
        threadToStop?.interrupt()
    }

    private fun ensureStarted() {
        synchronized(lock) {
            if (running) return
            val minimumBuffer = AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(FRAMES_PER_BLOCK * CHANNELS * 2)
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build()

            val track = try {
                AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(max(minimumBuffer * 2, FRAMES_PER_BLOCK * CHANNELS * 4))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    .build()
            } catch (_: IllegalArgumentException) {
                AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(max(minimumBuffer * 2, FRAMES_PER_BLOCK * CHANNELS * 4))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }

            track.play()
            audioTrack = track
            running = true
            val worker = Thread({
                try {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                } catch (_: SecurityException) {
                }
                renderLoop(track)
            }, "SLAP-AudioEngine").apply {
                isDaemon = true
                start()
            }
            renderThread = worker
        }
    }

    private fun renderLoop(track: AudioTrack) {
        val output = ShortArray(FRAMES_PER_BLOCK * CHANNELS)
        var absoluteFrame = 0L
        var nextBeatFrame = 0L
        var clickFramesLeft = 0
        var clickFramesTotal = 1
        var clickPhase = 0.0
        var clickFrequency = 1400.0
        var beatIndex = 0
        var localMetronomeRevision = -1
        var idleFrames = 0L
        var localSequenceRevision = -1
        var nextSequenceFrame = 0L
        var sequenceStep = 0
        var localArrangementRevision = -1
        var timelineStartFrame = 0L
        var clipsForTimeline: List<LoadedAudioClip> = emptyList()
        val reverbBuffer = DoubleArray(SAMPLE_RATE / 5)
        val delayBuffer = DoubleArray(SAMPLE_RATE * 3 / 10)
        val chorusBuffer = DoubleArray(SAMPLE_RATE / 25)
        val phaserBuffer = DoubleArray(SAMPLE_RATE / 40)
        var reverbIndex = 0
        var delayIndex = 0
        var chorusIndex = 0
        var phaserIndex = 0
        var compressorEnvelope = 0.0
        var equalizerLow = 0.0

        try {
            while (running) {
                var blockHasSound = false
                val activeEffects = synchronized(lock) { effectSettings }
                synchronized(lock) {
                    for (frame in 0 until FRAMES_PER_BLOCK) {
                        var sample = 0.0
                        if (sequencerActive) {
                            if (localSequenceRevision != sequenceRevision) {
                                localSequenceRevision = sequenceRevision
                                nextSequenceFrame = absoluteFrame
                                sequenceStep = 0
                                timelineStartFrame = absoluteFrame
                                clipsForTimeline = arrangementAudioClips
                                localArrangementRevision = arrangementRevision
                            }
                            if (localArrangementRevision != arrangementRevision) {
                                clipsForTimeline = arrangementAudioClips
                                localArrangementRevision = arrangementRevision
                            }
                            val tempoForSequence = metronomeBpm.coerceAtLeast(40)
                            val framesPerStep = max(1L, (SAMPLE_RATE * 60.0 / tempoForSequence / 4.0).toLong())
                            val timelineFrame = absoluteFrame - timelineStartFrame
                            clipsForTimeline.forEach { clip ->
                                val clipStartFrame = clip.descriptor.startStep.toLong() * framesPerStep
                                val clipFrame = timelineFrame - clipStartFrame
                                if (clipFrame >= 0L && clipFrame < clip.frameCount.toLong()) {
                                    val sampleIndex = clipFrame.toInt() * 2
                                    val gain = clip.descriptor.gain.toDouble()
                                    val left = clip.pcmStereo[sampleIndex].toDouble() / Short.MAX_VALUE
                                    val right = clip.pcmStereo[sampleIndex + 1].toDouble() / Short.MAX_VALUE
                                    sample += (left + right) * 0.5 * gain
                                }
                            }
                            if (absoluteFrame >= nextSequenceFrame) {
                                sequenceNotes.forEach { note ->
                                    if (note.step == sequenceStep) {
                                        val frequency = 440.0 * 2.0.pow((note.midiNote - 69) / 12.0)
                                        val duration = (framesPerStep * note.durationSteps.coerceIn(1, 16) * 0.88).toInt()
                                        voices[note.midiNote] = Voice(
                                            frequency = frequency,
                                            durationSamples = duration,
                                            velocityScale = note.velocity.coerceIn(1, 127) / 127.0
                                        )
                                    }
                                }
                                val stepsInBar = stepsPerBar
                                sequenceStep = (sequenceStep + 1) % stepsInBar
                                nextSequenceFrame += framesPerStep
                            }
                        } else {
                            localSequenceRevision = sequenceRevision
                            localArrangementRevision = arrangementRevision
                            clipsForTimeline = arrangementAudioClips
                        }

                        val iterator = voices.entries.iterator()
                        while (iterator.hasNext()) {
                            val voice = iterator.next().value
                            if (!voice.releasing && voice.ageSamples >= voice.durationSamples) {
                                voice.releasing = true
                            }
                            if (voice.releasing) {
                                voice.amplitude = max(0.0, voice.amplitude - 1.0 / (SAMPLE_RATE * 0.09))
                            } else {
                                voice.amplitude = min(1.0, voice.amplitude + 1.0 / (SAMPLE_RATE * 0.008))
                            }

                            voice.phase += TWO_PI * voice.frequency / SAMPLE_RATE
                            if (voice.phase >= TWO_PI) voice.phase -= TWO_PI
                            val rawWave = when (synthProgram) {
                                0 -> (voice.phase / PI) - 1.0
                                1 -> (sin(voice.phase) + sin(voice.phase * 2.0) * 0.22) / 1.22
                                2 -> if (voice.phase < PI) 0.65 else -0.65
                                else -> (sin(voice.phase) + sin(voice.phase * 2.0) * 0.28 + sin(voice.phase * 3.0) * 0.08) / 1.36
                            }
                            val cutoffHz = 180.0 + synthCutoff * 7800.0
                            val filterAlpha = 1.0 - exp(-TWO_PI * cutoffHz / SAMPLE_RATE)
                            val previousFilter = voice.filterState
                            voice.filterState += filterAlpha * (rawWave - voice.filterState)
                            val resonanceAccent = (voice.filterState - previousFilter) * synthResonance * 0.65
                            sample += (voice.filterState + resonanceAccent) *
                                voice.amplitude * 0.16 * voice.velocityScale * synthOutput
                            voice.ageSamples += 1
                            if (voice.releasing && voice.amplitude <= 0.0005) iterator.remove()
                        }

                        if (localMetronomeRevision != metronomeRevision) {
                            localMetronomeRevision = metronomeRevision
                            nextBeatFrame = absoluteFrame
                            beatIndex = 0
                            clickFramesLeft = 0
                        }
                        val tempo = metronomeBpm
                        if (tempo > 0) {
                            val framesPerBeat = max(1, (SAMPLE_RATE * 60.0 / tempo).toLong())
                            if (absoluteFrame >= nextBeatFrame) {
                                clickFramesTotal = (SAMPLE_RATE * 0.035).toInt()
                                clickFramesLeft = clickFramesTotal
                                clickFrequency = if (beatIndex % beatsPerBar == 0) 1850.0 else 1320.0
                                beatIndex += 1
                                nextBeatFrame = absoluteFrame + framesPerBeat
                            }
                        } else {
                            nextBeatFrame = absoluteFrame + SAMPLE_RATE
                        }

                        if (clickFramesLeft > 0) {
                            val envelope = clickFramesLeft.toDouble() / clickFramesTotal
                            clickPhase += TWO_PI * clickFrequency / SAMPLE_RATE
                            if (clickPhase >= TWO_PI) clickPhase -= TWO_PI
                            sample += sin(clickPhase) * envelope * 0.22
                            clickFramesLeft -= 1
                        }

                        activeEffects.forEach { effect ->
                            if (!effect.enabled || effect.mix <= 0f) return@forEach
                            val wet = effect.mix.toDouble()
                            when (effect.name) {
                                "PARAMETRIC EQ" -> {
                                    equalizerLow += 0.018 * (sample - equalizerLow)
                                    val processed = sample + (sample - equalizerLow) * 1.6
                                    sample = sample * (1.0 - wet) + processed * wet
                                }
                                "STUDIO COMPRESSOR" -> {
                                    compressorEnvelope += 0.012 * (abs(sample) - compressorEnvelope)
                                    val threshold = 0.18
                                    val ratio = 3.5
                                    val gain = if (compressorEnvelope > threshold) {
                                        (threshold + (compressorEnvelope - threshold) / ratio) / compressorEnvelope
                                    } else 1.0
                                    sample *= (1.0 - wet) + gain * wet
                                }
                                "PLATE REVERB" -> {
                                    val delayed = reverbBuffer[reverbIndex]
                                    reverbBuffer[reverbIndex] = sample + delayed * 0.32
                                    sample = sample * (1.0 - wet) + delayed * wet
                                    reverbIndex = (reverbIndex + 1) % reverbBuffer.size
                                }
                                "TAPE SATURATION" -> {
                                    val drive = 1.0 + wet * 5.0
                                    val saturated = tanh(sample * drive) / tanh(drive)
                                    sample = sample * (1.0 - wet) + saturated * wet
                                }
                                "ECHO DELAY" -> {
                                    val delayed = delayBuffer[delayIndex]
                                    delayBuffer[delayIndex] = sample + delayed * 0.38
                                    sample = sample * (1.0 - wet) + delayed * wet
                                    delayIndex = (delayIndex + 1) % delayBuffer.size
                                }
                                "CHORUS" -> {
                                    val modulation = 0.5 + 0.5 * sin(absoluteFrame * TWO_PI * 0.22 / SAMPLE_RATE)
                                    val delayFrames = (SAMPLE_RATE * (0.012 + modulation * 0.009)).toInt()
                                        .coerceIn(1, chorusBuffer.size - 1)
                                    val readIndex = (chorusIndex - delayFrames + chorusBuffer.size) % chorusBuffer.size
                                    val delayed = chorusBuffer[readIndex]
                                    chorusBuffer[chorusIndex] = sample
                                    sample = sample * (1.0 - wet) + delayed * wet
                                    chorusIndex = (chorusIndex + 1) % chorusBuffer.size
                                }
                                "PHASER" -> {
                                    val delayed = phaserBuffer[phaserIndex]
                                    phaserBuffer[phaserIndex] = sample + delayed * 0.55
                                    val shifted = delayed - sample * 0.55
                                    sample = sample * (1.0 - wet) + shifted * wet
                                    phaserIndex = (phaserIndex + 1) % phaserBuffer.size
                                }
                                "GATE" -> {
                                    val threshold = 0.018 + (1.0 - wet) * 0.08
                                    if (abs(sample) < threshold) sample *= (1.0 - wet)
                                }
                            }
                        }

                        val limited = sample.coerceIn(-0.95, 0.95)
                        val pcm = (limited * Short.MAX_VALUE).toInt().toShort()
                        output[frame * 2] = pcm
                        output[frame * 2 + 1] = pcm
                        if (pcm.toInt() != 0) blockHasSound = true
                        absoluteFrame += 1
                    }
                }

                val written = track.write(output, 0, output.size, AudioTrack.WRITE_BLOCKING)
                if (written < 0) break

                val active = synchronized(lock) { voices.isNotEmpty() || metronomeBpm > 0 || sequencerActive }
                idleFrames = if (active || blockHasSound) 0 else idleFrames + FRAMES_PER_BLOCK
                if (idleFrames > SAMPLE_RATE * 2L) {
                    val canExit = synchronized(lock) {
                        if (voices.isEmpty() && metronomeBpm == 0 && !sequencerActive) {
                            running = false
                            true
                        } else false
                    }
                    if (canExit) break
                    idleFrames = 0
                }
            }
        } catch (_: IllegalStateException) {
            // AudioTrack can be stopped while the activity is leaving.
        } finally {
            try {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
                track.flush()
                track.stop()
            } catch (_: IllegalStateException) {
            }
            track.release()
            synchronized(lock) {
                if (audioTrack === track) {
                    audioTrack = null
                    renderThread = null
                    running = false
                }
            }
        }
    }
}
