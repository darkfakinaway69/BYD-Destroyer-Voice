package com.gil.byd.destroyer.voice

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Text → sound, sentence by sentence, made by the core. Used by other apps (VoiceService) and by our own screen (Player). */
object Speech {
    /** What was said last, newest first: kept in memory only, shown in App › Last spoken. */
    data class Said(val app: String, val text: String, val firstSoundMs: Long, val seconds: Float, val problem: String? = null, /** Stopped before the end; [seconds] = what was heard. */ val cut: Boolean = false)
    private val said = MutableStateFlow<List<Said>>(emptyList())
    val recent: StateFlow<List<Said>> get() = said
    fun note(s: Said) { synchronized(said) { said.value = (listOf(s) + said.value).take(12) } }

    /** Opens the voice ahead of time, so the first sentence doesn't wait for it. */
    fun prepare(ctx: Context, v: InstalledVoice) { try { Core.prepare(v.id, v.folder.path, Pronounce.data(ctx)) } catch (_: Exception) {} }

    /** Closes a voice (removed, or no longer picked). */
    fun forget(id: String) = Core.forget(id)

    /** Android is short of memory: closes the voices unless one is speaking right now. */
    fun freeMemory() = Core.freeMemory()

    private class Saying(id: Long) : Core.Held(id) { override fun free(id: Long) = Core.sayFree(id) }

    /**
     * Says [text]: [out] gets each finished piece (samples -1..1 and their rate) and returns false to stop.
     * [rate] and [pitch] are what the other app asks for (1 = normal), on top of our own settings.
     * @return the milliseconds until the first sound, and the seconds of sound made.
     */
    fun say(ctx: Context, text: String, v: InstalledVoice, speaker: Int = v.speaker, rate: Float = 1f, pitch: Float = 1f, style: Style = Style.state.value,
            stopper: Stopper = Stopper(), out: (FloatArray, Int) -> Boolean): Pair<Long, Float> {
        val start = SystemClock.elapsedRealtime()
        var first = 0L
        var seconds = 0f
        val data = Pronounce.data(ctx)
        Saying(stopper.with { Core.sayNew(v.id, v.folder.path, text, speaker, style.speed * rate, style.pitch * pitch, style.mood.share, style.even, it) }).use { s ->
            val samples = s.with(Core::sayRate)
            while (true) {
                val x = s.with { Core.sayNext(it, data) } ?: break
                if (seconds == 0f) first = SystemClock.elapsedRealtime() - start
                seconds += x.size / samples.toFloat()
                if (stopper.stopped || !out(x, samples)) break
            }
        }
        return first to seconds
    }
}
