package com.gil.byd.destroyer.voice

import java.io.File

/**
 * The door to the app's core, written in Rust (folder rust/): everything between a text and its finished sound, and what is in
 * voice files. Kotlin keeps what needs Android: screens, playback, the speech service, permissions and settings.
 *
 * Each function here is one in rust/src/bridge.rs with the same name: change both together. A file that can't be used throws
 * [BadVoice], any other problem IllegalStateException. Use the classes around it (Speech, Importer, VoiceConfig, ...).
 */
object Core {
    init {
        load()
        // Half the cores: the map keeps the others.
        library(System.getProperty("ort.file") ?: "libonnxruntime.so", (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4))
    }

    private fun load() {
        // Tests on a computer: every test sandbox needs its own copy (Java loads a library file only once).
        val dir = System.getProperty("core.dir") ?: return System.loadLibrary("voice_core")
        val copy = File.createTempFile("core", ".lib", File(dir, "copies").apply { mkdirs() })
        File(dir).listFiles()!!.first { it.name.contains("voice_core") && it.extension in listOf("dll", "so", "dylib") }.copyTo(copy, overwrite = true)
        System.load(copy.absolutePath)
    }

    /** Something the core keeps in memory. Closed by hand where it's easy, else when Java throws it away. */
    abstract class Held(private var id: Long) : AutoCloseable {
        protected abstract fun free(id: Long)
        @Synchronized fun <T> with(f: (Long) -> T): T { check(id != 0L) { "closed" }; return f(id) }
        @Synchronized override fun close() { if (id != 0L) free(id); id = 0L }
        @Suppress("unused") protected fun finalize() = close()
    }

    /** Where ONNX Runtime is, and how many threads a voice may use. */
    @JvmStatic private external fun library(path: String, threads: Int)

    /** A settings file: samples per second, accent, "1" when it reads letters, language, country, then the speakers. */
    @JvmStatic external fun config(text: String): Array<String>
    /** Three for each voice file: its path, its settings' path or "", the folder's name. */
    @JvmStatic external fun find(root: String): Array<String>
    @JvmStatic external fun nice(file: String): String
    @JvmStatic external fun free(name: String, file: String, taken: Array<String>): String
    @JvmStatic external fun wrong(file: String): String
    /** Says [text] once, without sound. [data]: the folder with espeak-ng's files, here and below ([Pronounce]). */
    @JvmStatic external fun tryOut(folder: String, text: String, data: String)

    @JvmStatic external fun prepare(id: String, folder: String, data: String)
    @JvmStatic external fun forget(id: String)
    @JvmStatic external fun freeMemory()

    @JvmStatic external fun stopperNew(): Long
    @JvmStatic external fun stopperFree(stopper: Long)
    @JvmStatic external fun stopperStop(stopper: Long)

    /** Quick; the work is in [sayNext]. [fast], [high]: 1 = normal. [mood]: how much the voice varies, 1 = as its maker chose. */
    @JvmStatic external fun sayNew(id: String, folder: String, text: String, speaker: Int, fast: Float, high: Float, mood: Float, even: Boolean, stopper: Long): Long
    @JvmStatic external fun sayFree(say: Long)
    @JvmStatic external fun sayRate(say: Long): Int
    /** The next finished piece, samples -1..1; null at the end or when stopped. */
    @JvmStatic external fun sayNext(say: Long, data: String): FloatArray?

    @JvmStatic external fun loudness(x: FloatArray, from: Int, n: Int, rate: Int): Float
    /** 16-bit sound, as Android wants it. */
    @JvmStatic external fun pcm(x: FloatArray): ByteArray
}

/** Stops a voice at once, also in the middle of making a sentence (Maps cancels a direction that is no longer right). */
class Stopper : Core.Held(Core.stopperNew()) {
    @Volatile var stopped = false
        private set
    fun stop() { stopped = true; with(Core::stopperStop) }
    override fun free(id: Long) = Core.stopperFree(id)
}
