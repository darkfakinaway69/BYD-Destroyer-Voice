package com.gil.byd.destroyer.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.concurrent.thread

/** Plays a try-out on the app's own screen, with its loudness for the moving shape. */
object Player {
    enum class State { QUIET, MAKING, SPEAKING }
    private val state_ = MutableStateFlow(State.QUIET)
    private val level_ = MutableStateFlow(0f)
    private val problem_ = MutableStateFlow<String?>(null)
    val state: StateFlow<State> get() = state_
    /** 0..1, about 30 times a second while speaking. */
    val level: StateFlow<Float> get() = level_
    val problem: StateFlow<String?> get() = problem_
    @Volatile private var stopper: Stopper? = null

    fun seen() { problem_.value = null }
    fun stop() { stopper?.stop() }

    fun play(ctx: Context, text: String, v: InstalledVoice, style: Style = Style.state.value) {
        stop()
        val mine = Stopper().also { stopper = it }
        val app = ctx.applicationContext
        state_.value = State.MAKING
        thread(name = "try-out") {
            var track: AudioTrack? = null
            var written = 0L
            try {
                Speech.say(app, text, v, style = style, stopper = mine) { x, rate ->
                    val t = track ?: track(rate).also { track = it; it.play(); if (stopper === mine) state_.value = State.SPEAKING }
                    val step = rate / 30
                    var at = 0
                    while (at < x.size && !mine.stopped) {
                        val n = minOf(step, x.size - at)
                        t.write(x, at, n, AudioTrack.WRITE_BLOCKING)
                        if (stopper === mine) level_.value = (Sound.loudness(x.copyOfRange(at, at + n), rate) / 0.3f).coerceIn(0f, 1f)
                        at += n; written += n
                    }
                    !mine.stopped
                }
                // What is written still has to be heard.
                val until = System.currentTimeMillis() + 1500
                track?.let { t -> while (!mine.stopped && t.playbackHeadPosition < written && System.currentTimeMillis() < until) Thread.sleep(20) }
            } catch (e: Exception) {
                if (!mine.stopped) problem_.value = e.message ?: "The voice couldn't speak."
            } finally {
                track?.run { try { pause(); flush() } catch (_: Exception) {}; release() }
                if (stopper === mine) { stopper = null; level_.value = 0f; state_.value = State.QUIET }
            }
        }
    }

    private fun track(rate: Int): AudioTrack {
        val f = AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
        val least = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        return AudioTrack.Builder().setAudioFormat(f).setBufferSizeInBytes(maxOf(least, rate / 8 * 4))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).build()
    }
}
