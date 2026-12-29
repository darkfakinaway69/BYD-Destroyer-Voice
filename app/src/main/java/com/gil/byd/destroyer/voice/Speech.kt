package com.gil.byd.destroyer.voice

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Text → sound, sentence by sentence, with the voice kept in memory (two when two apps use different ones). Used by other apps (VoiceService) and by our own screen (Player). */
object Speech {
    private val lock = ReentrantLock()
    private class Loaded(val id: String, val config: VoiceConfig, val model: PiperModel)
    /** The one used last is at the end. */
    private val loaded = ArrayList<Loaded>()

    /** What was said last, newest first: kept in memory only, shown in App › Last spoken. */
    data class Said(val app: String, val text: String, val firstSoundMs: Long, val seconds: Float, val problem: String? = null)
    private val said = MutableStateFlow<List<Said>>(emptyList())
    val recent: StateFlow<List<Said>> get() = said
    fun note(s: Said) { synchronized(said) { said.value = (listOf(s) + said.value).take(12) } }

    /** Opens the voice ahead of time, so the first sentence doesn't wait for it. */
    fun prepare(ctx: Context, v: InstalledVoice) { try { lock.withLock { load(v); Pronounce.sentences(ctx, "Ready", loaded.last().config) } } catch (_: Exception) {} }

    private fun load(v: InstalledVoice): Loaded {
        loaded.firstOrNull { it.id == v.id }?.let { loaded.remove(it); loaded.add(it); return it }
        while (loaded.size > 1) loaded.removeAt(0).model.close()
        val c = v.config()
        return Loaded(v.id, c, PiperModel(v.model, c)).also { loaded.add(it) }
    }

    /** Closes the voice (removed, or Android needs the memory). */
    fun forget(id: String? = null) = lock.withLock { loaded.filter { id == null || it.id == id }.forEach { loaded.remove(it); it.model.close() }; again.clear() }

    /** Android is short of memory: closes the voice unless it is speaking right now. */
    fun freeMemory() { if (lock.tryLock()) try { loaded.forEach { it.model.close() }; loaded.clear(); again.clear() } finally { lock.unlock() } }

    /**
     * Says [text]: [out] gets each finished piece (samples -1..1 and their rate) and returns false to stop.
     * [rate] and [pitch] are what the other app asks for (1 = normal), on top of our own settings.
     * @return the milliseconds until the first sound, and the seconds of sound made.
     */
    fun say(ctx: Context, text: String, v: InstalledVoice, speaker: Int = v.speaker, rate: Float = 1f, pitch: Float = 1f, style: Style = Style.state.value,
            stopper: Stopper = Stopper(), out: (FloatArray, Int) -> Boolean): Pair<Long, Float> {
        val start = SystemClock.elapsedRealtime()
        var first = -1L
        var seconds = 0f
        val c = v.config()
        val high = (style.pitch * pitch).coerceIn(0.5f, 2f)
        val fast = (style.speed * rate).coerceIn(0.4f, 3f)
        val sentences = lock.withLock { if (stopper.stopped) return 0L to 0f; Pronounce.sentences(ctx, text, c) }
        for ((i, s) in sentences.withIndex()) {
            val key = listOf(v.id, speaker, style, high, fast, s.toList())
            // Only while a sentence is made, never while it is heard: another app's direction can be made in between.
            var x = lock.withLock { again[key] } ?: run {
                val made = lock.withLock { if (stopper.stopped) null else sentence(load(v), s, speaker, style.mood, high / fast, stopper) } ?: break
                val new = Sound.trim(Sound.faster(made, high), c.sampleRate).let { if (style.even && it.isNotEmpty()) Sound.even(it, c.sampleRate) else it }
                if (new.size < KEEP_SECONDS * c.sampleRate) lock.withLock { again[key] = new }
                new
            }
            if (x.isEmpty()) continue
            if (i < sentences.lastIndex) x = x.copyOf(x.size + (PAUSE * c.sampleRate / fast).toInt())
            if (first < 0) first = SystemClock.elapsedRealtime() - start
            seconds += x.size / c.sampleRate.toFloat()
            if (stopper.stopped || !out(x, c.sampleRate)) break
        }
        return first.coerceAtLeast(0) to seconds
    }

    private const val PAUSE = 0.22f
    private const val KEEP_SECONDS = 5

    /** The last short sentences, ready to be heard again at once ("Turn right."): at most about 10 MB. */
    private val again = object : LinkedHashMap<List<Any>, FloatArray>(32, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<List<Any>, FloatArray>?) = size > 24
    }

    private fun sentence(l: Loaded, sounds: IntArray, speaker: Int, mood: Style.Mood, slower: Float, stopper: Stopper): FloatArray? {
        val c = l.config
        return l.model.make(c.numbers(sounds), speaker, c.noise * mood.share, c.length * slower, c.noiseW * mood.share, stopper)
    }
}
